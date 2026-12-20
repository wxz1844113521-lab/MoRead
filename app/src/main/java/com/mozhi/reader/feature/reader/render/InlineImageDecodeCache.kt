package com.mozhi.reader.feature.reader.render

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.os.Handler
import android.os.Looper
import com.caverock.androidsvg.SVG
import com.mozhi.reader.core.library.EpubArchiveAsset
import com.mozhi.reader.core.library.EpubArchivePool
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * 纯 JVM 可测的异步位图缓存状态机：
 * - 绘制线程只查内存缓存（命中直出，未命中立即返回 null 并后台异步解码，零主线程磁盘 IO）；
 * - 解码完成切回主线程入缓存并通知重绘，确保 `drawBitmap` 与 `recycle()` 永远在同一线程发生；
 * - [release] 立即取消全部在途任务、清空缓存并丢弃晚到的解码结果。
 */
internal class AsyncImageCacheCore<T : Any>(
    private val maxSize: Int,
    private val sizeOf: (T) -> Int,
    private val isRecycled: (T) -> Boolean,
    private val recycle: (T) -> Unit,
    private val postMain: (() -> Unit) -> Unit,
    private val launchDecode: (decodeWork: () -> Unit) -> Any,
    private val cancelDecode: (handle: Any) -> Unit,
    private val onDecoded: () -> Unit
) {
    private val entries = LinkedHashMap<String, T>(16, 0.75f, true)
    private var currentSize = 0
    private val inFlight = ConcurrentHashMap<String, Any>()
    private val failedKeys = ConcurrentHashMap.newKeySet<String>()
    @Volatile private var released = false

    fun getOrSchedule(key: String, decode: () -> T?): T? {
        if (released) return null
        val cached = entries[key]
        if (cached != null) {
            if (!isRecycled(cached)) return cached
            removeEntry(key, recycleValue = false)
        }
        if (key in failedKeys || inFlight.containsKey(key)) return null
        val marker = Any()
        if (inFlight.putIfAbsent(key, marker) != null) return null
        val handle = launchDecode {
            val decoded = runCatching { decode() }.getOrNull()
            postMain {
                if (released) {
                    inFlight.remove(key)
                    if (decoded != null && !isRecycled(decoded)) recycle(decoded)
                    return@postMain
                }
                inFlight.remove(key)
                if (decoded == null) {
                    failedKeys.add(key)
                    return@postMain
                }
                putEntry(key, decoded)
                onDecoded()
            }
        }
        if (!released && inFlight.containsKey(key)) {
            inFlight[key] = handle
        } else {
            cancelDecode(handle)
        }
        return null
    }

    fun getOrDecodeSync(key: String, decode: () -> T?): T? {
        if (released) return null
        val cached = entries[key]
        if (cached != null) {
            if (!isRecycled(cached)) return cached
            removeEntry(key, recycleValue = false)
        }
        if (key in failedKeys) return null
        val decoded = runCatching { decode() }.getOrNull()
        if (decoded == null) {
            failedKeys.add(key)
            return null
        }
        putEntry(key, decoded)
        return decoded
    }

    fun inFlightCount(): Int = inFlight.size

    fun release() {
        released = true
        val jobs = inFlight.values.toList()
        inFlight.clear()
        failedKeys.clear()
        jobs.forEach { cancelDecode(it) }
        val toRecycle = entries.values.toList()
        entries.clear()
        currentSize = 0
        toRecycle.forEach { if (!isRecycled(it)) recycle(it) }
    }

    private fun putEntry(key: String, value: T) {
        val old = entries.put(key, value)
        if (old != null) {
            currentSize -= sizeOf(old)
            if (old !== value && !isRecycled(old)) recycle(old)
        }
        currentSize += sizeOf(value)
        val iterator = entries.entries.iterator()
        while (currentSize > maxSize && iterator.hasNext()) {
            val oldest = iterator.next()
            iterator.remove()
            currentSize -= sizeOf(oldest.value)
            if (!isRecycled(oldest.value)) recycle(oldest.value)
        }
    }

    private fun removeEntry(key: String, recycleValue: Boolean) {
        val removed = entries.remove(key) ?: return
        currentSize -= sizeOf(removed)
        if (recycleValue && !isRecycled(removed)) recycle(removed)
    }
}

/**
 * 正文插图后台异步预解码缓存（绑定单个 [PageBitmapRenderer] 生命周期）。
 */
