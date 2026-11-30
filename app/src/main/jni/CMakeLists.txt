cmake_minimum_required(VERSION 3.18.0)

project(kime VERSION 1.0.0)

set(CMAKE_CXX_STANDARD 17)

# F-Droid 可复现构建：AGP 对 release 变体使用 RelWithDebInfo（-O2 -g -DNDEBUG），
# 其中的 -g 会把绝对源码路径嵌入 .so 的调试信息，不同构建环境路径不同
# 导致产物不一致。此处统一去掉 -g，使 native 产物与源码路径无关。
string(REPLACE "-g" "" CMAKE_C_FLAGS_RELWITHDEBINFO "${CMAKE_C_FLAGS_RELWITHDEBINFO}")
string(REPLACE "-g" "" CMAKE_CXX_FLAGS_RELWITHDEBINFO "${CMAKE_CXX_FLAGS_RELWITHDEBINFO}")

# __FILE__/__BASE_FILE__ 宏会把源码绝对路径嵌入产物（异常消息、日志等），
# 各构建环境绝对路径不同（/Users/...、/home/runner/...、/home/vagrant/...），
# 导致 .so 不一致。用 -ffile-prefix-map 把项目根前缀映射为空，
# 使产物中只含相对路径，与构建环境无关。对所有子项目（librime/boost/opencc 等）全局生效。
set(CMAKE_C_FLAGS "${CMAKE_C_FLAGS} -ffile-prefix-map=${CMAKE_SOURCE_DIR}=")
set(CMAKE_CXX_FLAGS "${CMAKE_CXX_FLAGS} -ffile-prefix-map=${CMAKE_SOURCE_DIR}=")

# CMake 构建目录（app/.cxx/...）里生成的文件也会通过 __FILE__ 嵌入路径，
# 且该目录名含环境相关的 hash（如 59353x1w），必须一并映射掉。
set(CMAKE_C_FLAGS "${CMAKE_C_FLAGS} -ffile-prefix-map=${CMAKE_BINARY_DIR}=")
set(CMAKE_CXX_FLAGS "${CMAKE_CXX_FLAGS} -ffile-prefix-map=${CMAKE_BINARY_DIR}=")

# NDK 头文件路径会嵌入 RTTI 类型名（anonymous struct 等），各环境 SDK 路径不同。
# AGP 通过缓存变量 ANDROID_NDK 提供 NDK 路径（勿用环境变量 ANDROID_NDK_HOME，构建时未必设置）。
if(ANDROID_NDK)
  set(CMAKE_C_FLAGS "${CMAKE_C_FLAGS} -ffile-prefix-map=${ANDROID_NDK}=")
  set(CMAKE_CXX_FLAGS "${CMAKE_CXX_FLAGS} -ffile-prefix-map=${ANDROID_NDK}=")
endif()

# Debug 构建也启用优化，解决大词典查询性能问题
if(CMAKE_BUILD_TYPE STREQUAL "Debug")
  set(CMAKE_CXX_FLAGS "${CMAKE_CXX_FLAGS} -O2 -g")
endif()

option(BUILD_SHARED_LIBS "" OFF)
option(BUILD_TESTING "" OFF)

if(ANDROID)
  set(CMAKE_THREAD_LIBS_INIT "" CACHE STRING "" FORCE)
endif()

set(CMAKE_MODULE_PATH "${CMAKE_CURRENT_SOURCE_DIR}/cmake" ${CMAKE_MODULE_PATH})

include(Boost)

option(WITH_GFLAGS "Use gflags" OFF)
option(WITH_GTEST "Use googletest" OFF)
set(WITH_UNWIND "none" CACHE STRING "Enable libunwind support (values: none, unwind, libunwind)")
add_subdirectory(librime/deps/glog)
target_compile_options(glog_internal PRIVATE "-ffile-prefix-map=${CMAKE_CURRENT_SOURCE_DIR}=.")

set(Glog_FOUND TRUE CACHE BOOL "" FORCE)
set(Glog_INCLUDE_PATH "${CMAKE_CURRENT_SOURCE_DIR}/librime/deps/glog/src" CACHE PATH "" FORCE)
set(Glog_LIBRARY glog CACHE STRING "" FORCE)
set(Glog_STATIC TRUE CACHE BOOL "" FORCE)

