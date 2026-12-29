import java.nio.file.Files
import java.nio.file.Paths
import java.text.SimpleDateFormat
import java.util.Date
import org.gradle.api.tasks.PathSensitivity

// ─────────────────────────────────────────────────────────────
// 可调常量：换镜像、升级第三方依赖版本时只改这一段
// ─────────────────────────────────────────────────────────────

// GitHub 加速镜像（按顺序尝试；不可用时请替换/删除）
val ghMirrors = listOf(
    "https://ghfast.top",
    "https://gh-proxy.com",
    "https://ghproxy.net",
)

// kaldi-native-fbank / kissfft：构建期下载到 jni/third_party/knf（gitignore）
// 注意：升级 knfVersion 后需同步 app/src/main/jni/CMakeLists.txt 里的 KNF_LOCAL_DIR
val knfVersion = "1.22.3"
val kissfftTag = "131.2.0"

// 内置方案包（rime-wubi release）：只维护版本号，sha256 由构建自动取同版本
// release 附带的 .sha256 资产，也可用 -PrimeSchemeVersion=… 临时覆盖
val rimeSchemeVersion = providers.gradleProperty("rimeSchemeVersion").getOrElse("2.2.3")

// 纯 Java（HttpURLConnection）实现下载，跨平台且不依赖外部 curl/powershell：
//  - 不依赖构建环境 PATH 中是否有 curl（F-Droid 构建服务器曾因找不到 curl 而构建失败）
//  - 天然规避 Windows 下 curl/schannel TLS 握手失败（SSL error 35）问题
// 单个 URL 下载，支持断点续传与自动重试
fun downloadFile(url: String, target: File, workDir: File, desc: String): Boolean {
    println("Downloading $desc: $url")
    repeat(5) { attempt ->
        try {
            if (downloadOnce(url, target, desc)) {
                if (target.exists() && target.length() == 0L) {
                    target.delete()
                    return false
                }
                println("Downloaded ${target.name} (${target.length()} bytes)")
                return true
            }
        } catch (e: Exception) {
            System.err.println("Download error for $desc: ${e.message}")
        }
        // 失败后清空残留半成品，避免续传污染下一源
        target.delete()
        if (attempt < 4) Thread.sleep(3000)
    }
    return false
}

// 单次下载；返回 true 表示 HTTP 成功且内容已写入，false 表示 HTTP 层失败（如 404/403）
fun downloadOnce(url: String, target: File, desc: String): Boolean {
    val resumeFrom = if (target.exists()) target.length() else 0L
    val conn = java.net.URL(url).openConnection() as java.net.HttpURLConnection
    try {
        conn.instanceFollowRedirects = true
        conn.connectTimeout = 30_000
        conn.readTimeout = 600_000
        conn.setRequestProperty("User-Agent", "Mozilla/5.0 (X11; Linux x86_64)")
        if (resumeFrom > 0) {
            conn.setRequestProperty("Range", "bytes=$resumeFrom-")
        }
        val code = conn.responseCode
        if (code !in 200..299 && code != 206) {
            System.err.println("Download failed for $desc (HTTP $code)")
            return false
        }
        // 服务端支持 Range（206）才追加续传；否则（200）从头覆盖
        val append = code == 206 && resumeFrom > 0
        target.parentFile.mkdirs()
        conn.inputStream.use { input ->
            java.io.FileOutputStream(target, append).use { out ->
                val buf = ByteArray(64 * 1024)
                var n: Int
                while (input.read(buf).also { n = it } != -1) {
                    out.write(buf, 0, n)
                }
            }
        }
        return true
    } finally {
        conn.disconnect()
    }
}

// 按顺序尝试多个 URL（镜像优先，最后官方源），成功即停止，失败自动切换到下一个
fun downloadWithMirrors(urls: List<String>, target: File, workDir: File, desc: String): Boolean {
    for (url in urls) {
        // 已完整下载则跳过
        if (target.exists() && target.length() > 0) return true
        if (downloadFile(url, target, workDir, desc)) return true
        // 失败后清空残留半成品，避免续传污染下一源
        target.delete()
    }
    return false
}

fun githubUrls(url: String): List<String> = buildList {
    ghMirrors.forEach { add("${it.trimEnd('/')}/$url") }
    add(url) // 官方源兜底
}

