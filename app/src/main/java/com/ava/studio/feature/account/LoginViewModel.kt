package com.ava.studio.feature.account

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ava.studio.core.network.ApiOutcome
import com.ava.studio.data.repository.ApiAuthRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/** جریان ورود دو مرحله‌ای: شماره موبایل → OTP → نشست (قرارداد AUTH_FLOW). */
@HiltViewModel
class LoginViewModel @Inject constructor(
    private val auth: ApiAuthRepository
) : ViewModel() {

    enum class Step { PHONE, OTP }

    data class LoginUiState(
        val step: Step = Step.PHONE,
        val phone: String = "",
        val code: String = "",
        val challengeId: Int? = null,
        val expiresInSeconds: Int = 0,
        val resendAfterSeconds: Int = 0,
        val loading: Boolean = false,
        val error: String? = null,
        val deviceMessage: String? = null,
        val deviceActivated: Boolean = true,
        val done: Boolean = false
    )

    private val _state = MutableStateFlow(LoginUiState())
    val state: StateFlow<LoginUiState> = _state.asStateFlow()

    private var countdownJob: Job? = null

    fun updatePhone(value: String) {
        _state.value = _state.value.copy(phone = value.filter { it.isDigit() }.take(11), error = null)
    }

    fun updateCode(value: String) {
        _state.value = _state.value.copy(code = value.filter { it.isDigit() }.take(6), error = null)
    }

    /** اعتبارسنجی محلی اول — همان قاعدهٔ Validator سرور. */
    fun phoneValid(): Boolean = _state.value.phone.length == 11 && _state.value.phone.startsWith("09")

    fun requestOtp() {
        if (!phoneValid() || _state.value.loading) return
        _state.value = _state.value.copy(loading = true, error = null)
        viewModelScope.launch {
            when (val res = auth.requestOtp(_state.value.phone)) {
                is ApiOutcome.Success -> {
                    _state.value = _state.value.copy(
                        step = Step.OTP,
                        challengeId = res.data.challengeId,
                        expiresInSeconds = res.data.expiresIn,
                        resendAfterSeconds = res.data.resendAfter,
                        loading = false
                    )
                    startResendCountdown()
                }
                is ApiOutcome.Failure -> _state.value = _state.value.copy(
                    loading = false,
                    error = friendly(res.error.message, res.error.code)
                )
                is ApiOutcome.NoNetwork -> _state.value = _state.value.copy(
                    loading = false,
                    error = "اتصال به سرور برقرار نشد؛ اینترنت را بررسی کنید."
                )
                is ApiOutcome.BadResponse -> _state.value = _state.value.copy(
                    loading = false,
                    error = "پاسخ سرور نامعتبر بود."
                )
            }
        }
    }

    fun verify() {
        val s = _state.value
        val challengeId = s.challengeId ?: return
        if (s.code.length != 6 || s.loading) return
        _state.value = s.copy(loading = true, error = null)
        viewModelScope.launch {
            when (val res = auth.verifyOtp(s.phone, challengeId, s.code)) {
                is ApiOutcome.Success -> {
                    _state.value = _state.value.copy(
                        loading = false,
                        done = true,
                        deviceActivated = res.data.deviceActivated,
                        deviceMessage = res.data.deviceMessage
                            ?: if (!res.data.deviceActivated) "دستگاه دوم ثبت شد ولی فعال نشد؛ برای مصرف، ابتدا دستگاه فعلی را غیرفعال کنید." else null
                    )
                }
                is ApiOutcome.Failure -> _state.value = _state.value.copy(
                    loading = false,
                    error = friendly(res.error.message, res.error.code)
                )
                is ApiOutcome.NoNetwork -> _state.value = _state.value.copy(
                    loading = false,
                    error = "اتصال به سرور برقرار نشد؛ اینترنت را بررسی کنید."
                )
                is ApiOutcome.BadResponse -> _state.value = _state.value.copy(
                    loading = false,
                    error = "پاسخ سرور نامعتبر بود."
                )
            }
        }
    }

    fun clearError() {
        _state.value = _state.value.copy(error = null)
    }

    private fun startResendCountdown() {
        countdownJob?.cancel()
        countdownJob = viewModelScope.launch {
            while (_state.value.resendAfterSeconds > 0) {
                delay(1000)
                _state.value = _state.value.copy(resendAfterSeconds = _state.value.resendAfterSeconds - 1)
            }
        }
    }

    private fun friendly(message: String, code: String?): String = when (code) {
        "OTP_INVALID", "OTP_EXPIRED", "OTP_MAX_ATTEMPTS" -> "کد نادرست یا منقضی است؛ کد جدید بگیرید."
        "OTP_RATE_LIMITED" -> "درخواست کد زیاد بود؛ کمی صبر کنید."
        "ACCOUNT_BLOCKED" -> "حساب شما مسدود است."
        "REGISTRATION_CLOSED" -> "ثبت‌نام موقتاً بسته است."
        else -> message
    }
}
