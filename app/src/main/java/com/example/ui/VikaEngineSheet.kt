package com.example.ui

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.assist.AiProvider
import com.example.assist.ApiKeySummary
import com.example.assist.ByokManager
import com.example.assist.CascadeConfig
import com.example.assist.GeminiByokClient
import com.example.assist.TransportRoutePolicy
import com.example.assist.TransportShieldGuard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val EngBg = Color(0xFF070B0E)
private val EngCard = Color(0xFF10171E)
private val EngBorder = Color(0xFF20303D)
private val EngGreen = Color(0xFF00FF66)
private val EngCyan = Color(0xFF00E5FF)
private val EngAmber = Color(0xFFFFC107)
private val EngRed = Color(0xFFFF1744)
private val EngMuted = Color(0xFF8FA3B0)

/**
 * Compact Engine & Transport Shield dialog:
 * - Multi-key encrypted pool manager per provider (label, masked tail, status, endpointOverride, per-key route policy)
 * - Per-provider default TransportRoutePolicy (fail-closed Tor / VPN-or-Tor / Direct warning)
 * - Live VPN & Tor SOCKS5 probe + honest carrier-exposure notice
 * - Smart auto-cascade config (max 3 attempts, opt-in Vision cross-provider fallback, allowed providers)
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun VikaEngineSheet(
    context: Context,
    activeProvider: AiProvider,
    configuredProviders: Set<AiProvider>,
    keyCounts: Map<AiProvider, Int> = emptyMap(),
    keyPool: List<ApiKeySummary>,
    providerRoutePolicies: Map<AiProvider, TransportRoutePolicy>,
    cascadeConfig: CascadeConfig,
    transportConfig: ByokManager.ProxyTransportConfig,
    onSelectProvider: (AiProvider) -> Unit,
    onStatusMessage: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val scope = rememberCoroutineScope()
    BackHandler { onDismiss() }

    var vpnActive by remember { mutableStateOf(false) }
    var torProbe by remember { mutableStateOf<GeminiByokClient.ProxyProbeResult?>(null) }
    var isProbing by remember { mutableStateOf(false) }

    var newLabel by remember(activeProvider) { mutableStateOf("") }
    var newSecret by remember(activeProvider) { mutableStateOf("") }
    var newEndpoint by remember(activeProvider) { mutableStateOf("") }
    var newKeyPolicy by remember(activeProvider) { mutableStateOf(TransportRoutePolicy.INHERIT_GLOBAL) }
    var addError by remember(activeProvider) { mutableStateOf<String?>(null) }

    val providerPolicy = providerRoutePolicies[activeProvider] ?: TransportRoutePolicy.INHERIT_GLOBAL
    val effectivePreviewPolicy = TransportShieldGuard.resolveEffectiveRoutePolicy(
        transportConfig,
        providerPolicy,
        TransportRoutePolicy.INHERIT_GLOBAL
    )

    fun runShieldProbe() {
        if (isProbing) return
        isProbing = true
        scope.launch {
            val probeCfg = TransportShieldGuard.proxyConfigForPolicy(transportConfig, effectivePreviewPolicy)
            val vpn = withContext(Dispatchers.IO) { TransportShieldGuard.isVpnActive(context) }
            val res = GeminiByokClient.probeSocks5Proxy(
                if (probeCfg.mode == ByokManager.TransportMode.DIRECT_TLS) {
                    ByokManager.ProxyTransportConfig(
                        mode = ByokManager.TransportMode.TOR_ORBOT_SOCKS5,
                        host = ByokManager.DEFAULT_TOR_HOST,
                        port = ByokManager.DEFAULT_TOR_PORT
                    )
                } else probeCfg,
                timeoutMs = 1500
            )
            vpnActive = vpn
            torProbe = res
            isProbing = false
        }
    }

    LaunchedEffect(activeProvider, transportConfig, providerPolicy) {
        runShieldProbe()
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(EngBg.copy(alpha = 0.96f))
                .zverDialogSafeBarsPadding()
                .padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 600.dp)
                    .align(Alignment.Center)
                    .clip(RoundedCornerShape(18.dp))
                    .background(Color(0xFF0D141B))
                    .border(1.dp, EngCyan.copy(alpha = 0.45f), RoundedCornerShape(18.dp))
                    .padding(14.dp)
                    .testTag("vika_engine_sheet")
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Shield,
                            contentDescription = "Щит связи",
                            tint = EngCyan,
                            modifier = Modifier.size(20.dp)
                        )
                        Column {
                            Text(
                                text = "ДВИЖОК • ПУЛ КЛЮЧЕЙ • ЩИТ СВЯЗИ",
                                color = Color.White,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "Активно: ${activeProvider.shortBadge} • Ключей: ${keyPool.size} • Лимит каскада: ${cascadeConfig.maxAttempts}",
                                color = EngMuted,
                                fontSize = 10.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.size(48.dp).testTag("vika_engine_sheet_close")
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "Закрыть движок", tint = EngMuted)
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // Live Shield Status Card
                    val shieldOk = torProbe?.socks5HandshakeOk == true || vpnActive
                    val shieldColor = when {
                        effectivePreviewPolicy == TransportRoutePolicy.TOR_ONLY_FAIL_CLOSED && torProbe?.socks5HandshakeOk != true -> EngRed
                        effectivePreviewPolicy == TransportRoutePolicy.VPN_OR_TOR_ONLY && !shieldOk -> EngRed
                        shieldOk -> EngGreen
                        else -> EngAmber
                    }
                    Surface(
                        color = EngCard,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, shieldColor.copy(alpha = 0.55f)),
                        modifier = Modifier.fillMaxWidth().testTag("vika_engine_shield_card")
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "ЗАЩИТА КАНАЛА",
                                    color = shieldColor,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 11.sp,
                                    modifier = Modifier.weight(1f)
                                )
                                CompactInfoHelpButton(
                                    title = "Сотовый оператор, VPN и Tor",
                                    body = "Без VPN или Tor сотовый оператор видит IP и домен сервера API (non-root Android не перехватывает ядро модема). Режимы «Tor жёстко» и «VPN/Tor» блокируют отправку (fail-closed), если туннель упал.",
                                    accent = shieldColor,
                                    testTag = "vika_engine_shield_help_btn"
                                )
                                IconButton(
                                    onClick = { runShieldProbe() },
                                    modifier = Modifier.size(48.dp).testTag("vika_engine_probe_btn")
                                ) {
                                    if (isProbing) {
                                        CircularProgressIndicator(
                                            color = EngCyan,
                                            strokeWidth = 2.dp,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    } else {
                                        Icon(Icons.Default.Refresh, contentDescription = "Проверить VPN и Tor", tint = EngCyan)
                                    }
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                StatusPill(
                                    text = if (vpnActive) "VPN: ВКЛ" else "VPN: ВЫКЛ",
                                    color = if (vpnActive) EngGreen else EngAmber
                                )
                                StatusPill(
                                    text = if (torProbe?.socks5HandshakeOk == true) "Tor: OK" else "Tor: НЕТ",
                                    color = if (torProbe?.socks5HandshakeOk == true) EngGreen else EngRed
                                )
                                StatusPill(
                                    text = effectivePreviewPolicy.shortRu,
                                    color = shieldColor
                                )
                            }
                        }
                    }

                    // Active Provider + Per-Provider Route Policy
                    ProviderTriangleDropdown(
                        activeProvider = activeProvider,
                        configuredProviders = configuredProviders,
                        keyCounts = keyCounts,
                        hasActiveKey = keyPool.any { it.enabled },
                        buttonTag = "vika_engine_provider_btn",
                        compact = false,
                        modifier = Modifier.fillMaxWidth(),
                        onSelectProvider = onSelectProvider
                    )

                    Text(
                        text = "МАРШРУТ ДЛЯ ${activeProvider.shortBadge.uppercase()}:",
                        color = EngCyan,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 10.sp
                    )
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        TransportRoutePolicy.values().forEach { policy ->
                            val sel = providerPolicy == policy
                            val accent = when (policy) {
                                TransportRoutePolicy.TOR_ONLY_FAIL_CLOSED -> EngGreen
                                TransportRoutePolicy.VPN_OR_TOR_ONLY -> EngCyan
                                TransportRoutePolicy.DIRECT_ALLOWED -> EngAmber
                                TransportRoutePolicy.INHERIT_GLOBAL -> EngMuted
                            }
                            EngineChip(
                                label = policy.shortRu,
                                selected = sel,
                                accent = accent,
                                modifier = Modifier.testTag("vika_provider_route_${policy.id}")
                            ) {
                                ByokManager.saveProviderRoutePolicy(context, activeProvider, policy)
                                onStatusMessage("${activeProvider.shortBadge}: маршрут ${policy.titleRu}")
                            }
                        }
                    }

                    HorizontalDivider(color = EngBorder)

                    // Multi-key pool list
                    CompactSectionHeaderRow(
                        title = "ПУЛ КЛЮЧЕЙ ${activeProvider.shortBadge.uppercase()} (${keyPool.size})",
                        accent = EngGreen,
                        helpTitle = "Мультиключевой пул ${activeProvider.shortBadge}",
                        helpBody = "Добавь 1 или несколько ключей ниже. При ошибке 429 (лимит) запросы будут автоматически переключаться на следующий доступный ключ с учётом Retry-After.",
                        helpTestTag = "vika_engine_pool_help_btn"
                    )
                    if (keyPool.isEmpty()) {
                        Text(
                            text = "Ключей пока нет — добавь ниже.",
                            color = EngMuted,
                            fontSize = 10.sp
                        )
                    } else {
                        keyPool.forEach { entry ->
                            EngineKeyPoolCard(
                                entry = entry,
                                onToggleEnabled = {
                                    ByokManager.updateKeyInPool(
                                        context = context,
                                        provider = activeProvider,
                                        keyId = entry.id,
                                        enabled = !entry.enabled
                                    )
                                },
                                onCyclePolicy = {
                                    val all = TransportRoutePolicy.values()
                                    val next = all[(all.indexOf(entry.routePolicy) + 1) % all.size]
                                    ByokManager.updateKeyInPool(
                                        context = context,
                                        provider = activeProvider,
                                        keyId = entry.id,
                                        routePolicy = next
                                    )
                                    onStatusMessage("${entry.label}: ${next.titleRu}")
                                },
                                onDelete = {
                                    ByokManager.removeKeyFromPool(context, activeProvider, entry.id)
                                    onStatusMessage("Ключ «${entry.label}» удалён")
                                }
                            )
                        }
                    }

                    // Add new key to pool form
                    Surface(
                        color = EngCard,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, EngBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "ДОБАВИТЬ КЛЮЧ В ПУЛ",
                                color = EngCyan,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 10.sp
                            )
                            OutlinedTextField(
                                value = newLabel,
                                onValueChange = { newLabel = it },
                                label = { Text("Метка (например Groq #2)", fontSize = 10.sp) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth().testTag("vika_pool_label_input"),
                                colors = engTextFieldColors()
                            )
                            OutlinedTextField(
                                value = newSecret,
                                onValueChange = {
                                    newSecret = it
                                    addError = null
                                },
                                label = { Text(activeProvider.keyPlaceholder, fontSize = 10.sp) },
                                singleLine = true,
                                visualTransformation = PasswordVisualTransformation(),
                                modifier = Modifier.fillMaxWidth().testTag("vika_pool_secret_input"),
                                colors = engTextFieldColors()
                            )
                            if (activeProvider.requiresAccountId || activeProvider.requiresCustomBaseUrl) {
                                OutlinedTextField(
                                    value = newEndpoint,
                                    onValueChange = {
                                        newEndpoint = it
                                        addError = null
                                    },
                                    label = {
                                        Text(
                                            if (activeProvider.requiresAccountId) "Account ID этого ключа (необязательно)"
                                            else "Base URL этого ключа (необязательно)",
                                            fontSize = 10.sp
                                        )
                                    },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth().testTag("vika_pool_endpoint_input"),
                                    colors = engTextFieldColors()
                                )
                            }
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                verticalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                TransportRoutePolicy.values().forEach { policy ->
                                    EngineChip(
                                        label = policy.shortRu,
                                        selected = newKeyPolicy == policy,
                                        accent = EngCyan
                                    ) { newKeyPolicy = policy }
                                }
                            }
                            addError?.let { err ->
                                Text(err, color = EngRed, fontSize = 10.sp)
                            }
                            Button(
                                onClick = {
                                    val secretChars = newSecret.trim().toCharArray()
                                    val res = ByokManager.addKeyToPool(
                                        context = context,
                                        provider = activeProvider,
                                        label = newLabel,
                                        secretChars = secretChars,
                                        endpointOverride = newEndpoint,
                                        routePolicy = newKeyPolicy
                                    )
                                    res.onSuccess { added ->
                                        newLabel = ""
                                        newSecret = ""
                                        newEndpoint = ""
                                        newKeyPolicy = TransportRoutePolicy.INHERIT_GLOBAL
                                        addError = null
                                        onStatusMessage("Добавлен ключ «${added.label}» в ${activeProvider.shortBadge}")
                                    }.onFailure { err ->
                                        addError = err.message ?: "Не удалось добавить ключ"
                                    }
                                },
                                enabled = newSecret.isNotBlank(),
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF008F39)),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("vika_pool_add_btn")
                            ) {
                                Icon(Icons.Default.Add, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("ДОБАВИТЬ", color = Color.White, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                            }
                        }
                    }

                    HorizontalDivider(color = EngBorder)

                    // Smart Cascade controls (collapsed by default)
                    CollapsibleSectionCard(
                        title = "АВТО-КАСКАД",
                        badgeText = if (cascadeConfig.enabled) "ВКЛ (${cascadeConfig.maxAttempts})" else "ВЫКЛ",
                        badgeColor = if (cascadeConfig.enabled) EngGreen else EngMuted,
                        accent = EngGreen,
                        borderColor = EngBorder,
                        containerColor = EngCard,
                        initiallyExpanded = false,
                        helpTitle = "Правила умного каскада",
                        helpBody = "Максимум 3 попытки (30с direct / 50с Tor). Уважает Retry-After и никогда не обходит щит связи. Переключение на резервного провайдера для фото разрешено только на явно выбранные модели с Vision.",
                        headerTestTag = "vika_engine_cascade_header"
                    ) {
                        EngineSwitchRow(
                            title = "Авто-смена ключей при 429",
                            subtitle = "Уважает Retry-After; щит связи никогда не обходит.",
                            checked = cascadeConfig.enabled,
                            testTag = "vika_cascade_enabled_toggle"
                        ) {
                            ByokManager.saveCascadeConfig(context, cascadeConfig.copy(enabled = it))
                        }
                        EngineSwitchRow(
                            title = "Резервный провайдер для текста",
                            subtitle = "Если пул основного исчерпан, пробует разрешённых ниже.",
                            checked = cascadeConfig.allowCrossProviderFallback,
                            testTag = "vika_cascade_cross_provider_toggle"
                        ) {
                            ByokManager.saveCascadeConfig(context, cascadeConfig.copy(allowCrossProviderFallback = it))
                        }
                        EngineSwitchRow(
                            title = "Резервный провайдер для фото",
                            subtitle = "По умолчанию ВЫКЛ. Разрешает отправку кадра только отмеченным провайдерам с Vision.",
                            checked = cascadeConfig.allowVisionCrossProviderFallback,
                            testTag = "vika_cascade_vision_fallback_toggle"
                        ) {
                            ByokManager.saveCascadeConfig(context, cascadeConfig.copy(allowVisionCrossProviderFallback = it))
                        }

                        if (cascadeConfig.allowCrossProviderFallback) {
                            Text(
                                text = "РАЗРЕШЁННЫЕ РЕЗЕРВНЫЕ ПРОВАЙДЕРЫ:",
                                color = EngMuted,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 9.sp
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                verticalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                AiProvider.values().forEach { p ->
                                    val isAllowed = cascadeConfig.allowedFallbackProviders.contains(p)
                                    EngineChip(
                                        label = p.shortBadge,
                                        selected = isAllowed,
                                        accent = EngGreen,
                                        modifier = Modifier.testTag("vika_cascade_allow_${p.id}")
                                    ) {
                                        val next = cascadeConfig.allowedFallbackProviders.toMutableSet().apply {
                                            if (isAllowed) remove(p) else add(p)
                                        }
                                        ByokManager.saveCascadeConfig(context, cascadeConfig.copy(allowedFallbackProviders = next))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EngineKeyPoolCard(
    entry: ApiKeySummary,
    onToggleEnabled: () -> Unit,
    onCyclePolicy: () -> Unit,
    onDelete: () -> Unit
) {
    val statusColor = when {
        !entry.enabled -> EngMuted
        entry.cooldownRemainingSec > 0L -> EngAmber
        entry.lastHttpCode in listOf(401, 403) -> EngRed
        else -> EngGreen
    }
    val statusText = when {
        !entry.enabled -> "Выкл"
        entry.cooldownRemainingSec > 0L -> "429 (${entry.cooldownRemainingSec}с)"
        entry.lastHttpCode in listOf(401, 403) -> "Код ${entry.lastHttpCode}"
        else -> "Готов"
    }

    Surface(
        color = EngCard,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, statusColor.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth().testTag("vika_pool_key_card")
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(statusColor))
                    Text(
                        text = "${entry.label} (${entry.maskedTail})",
                        color = Color.White,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                StatusPill(text = statusText, color = statusColor)
            }
            if (entry.endpointOverride.isNotBlank()) {
                Text(
                    text = "Адрес: ${entry.endpointOverride}",
                    color = EngMuted,
                    fontSize = 9.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (entry.lastErrorSummary.isNotBlank()) {
                Text(
                    text = entry.lastErrorSummary,
                    color = EngRed,
                    fontSize = 9.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                EngineChip(
                    label = "Щит: ${entry.routePolicy.shortRu}",
                    selected = entry.routePolicy != TransportRoutePolicy.INHERIT_GLOBAL,
                    accent = EngCyan,
                    onClick = onCyclePolicy
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(
                        checked = entry.enabled,
                        onCheckedChange = { onToggleEnabled() },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.Black,
                            checkedTrackColor = EngGreen
                        )
                    )
                    IconButton(
                        onClick = onDelete,
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(Icons.Default.Delete, contentDescription = "Удалить ключ", tint = EngRed)
                    }
                }
            }
        }
    }
}

@Composable
private fun EngineSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    testTag: String,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(EngCard)
            .border(1.dp, if (checked) EngGreen.copy(alpha = 0.45f) else EngBorder, RoundedCornerShape(10.dp))
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 10.dp, vertical = 6.dp)
            .testTag(testTag),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
            Text(title, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 11.sp)
            Text(subtitle, color = EngMuted, fontSize = 9.sp, lineHeight = 12.sp)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.Black,
                checkedTrackColor = EngGreen,
                uncheckedThumbColor = EngMuted,
                uncheckedTrackColor = EngBorder
            )
        )
    }
}

@Composable
private fun EngineChip(
    label: String,
    selected: Boolean,
    accent: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Box(
        modifier = modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) accent else EngCard)
            .border(1.dp, if (selected) accent else EngBorder, RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (selected) Color.Black else EngMuted,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            fontSize = 10.sp,
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
private fun StatusPill(text: String, color: Color) {
    Surface(
        color = color.copy(alpha = 0.14f),
        shape = RoundedCornerShape(999.dp),
        border = BorderStroke(1.dp, color.copy(alpha = 0.45f))
    ) {
        Text(
            text = text,
            color = color,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            fontSize = 9.sp,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            maxLines = 1
        )
    }
}

@Composable
private fun engTextFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = EngCyan,
    unfocusedBorderColor = EngBorder,
    focusedTextColor = Color.White,
    unfocusedTextColor = Color.White
)
