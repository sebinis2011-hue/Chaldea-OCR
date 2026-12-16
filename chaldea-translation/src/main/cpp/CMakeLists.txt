cmake_minimum_required(VERSION 3.22.1)
project(chaldea_llama LANGUAGES C CXX)

set(CMAKE_C_STANDARD 11)
set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)
set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)

# Keep the native build lean for Android phones. CPU is the guaranteed backend.
set(GGML_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(GGML_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(GGML_BUILD_SERVER OFF CACHE BOOL "" FORCE)
set(GGML_NATIVE OFF CACHE BOOL "" FORCE)
# Use Arm KleidiAI's runtime-dispatched kernels on 64-bit ARM.
# This keeps one portable arm64 binary while selecting dotprod/i8mm kernels
# only when the running Snapdragon/ARM CPU reports support for them.
if(ANDROID_ABI STREQUAL "arm64-v8a")
    set(GGML_CPU_KLEIDIAI ON CACHE BOOL "Enable runtime-dispatched Arm kernels" FORCE)
else()
    set(GGML_CPU_KLEIDIAI OFF CACHE BOOL "" FORCE)
endif()
set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
set(GGML_LLAMAFILE OFF CACHE BOOL "" FORCE)
set(GGML_VULKAN OFF CACHE BOOL "" FORCE)
set(GGML_OPENCL OFF CACHE BOOL "" FORCE)
set(GGML_CUDA OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_COMMON ON CACHE BOOL "" FORCE)
set(LLAMA_BUILD_APP OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_SERVER OFF CACHE BOOL "" FORCE)
# The Android NDK does not provide OpenSSL. LLAMA_CURL is deprecated in this llama.cpp revision.
set(LLAMA_OPENSSL OFF CACHE BOOL "Disable OpenSSL support for Android" FORCE)

include(FetchContent)
FetchContent_Declare(
    llama_cpp
    GIT_REPOSITORY https://github.com/ggml-org/llama.cpp.git
    GIT_TAG 372ff2a63e79e7fce862e68c36e3a9d1a5557a83
    GIT_SHALLOW FALSE
)
FetchContent_MakeAvailable(llama_cpp)

add_library(chaldea_llama SHARED chaldea_llama.cpp)
target_include_directories(chaldea_llama PRIVATE
    ${llama_cpp_SOURCE_DIR}/include
    ${llama_cpp_SOURCE_DIR}/common
)
target_link_libraries(chaldea_llama PRIVATE llama-common llama android log)
target_compile_options(chaldea_llama PRIVATE -Wall -Wextra -Wno-unused-parameter)
target_link_options(chaldea_llama PRIVATE "-Wl,-z,max-page-size=16384")
