#include <jni.h>
#include <android/log.h>
#include <MNN/Interpreter.hpp>
#include <MNN/Tensor.hpp>
#include <string>
#include <vector>
#include <cstring>
#include <algorithm>
#include <mutex>
#include <memory>
#include <unordered_map>

#include "mnn_backend.h"

#define LOG_TAG "MnnJni"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)
#define LOGD(...) __android_log_print(ANDROID_LOG_DEBUG, LOG_TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, LOG_TAG, __VA_ARGS__)

// 联想词预测的 MNN 实现：模型为自回归、无 KV cache，输入 int64 [1, seq]，
// 输出 float [1, seq, vocab]。分词逻辑与 ONNX 版保持一致。
static std::shared_ptr<MNN::Interpreter> g_net;
static MNN::Session* g_session = nullptr;
static std::mutex g_mutex;

static std::unordered_map<std::string, int64_t> g_vocab;
static std::vector<std::string> g_id2word;
static int64_t g_bos_id = 1;
static int64_t g_unk_id = 3;

// 是否在序列前置 [BOS]：v1 系模型（small/base）训练时带它；v2 起的模型训练语料是
// 连续 token 流，模型要求不加。由 Kotlin 侧按模型决定，默认保持旧行为。
static bool g_bos_prefix = true;

// 模型 max_seq_len：编码后超过即截断（保留最近的 token），避免超出训练长度。
static constexpr size_t kMaxSeqLen = 64;

// 多字 token 最长匹配索引：key = token 首字符，value = 该首字符下的多字 token，按长度降序。
static std::unordered_map<std::string, std::vector<std::string>> g_multi_index;
static size_t g_max_multi_len = 0;

// BackendConfig::PrecisionMode：0=Normal(fp32) 1=High 2=Low(ARM82 下走 fp16)
// 默认 fp32；用作性能/精度对照实验的开关，必须在 nativeInitialize 之前设置。
static int g_precision_mode = 0;

// 0=CPU 1=OpenCL；必须在 nativeInitialize 之前设置。
// g_backend_used 记录实际生效的后端（GPU 创建失败会回落 CPU）。
static int g_backend_type = xime_mnn::kBackendCpu;
static int g_backend_used = xime_mnn::kBackendCpu;

static std::string ToStdString(JNIEnv* env, jstring s) {
    const char* c = env->GetStringUTFChars(s, nullptr);
    std::string out(c ? c : "");
    env->ReleaseStringUTFChars(s, c);
    return out;
}

// 计算一个 UTF-8 字符串的字符数（不是字节数），与 Python len() 一致。
static size_t Utf8CharCount(const std::string& s) {
    size_t count = 0;
    for (unsigned char c : s) {
        if ((c & 0xC0) != 0x80) count++;
    }
    return count;
}

// 构建多字 token 索引，与 Python SimpleTokenizer._build_multi_index 对齐。
static void BuildMultiIndex() {
    g_multi_index.clear();
    g_max_multi_len = 0;
    for (const auto& pair : g_vocab) {
        const std::string& token = pair.first;
        if (token.empty()) continue;
        size_t char_len = Utf8CharCount(token);
        if (char_len <= 1) continue;
        if (token == "[PAD]" || token == "[BOS]" || token == "[EOS]" || token == "[UNK]") continue;
        unsigned char c0 = static_cast<unsigned char>(token[0]);
        int first_len;
        if ((c0 & 0x80) == 0) first_len = 1;
        else if ((c0 & 0xE0) == 0xC0) first_len = 2;
        else if ((c0 & 0xF0) == 0xE0) first_len = 3;
        else first_len = 4;
        std::string first = token.substr(0, first_len);
        g_multi_index[first].push_back(token);
        if (char_len > g_max_multi_len) g_max_multi_len = char_len;
    }
    for (auto& entry : g_multi_index) {
        std::sort(entry.second.begin(), entry.second.end(),
                  [](const std::string& a, const std::string& b) {
                      return Utf8CharCount(a) > Utf8CharCount(b);
                  });
    }
}

