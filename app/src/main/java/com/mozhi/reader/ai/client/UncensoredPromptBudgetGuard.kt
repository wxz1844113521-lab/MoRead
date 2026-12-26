package com.mozhi.reader.ai.client

/** Result of fitting chat messages within an uncensored model's safe character budget. */
data class BudgetedMessagesResult(
    val messages: List<ChatMessage>,
    val originalChars: Int,
    val finalChars: Int,
    val trimmed: Boolean
)

/**
 * Protects uncensored prompt models that enforce a hard ~16,000-character input ceiling.
 * Compresses lower-priority long segments (background lore, history summaries, verbose system
 * padding) first while preserving core prompt instructions and the trailing user directive.
 */
object UncensoredPromptBudgetGuard {
    const val DEFAULT_MAX_CHARS = 14_500
    private const val MARKER = "\n…（已按无审查模型输入上限精简）…\n"
    private const val MIN_KEEP_SEGMENT = 160
    private const val LONG_PARAGRAPH_CHARS = 500
    private const val TAIL_PROTECT_CHARS = 2_000
    private val BACKGROUND_HINT_REGEX = Regex(
        """世界书|lore|背景|历史|上下文|记忆|账本|ledger|参考资料|补充设定|前情""",
        RegexOption.IGNORE_CASE
    )

    fun fitWithinCharLimit(
        messages: List<ChatMessage>,
        maxChars: Int = DEFAULT_MAX_CHARS
    ): BudgetedMessagesResult {
        val originalChars = messages.sumOf { it.content.length }
        if (messages.isEmpty() || maxChars <= 0 || originalChars <= maxChars) {
            return BudgetedMessagesResult(messages, originalChars, originalChars, trimmed = false)
        }
        val contents = messages.mapTo(ArrayList(messages.size)) { it.content }
        val lastUserIdx = messages.indexOfLast { it.role == ChatRole.USER }
        fun total(): Int = contents.sumOf(String::length)

        // Pass 1: Compress long background/lore/history paragraphs inside SYSTEM messages.
        for (i in contents.indices) {
            if (total() <= maxChars) break
            if (messages[i].role != ChatRole.SYSTEM) continue
            val excess = total() - maxChars
            contents[i] = trimBackgroundParagraphs(contents[i], excess)
        }

        // Pass 2: Compress non-last historical USER/ASSISTANT messages (longest first).
        val historyOrder = contents.indices
            .filter { it != lastUserIdx && messages[it].role != ChatRole.SYSTEM }
            .sortedByDescending { contents[it].length }
        for (i in historyOrder) {
            if (total() <= maxChars) break
            val excess = total() - maxChars
            contents[i] = shrinkKeepingEnds(
                text = contents[i],
                targetLength = (contents[i].length - excess).coerceAtLeast(MIN_KEEP_SEGMENT),
                headRatio = 0.55
            )
        }

        // Pass 3: Compress remaining long SYSTEM messages, preserving opening rules & trailing format contract.
        val systemOrder = contents.indices
            .filter { messages[it].role == ChatRole.SYSTEM }
            .sortedByDescending { contents[it].length }
        for (i in systemOrder) {
            if (total() <= maxChars) break
            val excess = total() - maxChars
            val minKeep = (contents[i].length / 5).coerceIn(MIN_KEEP_SEGMENT, 1_200)
            contents[i] = shrinkKeepingEnds(
                text = contents[i],
                targetLength = (contents[i].length - excess).coerceAtLeast(minKeep),
                headRatio = 0.50
            )
        }

        // Pass 4: Last resort on the final USER message — trim its head/middle, NEVER slice its trailing instruction.
        if (total() > maxChars && lastUserIdx >= 0) {
            val excess = total() - maxChars
            val current = contents[lastUserIdx]
            val target = (current.length - excess).coerceAtLeast(0)
            contents[lastUserIdx] = shrinkUserPreservingTail(current, target)
        }

        // Pass 5: Hard guarantee if overhead markers or tiny maxChars still push total above maxChars.
        if (total() > maxChars) {
            val order = contents.indices.sortedByDescending { contents[it].length }
            for (i in order) {
                if (total() <= maxChars) break
                val excess = total() - maxChars
                val text = contents[i]
                val target = (text.length - excess).coerceAtLeast(0)
                contents[i] = if (i == lastUserIdx) text.takeLast(target) else text.take(target)
            }
        }

        val budgeted = messages.mapIndexed { index, message ->
            if (contents[index] == message.content) message else message.copy(content = contents[index])
        }
        val finalChars = budgeted.sumOf { it.content.length }
        return BudgetedMessagesResult(budgeted, originalChars, finalChars, trimmed = true)
    }

