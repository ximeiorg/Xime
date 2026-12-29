# Rust 只产生静态库，最终的 Android 动态库由 NDK 链接。
get_filename_component(TINYASR_DIR "${CMAKE_CURRENT_LIST_DIR}/../../../../../third_party/tinyasr" ABSOLUTE)
if(NOT EXISTS "${TINYASR_DIR}/Cargo.toml")
    message(FATAL_ERROR "TinyASR submodule missing. Run git submodule update --init -- third_party/tinyasr from the repository root.")
endif()
set(TINYASR_TARGET_arm64-v8a aarch64-linux-android)
set(TINYASR_TARGET_armeabi-v7a armv7-linux-androideabi)
set(TINYASR_TARGET_x86 i686-linux-android)
set(TINYASR_TARGET_x86_64 x86_64-linux-android)
set(TINYASR_TARGET "${TINYASR_TARGET_${ANDROID_ABI}}")
if(NOT TINYASR_TARGET)
    message(FATAL_ERROR "TinyASR: unsupported ABI ${ANDROID_ABI}")
endif()

set(TINYASR_OUT "${CMAKE_CURRENT_BINARY_DIR}/tinyasr")
set(TINYASR_LIB "${TINYASR_OUT}/${TINYASR_TARGET}/release/libtinyasr.a")
file(GLOB_RECURSE TINYASR_RS CONFIGURE_DEPENDS "${TINYASR_DIR}/src/*.rs")
set(TINYASR_FLAGS "--remap-path-prefix=${TINYASR_DIR}=tinyasr")
if(ANDROID_ABI STREQUAL "armeabi-v7a")
    # 上游 ARMv7 汇编需要 NEON；JNI 在首次加载前另做运行时检查。
    list(APPEND TINYASR_FLAGS "-Ctarget-feature=+neon")
endif()
add_custom_command(
    OUTPUT "${TINYASR_LIB}"
    # 上游没有外部依赖且不跟踪 Cargo.lock，首次检出时由 Cargo 离线生成。
    COMMAND cargo rustc --lib --offline --release --features c-api
        --target "${TINYASR_TARGET}" --target-dir "${TINYASR_OUT}" -- ${TINYASR_FLAGS}
    WORKING_DIRECTORY "${TINYASR_DIR}"
    DEPENDS ${TINYASR_RS} "${TINYASR_DIR}/Cargo.toml"
    VERBATIM
)
add_custom_target(tinyasr_rust DEPENDS "${TINYASR_LIB}")
add_library(tinyasr_jni SHARED "${CMAKE_CURRENT_LIST_DIR}/../asr/tinyasr_jni.cc")
add_dependencies(tinyasr_jni tinyasr_rust)
target_include_directories(tinyasr_jni PRIVATE "${TINYASR_DIR}/include")
target_link_libraries(tinyasr_jni PRIVATE "${TINYASR_LIB}" log android dl m atomic)
target_link_options(tinyasr_jni PRIVATE "-Wl,-z,max-page-size=16384" "-Wl,--exclude-libs,ALL")
