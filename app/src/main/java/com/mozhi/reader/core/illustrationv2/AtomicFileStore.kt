package com.mozhi.reader.core.illustrationv2

import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/** Outcome of a recoverable read; [fromBackup] is true when the primary file was unusable or missing. */
data class AtomicReadResult<T>(
    val value: T,
    val fromBackup: Boolean,
    val warning: String? = null
)

/**
 * Small crash-safe file helper shared by JSON persistence stores.
 * Writes go to a sibling `.tmp` file, are flushed and fsynced, optionally back up the previous valid
 * target, and finally replace the target with an atomic rename. A failed write leaves the original intact.
 */
object AtomicFileStore {
    private val locks = ConcurrentHashMap<String, ReentrantLock>()

    fun defaultBackupFile(target: File): File = File(target.absoluteFile.parentFile, "${target.name}.bak")

    fun <T> withFileLock(target: File, block: () -> T): T =
        locks.computeIfAbsent(target.absoluteFile.toPath().normalize().toString()) { ReentrantLock() }.withLock(block)

    fun writeText(
        target: File,
        text: String,
        backupFile: File? = defaultBackupFile(target),
        shouldBackup: (File) -> Boolean = { true }
    ) = writeBytes(target, text.toByteArray(Charsets.UTF_8), backupFile, shouldBackup)

    fun writeBytes(
        target: File,
        bytes: ByteArray,
        backupFile: File? = defaultBackupFile(target),
        shouldBackup: (File) -> Boolean = { true }
    ) {
        withFileLock(target) {
            val absoluteTarget = target.absoluteFile
            val parent = absoluteTarget.parentFile ?: throw IOException("目标文件缺少父目录：$target")
            check(parent.isDirectory || parent.mkdirs()) { "无法创建目标目录：$parent" }
            val temporary = File(parent, "${absoluteTarget.name}.tmp")
            try {
                FileOutputStream(temporary).use { output ->
                    output.write(bytes)
                    output.flush()
                    output.fd.sync()
                }
            } catch (error: Exception) {
                temporary.delete()
                throw error
            }
            try {
                if (backupFile != null && absoluteTarget.isFile && absoluteTarget.length() > 0) {
                    val backupAllowed = runCatching { shouldBackup(absoluteTarget) }.getOrDefault(false)
                    if (backupAllowed) runCatching { copyAtomically(absoluteTarget, backupFile.absoluteFile) }
                }
                moveAtomically(temporary, absoluteTarget)
            } catch (error: Exception) {
                temporary.delete()
                throw error
            }
        }
    }

    /**
     * Reads and decodes [target]; when decoding fails (or the target is missing) and [backupFile]
     * exists and decodes successfully, returns the backup value with [AtomicReadResult.fromBackup].
     * Returns null only when neither file exists. Primary decode failures without a usable backup are rethrown.
     */
    fun <T> readWithRecovery(
        target: File,
        backupFile: File? = defaultBackupFile(target),
        decode: (File) -> T
    ): AtomicReadResult<T>? = withFileLock(target) {
        val backup = backupFile?.takeIf { it.isFile }
        if (!target.isFile) {
            if (backup == null) return@withFileLock null
            return@withFileLock AtomicReadResult(
                value = decode(backup),
                fromBackup = true,
                warning = "主文件缺失，已从备份恢复"
            )
        }
        try {
            AtomicReadResult(value = decode(target), fromBackup = false)
        } catch (primaryError: Exception) {
            if (backup == null) throw primaryError
            try {
                AtomicReadResult(
                    value = decode(backup),
                    fromBackup = true,
                    warning = "主文件损坏，已从备份恢复：${primaryError.message ?: primaryError.javaClass.simpleName}"
                )
            } catch (_: Exception) {
                throw primaryError
            }
        }
    }

    private fun copyAtomically(source: File, destination: File) {
        val parent = destination.parentFile ?: return
        check(parent.isDirectory || parent.mkdirs()) { "无法创建备份目录：$parent" }
        val temporary = File(parent, "${destination.name}.tmp")
        try {
            FileInputStream(source).use { input ->
                FileOutputStream(temporary).use { output ->
                    val buffer = ByteArray(8 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                    }
                    output.flush()
                    output.fd.sync()
                }
            }
            moveAtomically(temporary, destination)
        } catch (error: Exception) {
            temporary.delete()
            throw error
        }
    }

    private fun moveAtomically(source: File, destination: File) {
        try {
            Files.move(
                source.toPath(), destination.toPath(),
                StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING
            )
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(source.toPath(), destination.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }
}