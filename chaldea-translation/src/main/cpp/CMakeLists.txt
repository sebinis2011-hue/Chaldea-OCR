cmake_minimum_required(VERSION 3.22.1)
project(chaldea_llama LANGUAGES C CXX)

set(CMAKE_C_STANDARD 11)
set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)
# Statically link llama.cpp/ggml into the single JNI library so Android only loads one project-owned .so.
set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)

# Keep the native build lean for Android phones. CPU is the guaranteed backend;
# GPU backends can be added later behind device-specific capability checks.
set(GGML_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(GGML_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(GGML_BUILD_SERVER OFF CACHE BOOL "" FORCE)
set(GGML_NATIVE OFF CACHE BOOL "" FORCE)
set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
set(GGML_VULKAN OFF CACHE BOOL "" FORCE)
set(GGML_OPENCL OFF CACHE BOOL "" FORCE)
set(GGML_CUDA OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_COMMON OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_APP OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_SERVER OFF CACHE BOOL "" FORCE)
set(LLAMA_CURL OFF CACHE BOOL "" FORCE)

include(FetchContent)
FetchContent_Declare(
    llama_cpp
    GIT_REPOSITORY https://github.com/ggml-org/llama.cpp.git
    GIT_TAG 372ff2a63e79e7fce862e68c36e3a9d1a5557a83
    GIT_SHALLOW FALSE
)
FetchContent_MakeAvailable(llama_cpp)

add_library(chaldea_llama SHARED chaldea_llama.cpp)
target_include_directories(chaldea_llama PRIVATE ${llama_cpp_SOURCE_DIR}/include)
target_link_libraries(chaldea_llama PRIVATE llama android log)
target_compile_options(chaldea_llama PRIVATE -Wall -Wextra -Wno-unused-parameter)
# Android 15+ devices may use 16 KB memory pages.
target_link_options(chaldea_llama PRIVATE "-Wl,-z,max-page-size=16384")
