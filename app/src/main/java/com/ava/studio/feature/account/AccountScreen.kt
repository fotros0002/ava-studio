package com.ava.studio.feature.account

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.ava.studio.core.designsystem.InfoRow
import com.ava.studio.core.designsystem.PanelCard
import com.ava.studio.core.designsystem.SectionHeader
import com.ava.studio.core.designsystem.avaColors
import com.ava.studio.feature.account.AccountViewModel.UiState

/**
 * صفحهٔ حساب — لایسنس/اشتراک/کیف/دستگاه/آفلاین/پرداخت با وضعیت‌های کامل
 * Loading/Empty/Error/Retry (مأموریت §11). همهٔ اعداد از سرور واقعی می‌آیند.
 */
@Composable
fun AccountScreen(
    onBack: () -> Unit,
    onGoLogin: () -> Unit,
    viewModel: AccountViewModel = hiltViewModel()
) {
    val colors = avaColors()
    val state by viewModel.state.collectAsState()
    val toast by viewModel.toast.collectAsState()
    val busy by viewModel.busy.collectAsState()

    LaunchedEffect(toast) {
        toast?.let {
            kotlinx.coroutines.delay(2500)
            viewModel.clearToast()
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.Rounded.ArrowBack, contentDescription = "بازگشت", tint = colors.text)
            }
            Text("حساب کاربری", style = MaterialTheme.typography.headlineSmall, color = colors.text)
        }

        when (val s = state) {
            UiState.Loading -> Column(
                Modifier.fillMaxWidth().padding(vertical = 48.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) { CircularProgressIndicator(color = colors.cyan) }

            UiState.NotLoggedIn -> PanelCard {
                SectionHeader("وارد حساب نشده‌اید")
                Text(
                    "ضبط و پخش کاملاً رایگان و آفلاین است؛ برای تبدیل صوت به متن وارد شوید.",
                    style = MaterialTheme.typography.bodyMedium, color = colors.muted
                )
                Spacer(Modifier.height(12.dp))
                Button(
                    onClick = onGoLogin,
                    colors = ButtonDefaults.buttonColors(containerColor = colors.blue, contentColor = Color.White),
                    modifier = Modifier.fillMaxWidth()
                ) { Text("ورود / ثبت‌نام") }
            }

            is UiState.Error -> PanelCard {
                SectionHeader("خطا در دریافت اطلاعات")
                Text(s.message, color = colors.red, style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(12.dp))
                Button(
                    onClick = viewModel::refresh,
                    colors = ButtonDefaults.buttonColors(containerColor = colors.blue, contentColor = Color.White),
                    modifier = Modifier.fillMaxWidth()
                ) { Text("تلاش دوباره") }
            }

            is UiState.Ready -> AccountReady(
                s = s,
                busy = busy,
                viewModel = viewModel
            )
        }

        toast?.let {
            PanelCard {
                Text(it.message, color = colors.cyan, style = MaterialTheme.typography.bodyMedium)
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun AccountReady(
    s: UiState.Ready,
    busy: Boolean,
    viewModel: AccountViewModel
) {
    val colors = avaColors()
    val ent = s.entitlements

    // ── پروفایل + لایسنس ──
    PanelCard {
        SectionHeader("حساب")
        InfoRow("موبایل", ent.account?.phone ?: "—")
        InfoRow("وضعیت", statusLabel(ent.account?.status))
        InfoRow("لایسنس", if (ent.license?.valid == true) "معتبر" else (ent.license?.status ?: "ندارد"))
        if (s.pendingJobs > 0) {
            InfoRow("عملیات مالی در صف", "${s.pendingJobs} مورد (خودکار پس از اتصال)")
        }
    }

    // ── اشتراک ──
    PanelCard {
        SectionHeader("اشتراک")
        val sub = ent.subscription
        if (sub == null) Text("اشتراک فعالی ندارید.", style = MaterialTheme.typography.bodyMedium, color = colors.muted)
        else {
            InfoRow("پلن", sub.planTitle ?: sub.type ?: "—")
            InfoRow("وضعیت", statusLabel(sub.status))
            InfoRow("دوره", "${sub.periodStart ?: "?"} تا ${sub.periodEnd ?: "?"}")
            InfoRow("سهمیه", "${sub.remainingMinutes ?: 0} از ${sub.quotaMinutes ?: 0} دقیقه باقی‌مانده")
        }
    }

    // ── کیف اعتبار ──
    PanelCard {
        SectionHeader("کیف اعتبار")
        InfoRow("هدیه", "${s.wallet.gift?.unitsRemaining ?: 0} از ${s.wallet.gift?.unitsTotal ?: 0} تبدیل")
        InfoRow("خریدنی", "${s.wallet.purchased?.available ?: 0} دقیقه در دسترس")
        InfoRow("مجموع دقیقه", "${s.wallet.total?.minutesAvailable ?: 0}")
        InfoRow("تبدیل‌های رایگان", "${s.wallet.total?.freeConversions ?: 0}")
    }

    // ── پلن‌ها و محصولات (خرید) ──
    if (s.plans.isNotEmpty() || s.products.isNotEmpty()) {
        PanelCard {
            SectionHeader("پلن‌ها و بسته‌ها")
            s.plans.forEach { plan ->
                Text(
                    "${plan.title} — ${plan.quotaMinutes} دقیقه / ${plan.periodDays} روز — ${plan.priceIrt} ریال",
                    style = MaterialTheme.typography.bodyMedium, color = colors.muted
                )
            }
            s.products.forEach { product ->
                HorizontalDivider(Modifier.padding(vertical = 8.dp), color = colors.panel2)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(product.title, style = MaterialTheme.typography.bodyMedium, color = colors.text)
                        Text(
                            "${product.priceIrt ?: 0} ریال — sku: ${product.sku ?: product.code}",
                            style = MaterialTheme.typography.bodySmall, color = colors.muted
                        )
                    }
                    OutlinedButton(onClick = { viewModel.purchaseMock(product.code) }, enabled = !busy) {
                        Text("خرید (تست)")
                    }
                }
            }
            Text(
                "خرید در این ساخت توسعه با توکن Mock سرور شبیه‌سازی می‌شود؛ در انتشار نهایی SDK کافه‌بازار جایش را می‌گیرد.",
                style = MaterialTheme.typography.bodySmall, color = colors.muted
            )
        }
    }

    // ── حالت آفلاین ──
    PanelCard {
        SectionHeader("حالت آفلاین")
        val lease = s.offline.lease
        if (lease == null) {
            Text("مجوز آفلاینی ذخیره نشده است.", style = MaterialTheme.typography.bodyMedium, color = colors.muted)
        } else {
            InfoRow("Lease", lease.leaseUuid.take(8) + "…")
            InfoRow("سقف آفلاین", "${lease.quotaMinutes} دقیقه")
            InfoRow("انقضا", lease.expiresAt)
            InfoRow("در صف ارسال", "${s.offline.events.size} رویداد (${s.offline.queuedSeconds / 60} دقیقه)")
            InfoRow("امضا", if (s.offline.signatureVerified) "تأییدشده (Ed25519)" else "نامعتبر")
        }
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = viewModel::renewLease,
                enabled = !busy,
                colors = ButtonDefaults.buttonColors(containerColor = colors.blue, contentColor = Color.White),
                modifier = Modifier.weight(1f)
            ) { Text("صدور/تمدید مجوز") }
            OutlinedButton(onClick = viewModel::syncNow, enabled = !busy, modifier = Modifier.weight(1f)) {
                Text("همگام‌سازی")
            }
        }
    }

    // ── دستگاه‌ها ──
    PanelCard {
        SectionHeader("دستگاه‌ها")
        if (s.devices.isEmpty()) {
            Text("دستگاهی ثبت نشده است.", style = MaterialTheme.typography.bodyMedium, color = colors.muted)
        } else {
            s.devices.forEach { device ->
                InfoRow(
                    (device.name ?: "دستگاه") + if (device.isCurrent == true) " (این دستگاه)" else "",
                    statusLabel(device.status)
                )
            }
            Text(
                "هر حساب فقط یک دستگاه فعال دارد؛ برای تعویض، دستگاه فعلی باید غیرفعال شود.",
                style = MaterialTheme.typography.bodySmall, color = colors.muted
            )
        }
    }

    // ── تراکنش‌ها ──
    PanelCard {
        SectionHeader("تراکنش‌های کیف")
        val txs = s.transactions.data
        if (txs.isEmpty()) {
            Text("تراکنشی ثبت نشده است.", style = MaterialTheme.typography.bodyMedium, color = colors.muted)
        } else {
            txs.take(5).forEach { tx ->
                InfoRow(
                    tx.note ?: tx.txnType,
                    (if (tx.direction == "credit") "+" else "-") + "${tx.amount} ${tx.unit}"
                )
            }
            if (s.transactions.meta != null) {
                Text("مجموع: ${s.transactions.meta?.total} مورد", style = MaterialTheme.typography.bodySmall, color = colors.muted)
            }
        }
    }

    // ── سرور (تنظیم پیشرفته) ──
    var serverUrl by remember { mutableStateOf(s.baseUrl) }
    PanelCard {
        SectionHeader("آدرس سرور")
        OutlinedTextField(
            value = serverUrl,
            onValueChange = { serverUrl = it },
            label = { Text("Base URL") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))
        Button(
            onClick = { viewModel.setBaseUrl(serverUrl) },
            enabled = !busy && serverUrl.isNotBlank(),
            colors = ButtonDefaults.buttonColors(containerColor = colors.blue, contentColor = Color.White),
            modifier = Modifier.fillMaxWidth()
        ) { Text("ذخیره آدرس سرور") }
    }

    // ── خروج ──
    Button(
        onClick = viewModel::logout,
        enabled = !busy,
        colors = ButtonDefaults.buttonColors(containerColor = colors.red, contentColor = Color.White),
        modifier = Modifier.fillMaxWidth()
    ) { Text("خروج از حساب") }
}

private fun statusLabel(status: String?): String = when (status) {
    "active" -> "فعال"
    "blocked" -> "مسدود"
    "expired" -> "منقضی"
    "paid" -> "پرداخت‌شده"
    "pending" -> "در انتظار"
    null -> "—"
    else -> status
}
