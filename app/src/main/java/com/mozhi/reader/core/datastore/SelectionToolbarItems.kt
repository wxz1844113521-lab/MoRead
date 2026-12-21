package com.mozhi.reader.core.datastore

/**
 * 选区工具栏的操作编号。默认第一排是常用五项，其余收进「更多」；
 * 用户可以在「阅读交互」里把任意操作放进第一排，也可以把默认项收回「更多」。
 */
object SelectionToolbarItems {
    const val ANNOTATE = "annotate"
    const val COPY = "copy"
    const val DICTIONARY = "dictionary"
    const val TRANSLATE = "translate"
    const val ASK = "ask"
    const val ANALYZE = "analyze"
    const val PARAGRAPH = "paragraph"
    const val SPEAK = "speak"
    const val IMAGE = "image"
    const val EDIT = "edit"
    const val LORE_EXTRACT = "lore_extract"

    val PRIMARY = listOf(IMAGE, SPEAK, COPY, DICTIONARY, TRANSLATE)
    val OPTIONAL = listOf(ANNOTATE, ASK, ANALYZE, PARAGRAPH, EDIT, LORE_EXTRACT)
    val ALL = PRIMARY + OPTIONAL

    /**
     * 第一排与「更多」各自的顺序；[firstRow] 是用户选进第一排的操作 id。
     * [editable] = false 时（正文不可编辑）去掉编辑。
     */
    fun split(firstRow: Set<String>, editable: Boolean): Pair<List<String>, List<String>> {
        val available = ALL.filter { editable || it != EDIT }
        return available.filter { it in firstRow } to available.filterNot { it in firstRow }
    }
}
