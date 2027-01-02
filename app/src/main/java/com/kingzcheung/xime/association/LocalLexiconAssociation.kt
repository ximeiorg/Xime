package com.kingzcheung.xime.association

import android.content.Context
import android.util.Log
import com.kingzcheung.xime.rime.RimeEngine
import com.kingzcheung.xime.settings.DictionaryHelper
import com.kingzcheung.xime.settings.PersonalDictManager
import com.kingzcheung.xime.settings.SchemaManager
import com.kingzcheung.xime.settings.UserDictIoManager
import com.kingzcheung.xime.util.FileLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import java.io.File
import java.security.MessageDigest

/**
 * 本地词库联想：静态词典（主词典 + import_tables + 方案 packs + custom_phrase）
 * 按方案签名缓存到本地 JSON；用户词库单独在会话开始/设置变更时刷新，打字期间只增量补词。
 */
object LocalLexiconAssociation {
    private const val TAG = "LocalLexiconAssociation"
    private const val CACHE_DIR = "association"
    private const val CACHE_FILE = "lexicon_index.json"
    private val USERDB_TRANSIENT_FILES = setOf("LOG", "LOG.old", "LOCK")

    private data class TrackedFile(val file: File, val size: Long, val mtime: Long)

    private data class StaticPlan(
        val schemaId: String,
        val rimeDir: File,
        val mainDict: String,
        val dictNames: List<String>,
        val customPhraseFile: File?,
        val trackedFiles: List<TrackedFile>,
        val signature: String,
    )

    private val prepareMutex = Mutex()
    private val stateLock = Any()
    private val planLock = Any()

    @Volatile
    private var cachedPlan: StaticPlan? = null
    @Volatile
    private var staticIndex: LexiconIndex? = null
    @Volatile
    private var staticSchemaId: String? = null
    @Volatile
    private var staticSignature: String? = null

    private var userDbDict: String? = null
    private var userDbSignature: String? = null
    private var userDbBuckets: Map<String, List<AssociationCandidate>> = emptyMap()
    private val incrementalBuckets = HashMap<String, MutableMap<String, Float>>()

    /** 会话开始/设置变更：预建静态索引并按需刷新 userdb。 */
    suspend fun onSessionStart(context: Context, schemaId: String) = withContext(Dispatchers.IO) {
        if (schemaId.isBlank()) return@withContext
        val rimeDir = SchemaManager.getRimeDir(context)
        val plan = currentPlan(context, schemaId, rimeDir)
        ensureLoaded(context, schemaId, rimeDir, plan)
        refreshUserDb(context, schemaId, plan)
    }

    suspend fun lookup(
        context: Context,
        schemaId: String,
        contextText: String,
        topK: Int,
    ): List<AssociationCandidate> = withContext(Dispatchers.IO) {
        if (schemaId.isBlank() || contextText.isEmpty()) return@withContext emptyList()
        val rimeDir = SchemaManager.getRimeDir(context)
        val plan = currentPlan(context, schemaId, rimeDir)
        val index = ensureLoaded(context, schemaId, rimeDir, plan)
        val lastKey = LexiconIndex.lastCharKey(contextText) ?: return@withContext emptyList()
        val merged = HashMap<String, Float>()
        fun mergeCandidate(rawWord: String, score: Float) {
            val candidate = LexiconIndex.stripLeadingOverlap(rawWord, lastKey)
            if (candidate.isEmpty()) return
            if (score > (merged[candidate] ?: -1f)) merged[candidate] = score
        }
        index.bucket(lastKey).forEach { mergeCandidate(it.text, it.score) }
        synchronized(stateLock) {
            userDbBuckets[lastKey]?.forEach { mergeCandidate(it.text, it.score) }
            incrementalBuckets[lastKey]?.forEach { (word, score) -> mergeCandidate(word, score) }
        }
        merged.entries
            .sortedWith(
                compareByDescending<Map.Entry<String, Float>> { it.value }
                    .thenBy { it.key }
            )
            .take(topK)
            .map { AssociationCandidate(it.key, it.value) }
    }

