package com.mozhi.reader.ai.worldbook

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.Serializable

@Serializable
enum class WorldbookStage {
    PLANNING,
    POSITIVE,
    NEGATIVE,
    CHARACTER,
    UNSUPPORTED
}

@Serializable
data class WorldbookEntry(
    val id: String,
    val title: String,
    val sourceEnabled: Boolean,
    val content: String,
    val stage: WorldbookStage,
    val enabled: Boolean = sourceEnabled,
    val useAsConstant: Boolean = false,
    val variableBindings: Map<String, String> = emptyMap(),
    val rawFields: JsonObject,
    val warnings: List<String> = emptyList()
)

@Serializable
data class WorldbookDocument(
    val id: String,
    val name: String,
    val sourceName: String,
    val sourceFingerprint: String,
    val entries: List<WorldbookEntry>,
    val sourceRoot: JsonObject,
    val importWarnings: List<String> = emptyList(),
    val unknownFields: JsonObject = JsonObject(emptyMap()),
    val schemaVersion: Int = 1
)

data class EffectiveWorldbookRule(
    val id: String,
    val title: String,
    val sourceEnabled: Boolean,
    val sourceOrder: Int,
    val renderedText: String,
    val stage: WorldbookStage,
    val unresolvedVariables: Set<String>,
    val unknownFields: JsonObject,
    val warnings: List<String>
)

data class EffectiveWorldbookSnapshot(
    val worldbookId: String,
    val version: Long,
    val fingerprint: String,
    val rules: List<EffectiveWorldbookRule>,
    val unresolvedVariables: Set<String>,
    val warnings: List<String>,
    val sourceFingerprint: String,
    val unknownFields: JsonObject,
    val blockers: List<String>
) {
    val canGenerate: Boolean get() = blockers.isEmpty()
}

data class WorldbookParseResult(
    val document: WorldbookDocument,
    val warnings: List<String>
)

class WorldbookImportException(message: String) : IllegalArgumentException(message)
