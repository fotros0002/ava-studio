package com.ava.studio.core.common

import androidx.media3.common.PlaybackException

/**
 * Maps Media3/ExoPlayer playback errors to clear, customer-friendly Persian
 * messages. The mapping is honest: it says what happened, reassures the user
 * that nothing was lost, and names the possible next action.
 */
object PlaybackErrorMapper {

    fun messageFor(error: PlaybackException): String {
        val code = error.errorCode
        return when (code) {
            PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND ->
                "فایل صوتی پیدا نشد. ممکن است فایل جابه‌جا یا حذف شده باشد؛ فایل‌های شما در آرشیو حفظ شده‌اند."
            PlaybackException.ERROR_CODE_IO_NO_PERMISSION,
            PlaybackException.ERROR_CODE_IO_UNSPECIFIED ->
                "دسترسی خواندن فایل ممکن نشد. یک بار دیگر تلاش کنید."
            PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ->
                "پخش این فایل به شبکه نیاز دارد که در دسترس نیست؛ فایل‌های داخل آرشیو آفلاین پخش می‌شوند."
            PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
            PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED,
            PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED ->
                "این فرمت صوتی روی دستگاه قابل پخش نیست؛ فایل را با فرمت دیگری امتحان کنید."
            PlaybackException.ERROR_CODE_TIMEOUT ->
                "آماده‌سازی پخش بیش از حد طول کشید. یک بار دیگر تلاش کنید."
            else ->
                "در پخش این فایل مشکلی پیش آمد. صدای شما آسیب ندیده است؛ می‌توانید دوباره تلاش کنید."
        }
    }
}