val buildTrie by tasks.registering {
    val inputFile = file("src/main/assets/english.txt")
    val outputFile = file("src/main/assets/english_trie.bin")

    inputs.file(inputFile)
    outputs.file(outputFile)

    doLast {
        val words = inputFile.readLines()
            .map { it.trim().lowercase() }
            .filter { it.isNotEmpty() }

        println("Loaded ${words.size} words from ${inputFile.name}")

        val nodes = mutableListOf<MutableMap<Char, Int>>()
        val nodeWords = mutableListOf<String?>()
        val nodeFreqs = mutableListOf<Int>()
        nodes.add(mutableMapOf())
        nodeWords.add(null)
        nodeFreqs.add(0)

        fun getOrCreateChild(parentIndex: Int, char: Char): Int {
            val existing = nodes[parentIndex][char]
            if (existing != null) return existing

            val newIndex = nodes.size
            nodes.add(mutableMapOf())
            nodeWords.add(null)
            nodeFreqs.add(0)
            nodes[parentIndex][char] = newIndex
            return newIndex
        }

        words.forEachIndexed { lineNum, word ->
            var current = 0
            for (char in word) {
                current = getOrCreateChild(current, char)
            }
            if (nodeWords[current] == null) {
                nodeWords[current] = word
                nodeFreqs[current] = lineNum + 1
            }
        }

        println("Built trie with ${nodes.size} nodes")

        val buffer = java.nio.ByteBuffer.allocate(512 * 1024)
        buffer.order(java.nio.ByteOrder.LITTLE_ENDIAN)

        buffer.put("TRIE".toByteArray())
        buffer.put(1)
        buffer.putInt(nodes.size)

        for (i in nodes.indices) {
            val children = nodes[i]
            buffer.put(children.size.toByte())
            for ((char, childIndex) in children) {
                buffer.put(char.code.toByte())
                buffer.putInt(childIndex)
            }

            val word = nodeWords[i]
            buffer.put(if (word != null) 1 else 0)
            if (word != null) {
                val bytes = word.toByteArray(Charsets.UTF_8)
                buffer.put(bytes.size.toByte())
                buffer.put(bytes)
                buffer.putInt(nodeFreqs[i])
            }
        }

        val data = ByteArray(buffer.position())
        buffer.flip()
        buffer.get(data)
        outputFile.writeBytes(data)

        println("Wrote ${data.size} bytes (${data.size / 1024}KB) to ${outputFile.name}")
    }
}

// kaldi-native-fbank + kissfft are fetched into jni/third_party/knf (gitignored)
// at build time, then consumed by CMake as local source dirs. Reference:
//   - KNF: https://github.com/csukuangfj/kaldi-native-fbank (Apache-2.0)
//   - kissfft: https://github.com/mborgerding/kissfft (BSD)
val downloadKnf by tasks.registering {
    val knfRoot = file("src/main/jni/third_party/knf")
    val knfSrc = file("$knfRoot/kaldi-native-fbank-${knfVersion}")
    val kissfftSrc = file("$knfRoot/kissfft")

    val knfCmake = file("$knfSrc/CMakeLists.txt")
    val kissfftCmake = file("$kissfftSrc/CMakeLists.txt")
    // 用关键文件而非目录做 up-to-date 判断：目录可能残留残缺/不完整内容
    //（例如被 CI 缓存恢复），但缺少 CMakeLists.txt 会导致 CMake 配置失败。
    outputs.file(knfCmake)
    outputs.file(kissfftCmake)

    doLast {
        fun isZip(f: File): Boolean {
            return try {
                val b = f.readBytes()
                b.size >= 4 && b[0] == 0x50.toByte() && b[1] == 0x4b.toByte() &&
                    b[2] == 0x03.toByte() && b[3] == 0x04.toByte()
            } catch (_: Exception) {
                false
            }
        }

        // Download and verify a valid zip, retrying a few times (github archive
        // can return an error page that downloadWithMirrors treats as success).
        fun downloadZip(urls: List<String>, target: File, workDir: File, desc: String): Boolean {
            repeat(5) {
                if (downloadWithMirrors(urls, target, workDir, desc)) {
                    if (target.exists() && isZip(target)) return true
                    target.delete()
                }
            }
            return false
        }

        knfRoot.mkdirs()

        if (!knfCmake.exists()) {
            knfSrc.deleteRecursively()
            val zip = File(buildDir, "kaldi-native-fbank-${knfVersion}.zip")
            val url = "https://github.com/csukuangfj/kaldi-native-fbank/archive/refs/tags/v${knfVersion}.zip"
            if (!downloadZip(listOf(url), zip, buildDir, "kaldi-native-fbank")) {
                throw GradleException("Failed to download a valid kaldi-native-fbank zip")
            }
            copy {
                from(zipTree(zip))
                into(knfRoot)
            }
            if (!knfSrc.exists()) {
                throw GradleException("kaldi-native-fbank extract dir not found under $knfRoot")
            }
            println("kaldi-native-fbank downloaded to $knfSrc")
        }

        if (!kissfftCmake.exists()) {
            kissfftSrc.deleteRecursively()
            val kzip = File(buildDir, "kissfft.zip")
            val kurl = "https://github.com/mborgerding/kissfft/archive/refs/tags/${kissfftTag}.zip"
            if (!downloadZip(listOf(kurl), kzip, buildDir, "kissfft")) {
                throw GradleException("Failed to download a valid kissfft zip")
            }
            copy {
                from(zipTree(kzip))
                into(knfRoot)
            }
            val extracted = file("$knfRoot/kissfft-${kissfftTag}")
            if (extracted.exists()) extracted.renameTo(kissfftSrc)
            if (!kissfftSrc.exists()) {
                throw GradleException("kissfft extract dir not found under $knfRoot")
            }
            println("kissfft downloaded to $kissfftSrc")
        }
    }
}

