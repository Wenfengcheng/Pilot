package io.github.rinceyuan.pilot.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.core.net.toUri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun LoginScreen(
    state: MainUiState,
    onStartDeviceLogin: () -> Unit,
    onCancelDeviceLogin: () -> Unit,
    onManualTokenLogin: (String) -> Unit
) {
    val context = LocalContext.current
    var showTokenInput by remember { mutableStateOf(false) }
    val manualTokenState = rememberTextFieldState()
    var copiedNotice by remember(state.deviceCode?.userCode) { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(GhColors.Bg)
            .systemBarsPadding()
            .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
            .imePadding()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                imageVector = Icons.Default.Terminal,
                contentDescription = null,
                tint = GhColors.Primary,
                modifier = Modifier.size(64.dp)
            )
            Spacer(Modifier.height(16.dp))
            Text(
                text = "Pilot",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = GhColors.TextPrimary
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "远程切换与回复电脑上的 GitHub Copilot CLI 会话\n使用 github.com/login/device 认证，无需手机 Enroll",
                style = MaterialTheme.typography.bodyMedium,
                color = GhColors.TextSecondary,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(28.dp))

            val dc = state.deviceCode
            if (dc != null) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = GhColors.Surface),
                    border = BorderStroke(1.dp, GhColors.Border),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = "请在浏览器中输入以下设备验证码",
                            style = MaterialTheme.typography.labelLarge,
                            color = GhColors.TextSecondary
                        )
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = dc.userCode,
                            fontSize = 32.sp,
                            fontWeight = FontWeight.ExtraBold,
                            fontFamily = FontFamily.Monospace,
                            letterSpacing = 4.sp,
                            color = GhColors.Primary
                        )
                        Spacer(Modifier.height(16.dp))

                        Button(
                            onClick = {
                                copyToClipboard(context, dc.userCode)
                                copiedNotice = true
                                val intent = Intent(Intent.ACTION_VIEW, dc.verificationUri.toUri())
                                runCatching { context.startActivity(intent) }
                            },
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(containerColor = GhColors.UserBubble)
                        ) {
                            Icon(Icons.Default.OpenInBrowser, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("复制验证码并打开 github.com/login/device")
                        }

                        Spacer(Modifier.height(8.dp))

                        OutlinedButton(
                            onClick = {
                                copyToClipboard(context, dc.userCode)
                                copiedNotice = true
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(if (copiedNotice) "已复制验证码（也可在电脑浏览器打开授权）" else "仅复制验证码（去电脑浏览器授权）")
                        }

                        Spacer(Modifier.height(16.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = GhColors.Green
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = "正在等待 GitHub 授权确认...",
                                style = MaterialTheme.typography.bodySmall,
                                color = GhColors.TextSecondary
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        TextButton(onClick = onCancelDeviceLogin) {
                            Text("取消", color = GhColors.TextSecondary)
                        }
                    }
                }
            } else {
                Button(
                    onClick = onStartDeviceLogin,
                    enabled = !state.isAuthLoading,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = GhColors.UserBubble)
                ) {
                    if (state.isAuthLoading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                            color = GhColors.TextPrimary
                        )
                    } else {
                        Text(
                            text = "使用 GitHub Device Login 登录",
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = GhColors.TextPrimary
                        )
                    }
                }

                Spacer(Modifier.height(16.dp))

                TextButton(onClick = { showTokenInput = !showTokenInput }) {
                    Icon(Icons.Default.Key, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (showTokenInput) "收起手动 Token 登录" else "备用：手动粘贴 OAuth Token")
                }

                if (showTokenInput) {
                    Spacer(Modifier.height(8.dp))
                    OutlinedSecureTextField(
                        state = manualTokenState,
                        label = { Text("gho_ / ghu_ Token") },
                        textObfuscationMode = TextObfuscationMode.Hidden,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(10.dp))
                    val manualTokenText = manualTokenState.text.toString()
                    OutlinedButton(
                        onClick = { onManualTokenLogin(manualTokenText) },
                        enabled = !state.isAuthLoading && manualTokenText.isNotBlank(),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("使用此 Token 登录")
                    }
                }
            }

            if (!state.authError.isNullOrBlank()) {
                Spacer(Modifier.height(16.dp))
                Card(
                    colors = CardDefaults.cardColors(containerColor = GhColors.Red.copy(alpha = 0.14f)),
                    border = BorderStroke(1.dp, GhColors.Red.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = state.authError,
                        color = GhColors.Red,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }
        }
    }
}

private fun copyToClipboard(context: Context, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText("GitHub Device Code", text))
}
