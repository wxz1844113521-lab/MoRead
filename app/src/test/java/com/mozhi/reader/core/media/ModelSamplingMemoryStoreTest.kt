package com.mozhi.reader.core.media

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ModelSamplingMemoryStoreTest {
    @get:Rule val temporary = TemporaryFolder()

    private fun storeFile() = File(temporary.root, "nai-vision/model-params-v1.json")

    @Test fun remembersParametersByNormalizedModelNameAcrossInstances() {
        val file = storeFile()
        val store = ModelSamplingMemoryStore(file)
        val snapshot = ModelSamplingSnapshot(steps = 28, scale = 5.5f, sampler = "k_euler_ancestral")

        store.remember(" NAI-Diffusion-4-5-Full ", snapshot)
        assertEquals(snapshot, store.snapshotFor("nai-diffusion-4-5-full"))
        assertNull(store.snapshotFor(""))
        assertNull(store.snapshotFor("other-model"))

        val reopened = ModelSamplingMemoryStore(file)
        assertTrue(reopened.isEnabled())
        assertEquals(snapshot, reopened.snapshotFor("NAI-DIFFUSION-4-5-FULL"))
        assertEquals("model-params-v1.json", file.name)
        assertFalse(File(file.parentFile, file.name + ".tmp").exists())
    }

    @Test fun recallOnSwitchSavesOutgoingAndRestoresIncomingParameters() {
        val store = ModelSamplingMemoryStore(storeFile())
        val modelA = ModelSamplingSnapshot(steps = 18, scale = 4.5f, sampler = "k_euler")
        val modelB = ModelSamplingSnapshot(steps = 24, scale = 6.5f, sampler = "dpmpp_2m")
        store.remember("model-b", modelB)

        assertEquals(modelB, store.recallOnSwitch("Model-A", "model-b", modelA))
        assertEquals(modelA, store.snapshotFor("model-a"))
        assertEquals(modelB, store.snapshotFor("model-b"))

        assertEquals(modelA, store.recallOnSwitch("model-b", "model-a", modelB))
        assertEquals(modelB, store.snapshotFor("model-b"))
    }

    @Test fun recallOnSwitchIgnoresBlankSameModelsAndDisabledMemory() {
        val store = ModelSamplingMemoryStore(storeFile())
        val snapshot = ModelSamplingSnapshot(steps = 20, scale = 5f, sampler = "k_euler")
        store.remember("model-b", snapshot)

        assertNull(store.recallOnSwitch("", "model-b", snapshot))
        assertNull(store.recallOnSwitch("model-b", "  ", snapshot))
        assertNull(store.recallOnSwitch("model-b", "MODEL-B", snapshot))
        assertNull(store.snapshotFor("model-a"))

        store.setEnabled(false)
        assertFalse(store.isEnabled())
        assertNull(store.recallOnSwitch("model-a", "model-b", snapshot))
        assertNull(store.snapshotFor("model-a"))

        store.setEnabled(true)
        assertTrue(store.isEnabled())
    }

    @Test fun clearRemovesOneOrAllModels() {
        val store = ModelSamplingMemoryStore(storeFile())
        val snapshot = ModelSamplingSnapshot(steps = 20, scale = 5f, sampler = "k_euler")
        store.remember("model-a", snapshot)
        store.remember("model-b", snapshot)

        store.clear("MODEL-A")
        assertNull(store.snapshotFor("model-a"))
        assertTrue(store.snapshotFor("model-b") != null)

        store.clear()
        assertNull(store.snapshotFor("model-b"))
    }
}