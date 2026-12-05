package com.example.ui

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.crypto.GhostCryptoVault
import com.example.crypto.MonoVaultEngine
import com.example.security.ZverPrefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun BoxScope.GhostVaultSetupCard(
    context: Context,
    scope: CoroutineScope,
    state: GhostVaultUiState
) {
    Column(
        modifier = Modifier
            .fillMaxWidth(0.94f)
            .align(Alignment.Center)
            .background(VaultTheme.Surface, RoundedCornerShape(14.dp))
            .border(1.dp, VaultTheme.Green.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
            .padding(18.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(Icons.Default.Shield, contentDescription = "Настройка сейфа", tint = VaultTheme.Green, modifier = Modifier.size(34.dp))
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = when (state.setupStep) {
                1 -> "ШАГ 1/3: ОСНОВНОЙ ПИН СЕЙФА"
                2 -> "ШАГ 2/3: ЛОЖНЫЙ ПИН (ПРИКРЫТИЕ)"
                else -> "ШАГ 3/3: ТРЕВОЖНЫЙ ПИН (СБРОС)"
            },
            color = if (state.setupStep == 3) VaultTheme.Amber else VaultTheme.Green,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            fontSize = 13.sp,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = when (state.setupStep) {
                1 -> "Усиленный ключ защиты (PBKDF2-SHA256) от основного боевого сейфа"
                2 -> "При вводе открывает пустой/безопасный раздел для прикрытия"
                else -> "Тихо уничтожает ОСНОВНОЙ сейф и открывает ЛОЖНЫЙ при досмотре"
            },
            color = VaultTheme.Muted,
            fontFamily = FontFamily.Monospace,
            fontSize = 10.sp,
            textAlign = TextAlign.Center
        )

        Spacer(modifier = Modifier.height(14.dp))
        PinDotsRow(count = state.enteredPinChars.size, max = 6)
        Spacer(modifier = Modifier.height(14.dp))

        if (state.isPinBusy) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(bottom = 10.dp)
            ) {
                CircularProgressIndicator(color = VaultTheme.Green, modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                Text("ГЕНЕРАЦИЯ КЛЮЧЕЙ ЗАЩИТЫ...", color = VaultTheme.Green, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
            }
        }

        SecureKeypad(
            scrambleDigits = false,
            enabled = !state.isPinBusy,
            onKeyPressed = { char ->
                if (state.enteredPinChars.size < 6) state.enteredPinChars += char
            },
            onClear = {
                state.enteredPinChars.fill('0')
                state.enteredPinChars = charArrayOf()
            },
            onConfirm = {
                if (!state.isPinBusy && state.enteredPinChars.size >= 4) {
                    when (state.setupStep) {
                        1 -> {
                            state.setupMainPin = state.enteredPinChars.clone()
                            state.enteredPinChars.fill('0')
                            state.enteredPinChars = charArrayOf()
                            state.setupStep = 2
                        }
                        2 -> {
                            state.setupDecoyPin = state.enteredPinChars.clone()
                            state.enteredPinChars.fill('0')
                            state.enteredPinChars = charArrayOf()
                            state.setupStep = 3
                        }
                        else -> {
                            state.finishSetupWith(context, scope, state.enteredPinChars.clone())
                        }
                    }
                }
            }
        )

        if (state.setupStep >= 2) {
            Spacer(modifier = Modifier.height(8.dp))
            TextButton(
                enabled = !state.isPinBusy,
                onClick = {
                    state.enteredPinChars.fill('0')
                    state.enteredPinChars = charArrayOf()
                    if (state.setupStep == 2) {
                        state.setupDecoyPin = null
                        state.setupStep = 3
                    } else {
                        state.finishSetupWith(context, scope, null)
                    }
                }
            ) {
                Text(
                    text = if (state.setupStep == 2) "ПРОПУСТИТЬ ЛОЖНЫЙ ПИН" else "ПРОПУСТИТЬ ТРЕВОЖНЫЙ ПИН",
                    color = VaultTheme.Green,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp
                )
            }
        }
    }
}

@Composable
internal fun BoxScope.GhostVaultUnlockCard(
    context: Context,
    scope: CoroutineScope,
    state: GhostVaultUiState,
    scrambleEnabled: Boolean,
    onDismiss: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth(0.94f)
            .align(Alignment.Center)
            .background(VaultTheme.Surface, RoundedCornerShape(14.dp))
            .border(1.dp, VaultTheme.Green.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
            .padding(18.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(Icons.Default.Lock, contentDescription = "Ввод ПИН-кода", tint = VaultTheme.Green, modifier = Modifier.size(34.dp))
        Spacer(modifier = Modifier.height(8.dp))
        Text("ВВЕДИ ПИН СЕЙФА", color = VaultTheme.Green, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 14.sp)
        Text(
            text = if (scrambleEnabled) "ПЕРЕМЕШАННЫЕ ЦИФРЫ ВКЛ" else "БЕЗ СЛЕДОВ В ПАМЯТИ",
            color = VaultTheme.Muted,
            fontFamily = FontFamily.Monospace,
            fontSize = 10.sp
        )

        Spacer(modifier = Modifier.height(14.dp))
        PinDotsRow(count = state.enteredPinChars.size, max = 6)

        if (state.lockoutRemainingSec > 0) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "БЛОКИРОВКА ПЕРЕБОРА: ${state.lockoutRemainingSec}с",
                color = VaultTheme.Amber,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 11.sp
            )
        } else if (state.pinErrorText != null) {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = state.pinErrorText!!,
                color = VaultTheme.Red,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp
            )
        }

        Spacer(modifier = Modifier.height(14.dp))

        if (state.isPinBusy) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(bottom = 10.dp)
            ) {
                CircularProgressIndicator(color = VaultTheme.Green, modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                Text("ПРОВЕРКА КЛЮЧА...", color = VaultTheme.Green, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
            }
        }

        SecureKeypad(
            scrambleDigits = scrambleEnabled,
            enabled = state.lockoutRemainingSec == 0 && !state.isPinBusy,
            onKeyPressed = { char ->
                state.pinErrorText = null
                if (state.enteredPinChars.size < 6) state.enteredPinChars += char
            },
            onClear = {
                state.enteredPinChars.fill('0')
                state.enteredPinChars = charArrayOf()
            },
            onConfirm = {
                if (!state.isPinBusy && state.enteredPinChars.isNotEmpty() && state.lockoutRemainingSec == 0) {
                    val pinClone = state.enteredPinChars.clone()
                    state.enteredPinChars.fill('0')
                    state.enteredPinChars = charArrayOf()
                    state.isPinBusy = true

                    scope.launch {
                        try {
                            val outcome = withContext(Dispatchers.Default) {
                                GhostCryptoVault.unlockWithPinOutcome(context, pinClone)
                            }
                            when (outcome) {
                                GhostCryptoVault.UnlockOutcome.MAIN -> {
                                    state.isVaultLoading = true
                                    state.unlockedProfile = GhostCryptoVault.VaultProfile.MAIN
                                }
                                GhostCryptoVault.UnlockOutcome.DECOY,
                                GhostCryptoVault.UnlockOutcome.DURESS_WIPED -> {
                                    state.isVaultLoading = true
                                    state.unlockedProfile = GhostCryptoVault.VaultProfile.DECOY
                                }
                                GhostCryptoVault.UnlockOutcome.INVALID -> {
                                    val fails = ZverPrefs.incrementFailedPinAttempts(context)
                                    val maxWipe = ZverPrefs.getMaxFailedPinWipe(context)
                                    if (maxWipe > 0 && fails >= maxWipe) {
                                        withContext(Dispatchers.IO) {
                                            GhostCryptoVault.cryptoShred(context)
                                            MonoVaultEngine.cryptoShredMonolith(context)
                                        }
                                        ZverPrefs.resetFailedPinAttempts(context)
                                        state.isVaultLoading = true
                                        state.unlockedProfile = GhostCryptoVault.VaultProfile.DECOY
                                    } else {
                                        val until = ZverPrefs.getLockoutUntilMs(context)
                                        val rem = ((until - System.currentTimeMillis()) / 1000L).toInt()
                                        state.lockoutRemainingSec = maxOf(0, rem)
                                        state.pinErrorText = "ОШИБКА: НЕВЕРНЫЙ ПИН (ПОПЫТКА #$fails)"
                                    }
                                }
                            }
                        } catch (e: Exception) {
                            state.pinErrorText = "ОШИБКА ПРОВЕРКИ: ${e.message}"
                        } finally {
                            state.isPinBusy = false
                        }
                    }
                }
            }
        )

        Spacer(modifier = Modifier.height(8.dp))

        TextButton(
            enabled = !state.isPinBusy,
            onClick = {
                state.enteredPinChars.fill('0')
                onDismiss()
            }
        ) {
            Text("ОТМЕНА", color = VaultTheme.Muted, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
        }
    }
}