internal class InlineImageDecodeCache(
    maxPixels: Int,
    private val archiveImages: EpubArchivePool,
    private val onDecoded: () -> Unit
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val decodeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val core = AsyncImageCacheCore<Bitmap>(
        maxSize = maxPixels,
        sizeOf = { (it.width.toLong() * it.height).coerceAtMost(Int.MAX_VALUE.toLong()).toInt() },
        isRecycled = { it.isRecycled },
        recycle = { it.recycle() },
        postMain = { action -> mainHandler.post(action) },
        launchDecode = { work -> decodeScope.launch { work() } },
        cancelDecode = { handle -> (handle as? Job)?.cancel() },
        onDecoded = { onDecoded() }
    )

    fun getOrSchedule(path: String, targetWidth: Int, targetHeight: Int): Bitmap? {
        val safeW = targetWidth.coerceAtLeast(1)
        val safeH = targetHeight.coerceAtLeast(1)
        val cacheKey = "$path|${(safeW + 127) / 128}x${(safeH + 127) / 128}"
        return core.getOrSchedule(cacheKey) { decodeImage(path, safeW, safeH) }
    }

    /** 仅用于装饰性背景或无重绘回调的离屏渲染，避免首帧闪白或单次绘制缺图。 */
    fun getOrDecodeSync(path: String, targetWidth: Int, targetHeight: Int): Bitmap? {
        val safeW = targetWidth.coerceAtLeast(1)
        val safeH = targetHeight.coerceAtLeast(1)
        val cacheKey = "$path|${(safeW + 127) / 128}x${(safeH + 127) / 128}"
        return core.getOrDecodeSync(cacheKey) { decodeImage(path, safeW, safeH) }
    }

    fun release() {
        core.release()
        decodeScope.cancel()
        mainHandler.removeCallbacksAndMessages(null)
    }

    private fun decodeImage(path: String, targetWidth: Int, targetHeight: Int): Bitmap? {
        val source = EpubArchiveAsset.parse(path)
        val bytes = source?.let { archiveImages.read(it) ?: return null }
        if (path.endsWith(".svg", true)) return decodeSvg(path, targetWidth, targetHeight, bytes)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        val readBounds = runCatching {
            if (bytes != null) BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            else BitmapFactory.decodeFile(path, bounds)
            true
        }.getOrDefault(false)
        if (!readBounds || bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            return decodeSvg(path, targetWidth, targetHeight, bytes)
        }
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= targetWidth &&
            bounds.outHeight / (sample * 2) >= targetHeight
        ) sample *= 2
        while ((bounds.outWidth / sample).toLong() * (bounds.outHeight / sample) > MAX_IMAGE_PIXELS) sample *= 2
        return runCatching {
            val options = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            if (bytes != null) BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
            else BitmapFactory.decodeFile(path, options)
        }.getOrNull()
    }

    private fun decodeSvg(path: String, targetWidth: Int, targetHeight: Int, bytes: ByteArray? = null): Bitmap? {
        val svg = runCatching {
            (bytes?.inputStream() ?: File(path).inputStream()).buffered().use { SVG.getFromInputStream(it) }
        }.getOrNull() ?: return null
        val dimensions = runCatching { Triple(svg.documentViewBox, svg.documentWidth, svg.documentHeight) }
            .getOrNull() ?: return null
        val viewBox = dimensions.first
        val intrinsicWidth = dimensions.second.takeIf { it.isFinite() && it > 0f }
            ?: viewBox?.width()?.takeIf { it.isFinite() && it > 0f } ?: targetWidth.toFloat()
        val intrinsicHeight = dimensions.third.takeIf { it.isFinite() && it > 0f }
            ?: viewBox?.height()?.takeIf { it.isFinite() && it > 0f } ?: targetHeight.toFloat()
        val requestedScale = maxOf(targetWidth / intrinsicWidth, targetHeight / intrinsicHeight)
        val dimensionScale = minOf(MAX_SVG_DIMENSION / intrinsicWidth, MAX_SVG_DIMENSION / intrinsicHeight)
        val pixelScale = kotlin.math.sqrt(MAX_IMAGE_PIXELS.toDouble() / (intrinsicWidth.toDouble() * intrinsicHeight)).toFloat()
        val scale = minOf(requestedScale, dimensionScale, pixelScale).coerceAtLeast(0f)
        val pixelWidth = (intrinsicWidth * scale).toInt().coerceIn(1, MAX_SVG_DIMENSION)
        val pixelHeight = (intrinsicHeight * scale).toInt().coerceIn(1, MAX_SVG_DIMENSION)
        val bitmap = runCatching { Bitmap.createBitmap(pixelWidth, pixelHeight, Bitmap.Config.ARGB_8888) }
            .getOrNull() ?: return null
        return runCatching {
            svg.setDocumentWidth(pixelWidth.toFloat())
            svg.setDocumentHeight(pixelHeight.toFloat())
            svg.renderToCanvas(Canvas(bitmap))
            bitmap
        }.getOrElse {
            bitmap.recycle()
            null
        }
    }

    private companion object {
        const val MAX_IMAGE_PIXELS = 4 * 1024 * 1024
        const val MAX_SVG_DIMENSION = 4096
    }
}