// 离线 ASR 已集成进主版本，KNF 源码始终需要，preBuild 直接依赖 downloadKnf。

// ── 内置方案包（rime-wubi release）──
// 方案内容不再以 submodule 引入：构建时按 rimeSchemeVersion 下载 zip、解压到
// src/main/assets/rime（gitignore，随 APK 打包）。校验和自动取自同版本 release
// 附带的 rime-wubi-<版本>.zip.sha256 资产，解析结果缓存在 build/rime-scheme。

fun sha256Of(file: File): String {
    val digest = java.security.MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
        val buffer = ByteArray(1 shl 16)
        while (true) {
            val read = input.read(buffer)
            if (read <= 0) break
            digest.update(buffer, 0, read)
        }
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}

/** 读取 release 附带的 `*.sha256` 资产（内容为 "<hash>" 或 "<hash>  <文件名>"），取不到返回 null。 */
fun fetchChecksum(shaUrl: String, cacheFile: File, desc: String): String? {
    cacheFile.parentFile.mkdirs()
    for (src in githubUrls(shaUrl)) {
        cacheFile.delete()
        if (!downloadFile(src, cacheFile, cacheFile.parentFile, desc)) continue
        val hash = Regex("[0-9a-fA-F]{64}").find(cacheFile.readText())?.value?.lowercase()
        cacheFile.delete()
        if (hash != null) return hash
    }
    return null
}

/** 校验 `*.dict.yaml` 的 import_tables 引用的词库都在包内：缺文件会让 librime 词库编译整体失败。 */
fun danglingDictImports(dir: File): List<String> {
    val pattern = Regex("^\\s+-\\s+(\\S+)\\s*$")
    val dicts = dir.listFiles { f: File -> f.isFile && f.name.endsWith(".dict.yaml") } ?: return emptyList()
    return dicts.flatMap { dict ->
        val lines = dict.readLines()
        val start = lines.indexOfFirst { it.trim() == "import_tables:" }
        if (start < 0) return@flatMap emptyList()
        lines.drop(start + 1)
            .takeWhile { pattern.containsMatchIn(it) }
            .map { pattern.find(it)!!.groupValues[1] }
            .filterNot { File(dir, "$it.dict.yaml").isFile }
            .map { "${dict.name} -> $it" }
    }
}

