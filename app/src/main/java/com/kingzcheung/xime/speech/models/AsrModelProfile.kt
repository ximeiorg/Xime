package com.kingzcheung.xime.speech.models

/** 文件角色由客户端定义，不能由商店索引改变推理引擎。 */
sealed interface AsrLayout {
    val requiredFiles: List<String>

    data class Mnn(
        val encoder: String = "encoder.mnn",
        val decoder: String = "decoder.mnn",
        val joiner: String = "joiner.mnn",
        val tokens: String = "tokens.txt",
    ) : AsrLayout {
        val metadata get() = "$encoder.meta"
        override val requiredFiles = listOf(encoder, metadata, decoder, joiner, tokens)
    }

    data class TinyAsr(val recognizer: String, val vad: String, val languageCode: String) : AsrLayout {
        override val requiredFiles = listOf(recognizer, vad)
    }
}

data class AsrModelProfile(
    val id: String,
    val name: String,
    val description: String,
    val language: String,
    val size: String,
    val downloadUrl: String,
    val layout: AsrLayout = AsrLayout.Mnn(),
)
