package com.mozhi.reader.feature.stats

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StatsAuthorCloudLayoutTest {
    @Test
    fun authorCloudAvoidsOverlapEvenWithLongMetadataStyleLabels() {
        val names = listOf(
            "01_58排版_连载_作品作者：六位帝皇玩_1",
            "fark2026",
            "연승용더미",
            "南琴梨",
            "漆黑烈焰使",
            "多情石楠",
            "排版01_44连载_作品作者：君が来た",
            "六位帝皇玩"
        )
        val input = names.mapIndexed { index, name ->
            StatsCloudItem(name, (names.size - index).toLong() * (names.size - index) * 37L, 1)
        }
        val cloud = StatsCloudLayout.arrange(input)
        assertEquals(cloud, StatsCloudLayout.arrange(input.reversed()))
        assertEquals(input.size, cloud.words.size + cloud.omitted.size)
        assertTrue("至少应排入多数条目", cloud.words.size >= 6)

        val occupied = BooleanArray(cloud.width * cloud.height)
        cloud.words.forEach { word ->
            val layer = Bitmap.createBitmap(cloud.width, cloud.height, Bitmap.Config.ARGB_8888)
            val paint = StatsCloudLayout.paint(word.fontSize, word.bold)
            Canvas(layer).apply {
                translate(word.x + word.width / 2f, word.y + word.height / 2f)
                rotate(word.rotation)
                drawText(
                    word.item.label,
                    -paint.measureText(word.item.label) / 2f,
                    -(paint.fontMetrics.ascent + paint.fontMetrics.descent) / 2f,
                    paint
                )
            }
            val pixels = IntArray(occupied.size).also {
                layer.getPixels(it, 0, cloud.width, 0, 0, cloud.width, cloud.height)
            }
            pixels.forEachIndexed { index, pixel ->
                if (pixel ushr 24 > 64) {
                    assertFalse("作者云标签发生像素重叠：${word.item.label}", occupied[index])
                    occupied[index] = true
                }
            }
            layer.recycle()
        }
    }
}
