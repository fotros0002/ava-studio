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
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.ava.studio.core.designsystem.PanelCard
import com.ava.studio.core.designsystem.SectionHeader
import com.ava.studio.core.designsystem.avaColors

/**
 * صفحهٔ ورود (OTP) — فارسی/RTL؛ فقط برای تبدیل صوت به متن لازم است.
 * ضبط/آرشیو/پخش بدون ورود و آفلاین کار می‌کنند.
 */
@Composable
fun LoginScreen(
    onBack: () -> Unit,
    onLoggedIn: () -> Unit,
    viewModel: LoginViewModel = hiltViewModel()
) {
    val colors = avaColors()
    val state by viewModel.state.collectAsState()

    // موفقیت → بازگشت به صفحهٔ حساب (نشست ذخیره شده است)
    if (state.done) {
        Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.Center) {
            PanelCard {
                SectionHeader("ورود انجام شد")
                Text(
                    state.deviceMessage ?: "خوش آمدید! حالا می‌توانید تبدیل صوت به متن را استفاده کنید.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.muted
                )
                Spacer(Modifier.height(12.dp))
                Button(
                    onClick = onLoggedIn,
                    colors = ButtonDefaults.buttonColors(containerColor = colors.blue, contentColor = Color.White),
                    modifier = Modifier.fillMaxWidth()
                ) { Text("ادامه") }
            }
        }
        return
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.Rounded.ArrowBack, contentDescription = "بازگشت", tint = colors.text)
            }
            Text(
                if (state.step == LoginViewModel.Step.PHONE) "ورود به حساب" else "تأیید کد پیامکی",
                style = MaterialTheme.typography.headlineSmall,
                color = colors.text
            )
        }

        if (state.step == LoginViewModel.Step.PHONE) {
            PanelCard {
                SectionHeader("شماره موبایل")
                Text(
                    "کد تأیید ۶ رقمی برای شما پیامک می‌شود.",
                    style = MaterialTheme.typography.bodyMedium, color = colors.muted
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = state.phone,
                    onValueChange = viewModel::updatePhone,
                    label = { Text("مثل: 09123456789") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    singleLine = true,
                    isError = state.phone.isNotEmpty() && !viewModel.phoneValid(),
                    modifier = Modifier.fillMaxWidth()
                )
                if (state.phone.isNotEmpty() && !viewModel.phoneValid()) {
                    Text("شماره باید ۱۱ رقم و با 09 شروع شود.", color = colors.red, style = MaterialTheme.typography.bodySmall)
                }
                Spacer(Modifier.height(12.dp))
                Button(
                    onClick = viewModel::requestOtp,
                    enabled = viewModel.phoneValid() && !state.loading,
                    colors = ButtonDefaults.buttonColors(containerColor = colors.blue, contentColor = Color.White),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (state.loading) {
                        CircularProgressIndicator(Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp)
                        Spacer(Modifier.size(8.dp))
                    }
                    Text("دریافت کد")
                }
            }
        } else {
            PanelCard {
                SectionHeader("کد تأیید")
                Text(
                    "کد ۶ رقمی ارسال‌شده به ${state.phone} را وارد کنید.",
                    style = MaterialTheme.typography.bodyMedium, color = colors.muted
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = state.code,
                    onValueChange = viewModel::updateCode,
                    label = { Text("کد تأیید") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(12.dp))
                Button(
                    onClick = viewModel::verify,
                    enabled = state.code.length == 6 && !state.loading,
                    colors = ButtonDefaults.buttonColors(containerColor = colors.blue, contentColor = Color.White),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (state.loading) {
                        CircularProgressIndicator(Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp)
                        Spacer(Modifier.size(8.dp))
                    }
                    Text("ورود")
                }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = viewModel::requestOtp,
                    enabled = state.resendAfterSeconds == 0 && !state.loading,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        if (state.resendAfterSeconds > 0)
                            "ارسال دوباره کد (${state.resendAfterSeconds} ثانیه)" else "ارسال دوباره کد"
                    )
                }
            }
        }

        state.error?.let { message ->
            PanelCard {
                Text(message, color = colors.red, style = MaterialTheme.typography.bodyMedium)
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}
