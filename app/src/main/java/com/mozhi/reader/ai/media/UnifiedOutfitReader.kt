package com.mozhi.reader.ai.media

import com.mozhi.reader.ai.novel.CharacterWardrobeEntry
import com.mozhi.reader.ai.novel.CharacterWardrobeItem
import com.mozhi.reader.core.database.entity.StudioMaterialEntity
import com.mozhi.reader.core.media.MaterialParts

/**
 * Thin, strictly read-only merger exposing both Studio Library outfits and VN wardrobe outfits
 * under a single [CharacterWardrobeEntry] list for reader pickers without mutating either store.
 */
object UnifiedOutfitReader {
    const val STUDIO_CHARACTER_KEY = "_studio_library"

    fun merge(
        vnWardrobe: List<CharacterWardrobeEntry>,
        studioMaterials: List<StudioMaterialEntity>,
        studioGroupTitle: String
    ): List<CharacterWardrobeEntry> {
        val studioOutfits = studioMaterials
            .filter { it.enabled && it.kind == MaterialParts.KIND_OUTFIT }
            .map { material ->
                val parts = MaterialParts.joinPartsForState(
                    material.kind,
                    MaterialParts.decodeParts(material.partsJson),
                    "intact"
                )
                val prompt = listOf(material.positive, parts)
                    .map(String::trim)
                    .filter(String::isNotEmpty)
                    .joinToString(", ")
                    .ifBlank { material.description.trim() }
                val name = material.name.trim()
                val description = material.description.trim()
                CharacterWardrobeItem(
                    signature = "studio_${material.id}",
                    characterKey = STUDIO_CHARACTER_KEY,
                    characterName = studioGroupTitle,
                    chapterIndex = 0,
                    outfit = prompt,
                    summary = description.ifBlank { prompt },
                    isDrawn = false,
                    isPreferred = false,
                    isBase = false,
                    title = name.ifBlank { description.ifBlank { prompt } }
                )
            }
            .filter { it.outfit.isNotBlank() }

        if (studioOutfits.isEmpty()) return vnWardrobe

        val existingPrompts = vnWardrobe
            .flatMap { it.items }
            .map { it.outfit.trim().lowercase() }
            .filter(String::isNotEmpty)
            .toSet()

        val uniqueStudio = studioOutfits.filterNot { it.outfit.trim().lowercase() in existingPrompts }
        if (uniqueStudio.isEmpty()) return vnWardrobe

        return vnWardrobe + CharacterWardrobeEntry(
            characterKey = STUDIO_CHARACTER_KEY,
            characterName = studioGroupTitle,
            isProtagonist = false,
            items = uniqueStudio
        )
    }
}
