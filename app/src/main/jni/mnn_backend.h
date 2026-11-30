// CPU / OpenCL 后端选择：联想、手写、ASR 三个引擎共用同一套映射与回落策略。
//
// OpenCL 在 Android 上走 MNN_USE_LIB_WRAPPER（运行时 dlopen libOpenCL.so），
// 所以没有 OpenCL 的设备也能加载同一个 .so，只是 createSession 失败后回落 CPU。
//
// 注意 MNN 在没有编译/找不到 GPU 后端时不会让 createSession 失败，而是静默改用
// 备选 CPU 后端，因此这里在请求 GPU 前先自己探一下运行时可不可用。
#pragma once

#include <dlfcn.h>

#include <MNN/Interpreter.hpp>

#ifndef XIME_MNN_OPENCL
#define XIME_MNN_OPENCL 0
#endif

namespace xime_mnn {

enum BackendType {
  kBackendCpu = 0,
  kBackendOpenCL = 1,
};

inline bool IsGpu(int type) { return type == kBackendOpenCL; }

inline const char* BackendName(int type) { return IsGpu(type) ? "opencl" : "cpu"; }

// 运行时探测：能否 dlopen 厂商 OpenCL 并枚举出至少一个平台
inline bool OpenClRuntimeAvailable() {
  static const bool available = [] {
    void *handle = dlopen("libOpenCL.so", RTLD_NOW | RTLD_LOCAL);
    if (!handle) {
      handle = dlopen("/vendor/lib64/libOpenCL.so", RTLD_NOW | RTLD_LOCAL);
    }
    if (!handle) return false;
    using GetPlatformIDs = int (*)(unsigned, void **, unsigned *);
    auto fn = reinterpret_cast<GetPlatformIDs>(dlsym(handle, "clGetPlatformIDs"));
    if (!fn) return false;
    unsigned count = 0;
    return fn(0, nullptr, &count) == 0 && count > 0;
  }();
  return available;
}

// 请求的后端 -> 实际可用后端（未编译 OpenCL 或运行时不可用都退回 CPU）
inline int ResolveBackend(int requested) {
#if XIME_MNN_OPENCL
  if (IsGpu(requested) && OpenClRuntimeAvailable()) return kBackendOpenCL;
#else
  (void)requested;
#endif
  return kBackendCpu;
}

inline MNNForwardType ToForwardType(int type) {
  return IsGpu(type) ? MNN_FORWARD_OPENCL : MNN_FORWARD_CPU;
}

// numThread 在 GPU 后端下只影响回落到 CPU 的算子。
inline void ApplyBackend(MNN::ScheduleConfig &cfg, MNN::BackendConfig &backend,
                         int type, int numThread,
                         MNN::BackendConfig::PrecisionMode precision) {
  cfg.type = ToForwardType(type);
  cfg.numThread = numThread;
  backend.precision = precision;
  backend.power = MNN::BackendConfig::Power_High;
  cfg.backendConfig = &backend;
}

}  // namespace xime_mnn