extern "C"
JNIEXPORT void JNICALL
Java_com_kingzcheung_xime_association_MnnPredictionEngine_nativeInitVocab(
    JNIEnv* env, jobject thiz, jobjectArray keys, jintArray values) {

    std::lock_guard<std::mutex> lock(g_mutex);

    jsize len = env->GetArrayLength(keys);
    jint* val_arr = env->GetIntArrayElements(values, nullptr);

    g_vocab.clear();
    g_vocab.reserve(len);

    int64_t max_id = 0;
    for (jsize i = 0; i < len; i++) {
        jstring jkey = static_cast<jstring>(env->GetObjectArrayElement(keys, i));
        const char* key_str = env->GetStringUTFChars(jkey, nullptr);
        int64_t id = val_arr[i];
        g_vocab[key_str] = id;
        if (id > max_id) max_id = id;
        env->ReleaseStringUTFChars(jkey, key_str);
        env->DeleteLocalRef(jkey);
    }

    g_id2word.assign(max_id + 1, "");
    for (const auto& pair : g_vocab) {
        int64_t id = pair.second;
        if (id >= 0 && static_cast<size_t>(id) < g_id2word.size()) {
            g_id2word[id] = pair.first;
        }
    }

    g_bos_id = g_vocab.count("[BOS]") ? g_vocab["[BOS]"] : 1;
    g_unk_id = g_vocab.count("[UNK]") ? g_vocab["[UNK]"] : 3;
    BuildMultiIndex();

    LOGI("Vocab loaded: %zu tokens, max_id=%lld, multi-token groups=%zu",
         g_vocab.size(), (long long)max_id, g_multi_index.size());

    env->ReleaseIntArrayElements(values, val_arr, JNI_ABORT);
}

extern "C"
JNIEXPORT jlongArray JNICALL
Java_com_kingzcheung_xime_association_MnnPredictionEngine_nativeEncode(
    JNIEnv* env, jobject thiz, jstring text) {

    std::lock_guard<std::mutex> lock(g_mutex);

    const char* utf8_text = env->GetStringUTFChars(text, nullptr);
    jsize utf8_len = env->GetStringUTFLength(text);

    std::vector<std::string> chars;
    {
        const char* p = utf8_text;
        const char* end = utf8_text + utf8_len;
        while (p < end) {
            unsigned char c = static_cast<unsigned char>(*p);
            int char_len;
            if ((c & 0x80) == 0) char_len = 1;
            else if ((c & 0xE0) == 0xC0) char_len = 2;
            else if ((c & 0xF0) == 0xE0) char_len = 3;
            else if ((c & 0xF8) == 0xF0) char_len = 4;
            else { chars.emplace_back(p, 1); p++; continue; }
            if (p + char_len > end) char_len = static_cast<int>(end - p);
            chars.emplace_back(p, char_len);
            p += char_len;
        }
    }
    env->ReleaseStringUTFChars(text, utf8_text);

    std::vector<int64_t> ids;
    if (g_bos_prefix) ids.push_back(g_bos_id);

    size_t i = 0, n = chars.size();
    while (i < n) {
        const std::string& c = chars[i];
        bool matched = false;
        auto it = g_multi_index.find(c);
        if (it != g_multi_index.end() && n - i >= 2) {
            for (const std::string& token : it->second) {
                size_t tlen = Utf8CharCount(token);
                if (i + tlen > n) continue;
                std::string joined;
                joined.reserve(token.size());
                for (size_t k = i; k < i + tlen; k++) joined += chars[k];
                if (joined == token) {
                    auto vit = g_vocab.find(token);
                    if (vit != g_vocab.end()) ids.push_back(vit->second);
                    i += tlen;
                    matched = true;
                    break;
                }
            }
        }
        if (!matched) {
            auto vit = g_vocab.find(c);
            // 与训练侧 PrunedVocabTokenizer 一致：OOV 字符直接跳过，不写入 [UNK]
            if (vit != g_vocab.end()) ids.push_back(vit->second);
            i++;
        }
    }

    // 超出模型上下文时丢最早的 token（BOS 也在其中），保留最近上下文
    if (ids.size() > kMaxSeqLen) {
        ids.erase(ids.begin(), ids.begin() + (ids.size() - kMaxSeqLen));
    }

    jlongArray result = env->NewLongArray(ids.size());
    env->SetLongArrayRegion(result, 0, ids.size(), ids.data());
    return result;
}