    /** 上屏新词即时补入内存用户词层，下次会话开始再从 userdb 重载。 */
    fun recordCommittedWord(text: String) {
        val word = text.trim()
        if (!LexiconIndex.isValidWord(word)) return
        val key = LexiconIndex.firstCharKey(word)
        val score = LexiconIndex.scoreFor(0.0, LexiconIndex.USER_WORD_BONUS)
        synchronized(stateLock) {
            val bucket = incrementalBuckets.getOrPut(key) { HashMap() }
            val old = bucket[word]
            if (old == null || score > old) bucket[word] = score
            if (bucket.size > LexiconIndex.MAX_BUCKET_SIZE) {
                val top = bucket.entries
                    .sortedWith(
                        compareByDescending<Map.Entry<String, Float>> { it.value }
                            .thenBy { it.key }
                    )
                    .take(LexiconIndex.MAX_BUCKET_SIZE)
                bucket.clear()
                top.forEach { bucket[it.key] = it.value }
            }
        }
    }

    fun release() {
        synchronized(planLock) { cachedPlan = null }
        synchronized(stateLock) {
            staticIndex = null
            staticSchemaId = null
            staticSignature = null
            userDbDict = null
            userDbSignature = null
            userDbBuckets = emptyMap()
            incrementalBuckets.clear()
        }
    }

    private suspend fun ensureLoaded(
        context: Context,
        schemaId: String,
        rimeDir: File,
        plan: StaticPlan,
    ): LexiconIndex {
        staticIndex?.takeIf {
            staticSchemaId == schemaId && staticSignature == plan.signature
        }?.let { return it }

        return prepareMutex.withLock {
            staticIndex?.takeIf {
                staticSchemaId == schemaId && staticSignature == plan.signature
            }?.let { return@withLock it }

            val cached = readCache(context, schemaId, plan.signature)
            val index = cached ?: buildStaticIndex(schemaId, rimeDir, plan).also {
                writeCache(context, it)
            }
            synchronized(stateLock) {
                val schemaChanged = staticSchemaId != null && staticSchemaId != schemaId
                staticIndex = index
                staticSchemaId = schemaId
                staticSignature = plan.signature
                if (schemaChanged) {
                    userDbDict = null
                    userDbSignature = null
                    userDbBuckets = emptyMap()
                    incrementalBuckets.clear()
                }
            }
            index
        }
    }

    /** 缓存方案解析结果，每次预测只做轻量文件 stat 校验，不重复读 schema/词典头。 */
    private fun currentPlan(context: Context, schemaId: String, rimeDir: File): StaticPlan {
        val cached = cachedPlan
        if (cached != null && cached.schemaId == schemaId &&
            cached.rimeDir == rimeDir && isPlanFresh(cached)
        ) {
            return cached
        }
        synchronized(planLock) {
            val again = cachedPlan
            if (again != null && again.schemaId == schemaId &&
                again.rimeDir == rimeDir && isPlanFresh(again)
            ) {
                return again
            }
            val plan = buildPlan(context, schemaId, rimeDir)
            cachedPlan = plan
            return plan
        }
    }

    private fun isPlanFresh(plan: StaticPlan): Boolean {
        for (tracked in plan.trackedFiles) {
            val file = tracked.file
            val exists = file.isFile
            val size = if (exists) file.length() else -1L
            val mtime = if (exists) file.lastModified() else -1L
            if (size != tracked.size || mtime != tracked.mtime) return false
        }
        return true
    }

