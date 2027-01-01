package com.ava.studio.feature.account

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ava.studio.core.network.ApiConfig
import com.ava.studio.core.network.ApiOutcome
import com.ava.studio.core.security.SessionManager
import com.ava.studio.core.security.SessionState
import com.ava.studio.data.billing.TranscriptionBillingManager
import com.ava.studio.data.local.OfflineLeaseStore
import com.ava.studio.data.local.OfflineState
import com.ava.studio.data.local.PendingJobsStore
import com.ava.studio.data.repository.ApiAccountRepository
import com.ava.studio.data.repository.ApiAuthRepository
import com.ava.studio.data.repository.ApiPaymentRepository
import com.ava.studio.data.remote.ApiService
import com.ava.studio.data.remote.dto.DeviceDto
import com.ava.studio.data.remote.dto.EntitlementsResponse
import com.ava.studio.data.remote.dto.PlanDto
import com.ava.studio.data.remote.dto.ProductDto
import com.ava.studio.data.remote.dto.TransactionPage
import com.ava.studio.data.remote.dto.WalletDto
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/** UI حساب: همه‌چیز از سرور واقعی — اپ هیچ محاسبهٔ تجاری انجام نمی‌دهد. */
@HiltViewModel
class AccountViewModel @Inject constructor(
    private val account: ApiAccountRepository,
    private val payment: ApiPaymentRepository,
    private val auth: ApiAuthRepository,
    private val session: SessionManager,
    private val billing: TranscriptionBillingManager,
    private val pendingJobs: PendingJobsStore,
    private val offlineStore: OfflineLeaseStore,
    private val apiConfig: ApiConfig
) : ViewModel() {

    sealed interface UiState {
        data object Loading : UiState
        data object NotLoggedIn : UiState
        data class Error(val message: String) : UiState
        data class Ready(
            val entitlements: EntitlementsResponse,
            val wallet: WalletDto,
            val transactions: TransactionPage,
            val devices: List<DeviceDto>,
            val offline: OfflineState,
            val plans: List<PlanDto>,
            val products: List<ProductDto>,
            val pendingJobs: Int,
            val baseUrl: String
        ) : UiState
    }

    data class Toast(val message: String)

    private val _state = MutableStateFlow<UiState>(UiState.Loading)
    val state: StateFlow<UiState> = _state.asStateFlow()

    private val _toast = MutableStateFlow<Toast?>(null)
    val toast: StateFlow<Toast?> = _toast.asStateFlow()

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    init {
        viewModelScope.launch {
            if (session.state.value is SessionState.Loading) session.initSession()
            refresh()
        }
    }

    fun refresh() {
        viewModelScope.launch {
            if (session.state.value !is SessionState.LoggedIn) {
                _state.value = UiState.NotLoggedIn
                return@launch
            }
            _state.value = UiState.Loading
            when (val ent = account.entitlements()) {
                is ApiOutcome.Failure ->
                    if (ent.error.http == 401) _state.value = UiState.NotLoggedIn
                    else _state.value = UiState.Error(ent.error.message)
                is ApiOutcome.NoNetwork ->
                    _state.value = UiState.Error("اتصال به سرور برقرار نشد؛ دوباره تلاش کنید.")
                is ApiOutcome.BadResponse ->
                    _state.value = UiState.Error("پاسخ سرور نامعتبر بود؛ دوباره تلاش کنید.")
                is ApiOutcome.Success -> {
                    val wallet = (account.wallet() as? ApiOutcome.Success)?.data ?: WalletDto()
                    val tx = (account.transactions(1, 20) as? ApiOutcome.Success)?.data
                        ?: TransactionPage()
                    val devices = (account.devices() as? ApiOutcome.Success)?.data ?: emptyList()
                    val plans = (account.plans() as? ApiOutcome.Success)?.data ?: emptyList()
                    val products = (account.products() as? ApiOutcome.Success)?.data ?: emptyList()
                    _state.value = UiState.Ready(
                        entitlements = ent.data,
                        wallet = wallet,
                        transactions = tx,
                        devices = devices,
                        offline = offlineStore.state.value,
                        plans = plans,
                        products = products,
                        pendingJobs = pendingJobs.activeJobs().size,
                        baseUrl = apiConfig.baseUrl
                    )
                }
            }
        }
    }

    fun logout() {
        viewModelScope.launch {
            _busy.value = true
            auth.logout()
            _busy.value = false
            _state.value = UiState.NotLoggedIn
            _toast.value = Toast("از حساب خارج شدید.")
        }
    }

    /** صدور/تمدید مجوز آفلاین + تأیید امضای Ed25519 سمت اپ. */
    fun renewLease() {
        viewModelScope.launch {
            _busy.value = true
            val ok = billing.renewLease()
            _busy.value = false
            _toast.value = if (ok) Toast("مجوز آفلاین صادر و امضای آن تأیید شد.")
            else Toast("صدور مجوز آفلاین ناموفق بود؛ اتصال و دستگاه فعال را بررسی کنید.")
            refresh()
        }
    }

    /** ارسال دستی صف آفلاین + تکرار عملیات مالی مانده (همان کلید idempotent). */
    fun syncNow() {
        viewModelScope.launch {
            _busy.value = true
            runCatching { billing.recoverPending() }
            val (accepted, rejected) = runCatching { billing.syncOfflineEvents() }.getOrDefault(0 to 0)
            _busy.value = false
            _toast.value = when {
                accepted == 0 && rejected == 0 -> Toast("صفی برای ارسال نبود یا اتصال برقرار نشد.")
                rejected == 0 -> Toast("$accepted رویداد آفلاین با موفقیت ثبت شد.")
                else -> Toast("$accepted رویداد ثبت و $rejected رویداد رد شد.")
            }
            refresh()
        }
    }

    /**
     * خرید — قرارداد واقعی: سفارش → تأیید رسید کافه‌بازار سمت سرور.
     * در این ساخت توسعه، رسید با «تست‌توکن Mock» شبیه‌سازی می‌شود (فقط وقتی
     * سرور در حالت mock باشد جواب می‌دهد)؛ جای SDK واقعی کافه‌بازار مستند است.
     */
    fun purchaseMock(productCode: String) {
        viewModelScope.launch {
            _busy.value = true
            val idem = "order:" + ApiService.newUuid()
            when (val order = payment.createOrder(productCode, idem)) {
                is ApiOutcome.Success -> {
                    val purchaseToken = "mock-" + ApiService.newUuid()
                    when (val verify = payment.verifyBazaar(
                        orderNo = order.data.orderNo,
                        sku = order.data.product?.sku ?: productCode,
                        purchaseToken = purchaseToken,
                        packageName = "ir.ava.studio",
                        idempotencyKey = "verify:$purchaseToken"
                    )) {
                        is ApiOutcome.Success -> _toast.value =
                            if (verify.data.credited) Toast("پرداخت تأیید شد و اعتبار اضافه شد.")
                            else Toast("پرداخت تأیید نشد (وضعیت: ${verify.data.status}).")
                        is ApiOutcome.Failure -> _toast.value = Toast(verify.error.message)
                        is ApiOutcome.NoNetwork -> _toast.value = Toast("اتصال برقرار نشد؛ رسید بعداً تأیید می‌شود.")
                        is ApiOutcome.BadResponse -> _toast.value = Toast("پاسخ سرور نامعتبر بود.")
                    }
                }
                is ApiOutcome.Failure -> _toast.value = Toast(order.error.message)
                is ApiOutcome.NoNetwork -> _toast.value = Toast("اتصال برقرار نشد.")
                is ApiOutcome.BadResponse -> _toast.value = Toast("پاسخ سرور نامعتبر بود.")
            }
            _busy.value = false
            refresh()
        }
    }

    fun setBaseUrl(url: String) {
        viewModelScope.launch {
            runCatching { apiConfig.setBaseUrl(url) }
            _toast.value = Toast("آدرس سرور ذخیره شد.")
            refresh()
        }
    }

    fun clearToast() {
        _toast.value = null
    }
}
