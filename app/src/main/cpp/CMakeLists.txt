cmake_minimum_required(VERSION 3.18)
project(llama_bridge CXX C)

# 使用腾讯官方预编译的 libllama.so（支持 1.25bit/2bit 定制量化）
set(JNI_LIBS ${CMAKE_CURRENT_SOURCE_DIR}/../jniLibs/${ANDROID_ABI})

add_library(llama SHARED IMPORTED)
set_target_properties(llama PROPERTIES
    IMPORTED_LOCATION ${JNI_LIBS}/libllama.so)

add_library(ggml SHARED IMPORTED)
set_target_properties(ggml PROPERTIES
    IMPORTED_LOCATION ${JNI_LIBS}/libggml.so)

add_library(llama_bridge SHARED llama_bridge.cpp ocr_native.cpp)
target_include_directories(llama_bridge PRIVATE ${CMAKE_CURRENT_SOURCE_DIR})
target_link_libraries(llama_bridge llama android log dl)