    private fun buildPlan(context: Context, schemaId: String, rimeDir: File): StaticPlan {
        val schemaFile = File(rimeDir, "$schemaId.schema.yaml")
        val customFile = File(rimeDir, "$schemaId.custom.yaml")
        val customText = readTextOrNull(customFile).orEmpty()

        val mainDict = SchemaManager.getReferencedDictName(context, schemaId)
            ?.trim()
            ?.removeSuffix(".dict.yaml")
            ?.takeIf { it.isNotEmpty() }
            ?: schemaId

        val packs = LinkedHashSet<String>()
        packs.addAll(DictionaryHelper.readSchemaPacks(rimeDir, schemaId))
        packs.addAll(parseCustomPacks(customText))

        val readHeader: (String) -> String? = { name ->
            val file = dictFile(rimeDir, name)
            if (file != null && file.isFile) readDictHeader(file) else null
        }
        val dictNames = LexiconIndex.collectDictNames(mainDict, packs.toList(), readHeader)

        val trackedPaths = LinkedHashSet<File>()
        trackedPaths += schemaFile
        trackedPaths += customFile
        dictNames.mapNotNullTo(trackedPaths) { dictFile(rimeDir, it) }
        val customPhrasePath = PersonalDictManager.getCustomPhraseFile(context, schemaId)
        trackedPaths += customPhrasePath

        val trackedFiles = trackedPaths.map { file ->
            val exists = file.isFile
            TrackedFile(
                file = file,
                size = if (exists) file.length() else -1L,
                mtime = if (exists) file.lastModified() else -1L,
            )
        }
        val existingFiles = trackedFiles.filter { it.size >= 0L }.map { it.file }

        return StaticPlan(
            schemaId = schemaId,
            rimeDir = rimeDir,
            mainDict = mainDict,
            dictNames = dictNames,
            customPhraseFile = customPhrasePath.takeIf { it.isFile },
            trackedFiles = trackedFiles,
            signature = staticSignature(schemaId, existingFiles),
        )
    }

    private suspend fun buildStaticIndex(
        schemaId: String,
        rimeDir: File,
        plan: StaticPlan,
    ): LexiconIndex {
        val builder = LexiconBuilder()
        for (name in plan.dictNames) {
            val file = dictFile(rimeDir, name) ?: continue
            if (!file.isFile) continue
            val text = runCatching { file.readText(Charsets.UTF_8) }.getOrNull() ?: continue
            val header = LexiconIndex.parseDictHeader(text)
            var inData = false
            var sinceYield = 0
            for (raw in text.lineSequence()) {
                val line = raw.trim()
                if (!inData) {
                    if (line == "...") inData = true
                    continue
                }
                if (line.isEmpty()) continue
                builder.addDictLine(raw, header)
                if (++sinceYield >= 4096) {
                    sinceYield = 0
                    yield()
                }
            }
        }
        plan.customPhraseFile?.let { file ->
            val text = runCatching { file.readText(Charsets.UTF_8) }.getOrNull() ?: ""
            var count = 0
            for (raw in text.lineSequence()) {
                builder.addCodeTableLine(raw, LexiconIndex.CUSTOM_PHRASE_BONUS)
                if (++count >= 4096) {
                    count = 0
                    yield()
                }
            }
        }
        return builder.build(schemaId, plan.signature)
    }

    private suspend fun refreshUserDb(
        context: Context,
        schemaId: String,
        plan: StaticPlan,
    ) {
        val dictName = plan.mainDict
        val userDbDir = File(plan.rimeDir, "$dictName.userdb")
        val sig = directorySignature(userDbDir)
        synchronized(stateLock) {
            if (userDbDict == dictName && userDbSignature == sig) return
        }
        if (!userDbDir.exists()) {
            synchronized(stateLock) {
                userDbDict = dictName
                userDbSignature = sig
                userDbBuckets = emptyMap()
            }
            return
        }
        // 引擎未初始化时不读 userdb，避免把空结果误当成最新签名
        if (!RimeEngine.isInitialized()) return
        val entries = runCatching { UserDictIoManager.readEntries(dictName) }
            .onFailure { Log.w(TAG, "read userdb failed: $dictName", it) }
            .getOrElse { return }
        val builder = LexiconBuilder()
        for (entry in entries) {
            val weight = entry.weight ?: 0
            if (weight < 0) continue
            builder.add(entry.word, weight, LexiconIndex.USER_WORD_BONUS)
        }
        val buckets = builder.build(schemaId, sig).allBuckets()
        synchronized(stateLock) {
            userDbDict = dictName
            userDbSignature = sig
            userDbBuckets = buckets
        }
        FileLogger.d(TAG, "userdb refreshed: dict=$dictName entries=${entries.size}")
    }

    private fun readCache(context: Context, schemaId: String, signature: String): LexiconIndex? {
        val file = cacheFile(context)
        if (!file.isFile) return null
        return runCatching { LexiconIndex.fromJson(file.readText(Charsets.UTF_8)) }
            .getOrNull()
            ?.takeIf { it.matches(schemaId, signature) }
    }

