package top.jkkoi.xime.model

import com.kingzcheung.xime.model.ModelCategory
import com.kingzcheung.xime.model.ModelFile
import com.kingzcheung.xime.model.ModelInfo
import com.kingzcheung.xime.model.ModelVersion
import top.jkkoi.xime.speech.models.TinyAsrZhInt4Profile

internal object TinyAsrModelResources {
    const val ID = "tinyasr-zh-int4"
    const val REVISION = "8bdecc4d2bdd3eb53f3c7961372f8b102ea86dd0"
    private const val BASE = "https://raw.githubusercontent.com/dkaraush/tinyasr/$REVISION/models/"

    data class Resource(
        val name: String,
        val compressedSize: Long,
        val compressedSha256: String,
        val size: Long,
        val sha256: String,
    ) {
        val url get() = "$BASE$name.gz"
    }

    val recognizer = Resource(
        "zh.tzf", 37_248_441L,
        "5c381dab6ed388ac485c957835e3fe0d67edaebf00c98163b0666dabab478eea",
        49_852_403L,
        "77e634e6b16298862169df056b9f279dc9d4fd13f982eccc4f690c86a35e1bdd",
    )
    val vad = Resource(
        "silero_vad.onnx", 1_936_861L,
        "4f4fd094f7d05a852d037c5c190c91fd2c0b87047f4f788da63ad7322e7fbc13",
        2_204_103L,
        "f6f4407b41e05e277e7f5cfd9b9ae957b1dfe763c6076a934734c0b448e09b31",
    )
    val files = listOf(recognizer, vad)

    fun withBuiltIn(models: List<ModelInfo>): List<ModelInfo> {
        val profile = TinyAsrZhInt4Profile
        val version = ModelVersion(
            version = REVISION.take(8),
            size = profile.size,
            files = files.map { ModelFile(it.name, it.url) },
        )
        return models.filterNot { it.id == ID } + ModelInfo(
            ID, profile.name, profile.description, ModelCategory.ASR, listOf(version), profile.size,
        )
    }
}