@Composable
internal fun PinDotsRow(count: Int, max: Int) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        repeat(max) { idx ->
            val filled = idx < count
            Box(
                modifier = Modifier
                    .size(12.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(if (filled) VaultTheme.Green else VaultTheme.Border)
                    .border(1.dp, if (filled) VaultTheme.Green else VaultTheme.Muted, RoundedCornerShape(6.dp))
            )
        }
    }
}

@Composable
internal fun SecureKeypad(
    scrambleDigits: Boolean,
    enabled: Boolean = true,
    onKeyPressed: (Char) -> Unit,
    onClear: () -> Unit,
    onConfirm: () -> Unit
) {
    val digits = remember(scrambleDigits) {
        val list = ('0'..'9').toMutableList()
        if (scrambleDigits) list.shuffle() else listOf('1', '2', '3', '4', '5', '6', '7', '8', '9', '0').also {
            list.clear()
            list.addAll(it)
        }
        list
    }
    val layout = listOf(
        listOf(digits[0], digits[1], digits[2]),
        listOf(digits[3], digits[4], digits[5]),
        listOf(digits[6], digits[7], digits[8]),
        listOf('C', digits[9], 'V')
    )

    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        for (row in layout) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(vertical = 3.dp)) {
                for (key in row) {
                    Button(
                        onClick = {
                            if (!enabled) return@Button
                            when (key) {
                                'C' -> onClear()
                                'V' -> onConfirm()
                                else -> onKeyPressed(key)
                            }
                        },
                        enabled = enabled,
                        modifier = Modifier.size(62.dp, 48.dp),
                        shape = RoundedCornerShape(8.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = VaultTheme.Border.copy(alpha = 0.7f)),
                        contentPadding = PaddingValues(0.dp)
                    ) {
                        Text(
                            text = if (key == 'C') "СБР" else if (key == 'V') "ОК" else key.toString(),
                            color = if (key == 'V') VaultTheme.Green else if (key == 'C') VaultTheme.Red else Color.White,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp
                        )
                    }
                }
            }
        }
    }
}