    private fun writeCache(context: Context, index: LexiconIndex) {
        runCatching {
            val dir = File(context.filesDir, CACHE_DIR)
            dir.mkdirs()
            val target = cacheFile(context)
            val tmp = File(dir, "$CACHE_FILE.tmp")
            tmp.writeText(index.toJson(), Charsets.UTF_8)
            if (!tmp.renameTo(target)) {
                target.delete()
                if (!tmp.renameTo(target)) tmp.delete()
            }
        }.onFailure { Log.w(TAG, "write lexicon cache failed", it) }
    }

    private fun cacheFile(context: Context): File =
        File(File(context.filesDir, CACHE_DIR), CACHE_FILE)

    private fun dictFile(rimeDir: File, name: String): File? {
        val base = name.trim().removeSuffix(".dict.yaml")
        if (base.isEmpty()) return null
        return File(rimeDir, "$base.dict.yaml")
    }

    private fun readDictHeader(file: File): String? {
        return try {
            val sb = StringBuilder()
            file.bufferedReader(Charsets.UTF_8).use { reader ->
                var count = 0
                while (count < 4000) {
                    val line = reader.readLine() ?: break
                    sb.append(line).append('\n')
                    count++
                    if (line.trim() == "...") break
                }
            }
            sb.toString()
        } catch (_: Exception) {
            null
        }
    }

    private fun readTextOrNull(file: File): String? =
        if (file.isFile) runCatching { file.readText(Charsets.UTF_8) }.getOrNull() else null

    internal fun parseCustomPacks(text: String): List<String> {
        val result = LinkedHashSet<String>()
        val lines = text.lines()
        var i = 0
        while (i < lines.size) {
            val rawLine = lines[i]
            val line = rawLine.substringBefore('#').trimEnd()
            val trimmed = line.trim()
            if (trimmed.isEmpty() || !trimmed.contains(':')) {
                i++
                continue
            }
            val indent = line.length - line.trimStart().length
            val key = trimmed.substringBefore(':').trim().trim('"', '\'')
            val isPacksKey = key.endsWith("/packs") || key.endsWith("/packs/+")
            if (!isPacksKey) {
                i++
                continue
            }
            val inline = trimmed.substringAfter(':').trim()
            if (inline.startsWith("[")) {
                inline.trim('[', ']').split(',')
                    .map { it.trim().trim('"', '\'') }
                    .filter { it.isNotEmpty() }
                    .forEach { result += it }
                i++
                continue
            }
            var j = i + 1
            while (j < lines.size) {
                val nextRaw = lines[j]
                val nextTrimmed = nextRaw.trim()
                if (nextTrimmed.isEmpty() || nextTrimmed.startsWith("#")) {
                    j++
                    continue
                }
                val nextIndent = nextRaw.length - nextRaw.trimStart().length
                if (nextIndent <= indent) break
                if (!nextTrimmed.startsWith("- ")) break
                val name = nextTrimmed.removePrefix("- ").trim().trim('"', '\'')
                if (name.isNotEmpty()) result += name
                j++
            }
            i = j
        }
        return result.toList()
    }

    internal fun staticSignature(schemaId: String, files: List<File>): String {
        val sb = StringBuilder(schemaId)
        files.sortedBy { it.name }.forEach { file ->
            sb.append('\n')
                .append(file.name)
                .append(':')
                .append(file.length())
                .append(':')
                .append(file.lastModified())
        }
        return sha256(sb.toString())
    }

    internal fun directorySignature(dir: File): String {
        if (!dir.exists()) return "missing"
        val entries = dir.walkTopDown()
            .filter {
                it.isFile && it.length() > 0 && it.name !in USERDB_TRANSIENT_FILES
            }
            .map { file ->
                val rel = file.relativeToOrNull(dir)?.path ?: file.name
                "$rel:${file.length()}:${file.lastModified()}"
            }
            .sorted()
            .toList()
        if (entries.isEmpty()) return "empty"
        return sha256(entries.joinToString("|"))
    }

    private fun sha256(text: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
}
