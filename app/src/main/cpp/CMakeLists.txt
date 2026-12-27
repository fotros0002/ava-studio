cmake_minimum_required(VERSION 3.22.1)
project("ava_native" C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

# Existing MP3 encoder
file(GLOB LAME_SOURCES ${CMAKE_CURRENT_SOURCE_DIR}/lame/libmp3lame/*.c)
list(FILTER LAME_SOURCES EXCLUDE REGEX ".*mpglib_interface\\.c$")

add_library(ava_mp3 SHARED
    ${CMAKE_CURRENT_SOURCE_DIR}/mp3_encoder_jni.c
    ${LAME_SOURCES})
target_include_directories(ava_mp3 PRIVATE
    ${CMAKE_CURRENT_SOURCE_DIR}
    ${CMAKE_CURRENT_SOURCE_DIR}/lame/libmp3lame
    ${CMAKE_CURRENT_SOURCE_DIR}/lame/include)
target_compile_definitions(ava_mp3 PRIVATE HAVE_CONFIG_H)
target_compile_options(ava_mp3 PRIVATE -O2 -w)

# TinyASR is pinned as a Git submodule. Install Rust + cargo-ndk and initialize
# submodules before building; CMake builds the static C-API library for this ABI.
get_filename_component(REPO_ROOT "${CMAKE_CURRENT_SOURCE_DIR}/../../../../" ABSOLUTE)
set(TINYASR_DIR "${REPO_ROOT}/third_party/tinyasr")
if(NOT EXISTS "${TINYASR_DIR}/Cargo.toml")
    message(FATAL_ERROR "TinyASR submodule missing. Run: git submodule update --init --recursive")
endif()
find_program(CARGO_NDK cargo-ndk)
if(NOT CARGO_NDK)
    message(FATAL_ERROR "cargo-ndk not found. Install Rust and run: cargo install cargo-ndk")
endif()

execute_process(
    COMMAND "${CARGO_NDK}" -t "${ANDROID_ABI}" --platform 26 build --release --features c-api --manifest-path "${TINYASR_DIR}/Cargo.toml"
    WORKING_DIRECTORY "${REPO_ROOT}"
    RESULT_VARIABLE TINYASR_BUILD_RESULT
    OUTPUT_VARIABLE TINYASR_BUILD_OUTPUT
    ERROR_VARIABLE TINYASR_BUILD_ERROR)
if(NOT TINYASR_BUILD_RESULT EQUAL 0)
    message(FATAL_ERROR "TinyASR Rust build failed:\n${TINYASR_BUILD_OUTPUT}\n${TINYASR_BUILD_ERROR}")
endif()

if(ANDROID_ABI STREQUAL "arm64-v8a")
    set(RUST_TARGET "aarch64-linux-android")
elseif(ANDROID_ABI STREQUAL "armeabi-v7a")
    set(RUST_TARGET "armv7-linux-androideabi")
elseif(ANDROID_ABI STREQUAL "x86_64")
    set(RUST_TARGET "x86_64-linux-android")
else()
    message(FATAL_ERROR "Unsupported TinyASR ABI: ${ANDROID_ABI}")
endif()

set(TINYASR_STATIC "${TINYASR_DIR}/target/${RUST_TARGET}/release/libtinyasr.a")
if(NOT EXISTS "${TINYASR_STATIC}")
    message(FATAL_ERROR "TinyASR static library not produced: ${TINYASR_STATIC}")
endif()
add_library(tinyasr STATIC IMPORTED GLOBAL)
set_target_properties(tinyasr PROPERTIES IMPORTED_LOCATION "${TINYASR_STATIC}")

add_library(ava_transcription SHARED tinyasr_jni.cpp)
target_include_directories(ava_transcription PRIVATE "${TINYASR_DIR}/include")
target_compile_options(ava_transcription PRIVATE -O2)
target_link_libraries(ava_transcription PRIVATE tinyasr log android dl m c++_shared)
