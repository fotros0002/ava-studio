/*
 * AVA Studio — JNI bridge to the real OGG/Vorbis encoder core
 * (vendored libogg 1.3.5 + libvorbis 1.3.7, BSD-style licenses).
 * Mirrors the Mp3Encoder JNI contract: init/encode/flush/close with a
 * long native handle and pull-based byte output.
 */
#include <jni.h>
#include <stdint.h>
#include "ogg_encoder_core.h"

JNIEXPORT jlong JNICALL
Java_com_ava_studio_audio_encoding_OggVorbisEncoder_nativeInit(
        JNIEnv *env, jclass clazz,
        jint sample_rate, jint channels, jint bitrate_kbps) {
    AvaOggEncoder *enc = NULL;
    int rc = ava_ogg_encoder_init(&enc, (int) sample_rate, (int) channels,
                                  (int) bitrate_kbps);
    if (rc != AVA_OGG_OK || enc == NULL) {
        return 0;
    }
    return (jlong) (intptr_t) enc;
}

JNIEXPORT jint JNICALL
Java_com_ava_studio_audio_encoding_OggVorbisEncoder_nativeEncode(
        JNIEnv *env, jclass clazz,
        jlong handle, jshortArray pcm, jint samples_per_channel, jbyteArray out) {
    if (handle == 0 || pcm == NULL || out == NULL || samples_per_channel < 0) {
        return -1;
    }
    AvaOggEncoder *enc = (AvaOggEncoder *) (intptr_t) handle;

    jsize out_len = (*env)->GetArrayLength(env, out);
    if (out_len <= 0) {
        return -1;
    }

    jint written;
    if (samples_per_channel == 0) {
        /* nothing to feed; still drain queued bytes */
        jbyte *out_buf = (*env)->GetPrimitiveArrayCritical(env, out, NULL);
        if (out_buf == NULL) return -1;
        written = ava_ogg_encoder_encode(enc, NULL, 0,
                                         (uint8_t *) out_buf, (int) out_len);
        (*env)->ReleasePrimitiveArrayCritical(env, out, out_buf, 0);
        return written;
    }

    jshort *pcm_buf = (*env)->GetPrimitiveArrayCritical(env, pcm, NULL);
    jbyte *out_buf = (*env)->GetPrimitiveArrayCritical(env, out, NULL);
    if (pcm_buf == NULL || out_buf == NULL) {
        if (pcm_buf) (*env)->ReleasePrimitiveArrayCritical(env, pcm, pcm_buf, 0);
        if (out_buf) (*env)->ReleasePrimitiveArrayCritical(env, out, out_buf, 0);
        return -1;
    }

    written = ava_ogg_encoder_encode(enc, (const int16_t *) pcm_buf,
                                     (int) samples_per_channel,
                                     (uint8_t *) out_buf, (int) out_len);

    (*env)->ReleasePrimitiveArrayCritical(env, pcm, pcm_buf, 0);
    (*env)->ReleasePrimitiveArrayCritical(env, out, out_buf, 0);
    return written;
}

JNIEXPORT jint JNICALL
Java_com_ava_studio_audio_encoding_OggVorbisEncoder_nativeFlush(
        JNIEnv *env, jclass clazz, jlong handle, jbyteArray out) {
    if (handle == 0 || out == NULL) {
        return -1;
    }
    AvaOggEncoder *enc = (AvaOggEncoder *) (intptr_t) handle;
    jbyte *out_buf = (*env)->GetPrimitiveArrayCritical(env, out, NULL);
    if (out_buf == NULL) {
        return -1;
    }
    jint written = ava_ogg_encoder_flush(
            enc, (uint8_t *) out_buf, (int) (*env)->GetArrayLength(env, out));
    (*env)->ReleasePrimitiveArrayCritical(env, out, out_buf, 0);
    return written;
}

JNIEXPORT void JNICALL
Java_com_ava_studio_audio_encoding_OggVorbisEncoder_nativeClose(
        JNIEnv *env, jclass clazz, jlong handle) {
    if (handle != 0) {
        ava_ogg_encoder_free((AvaOggEncoder *) (intptr_t) handle);
    }
}
