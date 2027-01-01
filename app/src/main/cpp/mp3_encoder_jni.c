/*
 * AVA Studio — JNI bridge to libmp3lame (LAME 3.100, LGPL).
 * Streaming MP3 encoder used by the AVA audio engine.
 */
#include <jni.h>
#include <stdint.h>
#include "lame.h"

JNIEXPORT jlong JNICALL
Java_com_ava_studio_audio_encoding_Mp3Encoder_nativeInit(
        JNIEnv *env, jclass clazz,
        jint sample_rate, jint channels, jint bitrate_kbps) {
    lame_global_flags *g = lame_init();
    if (g == NULL) {
        return 0;
    }
    lame_set_in_samplerate(g, (int) sample_rate);
    lame_set_num_channels(g, (int) channels);
    lame_set_brate(g, (int) bitrate_kbps);
    lame_set_VBR(g, vbr_off);        /* constant bitrate */
    lame_set_quality(g, 2);          /* high quality */
    lame_set_bWriteVbrTag(g, 0);     /* streaming: no Xing/VBR tag seek-back */
    if (channels == 1) {
        lame_set_mode(g, MONO);
    }
    if (lame_init_params(g) < 0) {
        lame_close(g);
        return 0;
    }
    return (jlong) (intptr_t) g;
}

JNIEXPORT jint JNICALL
Java_com_ava_studio_audio_encoding_Mp3Encoder_nativeEncode(
        JNIEnv *env, jclass clazz,
        jlong handle, jshortArray pcm, jint samples_per_channel, jbyteArray out) {
    if (handle == 0 || pcm == NULL || out == NULL) {
        return -1;
    }
    lame_global_flags *g = (lame_global_flags *) (intptr_t) handle;

    jsize pcm_len = (*env)->GetArrayLength(env, pcm);
    if (pcm_len < samples_per_channel * lame_get_num_channels(g)) {
        return -1;
    }
    jshort *pcm_buf = (*env)->GetPrimitiveArrayCritical(env, pcm, NULL);
    jbyte *out_buf = (*env)->GetPrimitiveArrayCritical(env, out, NULL);
    if (pcm_buf == NULL || out_buf == NULL) {
        if (pcm_buf) (*env)->ReleasePrimitiveArrayCritical(env, pcm, pcm_buf, 0);
        if (out_buf) (*env)->ReleasePrimitiveArrayCritical(env, out, out_buf, 0);
        return -1;
    }

    jint written;
    if (lame_get_num_channels(g) == 2) {
        written = lame_encode_buffer_interleaved(
                g, pcm_buf, (int) samples_per_channel,
                (unsigned char *) out_buf, (int) (*env)->GetArrayLength(env, out));
    } else {
        written = lame_encode_buffer(
                g, pcm_buf, NULL, (int) samples_per_channel,
                (unsigned char *) out_buf, (int) (*env)->GetArrayLength(env, out));
    }

    (*env)->ReleasePrimitiveArrayCritical(env, pcm, pcm_buf, 0);
    (*env)->ReleasePrimitiveArrayCritical(env, out, out_buf, 0);
    return written;
}

JNIEXPORT jint JNICALL
Java_com_ava_studio_audio_encoding_Mp3Encoder_nativeFlush(
        JNIEnv *env, jclass clazz, jlong handle, jbyteArray out) {
    if (handle == 0 || out == NULL) {
        return -1;
    }
    lame_global_flags *g = (lame_global_flags *) (intptr_t) handle;
    jbyte *out_buf = (*env)->GetPrimitiveArrayCritical(env, out, NULL);
    if (out_buf == NULL) {
        return -1;
    }
    jint written = lame_encode_flush(
            g, (unsigned char *) out_buf, (int) (*env)->GetArrayLength(env, out));
    (*env)->ReleasePrimitiveArrayCritical(env, out, out_buf, 0);
    return written;
}

JNIEXPORT void JNICALL
Java_com_ava_studio_audio_encoding_Mp3Encoder_nativeClose(
        JNIEnv *env, jclass clazz, jlong handle) {
    if (handle != 0) {
        lame_close((lame_global_flags *) (intptr_t) handle);
    }
}