val downloadRimeScheme by tasks.registering {
    group = "rime"
    description = "下载并解压 rime-wubi $rimeSchemeVersion 方案包到 src/main/assets/rime"

    val version = rimeSchemeVersion
    val targetDir = file("src/main/assets/rime")
    val zipFile = layout.buildDirectory.file("rime-wubi-$version.zip").get().asFile
    val shaFile = layout.buildDirectory.file("rime-scheme/$version.sha256").get().asFile
    val stampFile = layout.buildDirectory.file("rime-scheme/$version.stamp").get().asFile
    val url = "https://github.com/kingzcheung/rime-wubi/releases/download/$version/rime-wubi-$version.zip"

    inputs.property("version", version)
    outputs.dir(targetDir)
    outputs.file(stampFile)

    doLast {
        // 校验和：优先用缓存（离线可构建），否则从同版本 release 的 .sha256 资产取
        val expectedSha = shaFile.takeIf { it.isFile }?.readText()?.trim()
            ?.takeIf { it.matches(Regex("[0-9a-f]{64}")) }
            ?: fetchChecksum("$url.sha256", shaFile, "rime-wubi $version sha256")
        if (expectedSha == null) {
            logger.warn("未取到 rime-wubi $version 的 .sha256 资产，跳过哈希校验（仍校验 zip 结构）")
        } else {
            shaFile.parentFile.mkdirs()
            shaFile.writeText("$expectedSha\n")
        }

        fun zipUsable(f: File): Boolean = when {
            !f.isFile -> false
            expectedSha != null -> sha256Of(f) == expectedSha
            // 无校验和时至少排除镜像返回的 HTML 错误页
            else -> runCatching { java.util.zip.ZipFile(f).close() }.isSuccess
        }

        if (!zipUsable(zipFile)) {
            zipFile.parentFile.mkdirs()
            var verified = false
            for (src in githubUrls(url)) {
                zipFile.delete()
                if (!downloadFile(src, zipFile, zipFile.parentFile, "rime-wubi $version")) continue
                if (zipUsable(zipFile)) {
                    verified = true
                    break
                }
                zipFile.delete()
            }
            if (!verified) {
                throw GradleException(
                    "方案包下载/校验失败：$url（期望 sha256=${expectedSha ?: "未知"}）。" +
                        "可手动下载后放到 ${zipFile.path}，或用 -PrimeSchemeVersion=… 覆盖版本。"
                )
            }
        }

        targetDir.deleteRecursively()
        targetDir.mkdirs()
        copy {
            from(zipTree(zipFile))
            into(targetDir)
            includeEmptyDirs = false
            eachFile {
                // 去掉 zip 内顶层 rime-wubi-<version>/ 目录
                if (relativePath.segments.size > 1) {
                    relativePath = org.gradle.api.file.RelativePath(
                        true, *relativePath.segments.drop(1).toTypedArray()
                    )
                }
            }
        }
        // 手写方案的占位 schema 由 app 自带（assets/rime-app），不进方案包
        File(targetDir, "handwriting.schema.yaml").takeIf { it.isFile }?.let {
            it.delete()
            println("跳过方案包内的 handwriting.schema.yaml（改由 app 自带）")
        }

        val required = listOf(
            "default.yaml", "default.custom.yaml",
            "pinyin_simp.dict.yaml", "opencc/STCharacters.ocd2"
        )
        val missing = required.filterNot { File(targetDir, it).isFile }
        if (missing.isNotEmpty()) {
            throw GradleException("方案包内容不完整，缺少：$missing")
        }
        val dangling = danglingDictImports(targetDir)
        if (dangling.isNotEmpty()) {
            throw GradleException("方案包存在无法解析的导入词库：$dangling")
        }

        stampFile.parentFile.mkdirs()
        stampFile.writeText("$version ${expectedSha ?: "unknown"}\n")
        println("方案包 $version 已解压到 ${targetDir.path}")
    }
}

// ── librime native 构建输入保障（修"改了 C++ 代码 Run 不重编"）──
// 1) librime-t9 权威源码在顶层 jni/librime-t9；构建期把它符号链接为
//    plugins/librime-t9（物理单份），既让 librime 插件构建能找到它，
//    又避免拷贝副本被改错/被静默覆盖。Rime.cmake 在 configure 时也会
//    幂等创建该链接，这里额外保障（如链接被误删时）。
val syncT9Plugin by tasks.registering {
    val authoritative = file("src/main/jni/librime-t9")
    val mirror = file("src/main/jni/librime/plugins/librime-t9")
    val expectedTarget = if (File.separatorChar == '\\') authoritative.toPath() else Paths.get("../../librime-t9")
    inputs.dir(authoritative)
        .withPathSensitivity(PathSensitivity.RELATIVE)
        .optional(true)
    doLast {
        val link = mirror.toPath()
        if (Files.isSymbolicLink(link) && Files.readSymbolicLink(link) == expectedTarget) {
            return@doLast
        }
        if (Files.isSymbolicLink(link)) {
            Files.delete(link)
        } else if (mirror.exists()) {
            mirror.deleteRecursively()
        }
        Files.createSymbolicLink(link, expectedTarget)
    }
}

// 2) 把 librime 核心/插件源码目录声明为 native 构建任务的显式输入：
//    AGP 对 CMake 任务的 up-to-date 判断不覆盖 submodule 源文件，
//    缺失该输入时 Android Studio 的 Run 会直接跳过 ninja，
//    改动（尤其 librime/src 核心改动）不会进 APK。
//    声明后：源码一变任务必然执行，ninja 按依赖增量重编，仍然很快。
tasks.configureEach {
    if (name.startsWith("buildCMake")) {
        dependsOn(syncT9Plugin)
        inputs.files(rootProject.fileTree("third_party/tinyasr") {
            include("Cargo.toml", "src/**/*.rs", "include/**/*.h")
        }).withPathSensitivity(PathSensitivity.RELATIVE)
        inputs.dir("src/main/jni/librime/src")
            .withPathSensitivity(PathSensitivity.RELATIVE)
            .optional(true)
        inputs.dir("src/main/jni/librime-t9")
            .withPathSensitivity(PathSensitivity.RELATIVE)
            .optional(true)
    }
}

tasks.named("preBuild").configure {
    dependsOn(downloadKnf)
    dependsOn(buildTrie)
    dependsOn(downloadRimeScheme)
}

// 单测把 src/main/assets 当资源目录读（OpenccAssetsTest 等），同样依赖方案包就绪
tasks.withType<Test>().configureEach {
    dependsOn(downloadRimeScheme)
}
