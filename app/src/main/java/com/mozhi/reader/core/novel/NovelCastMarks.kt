package com.mozhi.reader.core.novel

import com.mozhi.reader.core.speech.TapVoiceRoleNames

/** 同一人物在本名、别称与称呼之间只保留一个规范名，供去重、出图和资产索引用。 */
object NovelCastMarks {
    fun canonical(marks: NovelMarkResult): List<NovelCastMark> {
        val cast = mutableListOf<NovelCastMark>()
        for (person in marks.cast) {
            val existing = cast.firstOrNull {
                TapVoiceRoleNames.matches(it.name, it.aliases, person.name) ||
                    person.aliases.split(',', '，', ';', '；').any { alias ->
                        TapVoiceRoleNames.matches(it.name, it.aliases, alias.trim())
                    }
            }
            if (existing == null) {
                cast += person
                continue
            }
            val index = cast.indexOf(existing)
            cast[index] = existing.copy(
                aliases = (
                    existing.aliases.split(',', '，', ';', '；') +
                        listOfNotNull(person.name.takeIf { it != existing.name }) +
                        person.aliases.split(',', '，', ';', '；')
                    )
                    .map(String::trim).filter(String::isNotEmpty).distinct().joinToString(","),
                looks = existing.looks.ifBlank { person.looks },
                outfit = existing.outfit.ifBlank { person.outfit },
                about = existing.about.ifBlank { person.about },
                voice = existing.voice.ifBlank { person.voice },
                pick = existing.pick.ifBlank { person.pick }
            )
        }
        return cast
    }

    fun canonicalName(marks: NovelMarkResult, speaker: String): String {
        val cast = marks.cast.firstOrNull { TapVoiceRoleNames.matches(it.name, it.aliases, speaker) }
        return cast?.name?.takeIf(String::isNotBlank) ?: speaker
    }
}
