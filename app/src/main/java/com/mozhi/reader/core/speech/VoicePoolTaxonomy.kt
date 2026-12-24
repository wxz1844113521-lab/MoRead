package com.mozhi.reader.core.speech

import com.mozhi.reader.core.database.entity.AudiobookRoleEntity
import com.mozhi.reader.core.database.entity.TtsVoiceEntity
import com.mozhi.reader.core.library.AudiobookRoleKind

/**
 * 11 canonical voice pool archetypes:
 * Male/Female × Child/Teen/Youth/Middle/Elder (10) + Neutral/Narrator (1).
 * Stored inside existing TtsVoiceEntity.tags with zero Room schema changes.
 */
enum class VoiceArchetype(val tagKey: String, val gender: String, val ageBand: Int) {
    MALE_CHILD("pool:male_child", "MALE", 0),
    MALE_TEEN("pool:male_teen", "MALE", 1),
    MALE_YOUTH("pool:male_youth", "MALE", 2),
    MALE_MIDDLE("pool:male_middle", "MALE", 3),
    MALE_ELDER("pool:male_elder", "MALE", 4),
    FEMALE_CHILD("pool:female_child", "FEMALE", 0),
    FEMALE_TEEN("pool:female_teen", "FEMALE", 1),
    FEMALE_YOUTH("pool:female_youth", "FEMALE", 2),
    FEMALE_MIDDLE("pool:female_middle", "FEMALE", 3),
    FEMALE_ELDER("pool:female_elder", "FEMALE", 4),
    NEUTRAL_NARRATOR("pool:neutral_narrator", "UNSPECIFIED", 2);

    companion object {
        private const val TAG_PREFIX = "pool:"

        fun fromTagKey(raw: String): VoiceArchetype? =
            entries.firstOrNull { it.tagKey.equals(raw.trim(), ignoreCase = true) }

        fun explicitOf(voice: TtsVoiceEntity): VoiceArchetype? = voice.tags
            .split(',', '，')
            .map(String::trim)
            .firstNotNullOfOrNull(::fromTagKey)

        /** Replace or remove the canonical pool tag while keeping user custom tags intact. */
        fun applyToTags(existingTags: String, archetype: VoiceArchetype?): String {
            val cleaned = existingTags.split(',', '，')
                .map(String::trim)
                .filter { it.isNotEmpty() && !it.startsWith(TAG_PREFIX, ignoreCase = true) }
            val combined = if (archetype != null) listOf(archetype.tagKey) + cleaned else cleaned
            return combined.distinct().joinToString(",")
        }

        /** Infer archetype from explicit tag first, then voice metadata heuristics. */
        fun infer(voice: TtsVoiceEntity): VoiceArchetype {
            explicitOf(voice)?.let { return it }
            val text = "${voice.displayName} ${voice.tags} ${voice.extraJson}".lowercase()
            if (text.containsAny("旁白", "narrator", "说书", "讲述", "neutral", "中性")) {
                return NEUTRAL_NARRATOR
            }
            val gender = when {
                voice.gender.equals("MALE", true) -> "MALE"
                voice.gender.equals("FEMALE", true) -> "FEMALE"
                text.containsAny("女", "female", "woman", "girl", "lady", "少女", "奶奶", "阿姨") -> "FEMALE"
                text.containsAny("男", "male", "man", "boy", "guy", "少年", "大叔", "爷爷") -> "MALE"
                else -> "UNSPECIFIED"
            }
            val ageBand = inferAgeBand(text)
            return fromGenderAndAge(gender, ageBand)
        }

        /** Infer target archetype for an audiobook role using gender, identity, and name hints. */
        fun inferForRole(role: AudiobookRoleEntity): VoiceArchetype {
            if (role.kind == AudiobookRoleKind.NARRATOR.name) return NEUTRAL_NARRATOR
            val text = "${role.name} ${role.aliases} ${role.extraJson}".lowercase()
            val gender = when {
                role.gender.equals("MALE", true) -> "MALE"
                role.gender.equals("FEMALE", true) -> "FEMALE"
                text.containsAny("女", "姐", "妹", "娘", "母", "婆", "姨", "姑", "嫂", "公主", "小姐", "夫人") -> "FEMALE"
                text.containsAny("男", "兄", "弟", "爹", "父", "爷", "伯", "叔", "公", "少爷", "先生", "公子") -> "MALE"
                else -> "UNSPECIFIED"
            }
            val ageBand = inferAgeBand(text)
            return fromGenderAndAge(gender, ageBand)
        }

        fun fromGenderAndAge(gender: String, ageBand: Int): VoiceArchetype = when (gender.uppercase()) {
            "MALE" -> when (ageBand.coerceIn(0, 4)) {
                0 -> MALE_CHILD
                1 -> MALE_TEEN
                2 -> MALE_YOUTH
                3 -> MALE_MIDDLE
                else -> MALE_ELDER
            }
            "FEMALE" -> when (ageBand.coerceIn(0, 4)) {
                0 -> FEMALE_CHILD
                1 -> FEMALE_TEEN
                2 -> FEMALE_YOUTH
                3 -> FEMALE_MIDDLE
                else -> FEMALE_ELDER
            }
            else -> NEUTRAL_NARRATOR
        }

        private fun inferAgeBand(text: String): Int = when {
            text.containsAny("儿童", "小孩", "孩童", "女童", "男童", "宝宝", "幼年", "幼童", "小女孩", "小男孩", "child", "kid", "toddler") -> 0
            text.containsAny("少年", "少女", "少男", "中学", "高中", "青春", "青涩", "学妹", "学弟", "teen", "boy", "girl") -> 1
            text.containsAny("老年", "老人", "老者", "老伯", "老大爷", "老夫", "老太太", "祖母", "外婆", "爷爷", "奶奶", "白发", "长老", "前辈", "elder", "old", "grandma", "grandpa") -> 4
            text.containsAny("中年", "大叔", "阿姨", "夫人", "老爷", "先生", "父亲", "母亲", "掌柜", "师父", "熟女", "御姐", "沉稳", "浑厚", "middle", "mature", "uncle", "aunt") -> 3
            else -> 2
        }

        private fun String.containsAny(vararg keywords: String): Boolean = keywords.any(::contains)
    }
}

