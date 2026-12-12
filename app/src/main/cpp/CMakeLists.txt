cmake_minimum_required(VERSION 3.22.1)
project("ava_mp3" C)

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
