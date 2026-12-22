package com.mozhi.reader.ai.media

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/** Each ordered candidate pool advances independently, including interleaved asset purposes. */
internal class ImageChannelRotation {
    private val cursors = ConcurrentHashMap<List<String>, AtomicInteger>()

    fun nextSlot(channels: List<ImageGenerationChannel>): Int {
        require(channels.isNotEmpty())
        val pool = channels.map { it.identity }
        return Math.floorMod(cursors.getOrPut(pool) { AtomicInteger() }.getAndIncrement(), channels.size)
    }

    fun next(channels: List<ImageGenerationChannel>): ImageGenerationChannel = channels[nextSlot(channels)]
}

/** Process-wide shared cursor so session gateway and media service rotate schemes together. */
internal object SharedImageChannelRotation {
    val instance: ImageChannelRotation = ImageChannelRotation()
}
