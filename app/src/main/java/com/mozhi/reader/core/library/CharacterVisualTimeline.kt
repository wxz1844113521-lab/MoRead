package com.mozhi.reader.core.library

import com.mozhi.reader.ai.media.LookSpec

/** Returns the latest chapter-effective look without allowing a future look to leak backwards. */
fun List<LookSpec>.effectiveLookForChapter(chapterIndex: Int): LookSpec? =
    asSequence().filter { it.sinceChapter <= chapterIndex }
        .maxWithOrNull(compareBy<LookSpec> { it.sinceChapter }.thenBy { it.id })
