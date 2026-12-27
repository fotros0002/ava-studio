package com.ava.studio.feature.transcription

/**
 * JNI facade for the pinned TinyASR C API. Native handles are owned by the caller
 * and must be released in finally blocks.
 */
internal class TinyAsrNative {
    companion object {
        val isAvailable: Boolean = try {
            System.loadLibrary("ava_transcription")
            true
        } catch (_: UnsatisfiedLinkError) {
            false
        } catch (_: SecurityException) {
            false
        }
    }

    external fun loadModels(recognizerPath: String, vadPath: String, threads: Int): Long
    external fun createFile(modelHandle: Long, language: String, beam: Int): Long
    external fun push(fileHandle: Long, samples: FloatArray)
    external fun finish(fileHandle: Long)
    external fun next(fileHandle: Long): String?
    external fun progress(fileHandle: Long): Float
    external fun freeFile(fileHandle: Long)
    external fun freeModels(modelHandle: Long)
}
