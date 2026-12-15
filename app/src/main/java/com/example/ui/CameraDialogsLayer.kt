package com.example.ui

import android.content.Context
import android.graphics.Bitmap
import androidx.camera.core.ImageCapture
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.camera.CaptureManager
import com.example.security.CamouflageManager
import java.util.concurrent.ExecutorService

private val CyberGreen = Color(0xFF00FF66)
private val CyberRed = Color(0xFFFF1744)
private val CyberMuted = Color(0xFF8FA3B0)
private val CyberSurface = Color(0xFF111820)
private val CyberBorder = Color(0xFF223240)

@Composable
internal fun CameraDialogsLayer(
    context: Context,
    showVaultDialog: Boolean,
    forcePinSetupFlow: Boolean,
    showCamouflageDialog: Boolean,
    currentCamouflage: CamouflageManager.CamouflageMode,
    showSettingsDialog: Boolean,
    boundUseCasesSummary: String,
    showVikaSheet: Boolean,
    vikaSheetInitialTab: VikaSheetTab,
    showPcbLabDialog: Boolean,
    showPanicConfirm: Boolean,
    showSelfTestDialog: Boolean,
    showObscuraDialog: Boolean = false,
    eglRecordableOk: Boolean?,
    imageCapture: ImageCapture?,
    captureExecutor: ExecutorService,
    isDcpDehazeActive: Boolean,
    sentinelIsNight: Boolean,
    onCapturePreviewFallbackBitmap: (suspend () -> Bitmap?)? = null,
    onDismissVault: () -> Unit,
    onVaultUpdated: () -> Unit,
    onDismissCamouflage: () -> Unit,
    onSelectCamouflage: (CamouflageManager.CamouflageMode, String) -> Unit,
    onDismissSettings: () -> Unit,
    onStatusMessage: (String) -> Unit,
    onOpenPinSetup: () -> Unit,
    onOpenVikaFromSettings: () -> Unit,
    onOpenSelfTestFromSettings: () -> Unit,
    onDismissSelfTest: () -> Unit,
    onCamouflageChangedFromSettings: (CamouflageManager.CamouflageMode) -> Unit,
    onSelectModeFromSettings: (String) -> Unit,
    onDismissVika: () -> Unit,
    onPcbSavedToVault: (String) -> Unit,
    onDismissPcbLab: () -> Unit,
    onDismissPanic: () -> Unit,
    onExecutePanicShred: () -> Unit,
    onDismissObscura: () -> Unit = {},
    onObscuraSavedToVault: (String) -> Unit = {}
) {
    if (showVaultDialog) {
        GhostVaultDialog(
            forceSetupFlow = forcePinSetupFlow,
            onDismiss = onDismissVault,
            onVaultUpdated = onVaultUpdated
        )
    }

    if (showCamouflageDialog) {
        var alwaysCalcGate by remember {
            mutableStateOf(com.example.security.ZverPrefs.isAlwaysCalculatorGateEnabled(context))
        }
        AlertDialog(
            onDismissRequest = onDismissCamouflage,
            title = {
                Text(
                    "МАСКИРОВКА ИКОНКИ",
                    color = CyberGreen,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        "Без root Android даёт выбирать только заранее встроенные иконки и названия. При любой маскировке (даже Погода, Заметки или Системные) на входе всегда открывается рабочий Калькулятор.",
                        color = CyberMuted,
                        fontSize = 11.sp,
                        lineHeight = 15.sp
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    for (mode in CamouflageManager.CamouflageMode.values()) {
                        val ruName = mode.labelRu
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    if (mode != CamouflageManager.CamouflageMode.ZVER &&
                                        !com.example.crypto.GhostCryptoVault.isConfigured(context)
                                    ) {
                                        onStatusMessage("Сначала задайте ПИН-код входа!")
                                        onDismissCamouflage()
                                        onOpenPinSetup()
                                    } else {
                                        onSelectCamouflage(mode, ruName)
                                    }
                                }
                                .padding(vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                ruName,
                                color = if (mode == currentCamouflage) CyberGreen else Color.White,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 12.sp
                            )
                            if (mode == currentCamouflage) {
                                Icon(Icons.Default.Check, contentDescription = "Активно", tint = CyberGreen, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                val next = !alwaysCalcGate
                                if (next && !com.example.crypto.GhostCryptoVault.isConfigured(context)) {
                                    onStatusMessage("Сначала задайте ПИН-код входа!")
                                    onDismissCamouflage()
                                    onOpenPinSetup()
                                } else {
                                    alwaysCalcGate = next
                                    com.example.security.ZverPrefs.setAlwaysCalculatorGateEnabled(context, next)
                                }
                            }
                            .padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(
                                "Всегда открывать калькулятор",
                                color = Color.White,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.sp
                            )
                            Text(
                                "Вход по ПИН-коду даже с обычной иконкой Zver",
                                color = CyberMuted,
                                fontSize = 10.sp
                            )
                        }
                        androidx.compose.material3.Switch(
                            checked = alwaysCalcGate,
                            onCheckedChange = { next ->
                                if (next && !com.example.crypto.GhostCryptoVault.isConfigured(context)) {
                                    onStatusMessage("Сначала задайте ПИН-код входа!")
                                    onDismissCamouflage()
                                    onOpenPinSetup()
                                } else {
                                    alwaysCalcGate = next
                                    com.example.security.ZverPrefs.setAlwaysCalculatorGateEnabled(context, next)
                                }
                            }
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = onDismissCamouflage) {
                    Text("ЗАКРЫТЬ", color = CyberMuted, fontFamily = FontFamily.Monospace)
                }
            },
            containerColor = CyberSurface
        )
    }

    if (showSettingsDialog) {
        GhostSettingsDialog(
            onDismiss = onDismissSettings,
            onStatusMessage = onStatusMessage,
            onOpenPinSetup = onOpenPinSetup,
            onOpenVikaSheet = onOpenVikaFromSettings,
            onOpenSelfTest = onOpenSelfTestFromSettings,
            onCamouflageChanged = onCamouflageChangedFromSettings,
            boundUseCasesSummary = boundUseCasesSummary,
            onSelectMode = onSelectModeFromSettings
        )
    }

    if (showSelfTestDialog) {
        SelfTestDialog(
            boundUseCasesSummary = boundUseCasesSummary,
            eglRecordableOk = eglRecordableOk,
            onStatusMessage = onStatusMessage,
            onDismiss = onDismissSelfTest
        )
    }

    if (showVikaSheet) {
        VikaAiSheet(
            initialTab = vikaSheetInitialTab,
            externalBitmap = null,
            externalVideoFile = null,
            onCaptureLiveFrame = {
                val cap = imageCapture
                if (cap != null) {
                    CaptureManager(
                        context = context,
                        imageCapture = cap,
                        captureExecutor = captureExecutor
                    ).captureCleanFrameForAi()
                } else {
                    val bmp = onCapturePreviewFallbackBitmap?.invoke()?.takeIf { !it.isRecycled }
                        ?: return@VikaAiSheet null
                    try {
                        val frame = CaptureManager.buildTwoStageFrameFromBitmap(
                            sourceBitmap = bmp,
                            applyClahe = false,
                            detectFaceCrop = false,
                            isolateBackground = false
                        )
                        frame.fullBytes to frame.fullMimeType
                    } finally {
                        if (!bmp.isRecycled) bmp.recycle()
                    }
                }
            },
            onCaptureTwoStageFrame = { detectCrop, isolateBg ->
                val cap = imageCapture
                if (cap != null) {
                    CaptureManager(
                        context = context,
                        imageCapture = cap,
                        captureExecutor = captureExecutor
                    ).captureTwoStageFrameForAi(
                        applyClahe = isDcpDehazeActive || sentinelIsNight,
                        detectFaceCrop = detectCrop,
                        isolateBackground = isolateBg
                    )
                } else {
                    val bmp = onCapturePreviewFallbackBitmap?.invoke()?.takeIf { !it.isRecycled }
                        ?: return@VikaAiSheet null
                    try {
                        CaptureManager.buildTwoStageFrameFromBitmap(
                            sourceBitmap = bmp,
                            applyClahe = isDcpDehazeActive || sentinelIsNight,
                            detectFaceCrop = detectCrop,
                            isolateBackground = isolateBg
                        )
                    } finally {
                        if (!bmp.isRecycled) bmp.recycle()
                    }
                }
            },
            onCaptureOfflineBitmap = {
                val cap = imageCapture
                if (cap != null) {
                    CaptureManager(
                        context = context,
                        imageCapture = cap,
                        captureExecutor = captureExecutor
                    ).captureBitmapInRamForOfflineCv()
                } else {
                    onCapturePreviewFallbackBitmap?.invoke()?.takeIf { !it.isRecycled }
                }
            },
            onStatusMessage = onStatusMessage,
            onDismiss = onDismissVika
        )
    }

    if (showPcbLabDialog) {
        PcbLabDialog(
            initialBitmap = null,
            onCaptureFromCamera = {
                val cap = imageCapture
                if (cap != null) {
                    CaptureManager(
                        context = context,
                        imageCapture = cap,
                        captureExecutor = captureExecutor
                    ).captureBitmapInRamForOfflineCv()
                } else {
                    onCapturePreviewFallbackBitmap?.invoke()?.takeIf { !it.isRecycled }
                }
            },
            onSavedToVault = onPcbSavedToVault,
            onDismiss = onDismissPcbLab
        )
    }

    if (showObscuraDialog) {
        PrivacyEditorDialog(
            sourceBitmap = null,
            sourceVideoFile = null,
            onDismiss = onDismissObscura,
            onSavedToVault = onObscuraSavedToVault
        )
    }

    if (showPanicConfirm) {
        var shredConfirmCode by remember { mutableStateOf("") }
        val canShred = shredConfirmCode.trim() == "999"
        AlertDialog(
            onDismissRequest = {
                shredConfirmCode = ""
                onDismissPanic()
            },
            title = {
                Text(
                    "ЭКСТРЕННЫЙ ШРЕДЕР СХРОНА",
                    color = CyberRed,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Мгновенно затирает весь контейнер случайным шумом и навсегда уничтожает аппаратные ключи процессора. Восстановление невозможно.",
                        color = Color.White,
                        fontSize = 12.sp
                    )
                    OutlinedTextField(
                        value = shredConfirmCode,
                        onValueChange = { if (it.length <= 6) shredConfirmCode = it },
                        label = { Text("Введи 999 для подтверждения", fontSize = 11.sp) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("shred_confirm_input"),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = CyberRed,
                            unfocusedBorderColor = CyberBorder,
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White
                        )
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        shredConfirmCode = ""
                        onExecutePanicShred()
                    },
                    enabled = canShred,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = CyberRed,
                        disabledContainerColor = CyberRed.copy(alpha = 0.25f)
                    ),
                    modifier = Modifier.testTag("shred_confirm_execute_button")
                ) {
                    Text("СТЕРЕТЬ СЕЙЧАС", color = Color.White)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        shredConfirmCode = ""
                        onDismissPanic()
                    }
                ) {
                    Text("ОТМЕНА", color = CyberMuted)
                }
            },
            containerColor = CyberSurface
        )
    }
}