option(YAML_CPP_BUILD_TOOLS "" OFF)
option(YAML_CPP_BUILD_TESTS "" OFF)
option(YAML_CPP_INSTALL "" OFF)
add_subdirectory(librime/deps/yaml-cpp)

set(YamlCpp_FOUND TRUE CACHE BOOL "" FORCE)
set(YamlCpp_INCLUDE_PATH "${CMAKE_CURRENT_SOURCE_DIR}/librime/deps/yaml-cpp/include" CACHE PATH "" FORCE)
set(YamlCpp_LIBRARY yaml-cpp CACHE STRING "" FORCE)
set(YamlCpp_STATIC TRUE CACHE BOOL "" FORCE)
set(YamlCpp_NEW_API TRUE CACHE BOOL "" FORCE)

# 配置 snappy (用于 leveldb 压缩)
option(SNAPPY_BUILD_TESTS "" OFF)
option(SNAPPY_BUILD_BENCHMARKS "" OFF)
option(SNAPPY_INSTALL "" OFF)
add_subdirectory(snappy)

set(HAVE_SNAPPY TRUE)
option(LEVELDB_BUILD_TESTS "" OFF)
option(LEVELDB_BUILD_BENCHMARKS "" OFF)
option(LEVELDB_INSTALL "" OFF)
add_subdirectory(librime/deps/leveldb)

set(LevelDb_FOUND TRUE CACHE BOOL "" FORCE)
set(LevelDb_INCLUDE_PATH "${CMAKE_CURRENT_SOURCE_DIR}/librime/deps/leveldb/include" CACHE PATH "" FORCE)
set(LevelDb_LIBRARY leveldb CACHE STRING "" FORCE)
set(LevelDb_STATIC TRUE CACHE BOOL "" FORCE)

set(ENABLE_TOOLS OFF CACHE BOOL "" FORCE)
add_subdirectory(librime/deps/marisa-trie)
target_compile_options(marisa PRIVATE "-ffile-prefix-map=${CMAKE_CURRENT_SOURCE_DIR}=.")

set(Marisa_FOUND TRUE CACHE BOOL "" FORCE)
set(Marisa_INCLUDE_PATH "${CMAKE_CURRENT_SOURCE_DIR}/librime/deps/marisa-trie/include" CACHE PATH "" FORCE)
set(Marisa_LIBRARY marisa CACHE STRING "" FORCE)
set(Marisa_STATIC TRUE CACHE BOOL "" FORCE)
set(LIBMARISA marisa)
option(USE_SYSTEM_MARISA "" ON)

add_subdirectory(librime/deps/opencc)
include(OpenccWorkarounds)

set(Opencc_FOUND TRUE CACHE BOOL "" FORCE)
set(Opencc_INCLUDE_PATH "${CMAKE_CURRENT_SOURCE_DIR}/librime/deps/opencc/src" CACHE PATH "" FORCE)
set(Opencc_LIBRARY libopencc CACHE STRING "" FORCE)
set(Opencc_STATIC TRUE CACHE BOOL "" FORCE)

set(X11Keysym "${CMAKE_SOURCE_DIR}/librime/include")
include_directories("${X11Keysym}")