    /** Applies [fitWithinCharLimit] only when [chat] resolves to the configured uncensored model. */
    suspend fun fitIfUncensored(
        resolver: IllustrationPromptClientResolver,
        chat: ResolvedChatClient,
        messages: List<ChatMessage>,
        maxChars: Int = DEFAULT_MAX_CHARS
    ): List<ChatMessage> {
        val uncensored = runCatching { resolver.resolveUncensoredClientOrNull() }.getOrNull() ?: return messages
        val sameModel = uncensored.provider.id == chat.provider.id &&
            uncensored.modelName.equals(chat.modelName, ignoreCase = true)
        return if (sameModel) fitWithinCharLimit(messages, maxChars).messages else messages
    }

    private fun trimBackgroundParagraphs(text: String, neededReduction: Int): String {
        if (neededReduction <= 0 || text.length < LONG_PARAGRAPH_CHARS) return text
        val blocks = text.split("\n\n").toMutableList()
        if (blocks.size <= 1) {
            return if (BACKGROUND_HINT_REGEX.containsMatchIn(text)) {
                val target = (text.length - neededReduction).coerceAtLeast(MIN_KEEP_SEGMENT * 2)
                shrinkKeepingEnds(text, target, headRatio = 0.45)
            } else text
        }
        var reduced = 0
        // Prioritize long blocks tagged as background/lore/history first, then remaining long interior blocks.
        val candidates = blocks.indices
            .filter { blocks[it].length >= LONG_PARAGRAPH_CHARS }
            .sortedWith(
                compareByDescending<Int> { BACKGROUND_HINT_REGEX.containsMatchIn(blocks[it]) }
                    .thenByDescending { it in 1 until blocks.lastIndex }
                    .thenByDescending { blocks[it].length }
            )
        for (idx in candidates) {
            if (reduced >= neededReduction) break
            val block = blocks[idx]
            val remain = neededReduction - reduced
            val target = (block.length - remain).coerceAtLeast(MIN_KEEP_SEGMENT)
            if (target < block.length) {
                val updated = shrinkKeepingEnds(block, target, headRatio = 0.55)
                reduced += block.length - updated.length
                blocks[idx] = updated
            }
        }
        return blocks.joinToString("\n\n")
    }

    private fun shrinkKeepingEnds(text: String, targetLength: Int, headRatio: Double): String {
        if (text.length <= targetLength) return text
        if (targetLength <= MARKER.length + 24) return text.take(targetLength.coerceAtLeast(0))
        val budget = targetLength - MARKER.length
        val headLen = (budget * headRatio).toInt().coerceAtLeast(1)
        val tailLen = (budget - headLen).coerceAtLeast(1)
        return text.take(headLen) + MARKER + text.takeLast(tailLen)
    }

    private fun shrinkUserPreservingTail(text: String, targetLength: Int): String {
        if (text.length <= targetLength) return text
        if (targetLength <= 0) return ""
        val keepTail = minOf(TAIL_PROTECT_CHARS, (targetLength * 0.65).toInt().coerceAtLeast(minOf(targetLength, 256)))
        if (targetLength <= MARKER.length + keepTail + 16) return text.takeLast(targetLength)
        val headLen = (targetLength - MARKER.length - keepTail).coerceAtLeast(1)
        return text.take(headLen) + MARKER + text.takeLast(keepTail)
    }
}
