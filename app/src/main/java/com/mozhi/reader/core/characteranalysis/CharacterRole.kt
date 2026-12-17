package com.mozhi.reader.core.characteranalysis

import kotlinx.serialization.Serializable

/** Narrative importance assigned automatically by the character analyzer (protagonist / supporting). */
@Serializable
enum class CharacterRole(val wire: String) {
    PROTAGONIST("protagonist"),
    SUPPORTING("supporting");

    companion object {
        fun fromWire(raw: String?): CharacterRole? {
            val value = raw?.trim()?.lowercase().orEmpty()
            return when (value) {
                "protagonist", "main", "main_character", "lead", "\u4e3b\u89d2", "\u4e3b\u4eba\u516c" -> PROTAGONIST
                "supporting", "support", "secondary", "side", "\u914d\u89d2", "\u6b21\u8981\u89d2\u8272" -> SUPPORTING
                else -> entries.firstOrNull { it.wire == value || it.name.lowercase() == value }
            }
        }
    }
}