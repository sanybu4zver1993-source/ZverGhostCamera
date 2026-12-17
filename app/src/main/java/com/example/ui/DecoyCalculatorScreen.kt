package com.example.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.crypto.GhostCryptoVault
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import java.util.Arrays

private val CalcBg = Color(0xFF0E1012)
private val CalcPanel = Color(0xFF171A1E)
private val CalcBtnDark = Color(0xFF23272E)
private val CalcBtnFunc = Color(0xFF323844)
private val CalcAccent = Color(0xFFFF9500)
private val CalcTextMuted = Color(0xFF9AA3AE)

/**
 * Genuine working dark-mode Calculator camouflage gate.
 * - Performs real arithmetic (+, -, ×, ÷, %, +/-, decimals) with expression history.
 * - Uses HyperOS/MIUI percentage semantics (e.g. `200 + 10 % =` yields `220`).
 * - Entering Main/Decoy/Duress PIN + '=' asynchronously verifies PIN on Dispatchers.Default
 *   so 600k PBKDF2 iterations never block the UI thread or trigger ANR.
 * - No hardcoded bypass PIN: unconfigured users cannot unlock with `1337`; if Vault is
 *   unconfigured, long-pressing `AC` opens local first-run PIN setup.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DecoyCalculatorScreen(
    onUnlocked: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var display by remember { mutableStateOf("0") }
    var historyLine by remember { mutableStateOf("") }
    var pendingOp by remember { mutableStateOf<String?>(null) }
    var firstOperand by remember { mutableStateOf<BigDecimal?>(null) }
    var resetOnNextDigit by remember { mutableStateOf(false) }
    var isUnlocking by remember { mutableStateOf(false) }

    var showFirstPinSetup by remember { mutableStateOf(false) }
    var newPinInput by remember { mutableStateOf("") }
    var confirmPinInput by remember { mutableStateOf("") }
    var pinSetupError by remember { mutableStateOf<String?>(null) }
    var isSavingPin by remember { mutableStateOf(false) }

    fun formatDecimal(v: BigDecimal): String {
        val normalized = v.stripTrailingZeros()
        val s = normalized.toPlainString()
        return if (s == "-0") "0" else s
    }

    fun evaluate(a: BigDecimal, op: String, b: BigDecimal): String {
        return try {
            val res = when (op) {
                "+" -> a.add(b)
                "-" -> a.subtract(b)
                "×" -> a.multiply(b)
                "÷" -> {
                    if (b.compareTo(BigDecimal.ZERO) == 0) return "Ошибка"
                    a.divide(b, 8, RoundingMode.HALF_UP)
                }
                else -> b
            }
            formatDecimal(res)
        } catch (_: Exception) {
            "Ошибка"
        }
    }

    fun pressDigit(d: String) {
        if (isUnlocking) return
        if (display == "Ошибка" || resetOnNextDigit) {
            display = if (d == ".") "0." else d
            resetOnNextDigit = false
        } else {
            if (d == "." && display.contains(".")) return
            display = if (display == "0" && d != ".") d else (display + d).take(14)
        }
    }

    fun pressOp(op: String) {
        if (isUnlocking) return
        val current = display.toBigDecimalOrNull() ?: BigDecimal.ZERO
        if (firstOperand != null && pendingOp != null && !resetOnNextDigit) {
            val res = evaluate(firstOperand!!, pendingOp!!, current)
            display = res
            firstOperand = res.toBigDecimalOrNull()
        } else {
            firstOperand = current
        }
        pendingOp = op
        historyLine = "${formatDecimal(firstOperand ?: current)} $op"
        resetOnNextDigit = true
    }

    fun pressEquals() {
        if (isUnlocking) return
        // Check configured Vault PIN ONLY when user hasn't started an arithmetic expression,
        // without exposing any "checking..." UI state or hardcoded backdoor PIN.
        if (pendingOp == null && firstOperand == null && display.all { it.isDigit() } && display.length in 4..8) {
            val candidate = display
            isUnlocking = true
            scope.launch {
                val unlocked = withContext(Dispatchers.Default) {
                    val pinChars = candidate.toCharArray()
                    try {
                        if (GhostCryptoVault.isConfigured(context)) {
                            val outcome = GhostCryptoVault.unlockWithPinOutcome(context, pinChars)
                            outcome != GhostCryptoVault.UnlockOutcome.INVALID
                        } else {
                            false
                        }
                    } finally {
                        Arrays.fill(pinChars, '\u0000')
                    }
                }
                isUnlocking = false
                if (unlocked) {
                    historyLine = ""
                    display = "0"
                    onUnlocked()
                } else {
                    historyLine = "$candidate ="
                    resetOnNextDigit = true
                }
            }
            return
        }

        val a = firstOperand ?: return
        val op = pendingOp ?: return
        val b = display.toBigDecimalOrNull() ?: return
        val resultStr = evaluate(a, op, b)
        historyLine = "${formatDecimal(a)} $op ${formatDecimal(b)} ="
        display = resultStr
        firstOperand = null
        pendingOp = null
        resetOnNextDigit = true
    }

    val liveExprPreview = remember(firstOperand, pendingOp, display, resetOnNextDigit) {
        val a = firstOperand
        val op = pendingOp
        val b = display.toBigDecimalOrNull()
        if (a != null && op != null && b != null && !resetOnNextDigit) {
            "= ${evaluate(a, op, b)}"
        } else {
            null
        }
    }
    val shownHistoryLine = remember(firstOperand, pendingOp, display, resetOnNextDigit, historyLine) {
        val a = firstOperand
        val op = pendingOp
        if (a != null && op != null && !resetOnNextDigit) {
            "${formatDecimal(a)} $op $display"
        } else {
            historyLine
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(CalcBg)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        val compactMode = maxHeight < 540.dp
        val buttonHeight = if (compactMode) 48.dp else ((maxHeight - 220.dp) / 6.2f).coerceIn(48.dp, 64.dp)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .let { if (compactMode) it.verticalScroll(rememberScrollState()) else it }
                .padding(horizontal = 16.dp, vertical = if (compactMode) 8.dp else 14.dp),
            verticalArrangement = if (compactMode) Arrangement.Top else Arrangement.Bottom
        ) {
            // Display Panel
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .let { if (compactMode) it.heightIn(min = 96.dp) else it.weight(1f) }
                    .padding(horizontal = 8.dp, vertical = if (compactMode) 6.dp else 12.dp),
                verticalArrangement = Arrangement.Bottom,
                horizontalAlignment = Alignment.End
            ) {
                Text(
                    text = shownHistoryLine,
                    color = CalcTextMuted,
                    fontSize = if (compactMode) 16.sp else 20.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(if (compactMode) 4.dp else 8.dp))
                Text(
                    text = display,
                    color = Color.White,
                    fontSize = when {
                        compactMode -> 36.sp
                        display.length > 9 -> 38.sp
                        else -> 54.sp
                    },
                    fontWeight = FontWeight.Light,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.End,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("calc_display")
                )
                if (liveExprPreview != null) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = liveExprPreview,
                        color = CalcTextMuted,
                        fontSize = if (compactMode) 18.sp else 24.sp,
                        fontWeight = FontWeight.Normal,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.End,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("calc_live_preview")
                    )
                }
            }

            Spacer(modifier = Modifier.height(if (compactMode) 8.dp else 12.dp))

            val rows = listOf(
                listOf("AC", "⌫", "%", "÷"),
                listOf("7", "8", "9", "×"),
                listOf("4", "5", "6", "-"),
                listOf("1", "2", "3", "+"),
                listOf("±", "0", ".", "=")
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(CalcPanel, RoundedCornerShape(20.dp))
                    .padding(if (compactMode) 8.dp else 12.dp),
                verticalArrangement = Arrangement.spacedBy(if (compactMode) 6.dp else 10.dp)
            ) {
                for (row in rows) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(if (compactMode) 6.dp else 10.dp)
                    ) {
                        for (label in row) {
                            val isOp = label in listOf("÷", "×", "-", "+", "=")
                            val isFunc = label in listOf("AC", "⌫", "%", "±")
                            val bg = when {
                                label == "=" -> CalcAccent
                                isOp -> CalcAccent.copy(alpha = 0.22f)
                                isFunc -> CalcBtnFunc
                                else -> CalcBtnDark
                            }
                            val fg = when {
                                label == "=" -> Color.White
                                isOp -> CalcAccent
                                isFunc -> Color(0xFFD6DCE5)
                                else -> Color.White
                            }

                            val a11yLabel = when (label) {
                                "AC" -> "Сброс"
                                "⌫" -> "Удалить символ"
                                "%" -> "Процент"
                                "÷" -> "Разделить"
                                "×" -> "Умножить"
                                "-" -> "Минус"
                                "+" -> "Плюс"
                                "±" -> "Смена знака"
                                "=" -> "Равно"
                                "." -> "Точка"
                                else -> "Цифра $label"
                            }

                            val onButtonClick: () -> Unit = {
                                when (label) {
                                    "AC" -> {
                                        display = "0"
                                        historyLine = ""
                                        firstOperand = null
                                        pendingOp = null
                                        resetOnNextDigit = false
                                    }
                                    "⌫" -> {
                                        if (!resetOnNextDigit && display != "Ошибка") {
                                            display = if (display.length <= 1) "0" else display.dropLast(1)
                                        }
                                    }
                                    "±" -> {
                                        val v = display.toBigDecimalOrNull()
                                        if (v != null && v.compareTo(BigDecimal.ZERO) != 0) {
                                            display = formatDecimal(v.negate())
                                        }
                                    }
                                    "%" -> {
                                        val v = display.toBigDecimalOrNull()
                                        if (v != null) {
                                            val base = firstOperand
                                            val op = pendingOp
                                            val pct = if (base != null && (op == "+" || op == "-")) {
                                                base.multiply(v).divide(BigDecimal(100), MathContext.DECIMAL64)
                                            } else {
                                                v.divide(BigDecimal(100), MathContext.DECIMAL64)
                                            }
                                            display = formatDecimal(pct)
                                        }
                                    }
                                    "÷", "×", "-", "+" -> pressOp(label)
                                    "=" -> pressEquals()
                                    else -> pressDigit(label)
                                }
                            }

                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(buttonHeight)
                                    .clip(CircleShape)
                                    .background(bg)
                                    .semantics { contentDescription = a11yLabel }
                                    .testTag("calc_btn_$label")
                                    .let { mod ->
                                        if (label == "AC") {
                                            mod.combinedClickable(
                                                onClick = onButtonClick,
                                                onLongClick = {
                                                    if (!GhostCryptoVault.isConfigured(context)) {
                                                        newPinInput = ""
                                                        confirmPinInput = ""
                                                        pinSetupError = null
                                                        showFirstPinSetup = true
                                                    }
                                                }
                                            )
                                        } else {
                                            mod.clickable(onClick = onButtonClick)
                                        }
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = label,
                                    color = fg,
                                    fontSize = if (compactMode) 20.sp else 24.sp,
                                    fontWeight = if (isOp) FontWeight.SemiBold else FontWeight.Normal
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showFirstPinSetup) {
        AlertDialog(
            onDismissRequest = { if (!isSavingPin) showFirstPinSetup = false },
            title = { Text("Настройка ПИН-кода", color = Color.White) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Задайте основной ПИН-код (4–8 цифр) для открытия Сейфа и входа через калькулятор.",
                        color = CalcTextMuted,
                        fontSize = 12.sp
                    )
                    OutlinedTextField(
                        value = newPinInput,
                        onValueChange = { if (it.length <= 8 && it.all { c -> c.isDigit() }) newPinInput = it },
                        label = { Text("Новый ПИН (4–8 цифр)") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth().testTag("calc_first_pin_input")
                    )
                    OutlinedTextField(
                        value = confirmPinInput,
                        onValueChange = { if (it.length <= 8 && it.all { c -> c.isDigit() }) confirmPinInput = it },
                        label = { Text("Повтор ПИН-кода") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth().testTag("calc_first_pin_confirm_input")
                    )
                    pinSetupError?.let { err ->
                        Text(err, color = Color(0xFFFF5252), fontSize = 11.sp)
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = !isSavingPin,
                    onClick = {
                        when {
                            newPinInput.length !in 4..8 -> pinSetupError = "Нужно 4–8 цифр"
                            newPinInput != confirmPinInput -> pinSetupError = "ПИН-коды не совпадают"
                            else -> {
                                isSavingPin = true
                                pinSetupError = null
                                val pinChars = newPinInput.toCharArray()
                                scope.launch {
                                    val ok = withContext(Dispatchers.Default) {
                                        try {
                                            GhostCryptoVault.setupVaultPins(context, pinChars, null, null)
                                            true
                                        } catch (_: Exception) {
                                            false
                                        } finally {
                                            Arrays.fill(pinChars, '\u0000')
                                        }
                                    }
                                    isSavingPin = false
                                    if (ok) {
                                        showFirstPinSetup = false
                                        onUnlocked()
                                    } else {
                                        pinSetupError = "Не удалось сохранить ПИН"
                                    }
                                }
                            }
                        }
                    },
                    modifier = Modifier.testTag("calc_first_pin_save_btn")
                ) {
                    Text("Сохранить")
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !isSavingPin,
                    onClick = { showFirstPinSetup = false }
                ) {
                    Text("Отмена")
                }
            },
            containerColor = CalcPanel
        )
    }
}
