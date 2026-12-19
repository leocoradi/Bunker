# IA no celular: llama.cpp (mesma versão do PC, ferramentas/lampiao-baixar) e a ponte JNI do app.
cmake_minimum_required(VERSION 3.22)
project(lampiao_ia C CXX)
set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

include(FetchContent)
# Tag b13146, fixada pelo commit (uma tag pode ser movida; o commit, não).
FetchContent_Declare(llama
  GIT_REPOSITORY https://github.com/ggml-org/llama.cpp
  GIT_TAG ade310008647ae40fd48287d0eab6563c061fc31
  GIT_SHALLOW FALSE)

# Variantes da CPU carregadas na hora (cada celular usa as instruções que tem), sem rede no build além do git.
set(GGML_NATIVE OFF CACHE BOOL "" FORCE)
set(GGML_BACKEND_DL ON CACHE BOOL "" FORCE)
set(GGML_CPU_ALL_VARIANTS ON CACHE BOOL "" FORCE)
set(GGML_CPU_KLEIDIAI OFF CACHE BOOL "" FORCE)
set(GGML_LLAMAFILE OFF CACHE BOOL "" FORCE)
# OpenMP só no ARM, como no exemplo Android do llama.cpp; no x86 do Android ele não vem com o NDK de forma estável.
if(ANDROID_ABI STREQUAL "arm64-v8a")
  set(GGML_OPENMP ON CACHE BOOL "" FORCE)
else()
  set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
endif()
set(LLAMA_BUILD_COMMON OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TOOLS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_SERVER OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_APP OFF CACHE BOOL "" FORCE)
set(LLAMA_CURL OFF CACHE BOOL "" FORCE)
set(LLAMA_OPENSSL OFF CACHE BOOL "" FORCE)
set(BUILD_SHARED_LIBS ON CACHE BOOL "" FORCE)
FetchContent_MakeAvailable(llama)

add_library(lampiao_ia SHARED lampiao_ia.cpp)
target_compile_options(lampiao_ia PRIVATE -Wall -Wno-deprecated-declarations)
target_link_libraries(lampiao_ia llama ggml android log)
