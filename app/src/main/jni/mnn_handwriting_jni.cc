#include <jni.h>
#include <android/log.h>
#include <MNN/Interpreter.hpp>
#include <MNN/Tensor.hpp>
#include <string>
#include <vector>
#include <algorithm>
#include <mutex>
#include <memory>
#include <cmath>

#include "mnn_backend.h"

#define LOG_TAG "MnnHandwriting"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)
#define LOGD(...) __android_log_print(ANDROID_LOG_DEBUG, LOG_TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, LOG_TAG, __VA_ARGS__)

// 手写识别（ochwpro）的 MNN 实现：
//   input: float[1, 200, 5]  笔迹序列
//   mask : bool [1, 200]     MNN 侧以 int32 传入（0/1）
//   logits: float[1, 7356]   与 char_index.json 的下标对应
static std::shared_ptr<MNN::Interpreter> g_net;
static MNN::Session* g_session = nullptr;
static std::mutex g_mutex;

// 0=CPU 1=OpenCL；必须在 nativeInitialize 之前设置。
static int g_backend_type = xime_mnn::kBackendCpu;
static int g_backend_used = xime_mnn::kBackendCpu;

static constexpr int FIXED_LEN = 200;
static constexpr int FEAT_DIM = 5;

static std::string ToStdString(JNIEnv* env, jstring s) {
    const char* c = env->GetStringUTFChars(s, nullptr);
    std::string out(c ? c : "");
    env->ReleaseStringUTFChars(s, c);
    return out;
}

extern "C"
JNIEXPORT jboolean JNICALL
Java_com_kingzcheung_xime_handwriting_HandwritingNativeEngine_nativeInitialize(
    JNIEnv* env, jobject thiz, jstring model_path) {

    std::lock_guard<std::mutex> lock(g_mutex);

    if (g_session) {
        LOGD("Handwriting session already initialized");
        return JNI_TRUE;
    }

    std::string path = ToStdString(env, model_path);
    LOGI("Initializing MNN handwriting model: %s", path.c_str());

    g_net.reset(MNN::Interpreter::createFromFile(path.c_str()));
    if (!g_net) {
        LOGE("Failed to load MNN model: %s", path.c_str());
        return JNI_FALSE;
    }

    // 与联想一致：ARMv8.2+ 走 fp16，其余设备自动退化到 fp32
    const int threads = 2;
    const auto precision = MNN::BackendConfig::Precision_Low;
    MNN::ScheduleConfig config;
    MNN::BackendConfig backendConfig;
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

    MNN::Tensor* input = g_net->getSessionInput(g_session, "input");
    MNN::Tensor* mask = g_net->getSessionInput(g_session, "mask");
    MNN::Tensor* output = g_net->getSessionOutput(g_session, "logits");
    if (!input || !mask || !output) {
        LOGE("Model IO tensors not found (input/mask/logits)");
        g_net->releaseSession(g_session);
        g_session = nullptr;
        g_net.reset();
        return JNI_FALSE;
    }

    LOGI("MNN handwriting model initialized (%s, %d threads)",
         xime_mnn::BackendName(g_backend_used), threads);
    return JNI_TRUE;
}

