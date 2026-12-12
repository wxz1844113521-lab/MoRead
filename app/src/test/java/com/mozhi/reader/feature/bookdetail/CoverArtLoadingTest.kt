package com.mozhi.reader.feature.bookdetail

import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class CoverArtLoadingTest {
    @Test fun evenMissingCoverMetadataIsCheckedOffTheCallingThread() = runBlocking {
        val caller = Thread.currentThread()
        val inspectedOn = CopyOnWriteArrayList<Thread>()
        val file = object : File("missing-cover.png") {
            override fun isFile(): Boolean {
                inspectedOn += Thread.currentThread()
                return false
            }
        }

        assertNull(loadCoverArt(file))

        assertEquals(1, inspectedOn.size)
        assertFalse("Cover file metadata must not block composition", inspectedOn.any { it === caller })
    }
}
