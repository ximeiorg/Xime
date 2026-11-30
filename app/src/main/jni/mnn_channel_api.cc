#include <MNN/Interpreter.hpp>
#include <MNN/Tensor.hpp>

#include <android/log.h>
#include <cstring>
#include <memory>
#include <mutex>

// 纠错信道模型的外观（C ABI）：供 librime-correction 通过 dlopen + dlsym 调用。
//
// 它编译进 libmnn_jni.so，与联想/手写的 JNI 共用同一份 MNN 静态库，
// 避免再链一份 MNN；librime 插件侧保持"无链接期依赖"的既有约定
// （插件会被合并进 librime.a，供 build_predict 等独立工具链接）。
#define LOG_TAG "MnnChannelApi"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace {

constexpr int kFeatDim = 28;
constexpr int kVocab = 26;

std::shared_ptr<MNN::Interpreter> g_net;
MNN::Session* g_session = nullptr;
std::mutex g_mutex;

}  // namespace

extern "C" {

/** 加载信道模型；返回 1 成功、0 失败。重复调用幂等。 */
int xime_channel_load(const char* path) {
  std::lock_guard<std::mutex> lock(g_mutex);
  if (g_session)
    return 1;
  if (!path || !*path)
    return 0;

  g_net.reset(MNN::Interpreter::createFromFile(path));
  if (!g_net) {
    LOGE("createFromFile failed: %s", path);
    return 0;
  }

  MNN::ScheduleConfig config;
  config.type = MNN_FORWARD_CPU;
  config.numThread = 1;  // 单次前向微秒级，单线程足够
  MNN::BackendConfig backend;
  backend.precision = MNN::BackendConfig::Precision_Normal;
  config.backendConfig = &backend;

  g_session = g_net->createSession(config);
  if (!g_session) {
    LOGE("createSession failed");
    g_net.reset();
    return 0;
  }
  LOGI("channel model loaded: %s", path);
  return 1;
}

/** taps[n][28] -> probs[n][26]。返回 1 成功。 */
int xime_channel_predict(const float* taps, int n, float* probs, int probs_len) {
  std::lock_guard<std::mutex> lock(g_mutex);
  if (!g_session || !taps || !probs || n <= 0)
    return 0;
  if (probs_len < n * kVocab)
    return 0;

  MNN::Tensor* input = g_net->getSessionInput(g_session, "taps");
  if (!input) {
    LOGE("input tensor 'taps' missing");
    return 0;
  }

  // 模型 batch 维是动态的：按实际按键数重设
  g_net->resizeTensor(input, {n, kFeatDim});
  g_net->resizeSession(g_session);

  input = g_net->getSessionInput(g_session, "taps");
  if (!input)
    return 0;

  MNN::Tensor hostInput(input, input->getDimensionType());
  float* dst = hostInput.host<float>();
  if (!dst)
    return 0;
  std::memcpy(dst, taps, sizeof(float) * kFeatDim * n);
  input->copyFromHostTensor(&hostInput);

  g_net->runSession(g_session);

  MNN::Tensor* output = g_net->getSessionOutput(g_session, "probs");
  if (!output) {
    LOGE("output tensor 'probs' missing");
    return 0;
  }
  MNN::Tensor hostOutput(output, output->getDimensionType());
  output->copyToHostTensor(&hostOutput);

  const auto& shape = hostOutput.shape();
  if (shape.size() != 2 || shape[0] != n || shape[1] != kVocab) {
    LOGE("unexpected output shape: %zu dims", shape.size());
    return 0;
  }
  const float* data = hostOutput.host<float>();
  if (!data)
    return 0;
  std::memcpy(probs, data, sizeof(float) * kVocab * n);
  return 1;
}

void xime_channel_release() {
  std::lock_guard<std::mutex> lock(g_mutex);
  if (g_net && g_session) {
    g_net->releaseSession(g_session);
    g_session = nullptr;
  }
  g_net.reset();
}

}  // extern "C"
