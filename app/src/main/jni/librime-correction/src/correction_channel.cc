#include "correction_channel.h"

#include <android/log.h>
#include <dlfcn.h>

#include <cstring>

#define LOG_TAG "CorrectionChannel"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)
#define LOGD(...) __android_log_print(ANDROID_LOG_DEBUG, LOG_TAG, __VA_ARGS__)

// 信道模型推理经 libmnn_jni.so 的 C 外观（xime_channel_load/predict/release）完成。
//
// 本插件不链接 MNN：编译期不依赖任何推理头文件，运行时 dlopen 打包在 APK 里的
// libmnn_jni.so 取符号。这样插件能安全地合并进 librime.a，不会让 build_predict /
// build_grammar 等独立工具因缺 MNN 符号而链接失败。
// 注意：libmnn_jni.so 平时未必已在进程内（未开联想/手写时没人加载它），
// 且 dlsym 找不到符号会返回 null —— **必须判空后再调用**，否则就是空函数指针调用
// （历史上曾因此 SIGSEGV(0x0) 崩掉整个输入法进程）。
namespace rime {
namespace correction {
namespace {

using LoadFn = int (*)(const char*);
using PredictFn = int (*)(const float*, int, float*, int);

constexpr const char* kLibName = "libmnn_jni.so";

LoadFn g_load_fn = nullptr;
PredictFn g_predict_fn = nullptr;
bool g_shim_tried = false;

bool ResolveShim() {
  if (g_load_fn && g_predict_fn)
    return true;
  if (g_shim_tried)
    return false;
  g_shim_tried = true;

  void* h = dlopen(kLibName, RTLD_NOW | RTLD_GLOBAL);
  if (!h) {
    LOGE("dlopen %s failed: %s", kLibName, dlerror());
    return false;
  }
  g_load_fn = reinterpret_cast<LoadFn>(dlsym(h, "xime_channel_load"));
  g_predict_fn = reinterpret_cast<PredictFn>(dlsym(h, "xime_channel_predict"));
  if (!g_load_fn || !g_predict_fn) {
    LOGE("channel symbols not found in %s", kLibName);
    g_load_fn = nullptr;
    g_predict_fn = nullptr;
    return false;
  }
  return true;
}

}  // namespace

ChannelModel& ChannelModel::Instance() {
  static ChannelModel model;
  return model;
}

bool ChannelModel::Load(const std::string& model_path) {
  std::lock_guard<std::mutex> lock(mutex_);
  if (loaded_)
    return true;
  if (model_path.empty())
    return false;
  if (!ResolveShim()) {
    LOGE("mnn channel shim unavailable");
    return false;
  }
  if (g_load_fn(model_path.c_str()) != 1) {
    LOGE("channel model load failed: %s", model_path.c_str());
    return false;
  }
  loaded_ = true;
  LOGI("channel model loaded: %s", model_path.c_str());
  return true;
}

bool ChannelModel::Predict(const float* taps, int n, float* probs) {
  std::lock_guard<std::mutex> lock(mutex_);
  if (!loaded_ || !taps || !probs || n <= 0)
    return false;
  if (!g_predict_fn)
    return false;
  return g_predict_fn(taps, n, probs, n * kVocab) == 1;
}

}  // namespace correction
}  // namespace rime