extern "C"
JNIEXPORT jobjectArray JNICALL
Java_com_kingzcheung_xime_handwriting_HandwritingNativeEngine_nativePredict(
    JNIEnv* env, jobject thiz, jfloatArray stroke_data, jbyteArray mask_data, jint top_k) {

    std::lock_guard<std::mutex> lock(g_mutex);

    if (!g_net || !g_session) {
        LOGE("MNN handwriting engine not initialized");
        return nullptr;
    }
    if (top_k <= 0) top_k = 10;

    jsize stroke_len = env->GetArrayLength(stroke_data);
    jsize mask_len = env->GetArrayLength(mask_data);
    if (stroke_len != FIXED_LEN * FEAT_DIM || mask_len != FIXED_LEN) {
        LOGE("Unexpected input size: stroke=%d mask=%d", stroke_len, mask_len);
        return nullptr;
    }

    jfloat* stroke_elems = env->GetFloatArrayElements(stroke_data, nullptr);
    jbyte* mask_elems = env->GetByteArrayElements(mask_data, nullptr);

    MNN::Tensor* input = g_net->getSessionInput(g_session, "input");
    MNN::Tensor* mask = g_net->getSessionInput(g_session, "mask");
    if (!input || !mask) {
        env->ReleaseFloatArrayElements(stroke_data, stroke_elems, JNI_ABORT);
        env->ReleaseByteArrayElements(mask_data, mask_elems, JNI_ABORT);
        LOGE("Input tensors missing");
        return nullptr;
    }

    g_net->resizeTensor(input, {1, FIXED_LEN, FEAT_DIM});
    g_net->resizeTensor(mask, {1, FIXED_LEN});
    g_net->resizeSession(g_session);

    input = g_net->getSessionInput(g_session, "input");
    mask = g_net->getSessionInput(g_session, "mask");
    if (!input || !mask) {
        env->ReleaseFloatArrayElements(stroke_data, stroke_elems, JNI_ABORT);
        env->ReleaseByteArrayElements(mask_data, mask_elems, JNI_ABORT);
        LOGE("Input tensors missing after resize");
        return nullptr;
    }

    MNN::Tensor hostInput(input, input->getDimensionType());
    float* dst = hostInput.host<float>();
    if (!dst) {
        env->ReleaseFloatArrayElements(stroke_data, stroke_elems, JNI_ABORT);
        env->ReleaseByteArrayElements(mask_data, mask_elems, JNI_ABORT);
        LOGE("Failed to get stroke host tensor");
        return nullptr;
    }
    memcpy(dst, stroke_elems, stroke_len * sizeof(float));
    input->copyFromHostTensor(&hostInput);

    MNN::Tensor hostMask(mask, mask->getDimensionType());
    int32_t* mdst = hostMask.host<int32_t>();
    if (!mdst) {
        env->ReleaseFloatArrayElements(stroke_data, stroke_elems, JNI_ABORT);
        env->ReleaseByteArrayElements(mask_data, mask_elems, JNI_ABORT);
        LOGE("Failed to get mask host tensor");
        return nullptr;
    }
    for (int i = 0; i < FIXED_LEN; i++) {
        mdst[i] = mask_elems[i] != 0 ? 1 : 0;
    }
    mask->copyFromHostTensor(&hostMask);

    env->ReleaseFloatArrayElements(stroke_data, stroke_elems, JNI_ABORT);
    env->ReleaseByteArrayElements(mask_data, mask_elems, JNI_ABORT);

    g_net->runSession(g_session);

    MNN::Tensor* output = g_net->getSessionOutput(g_session, "logits");
    if (!output) {
        LOGE("Output tensor missing");
        return nullptr;
    }
    MNN::Tensor hostOutput(output, output->getDimensionType());
    output->copyToHostTensor(&hostOutput);

    const auto& shape = hostOutput.shape();
    if (shape.size() < 1) {
        LOGE("Unexpected output rank: %zu", shape.size());
        return nullptr;
    }
    const int64_t num_classes = shape[shape.size() - 1];
    const float* logits = hostOutput.host<float>();
    if (!logits) {
        LOGE("Failed to get output host data");
        return nullptr;
    }

    float max_logit = logits[0];
    for (int64_t i = 1; i < num_classes; i++) {
        if (logits[i] > max_logit) max_logit = logits[i];
    }
    std::vector<float> probs(num_classes);
    float sum_exp = 0.0f;
    for (int64_t i = 0; i < num_classes; i++) {
        probs[i] = expf(logits[i] - max_logit);
        sum_exp += probs[i];
    }
    for (int64_t i = 0; i < num_classes; i++) probs[i] /= sum_exp;

    std::vector<std::pair<int, float>> scores;
    scores.reserve(num_classes);
    for (int64_t i = 0; i < num_classes; i++) scores.emplace_back(static_cast<int>(i), probs[i]);

    int64_t k = std::min<int64_t>(top_k, num_classes);
    std::partial_sort(scores.begin(), scores.begin() + k, scores.end(),
                      [](const auto& a, const auto& b) { return a.second > b.second; });

    jclass string_class = env->FindClass("java/lang/String");
    jobjectArray result = env->NewObjectArray(k * 2, string_class, nullptr);
    for (int64_t i = 0; i < k; i++) {
        char idx_str[32];
        snprintf(idx_str, sizeof(idx_str), "%d", scores[i].first);
        jstring j_idx = env->NewStringUTF(idx_str);
        env->SetObjectArrayElement(result, i * 2, j_idx);
        env->DeleteLocalRef(j_idx);

        char score_str[32];
        snprintf(score_str, sizeof(score_str), "%f", scores[i].second);
        jstring j_score = env->NewStringUTF(score_str);
        env->SetObjectArrayElement(result, i * 2 + 1, j_score);
        env->DeleteLocalRef(j_score);
    }
    return result;
}

extern "C"
JNIEXPORT void JNICALL
Java_com_kingzcheung_xime_handwriting_HandwritingNativeEngine_nativeRelease(
    JNIEnv* env, jobject thiz) {

    std::lock_guard<std::mutex> lock(g_mutex);
    if (g_net && g_session) {
        g_net->releaseSession(g_session);
        g_session = nullptr;
        LOGD("MNN handwriting session released");
    }
    g_net.reset();
}

extern "C"
JNIEXPORT jboolean JNICALL
Java_com_kingzcheung_xime_handwriting_HandwritingNativeEngine_nativeIsInitialized(
    JNIEnv* env, jobject thiz) {
    std::lock_guard<std::mutex> lock(g_mutex);
    return (g_net && g_session) ? JNI_TRUE : JNI_FALSE;
}

extern "C"
JNIEXPORT void JNICALL
Java_com_kingzcheung_xime_handwriting_HandwritingNativeEngine_nativeSetBackend(
    JNIEnv* env, jobject thiz, jint type) {
    std::lock_guard<std::mutex> lock(g_mutex);
    g_backend_type = type;
}

extern "C"
JNIEXPORT jint JNICALL
Java_com_kingzcheung_xime_handwriting_HandwritingNativeEngine_nativeGetBackend(
    JNIEnv* env, jobject thiz) {
    std::lock_guard<std::mutex> lock(g_mutex);
    return g_session ? g_backend_used : -1;
}
