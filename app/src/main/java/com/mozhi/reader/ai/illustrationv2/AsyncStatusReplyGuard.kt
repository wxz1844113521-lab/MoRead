package com.mozhi.reader.ai.illustrationv2

/**
 * Detects asynchronous queue acknowledgements returned by proxy/LLM endpoints instead of an actual
 * image prompt (e.g. "请求已进入后台并发处理，请稍后重新发送"). Such text must never be frozen as a prompt.
 */
internal object AsyncStatusReplyGuard {
    private val markers = listOf(
        "请求已进入后台",
        "后台并发处理",
        "并发路数",
        "重新发送本条消息",
        "稍后重新发送",
        "已进入队列",
        "正在后台处理",
        "排队中",
        "processing in background",
        "request queued",
        "queued for processing",
        "please resend"
    )

    fun isStatusReply(text: String): Boolean {
        val lower = text.lowercase()
        return markers.any { lower.contains(it) }
    }

    fun requireNotStatusReply(text: String, label: String = "提示词") {
        require(!isStatusReply(text)) {
            "${label}收到的是文本模型的异步排队状态文案，不是可用的画面提示词。请切换到同步直出结果的模型后重试（本次未写入任何提示词）。"
        }
    }
}