extern "C"
JNIEXPORT jboolean JNICALL
Java_com_kingzcheung_xime_association_MnnPredictionEngine_nativeInitialize(
    JNIEnv* env, jobject thiz, jstring model_path) {

    std::lock_guard<std::mutex> lock(g_mutex);

    if (g_session) {
        LOGD("Session already initialized");
        return JNI_TRUE;
    }

    std::string path = ToStdString(env, model_path);
    LOGI("Initializing MNN model: %s", path.c_str());

    g_net.reset(MNN::Interpreter::createFromFile(path.c_str()));
    if (!g_net) {
        LOGE("Failed to load MNN model: %s", path.c_str());
        return JNI_FALSE;
    }

    // 与 ONNX 版保持一致：2 线程。联想推理在 :inference 进程独占，
    // 线程数过高会与输入法主进程争抢大小核。
    MNN::ScheduleConfig config;
    MNN::BackendConfig backendConfig;
    const int threads = 2;
    const auto precision = static_cast<MNN::BackendConfig::PrecisionMode>(g_precision_mode);
    g_backend_used = xime_mnn::ResolveBackend(g_backend_type);
    xime_mnn::ApplyBackend(config, backendConfig, g_backend_used, threads, precision);

    g_session = g_net->createSession(config);
    if (!g_session && xime_mnn::IsGpu(g_backend_used)) {
        LOGW("OpenCL session creation failed, falling back to CPU");
        g_backend_used = xime_mnn::kBackendCpu;
        xime_mnn::ApplyBackend(config, backendConfig, g_backend_used, threads, precision);
        g_session = g_net->createSession(config);
    }
    if (!g_session) {
        LOGE("Failed to create MNN session");
        g_net.reset();
        return JNI_FALSE;
    }

    MNN::Tensor* input = g_net->getSessionInput(g_session, "input_ids");
    if (!input) {
        LOGW("Input 'input_ids' not found, fallback to default input");
        input = g_net->getSessionInput(g_session, nullptr);
    }
    MNN::Tensor* output = g_net->getSessionOutput(g_session, "logits");
    if (!output) {
        LOGW("Output 'logits' not found, fallback to default output");
        output = g_net->getSessionOutput(g_session, nullptr);
    }
    if (!input || !output) {
        LOGE("Model IO tensors not found");
        g_net->releaseSession(g_session);
        g_session = nullptr;
        g_net.reset();
        return JNI_FALSE;
    }

    LOGI("MNN model initialized (%s, %d threads, precision=%d)",
         xime_mnn::BackendName(g_backend_used), threads, g_precision_mode);
    return JNI_TRUE;
}

extern "C"
JNIEXPORT jobjectArray JNICALL
Java_com_kingzcheung_xime_association_MnnPredictionEngine_nativePredict(
    JNIEnv* env, jobject thiz, jlongArray input_ids, jint top_k) {

    std::lock_guard<std::mutex> lock(g_mutex);

    if (!g_net || !g_session) {
        LOGE("MNN engine not initialized");
        return nullptr;
    }

    jsize input_len = env->GetArrayLength(input_ids);
    if (input_len <= 0) return nullptr;

    jlong* input_data = env->GetLongArrayElements(input_ids, nullptr);

    MNN::Tensor* input = g_net->getSessionInput(g_session, "input_ids");
    if (!input) input = g_net->getSessionInput(g_session, nullptr);
    if (!input) {
        env->ReleaseLongArrayElements(input_ids, input_data, JNI_ABORT);
        LOGE("Input tensor missing");
        return nullptr;
    }

    // 动态序列长度：每次按实际 seq 重设输入形状
    g_net->resizeTensor(input, {1, static_cast<int>(input_len)});
    g_net->resizeSession(g_session);

    MNN::Tensor hostInput(input, input->getDimensionType());
    int32_t* dst = hostInput.host<int32_t>();
    if (!dst) {
        env->ReleaseLongArrayElements(input_ids, input_data, JNI_ABORT);
        LOGE("Failed to get input host tensor");
        return nullptr;
    }
    for (jsize i = 0; i < input_len; i++) {
        dst[i] = static_cast<int32_t>(input_data[i]);
    }
    env->ReleaseLongArrayElements(input_ids, input_data, JNI_ABORT);
    input->copyFromHostTensor(&hostInput);

    g_net->runSession(g_session);

    MNN::Tensor* output = g_net->getSessionOutput(g_session, "logits");
    if (!output) output = g_net->getSessionOutput(g_session, nullptr);
    if (!output) {
        LOGE("Output tensor missing");
        return nullptr;
    }

    MNN::Tensor hostOutput(output, output->getDimensionType());
    output->copyToHostTensor(&hostOutput);

    const auto& shape = hostOutput.shape();
    if (shape.size() != 3) {
        LOGE("Unexpected output rank: %zu", shape.size());
        return nullptr;
    }
    const int64_t seq = shape[1];
    const int64_t vocab_size = shape[2];
    const float* logits = hostOutput.host<float>();
    if (!logits) {
        LOGE("Failed to get output host data");
        return nullptr;
    }

    // 只取最后一个位置的 logits
    const float* last = logits + (seq - 1) * vocab_size;

    std::vector<std::pair<int, float>> scores;
    scores.reserve(vocab_size);
    for (int64_t i = 4; i < vocab_size; i++) {
        scores.emplace_back(static_cast<int>(i), last[i]);
    }

    size_t k = std::min(static_cast<size_t>(top_k <= 0 ? 10 : top_k), scores.size());
    std::partial_sort(scores.begin(), scores.begin() + k, scores.end(),
                      [](const auto& a, const auto& b) { return a.second > b.second; });

    jclass string_class = env->FindClass("java/lang/String");
    jobjectArray result = env->NewObjectArray(k * 2, string_class, nullptr);

    size_t out_idx = 0;
    for (size_t i = 0; i < k; i++) {
        int id = scores[i].first;
        if (!(id >= 0 && static_cast<size_t>(id) < g_id2word.size() && !g_id2word[id].empty())) continue;

        jstring j_word = env->NewStringUTF(g_id2word[id].c_str());
        env->SetObjectArrayElement(result, out_idx * 2, j_word);
        env->DeleteLocalRef(j_word);

        char score_str[32];
        snprintf(score_str, sizeof(score_str), "%f", scores[i].second);
        jstring j_score = env->NewStringUTF(score_str);
        env->SetObjectArrayElement(result, out_idx * 2 + 1, j_score);
        env->DeleteLocalRef(j_score);

        out_idx++;
    }

    // 未命中词表的候选落在尾部空位，需要按实际数量裁剪
    if (out_idx * 2 < static_cast<size_t>(k * 2)) {
        jobjectArray trimmed = env->NewObjectArray(out_idx * 2, string_class, nullptr);
        for (size_t i = 0; i < out_idx * 2; i++) {
            jobject obj = env->GetObjectArrayElement(result, i);
            env->SetObjectArrayElement(trimmed, i, obj);
            env->DeleteLocalRef(obj);
        }
        return trimmed;
    }
    return result;
}

