#include <jni.h>
#include <tinyasr.h>

#include <chrono>
#include <cstring>
#include <memory>
#include <new>
#if defined(__arm__)
#include <asm/hwcap.h>
#include <sys/auxv.h>
#endif

namespace {
void fail(JNIEnv* env, const char* message) {
    if (!env->ExceptionCheck()) {
        env->ThrowNew(env->FindClass("java/lang/IllegalStateException"), message);
    }
}

double now() {
    using namespace std::chrono;
    return duration<double>(steady_clock::now().time_since_epoch()).count();
}

// JSON 为标准 UTF-8，不是 JNI 的 Modified UTF-8；在下一次会话调用前复制。
jbyteArray events(JNIEnv* env, const char* json) {
    if (!json) {
        fail(env, "TinyASR: no session");
        return nullptr;
    }
    const auto size = static_cast<jsize>(std::strlen(json));
    auto result = env->NewByteArray(size);
    if (result) env->SetByteArrayRegion(result, 0, size, reinterpret_cast<const jbyte*>(json));
    return result;
}
}  // namespace

extern "C" {
JNIEXPORT jlong JNICALL
Java_top_jkkoi_xime_speech_TinyAsrNative_load(JNIEnv* env, jobject, jstring model, jstring vad) {
#if defined(__arm__)
    if (!(getauxval(AT_HWCAP) & HWCAP_NEON)) {
        fail(env, "TinyASR needs NEON on ARMv7");
        return 0;
    }
#endif
    if (tinyasr_version() != 10) {
        fail(env, "Unsupported TinyASR C API");
        return 0;
    }
    const char* asr_path = env->GetStringUTFChars(model, nullptr);
    if (!asr_path) return 0;
    const char* vad_path = env->GetStringUTFChars(vad, nullptr);
    char err[512] = {};
    auto* models = vad_path ? tinyasr_load_file(asr_path, vad_path, err, sizeof(err)) : nullptr;
    if (vad_path) env->ReleaseStringUTFChars(vad, vad_path);
    env->ReleaseStringUTFChars(model, asr_path);
    if (!models) fail(env, err);
    return reinterpret_cast<jlong>(models);
}

JNIEXPORT jlong JNICALL
Java_top_jkkoi_xime_speech_TinyAsrNative_start(JNIEnv* env, jobject, jlong model, jstring language) {
    const char* lang = env->GetStringUTFChars(language, nullptr);
    if (!lang) return 0;
    char err[512] = {};
    auto* session = tinyasr_session_new(reinterpret_cast<tinyasr_models*>(model), lang,
                                       now, 0, 0, err, sizeof(err));
    env->ReleaseStringUTFChars(language, lang);
    if (!session) fail(env, err);
    return reinterpret_cast<jlong>(session);
}

JNIEXPORT jbyteArray JNICALL
Java_top_jkkoi_xime_speech_TinyAsrNative_push(JNIEnv* env, jobject, jlong session, jbyteArray audio) {
    const auto size = env->GetArrayLength(audio);
    if (size == 0 || size % 2 != 0) {
        fail(env, "Expected PCM16LE samples");
        return nullptr;
    }
    std::unique_ptr<float[]> samples(new (std::nothrow) float[size / 2]);
    if (!samples) {
        fail(env, "TinyASR: PCM allocation failed");
        return nullptr;
    }
    auto* bytes = env->GetByteArrayElements(audio, nullptr);
    if (!bytes) return nullptr;
    for (jsize i = 0; i < size; i += 2) {
        const auto sample = static_cast<int16_t>(static_cast<uint8_t>(bytes[i]) |
                                               (static_cast<uint8_t>(bytes[i + 1]) << 8));
        samples[i / 2] = sample / 32768.0f;
    }
    env->ReleaseByteArrayElements(audio, bytes, JNI_ABORT);
    return events(env, tinyasr_session_push(reinterpret_cast<tinyasr_session*>(session),
                                           samples.get(), size / 2));
}

JNIEXPORT jbyteArray JNICALL
Java_top_jkkoi_xime_speech_TinyAsrNative_finish(JNIEnv* env, jobject, jlong session) {
    return events(env, tinyasr_session_finish(reinterpret_cast<tinyasr_session*>(session)));
}

JNIEXPORT void JNICALL
Java_top_jkkoi_xime_speech_TinyAsrNative_freeSession(JNIEnv*, jobject, jlong session) {
    tinyasr_session_free(reinterpret_cast<tinyasr_session*>(session));
}

JNIEXPORT void JNICALL
Java_top_jkkoi_xime_speech_TinyAsrNative_release(JNIEnv*, jobject, jlong model) {
    tinyasr_free(reinterpret_cast<tinyasr_models*>(model));
}
}  // extern "C"
