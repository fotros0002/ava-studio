#include <jni.h>
#include <cstdint>
#include <string>
#include <vector>
#include <android/log.h>
#include "tinyasr.h"

#define LOG_TAG "AVA-TinyASR"
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

extern "C" {

JNIEXPORT jlong JNICALL
Java_com_ava_studio_feature_transcription_TinyAsrNative_loadModels(
    JNIEnv *env, jobject, jstring recognizerPath, jstring vadPath, jint threads) {
    const char *asr = env->GetStringUTFChars(recognizerPath, nullptr);
    const char *vad = env->GetStringUTFChars(vadPath, nullptr);
    char error[512] = {0};
    tinyasr_models *models = tinyasr_load_file(asr, vad, error, sizeof(error));
    env->ReleaseStringUTFChars(recognizerPath, asr);
    env->ReleaseStringUTFChars(vadPath, vad);
    if (!models) {
        LOGE("tinyasr_load_file: %s", error);
        return 0;
    }
    tinyasr_set_threads(models, static_cast<uint32_t>(threads > 0 ? threads : 1));
    return reinterpret_cast<jlong>(models);
}

JNIEXPORT jlong JNICALL
Java_com_ava_studio_feature_transcription_TinyAsrNative_createFile(
    JNIEnv *env, jobject, jlong modelHandle, jstring language, jint beam) {
    auto *models = reinterpret_cast<tinyasr_models *>(modelHandle);
    const char *lang = env->GetStringUTFChars(language, nullptr);
    char error[512] = {0};
    tinyasr_file *file = tinyasr_file_new(models, lang, static_cast<uint32_t>(beam), error, sizeof(error));
    env->ReleaseStringUTFChars(language, lang);
    if (!file) LOGE("tinyasr_file_new: %s", error);
    return reinterpret_cast<jlong>(file);
}

JNIEXPORT void JNICALL
Java_com_ava_studio_feature_transcription_TinyAsrNative_push(
    JNIEnv *env, jobject, jlong fileHandle, jfloatArray samples) {
    auto *file = reinterpret_cast<tinyasr_file *>(fileHandle);
    if (!file || !samples) return;
    const jsize length = env->GetArrayLength(samples);
    jfloat *data = env->GetFloatArrayElements(samples, nullptr);
    if (data) {
        tinyasr_file_push(file, data, static_cast<size_t>(length));
        env->ReleaseFloatArrayElements(samples, data, JNI_ABORT);
    }
}

JNIEXPORT void JNICALL
Java_com_ava_studio_feature_transcription_TinyAsrNative_finish(
    JNIEnv *, jobject, jlong fileHandle) {
    tinyasr_file_finish(reinterpret_cast<tinyasr_file *>(fileHandle));
}

JNIEXPORT jstring JNICALL
Java_com_ava_studio_feature_transcription_TinyAsrNative_next(
    JNIEnv *env, jobject, jlong fileHandle) {
    const char *json = tinyasr_file_next(reinterpret_cast<tinyasr_file *>(fileHandle));
    return json ? env->NewStringUTF(json) : nullptr;
}

JNIEXPORT jfloat JNICALL
Java_com_ava_studio_feature_transcription_TinyAsrNative_progress(
    JNIEnv *, jobject, jlong fileHandle) {
    return tinyasr_file_progress(reinterpret_cast<tinyasr_file *>(fileHandle));
}

JNIEXPORT jlong JNICALL
Java_com_ava_studio_feature_transcription_TinyAsrNative_createSession(
    JNIEnv *env, jobject, jlong modelHandle, jstring language, jint beam, jint lowCpu) {
    auto *models = reinterpret_cast<tinyasr_models *>(modelHandle);
    const char *lang = env->GetStringUTFChars(language, nullptr);
    char error[512] = {0};
    // clock = NULL: re-decode time is estimated internally; beam 0 means default.
    tinyasr_session *session = tinyasr_session_new(
        models, lang, nullptr,
        static_cast<uint32_t>(beam), lowCpu != 0 ? 1 : 0, error, sizeof(error));
    env->ReleaseStringUTFChars(language, lang);
    if (!session) LOGE("tinyasr_session_new: %s", error);
    return reinterpret_cast<jlong>(session);
}

JNIEXPORT jstring JNICALL
Java_com_ava_studio_feature_transcription_TinyAsrNative_pushSession(
    JNIEnv *env, jobject, jlong sessionHandle, jfloatArray samples) {
    auto *session = reinterpret_cast<tinyasr_session *>(sessionHandle);
    if (!session || !samples) return nullptr;
    const jsize length = env->GetArrayLength(samples);
    jfloat *data = env->GetFloatArrayElements(samples, nullptr);
    if (!data) return nullptr;
    const char *events = tinyasr_session_push(session, data, static_cast<size_t>(length));
    jstring result = events ? env->NewStringUTF(events) : nullptr;
    env->ReleaseFloatArrayElements(samples, data, JNI_ABORT);
    return result;
}

JNIEXPORT jstring JNICALL
Java_com_ava_studio_feature_transcription_TinyAsrNative_finishSession(
    JNIEnv *env, jobject, jlong sessionHandle) {
    auto *session = reinterpret_cast<tinyasr_session *>(sessionHandle);
    if (!session) return nullptr;
    const char *events = tinyasr_session_finish(session);
    return events ? env->NewStringUTF(events) : nullptr;
}

JNIEXPORT void JNICALL
Java_com_ava_studio_feature_transcription_TinyAsrNative_freeSession(
    JNIEnv *, jobject, jlong sessionHandle) {
    tinyasr_session_free(reinterpret_cast<tinyasr_session *>(sessionHandle));
}

JNIEXPORT void JNICALL
Java_com_ava_studio_feature_transcription_TinyAsrNative_freeFile(
    JNIEnv *, jobject, jlong fileHandle) {
    tinyasr_file_free(reinterpret_cast<tinyasr_file *>(fileHandle));
}

JNIEXPORT void JNICALL
Java_com_ava_studio_feature_transcription_TinyAsrNative_freeModels(
    JNIEnv *, jobject, jlong modelHandle) {
    tinyasr_free(reinterpret_cast<tinyasr_models *>(modelHandle));
}

}
