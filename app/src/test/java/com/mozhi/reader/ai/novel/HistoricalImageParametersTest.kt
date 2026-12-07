package com.mozhi.reader.ai.novel

import com.mozhi.reader.core.media.ImageGenerationParameters
import org.junit.Assert.*
import org.junit.Test

class HistoricalImageParametersTest {
    @Test fun readsRecordedFieldsWithoutInventingMissingOnes() {
        val parsed = HistoricalImageParameters.parse(ImageGenerationParameters.format("full body, white dress",
            "cropped, watermark", 23, "k_euler", 5f, 42, 832, 1216, "NovelAI model-x"))!!
        assertEquals("full body, white dress", parsed.positive)
        assertEquals("cropped, watermark", parsed.negative)
        assertEquals(42L, parsed.seed)
        assertEquals("832x1216", parsed.size)
        assertEquals(23, parsed.steps)
        val sparse = HistoricalImageParameters.parse("standing\nSize: 832x1216")!!
        assertNull(sparse.model); assertNull(sparse.seed); assertNull(sparse.steps); assertNull(sparse.negative)
        assertNull(HistoricalImageParameters.parse("unrecognized metadata"))
    }
}