/** In-memory snapshot of the currently selected AI TTS provider name for non-DI callers. */
object ActiveAiProvider {
    @Volatile
    var current: String? = null
}

/**
 * Filters a voice pool to the active AI TTS provider so provider A's voiceId is never assigned
 * to provider B's engine. Legacy entries with blank [TtsVoiceEntity.providerHint] stay eligible.
 */
fun filterVoicesForProvider(
    pool: List<TtsVoiceEntity>,
    providerName: String?
): List<TtsVoiceEntity> {
    val active = providerName?.trim().orEmpty()
    if (active.isEmpty()) return pool
    return pool.filter { voice ->
        voice.providerHint.isBlank() || voice.providerHint.equals(active, ignoreCase = true)
    }
}

/**
 * Translates internal `pool:*` taxonomy keys into localized human labels and hides raw unknown
 * `pool:` prefixes from voice library cards while keeping user custom tags intact.
 */
fun formatVoiceDisplayTags(
    rawTags: String,
    archetypeLabel: (VoiceArchetype) -> String
): List<String> = rawTags.split(',', '，')
    .map(String::trim)
    .filter(String::isNotBlank)
    .mapNotNull { token ->
        val arch = VoiceArchetype.fromTagKey(token)
        when {
            arch != null -> archetypeLabel(arch)
            token.startsWith("pool:", ignoreCase = true) -> null
            else -> token
        }
    }
    .distinct()

/**
 * Zero-config casting allocator that assigns voices from the 11-class pool while avoiding
 * collisions among primary characters in the same book and smoothly falling back when short.
 */
object VoicePoolAllocator {
    fun allocate(
        role: AudiobookRoleEntity,
        pool: List<TtsVoiceEntity>,
        usedVoiceIds: Set<String>
    ): TtsVoiceEntity? {
        if (pool.isEmpty()) return null
        val target = VoiceArchetype.inferForRole(role)
        val indexed = pool.groupBy(VoiceArchetype::infer)
        val fallbackOrder = fallbackArchetypes(target)

        // Pass 1: exact or nearest archetype that is not yet occupied by another role in this book.
        for (archetype in fallbackOrder) {
            val unused = indexed[archetype].orEmpty()
                .firstOrNull { it.voiceId.isNotBlank() && it.voiceId !in usedVoiceIds }
            if (unused != null) return unused
        }
        // Pass 2: any unused voice across the entire pool.
        pool.firstOrNull { it.voiceId.isNotBlank() && it.voiceId !in usedVoiceIds }?.let { return it }

        // Pass 3: smooth reuse fallback following archetype proximity (never throws or blocks).
        for (archetype in fallbackOrder) {
            indexed[archetype].orEmpty().firstOrNull { it.voiceId.isNotBlank() }?.let { return it }
        }
        return pool.firstOrNull { it.voiceId.isNotBlank() }
    }

    /** Fill only roles whose voiceId is currently blank; preserves every existing manual pick. */
    fun fillMissing(
        roles: List<AudiobookRoleEntity>,
        pool: List<TtsVoiceEntity>,
        skipNarrator: Boolean = true
    ): List<AudiobookRoleEntity> {
        if (pool.isEmpty()) return emptyList()
        val used = roles.mapNotNull { it.voiceId.takeIf(String::isNotBlank) }.toMutableSet()
        val updates = mutableListOf<AudiobookRoleEntity>()
        roles.forEach { role ->
            if (skipNarrator && role.kind == AudiobookRoleKind.NARRATOR.name) return@forEach
            if (role.voiceId.isNotBlank()) return@forEach
            val chosen = allocate(role, pool, used) ?: return@forEach
            used += chosen.voiceId
            updates += role.copy(voiceId = chosen.voiceId)
        }
        return updates
    }

    private fun fallbackArchetypes(target: VoiceArchetype): List<VoiceArchetype> = buildList {
        add(target)
        if (target != VoiceArchetype.NEUTRAL_NARRATOR) {
            val sameGender = VoiceArchetype.entries
                .filter { it.gender == target.gender && it != target }
                .sortedBy { kotlin.math.abs(it.ageBand - target.ageBand) }
            addAll(sameGender)
            add(VoiceArchetype.NEUTRAL_NARRATOR)
        }
        addAll(VoiceArchetype.entries.filterNot { it in this })
    }
}
