package top.jkkoi.xime.speech

import org.json.JSONArray

/** TinyASR 的 commit 只固定一句话；输入法松手时才提交整段。 */
internal class TinyAsrResultAccumulator {
    private val committed = StringBuilder()
    private var draft = ""
    private var lastPreview = ""

    fun partial(events: String): String? {
        if (events == "[]") return null
        consume(events)
        val text = committed.toString() + draft
        if (text == lastPreview) return null
        lastPreview = text
        return text
    }

    fun finish(events: String): String {
        consume(events)
        return committed.toString()
    }

    private fun consume(json: String) {
        val events = JSONArray(json)
        for (i in 0 until events.length()) {
            val event = events.getJSONObject(i)
            when (event.getString("type")) {
                "commit", "replace" -> {
                    if (event.getString("type") == "replace") committed.clear()
                    committed.appendWords(event.getJSONArray("words"))
                    draft = ""
                }
                "partial" -> draft = buildString {
                    appendWords(event.getJSONArray("open"))
                    appendWords(event.getJSONArray("tail"))
                }
                "eou" -> Unit
                else -> error("Unknown TinyASR event")
            }
        }
    }

    private fun StringBuilder.appendWords(words: JSONArray) {
        for (i in 0 until words.length()) {
            val word = words.getJSONObject(i)
            val text = word.getString("text")
            if (text.isEmpty()) continue
            if ((isNotEmpty() || committed.isNotEmpty()) && !word.optBoolean("join")) append(' ')
            append(text)
        }
    }
}
