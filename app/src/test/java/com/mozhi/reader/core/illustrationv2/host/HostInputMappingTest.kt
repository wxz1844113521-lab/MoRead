package com.mozhi.reader.core.illustrationv2.host

import com.mozhi.reader.ai.illustrationv2.CharacterSnapshot
import com.mozhi.reader.ai.illustrationv2.SelectedPassage
import com.mozhi.reader.ai.media.ImageRecipe
import org.junit.Assert.*
import org.junit.Test

class HostInputMappingTest {
    @Test fun characterNotesUseDisplayNameOrKeyAndKeepWardrobe() {
        val notes = characterNotes(listOf(
            CharacterSnapshot("shen", "沈砚", "black hair", "grey coat", 2, 10),
            CharacterSnapshot("lin", "", "long hair", "", 2, 10)
        ))

        assertEquals(listOf("沈砚" to "black hair, grey coat", "lin" to "long hair"), notes)
    }

    @Test fun selectedPassagesKeepDiscreteExactCoordinatesAndRealAnchors() {
        val body = "雨停了。她回头。"
        val passages = listOf(SelectedPassage("first", 2, 0, 3, "雨停了"), SelectedPassage("second", 2, 4, 7, "她回头"))
        val verified = validateHostPassages(body, body.length, 2, passages)
        assertEquals(listOf(0, 4), verified.map { it.startOffset })
        assertTrue(verified.all { it.stableAnchor.isNotBlank() })
        assertTrue(runCatching { validateHostPassages(body, 5, 2, passages) }.isFailure)
        assertTrue(runCatching { validateHostPassages("雪停了。她回头。", body.length, 2, verified) }.isFailure)
        assertTrue(runCatching { validateHostPassages(body, body.length, 2, listOf(passages.first().copy(text = "错内容"))) }.isFailure)
    }

    @Test fun selectionMetadataIsDurableAndMissingMetadataIsNeverAssumedFresh() {
        val selections = listOf(HostCharacterSelection("alice", "reviewed-look", "red-dress"))
        val encoded = ImageRecipe().withHostSelections(selections).encode()
        val decoded = com.mozhi.reader.ai.media.ImageRecipeCodec.decode(encoded)!!
        assertEquals(selections, decoded.hostSelections())
        assertEquals(emptyList<HostCharacterSelection>(), ImageRecipe().withHostSelections(emptyList()).hostSelections())
        assertTrue(runCatching { ImageRecipe().hostSelections() }.isFailure)
    }
}