extern "C"
JNIEXPORT void JNICALL
Java_com_kingzcheung_xime_association_MnnPredictionEngine_nativeSetBosPrefix(
    JNIEnv* env, jobject thiz, jboolean enabled) {

    std::lock_guard<std::mutex> lock(g_mutex);
    g_bos_prefix = enabled;
}

extern "C"
JNIEXPORT void JNICALL
Java_com_kingzcheung_xime_association_MnnPredictionEngine_nativeRelease(
    JNIEnv* env, jobject thiz) {

    std::lock_guard<std::mutex> lock(g_mutex);

    if (g_net && g_session) {
        g_net->releaseSession(g_session);
        g_session = nullptr;
        LOGD("MNN session released");
    }
    g_net.reset();
}

extern "C"
JNIEXPORT void JNICALL
Java_com_kingzcheung_xime_association_MnnPredictionEngine_nativeSetPrecision(
    JNIEnv* env, jobject thiz, jint mode) {
    std::lock_guard<std::mutex> lock(g_mutex);
    g_precision_mode = mode;
}

extern "C"
JNIEXPORT void JNICALL
Java_com_kingzcheung_xime_association_MnnPredictionEngine_nativeSetBackend(
    JNIEnv* env, jobject thiz, jint type) {
    std::lock_guard<std::mutex> lock(g_mutex);
    g_backend_type = type;
}

extern "C"
JNIEXPORT jint JNICALL
Java_com_kingzcheung_xime_association_MnnPredictionEngine_nativeGetBackend(
    JNIEnv* env, jobject thiz) {
    std::lock_guard<std::mutex> lock(g_mutex);
    return g_session ? g_backend_used : -1;
}

extern "C"
JNIEXPORT jboolean JNICALL
Java_com_kingzcheung_xime_association_MnnPredictionEngine_nativeIsInitialized(
    JNIEnv* env, jobject thiz) {
    std::lock_guard<std::mutex> lock(g_mutex);
    return (g_net && g_session) ? JNI_TRUE : JNI_FALSE;
}

extern "C"
JNIEXPORT void JNICALL
Java_com_kingzcheung_xime_association_MnnPredictionEngine_nativeReleaseSharedEnv(
    JNIEnv* env, jobject thiz) {
    // MNN 没有全局 env 概念，保留该接口以与 ONNX 版调用点对齐
}
