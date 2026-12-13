cmake_minimum_required(VERSION 3.22.1)
project("ava_audio_engines" C)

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

# ---- Real OGG/Vorbis engine (vendored libogg 1.3.5 + libvorbis 1.3.7, BSD) ----
# vorbisfile.c ships in the vendored tree but is excluded from the app build:
# playback decoding is handled by Media3/ExoPlayer on Android; the host smoke
# test (scripts/ogg_host_smoke.c) links vorbisfile for decode verification.
set(VORBIS_SOURCES
    ${CMAKE_CURRENT_SOURCE_DIR}/vorbis/lib/mdct.c
    ${CMAKE_CURRENT_SOURCE_DIR}/vorbis/lib/smallft.c
    ${CMAKE_CURRENT_SOURCE_DIR}/vorbis/lib/block.c
    ${CMAKE_CURRENT_SOURCE_DIR}/vorbis/lib/envelope.c
    ${CMAKE_CURRENT_SOURCE_DIR}/vorbis/lib/window.c
    ${CMAKE_CURRENT_SOURCE_DIR}/vorbis/lib/lsp.c
    ${CMAKE_CURRENT_SOURCE_DIR}/vorbis/lib/lpc.c
    ${CMAKE_CURRENT_SOURCE_DIR}/vorbis/lib/analysis.c
    ${CMAKE_CURRENT_SOURCE_DIR}/vorbis/lib/synthesis.c
    ${CMAKE_CURRENT_SOURCE_DIR}/vorbis/lib/psy.c
    ${CMAKE_CURRENT_SOURCE_DIR}/vorbis/lib/info.c
    ${CMAKE_CURRENT_SOURCE_DIR}/vorbis/lib/floor1.c
    ${CMAKE_CURRENT_SOURCE_DIR}/vorbis/lib/floor0.c
    ${CMAKE_CURRENT_SOURCE_DIR}/vorbis/lib/res0.c
    ${CMAKE_CURRENT_SOURCE_DIR}/vorbis/lib/mapping0.c
    ${CMAKE_CURRENT_SOURCE_DIR}/vorbis/lib/registry.c
    ${CMAKE_CURRENT_SOURCE_DIR}/vorbis/lib/codebook.c
    ${CMAKE_CURRENT_SOURCE_DIR}/vorbis/lib/sharedbook.c
    ${CMAKE_CURRENT_SOURCE_DIR}/vorbis/lib/lookup.c
    ${CMAKE_CURRENT_SOURCE_DIR}/vorbis/lib/bitrate.c
    ${CMAKE_CURRENT_SOURCE_DIR}/vorbis/lib/vorbisenc.c)

add_library(ava_ogg SHARED
    ${CMAKE_CURRENT_SOURCE_DIR}/ogg_vorbis_jni.c
    ${CMAKE_CURRENT_SOURCE_DIR}/ogg_encoder_core.c
    ${CMAKE_CURRENT_SOURCE_DIR}/ogg/src/bitwise.c
    ${CMAKE_CURRENT_SOURCE_DIR}/ogg/src/framing.c
    ${VORBIS_SOURCES})

target_include_directories(ava_ogg PRIVATE
    ${CMAKE_CURRENT_SOURCE_DIR}
    ${CMAKE_CURRENT_SOURCE_DIR}/ogg/include
    ${CMAKE_CURRENT_SOURCE_DIR}/vorbis/include
    ${CMAKE_CURRENT_SOURCE_DIR}/vorbis/lib)

target_compile_options(ava_ogg PRIVATE -O2 -w)