include_directories(
    "${CMAKE_BINARY_DIR}/include"
    "${CMAKE_SOURCE_DIR}/boost/libs/algorithm/include"
    "${CMAKE_SOURCE_DIR}/boost/libs/crc/include"
    "${CMAKE_SOURCE_DIR}/boost/libs/dll/include"
    "${CMAKE_SOURCE_DIR}/boost/libs/interprocess/include"
    "${CMAKE_SOURCE_DIR}/boost/libs/range/include"
    "${CMAKE_SOURCE_DIR}/boost/libs/regex/include"
    "${CMAKE_SOURCE_DIR}/boost/libs/scope_exit/include"
    "${CMAKE_SOURCE_DIR}/boost/libs/signals2/include"
    "${CMAKE_SOURCE_DIR}/boost/libs/utility/include"
    "${CMAKE_SOURCE_DIR}/boost/libs/uuid/include"
    "${CMAKE_SOURCE_DIR}/boost/libs/assert/include"
    "${CMAKE_SOURCE_DIR}/boost/libs/config/include"
    "${CMAKE_SOURCE_DIR}/boost/libs/core/include"
    "${CMAKE_SOURCE_DIR}/boost/libs/throw_exception/include"
    "${CMAKE_SOURCE_DIR}/boost/libs/static_assert/include"
    "${CMAKE_SOURCE_DIR}/boost/libs/mpl/include"
    "${CMAKE_SOURCE_DIR}/boost/libs/preprocessor/include"
    "${CMAKE_SOURCE_DIR}/boost/libs/vmd/include"
    "${CMAKE_SOURCE_DIR}/boost/libs/type_traits/include"
    "${CMAKE_SOURCE_DIR}/boost/libs/smart_ptr/include"
    "${CMAKE_SOURCE_DIR}/boost/libs/move/include"
    "${CMAKE_SOURCE_DIR}/boost/libs/container/include"
    "${CMAKE_SOURCE_DIR}/boost/libs/container_hash/include"
    "${CMAKE_SOURCE_DIR}/boost/libs/describe/include"
    "${CMAKE_SOURCE_DIR}/boost/libs/intrusive/include"
    "${CMAKE_SOURCE_DIR}/boost/libs/detail/include"
    "${CMAKE_SOURCE_DIR}/boost/libs/integer/include"
    "${CMAKE_SOURCE_DIR}/boost/libs/predef/include"
    "${CMAKE_SOURCE_DIR}/boost/libs/io/include"
    "${CMAKE_SOURCE_DIR}/boost/libs/lexical_cast/include"
    "${CMAKE_SOURCE_DIR}/boost/libs/numeric/conversion/include"
    "${CMAKE_SOURCE_DIR}/boost/libs/spirit/include"
    "${CMAKE_SOURCE_DIR}/boost/libs/serialization/include"
    "${CMAKE_SOURCE_DIR}/boost/libs/foreach/include"
    "${CMAKE_SOURCE_DIR}/boost/libs/iterator/include"
    "${CMAKE_SOURCE_DIR}/boost/libs/function/include"
    "${CMAKE_SOURCE_DIR}/boost/libs/bind/include"
    "${CMAKE_SOURCE_DIR}/boost/libs/tuple/include"
    "${CMAKE_SOURCE_DIR}/boost/libs/optional/include"
    "${CMAKE_SOURCE_DIR}/boost/libs/any/include"
    "${CMAKE_SOURCE_DIR}/boost/libs/array/include"
    "${CMAKE_SOURCE_DIR}/boost/libs/mp11/include"
    "${CMAKE_SOURCE_DIR}/boost/libs/unordered/include"
    "${CMAKE_SOURCE_DIR}/boost/libs/multi_index/include"
    "${CMAKE_SOURCE_DIR}/boost/libs/variant/include"
    "${CMAKE_SOURCE_DIR}/boost/libs/concept_check/include"
)

include(Rime)

# 编译 JNI 库
add_subdirectory(librime_jni)

