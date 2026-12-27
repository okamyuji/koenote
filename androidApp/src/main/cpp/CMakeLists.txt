cmake_minimum_required(VERSION 3.22)
project(koenote CXX)
set(CMAKE_CXX_STANDARD 17)
set(NATIVE ${CMAKE_SOURCE_DIR}/../../../../native)

add_library(sherpa SHARED IMPORTED)
set_target_properties(sherpa PROPERTIES IMPORTED_LOCATION ${NATIVE}/out/android/${ANDROID_ABI}/libsherpa-onnx-c-api.so)

add_library(onnxruntime SHARED IMPORTED)
set_target_properties(onnxruntime PROPERTIES IMPORTED_LOCATION ${NATIVE}/out/android/${ANDROID_ABI}/libonnxruntime.so)

add_library(koenote SHARED ${NATIVE}/kn_engine.cpp jni.cpp)
target_include_directories(koenote PRIVATE ${NATIVE} ${NATIVE}/out/include)
target_include_directories(koenote SYSTEM PRIVATE ${NATIVE}/out/include/onnxruntime)
target_compile_options(koenote PRIVATE -Wall -Wextra -Werror)
target_link_libraries(koenote PRIVATE sherpa onnxruntime)
