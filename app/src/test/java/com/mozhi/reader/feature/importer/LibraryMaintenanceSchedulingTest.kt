package com.mozhi.reader.feature.importer

import android.app.Application
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class LibraryMaintenanceSchedulingTest {
    @Test fun bulkLibraryRepairRequiresIdleAndEnoughStorageRatherThanForegroundDelay() {
        val spec = BookTextMaterializeWorker.startupRequest(startedAt = 1_000).workSpec
        assertEquals(1_000L, spec.input.getLong(BookTextMaterializeWorker.CLEANUP_CUTOFF, 0L))
        assertTrue(spec.constraints.requiresDeviceIdle())
        assertTrue(spec.constraints.requiresStorageNotLow())
        assertFalse(spec.constraints.requiresCharging())
        assertEquals(BookTextMaterializeWorker::class.java.name, spec.workerClassName)
    }
}