# MNN：联想词预测推理（迁移期与 ONNX Runtime 并存，迁移完成后可下线 ORT 的联想法）
# MNN 以源码内嵌（app/src/main/jni/MNN），只编译 CPU 后端的最小集合。
set(MNN_SOURCE_DIR "${CMAKE_SOURCE_DIR}/MNN")
if(EXISTS "${MNN_SOURCE_DIR}/CMakeLists.txt")
    set(MNN_BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
    set(MNN_SEP_BUILD OFF CACHE BOOL "" FORCE)
    set(MNN_BUILD_TOOLS OFF CACHE BOOL "" FORCE)
    set(MNN_BUILD_CONVERTER OFF CACHE BOOL "" FORCE)
    set(MNN_BUILD_DEMO OFF CACHE BOOL "" FORCE)
    set(MNN_BUILD_TRAIN OFF CACHE BOOL "" FORCE)
    set(MNN_BUILD_QUANTOOLS OFF CACHE BOOL "" FORCE)
    set(MNN_BUILD_BENCHMARK OFF CACHE BOOL "" FORCE)
    set(MNN_BUILD_LLM OFF CACHE BOOL "" FORCE)
    # OpenCL（GPU）：默认关闭。实测三个模型 GPU 都更慢（联想 1.6→3.6ms、
    # 手写 2.3→4.2ms、ASR encoder 18→900ms），且每个 .so 多 2.5MB、手写建 session
    # 多 1.8s（OpenCL kernel 编译）。想复测把下面改成 ON（还需 AndroidManifest 里的
    # uses-native-library 才能 dlopen 厂商 libOpenCL.so），后端开关见 mnn_backend.h。
    set(MNN_OPENCL OFF CACHE BOOL "" FORCE)
    set(MNN_VULKAN OFF CACHE BOOL "" FORCE)
    set(MNN_USE_SSE OFF CACHE BOOL "" FORCE)
    set(MNN_LOW_MEMORY ON CACHE BOOL "" FORCE)
    set(MNN_JNI OFF CACHE BOOL "" FORCE)
    # 官方 Android 建议：ARM82 开（precision=Low 时在 ARMv8.2+ 启用 fp16），日志走 logcat，
    # bf16 不启用（本模型用不上，且会让包体变大）
    set(MNN_ARM82 ON CACHE BOOL "" FORCE)
    set(MNN_USE_LOGCAT ON CACHE BOOL "" FORCE)
    set(MNN_SUPPORT_BF16 OFF CACHE BOOL "" FORCE)
    add_subdirectory(MNN MNN_build)

    add_library(mnn_jni SHARED
        mnn_jni.cc
        mnn_handwriting_jni.cc
        mnn_channel_api.cc
    )
    target_include_directories(mnn_jni PRIVATE
        ${MNN_SOURCE_DIR}/include
        ${CMAKE_CURRENT_SOURCE_DIR}
    )
    target_compile_definitions(mnn_jni PRIVATE "XIME_MNN_OPENCL=$<BOOL:${MNN_OPENCL}>")
    target_link_libraries(mnn_jni
        MNN
        log
    )
    target_link_options(mnn_jni PRIVATE "-Wl,-z,max-page-size=16384")
else()
    message(WARNING "MNN source not found at ${MNN_SOURCE_DIR}: mnn_jni 不产出，联想/手写走纯 Kotlin 兜底")
endif()

# 离线语音识别（zipformer2）：已集成进主版本，始终编译
# ASR 的源码直接 include MNN 头文件并链接 MNN target，缺源码时下面 add_library 会
# 编译失败；但更常见的是子模块在 configure 之后才初始化，导致 MNN target 从未创建，
# 于是链接期只报一句 "unable to find library -lMNN"。这里提前失败，把原因说清楚。
if(NOT EXISTS "${MNN_SOURCE_DIR}/CMakeLists.txt")
    message(FATAL_ERROR
        "MNN 源码缺失（${MNN_SOURCE_DIR}），ASR 依赖它。"
        "请先执行 `git submodule update --init --recursive app/src/main/jni/MNN`，"
        "然后重新 configure（改动本文件或删除 app/.cxx 触发）。")
endif()

set(ASR_SRC_DIR "${CMAKE_SOURCE_DIR}")
set(KNF_ROOT "${ASR_SRC_DIR}/third_party/knf")
set(KNF_LOCAL_DIR "${KNF_ROOT}/kaldi-native-fbank-1.22.3")
set(FETCHCONTENT_SOURCE_DIR_KISSFFT "${KNF_ROOT}/kissfft")
add_subdirectory(${KNF_LOCAL_DIR} knf_build)

add_library(asr_jni SHARED
    ${ASR_SRC_DIR}/asr/asr_jni.cc
    ${ASR_SRC_DIR}/asr/zipformer2_model.cc
    ${ASR_SRC_DIR}/asr/tensor.cc
    ${ASR_SRC_DIR}/asr/feature_extractor.cc
    ${ASR_SRC_DIR}/asr/streaming_recognizer.cc
)
target_include_directories(asr_jni PRIVATE
    ${MNN_SOURCE_DIR}/include
    ${CMAKE_CURRENT_SOURCE_DIR}
    ${KNF_LOCAL_DIR}
)
target_compile_definitions(asr_jni PRIVATE "XIME_MNN_OPENCL=$<BOOL:${MNN_OPENCL}>")
target_link_libraries(asr_jni
    MNN
    kaldi-native-fbank-core
    log
)
target_link_options(asr_jni PRIVATE "-Wl,-z,max-page-size=16384")