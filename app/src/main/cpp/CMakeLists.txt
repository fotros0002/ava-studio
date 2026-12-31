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
    # Self-heal: CI checkouts (and partial clones) occasionally leave the
    # submodule worktree missing; try to fetch it once before failing.
    find_program(GIT_BIN git)
    if(GIT_BIN)
        message(STATUS "TinyASR submodule missing; running git submodule update --init")
        execute_process(
            COMMAND "${GIT_BIN}" submodule update --init --recursive third_party/tinyasr
            WORKING_DIRECTORY "${REPO_ROOT}"
            RESULT_VARIABLE TINYASR_GIT_RESULT)
        if(NOT TINYASR_GIT_RESULT EQUAL 0)
            message(WARNING "git submodule update failed (exit ${TINYASR_GIT_RESULT})")
        endif()
    endif()
endif()
if(NOT EXISTS "${TINYASR_DIR}/Cargo.toml")
    message(FATAL_ERROR "TinyASR submodule missing. Run: git submodule update --init --recursive")
endif()
# cargo-ndk refuses to run when its binary is invoked directly:
#   "This binary may only be called via `cargo ndk`."
# (cargo-ndk requires argv[1] == "ndk", which cargo supplies when the tool is run
# as a cargo subcommand.) Therefore we must always go through cargo.
# NOTE: cargo-ndk v4 resolves the workspace via `cargo metadata` from the CURRENT
# DIRECTORY and ignores --manifest-path for that step (verified with cargo-ndk
# 4.1.2), so we run it from the TinyASR directory and pass no --manifest-path.
# Android ABI names are accepted by -t; args after `--` go to `cargo build`.
find_program(CARGO_BIN cargo REQUIRED)

# tinyasr's 32-bit ARM micro-kernel is explicit inline-asm NEON, but Rust's
# armv7-linux-androideabi target does not enable NEON by default. Android's
# armv7 devices are NEON-capable (mandatory in practice), so enable the
# feature explicitly for that ABI only.
if(ANDROID_ABI STREQUAL "armeabi-v7a")
    set(ENV{RUSTFLAGS} "-C target-feature=+neon")
    message(STATUS "TinyASR: RUSTFLAGS=-C target-feature=+neon for armeabi-v7a")
endif()

# Point cargo-ndk at exactly the NDK resolved by AGP so the Rust and CMake builds
# use the same toolchain, and pin the API level to the app's minSdk.
if(DEFINED ANDROID_NDK AND EXISTS "${ANDROID_NDK}")
    set(ENV{ANDROID_NDK_HOME} "${ANDROID_NDK}")
    set(ENV{ANDROID_NDK_ROOT} "${ANDROID_NDK}")
    message(STATUS "TinyASR: using NDK at ${ANDROID_NDK}")
endif()

message(STATUS "TinyASR: cargo ndk build for ${ANDROID_ABI} (API 26, release, c-api)")
execute_process(
    COMMAND "${CARGO_BIN}" ndk -t "${ANDROID_ABI}" --platform 26
            -- build --release --features c-api
    WORKING_DIRECTORY "${TINYASR_DIR}"
    RESULT_VARIABLE TINYASR_BUILD_RESULT
    OUTPUT_VARIABLE TINYASR_BUILD_OUTPUT
    ERROR_VARIABLE TINYASR_BUILD_ERROR
    COMMAND_ECHO STDOUT)
if(NOT TINYASR_BUILD_RESULT EQUAL 0)
    message(FATAL_ERROR "TinyASR Rust build failed (exit ${TINYASR_BUILD_RESULT}):\n${TINYASR_BUILD_OUTPUT}\n${TINYASR_BUILD_ERROR}")
endif()
message(STATUS "TinyASR Rust build succeeded for ${ANDROID_ABI}")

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
