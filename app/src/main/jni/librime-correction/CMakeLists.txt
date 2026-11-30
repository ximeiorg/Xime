cmake_minimum_required(VERSION 3.18.0)

# 邻键误触纠错插件（librime translator + MNN 信道）
file(GLOB RIME_CORRECTION_SRC CONFIGURE_DEPENDS ${CMAKE_CURRENT_SOURCE_DIR}/src/*.cc)

add_library(rime-correction-objs OBJECT ${RIME_CORRECTION_SRC})
if(BUILD_SHARED_LIBS)
  set_target_properties(rime-correction-objs PROPERTIES POSITION_INDEPENDENT_CODE ON)
endif()

# 需要：librime 头（translator_commons/candidate/config 等）
# 信道推理经 libmnn_jni.so 的 C 外观在运行时解析，编译期不需要 MNN 头
target_include_directories(rime-correction-objs PRIVATE
  ${CMAKE_SOURCE_DIR}/librime/src
  ${CMAKE_BINARY_DIR}/librime/src
  ${CMAKE_SOURCE_DIR}
)

set(plugin_name "rime-correction" PARENT_SCOPE)
set(plugin_objs $<TARGET_OBJECTS:rime-correction-objs> PARENT_SCOPE)
# 插件不链接推理运行时：信道符号由 libmnn_jni.so 在运行时提供。
set(plugin_deps ${rime_library} PARENT_SCOPE)
set(plugin_modules "correction" PARENT_SCOPE)
