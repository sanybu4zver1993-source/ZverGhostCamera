package com.example.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.assist.AiProvider
import com.example.assist.AiProviderCatalog
import com.example.assist.ByokManager
import com.example.assist.ReasoningLevel
import com.example.assist.VikaRolePreset
import com.example.assist.VisionSupport

private val CtrlCard = Color(0xFF10171E)
private val CtrlBorder = Color(0xFF20303D)
private val CtrlGreen = Color(0xFF00FF66)
private val CtrlCyan = Color(0xFF00E5FF)
private val CtrlAmber = Color(0xFFFFC107)
private val CtrlMuted = Color(0xFF8FA3B0)

/**
 * Compact 2x2 dropdown selector grid (Провайдер ▼ / Модель ▼ + Роль ▼ / Рассуждение ▼)
 * designed to fit cleanly inside the Tasks tab on 360dp phones with >=48dp touch targets.
 */
@Composable
internal fun VikaCompactAiSelectorStrip(
    activeProvider: AiProvider,
    configuredProviders: Set<AiProvider>,
    hasActiveKey: Boolean,
    selectedModel: String,
    discoveredModels: List<ByokManager.DiscoveredModel>,
    activeRole: VikaRolePreset,
    reasoningLevel: ReasoningLevel = ReasoningLevel.AUTO,
    onSelectProvider: (AiProvider) -> Unit,
    onSelectModel: (String) -> Unit,
    onSelectRole: (VikaRolePreset) -> Unit,
    onSelectReasoning: (ReasoningLevel) -> Unit = {}
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("vika_selector_strip"),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ProviderTriangleDropdown(
                activeProvider = activeProvider,
                configuredProviders = configuredProviders,
                hasActiveKey = hasActiveKey,
                buttonTag = "vika_provider_dropdown_btn",
                compact = true,
                modifier = Modifier.weight(0.95f),
                onSelectProvider = onSelectProvider
            )
            ModelTriangleDropdown(
                activeProvider = activeProvider,
                selectedModel = selectedModel,
                discoveredModels = discoveredModels,
                buttonTag = "vika_model_dropdown_btn",
                compact = true,
                modifier = Modifier.weight(1.25f),
                onSelectModel = onSelectModel
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            RoleTriangleDropdown(
                activeRole = activeRole,
                buttonTag = "vika_role_dropdown_btn",
                compact = true,
                modifier = Modifier.weight(1.1f),
                onSelectRole = onSelectRole
            )
            ReasoningTriangleDropdown(
                reasoningLevel = reasoningLevel,
                buttonTag = "vika_reasoning_dropdown_btn",
                compact = true,
                modifier = Modifier.weight(0.95f),
                onSelectReasoning = onSelectReasoning
            )
        }
    }
}

@Composable
internal fun ProviderTriangleDropdown(
    activeProvider: AiProvider,
    configuredProviders: Set<AiProvider>,
    hasActiveKey: Boolean,
    buttonTag: String,
    compact: Boolean,
    modifier: Modifier = Modifier,
    onSelectProvider: (AiProvider) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val dotColor = if (hasActiveKey) CtrlGreen else CtrlAmber

    Box(modifier = modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 48.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(CtrlCard)
                .border(1.dp, if (hasActiveKey) CtrlGreen.copy(alpha = 0.55f) else CtrlBorder, RoundedCornerShape(10.dp))
                .clickable { expanded = true }
                .padding(horizontal = if (compact) 8.dp else 12.dp, vertical = 6.dp)
                .testTag(buttonTag),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(dotColor)
                )
                Column(modifier = Modifier.weight(1f)) {
                    if (!compact) {
                        Text(
                            text = "ПРОВАЙДЕР",
                            color = CtrlMuted,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 8.sp
                        )
                    }
                    Text(
                        text = if (compact) activeProvider.shortBadge else activeProvider.displayName,
                        color = Color.White,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = if (compact) 10.sp else 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Icon(
                imageVector = Icons.Default.ArrowDropDown,
                contentDescription = "Выбрать провайдера ИИ",
                tint = CtrlCyan,
                modifier = Modifier.size(20.dp)
            )
        }

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier
                .widthIn(min = 230.dp, max = 300.dp)
                .background(CtrlCard)
                .border(1.dp, CtrlBorder, RoundedCornerShape(12.dp))
        ) {
            AiProvider.values().forEach { provider ->
                val isSelected = provider == activeProvider
                val hasSlotKey = configuredProviders.contains(provider)
                DropdownMenuItem(
                    modifier = Modifier.testTag("vika_provider_option_${provider.id}"),
                    text = {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 6.dp)) {
                                Text(
                                    text = provider.displayName,
                                    color = if (isSelected) CtrlGreen else Color.White,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 11.sp
                                )
                                Text(
                                    text = if (hasSlotKey) "🔑 Ключ сохранён" else "Нет ключа",
                                    color = if (hasSlotKey) CtrlGreen else CtrlMuted,
                                    fontSize = 9.sp
                                )
                            }
                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = "Выбран",
                                    tint = CtrlGreen,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    },
                    onClick = {
                        expanded = false
                        onSelectProvider(provider)
                    }
                )
            }
        }
    }
}

@Composable
internal fun ModelTriangleDropdown(
    activeProvider: AiProvider,
    selectedModel: String,
    discoveredModels: List<ByokManager.DiscoveredModel>,
    buttonTag: String,
    compact: Boolean,
    modifier: Modifier = Modifier,
    onSelectModel: (String) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    var searchQuery by remember(activeProvider, expanded) { mutableStateOf("") }
    val mergedModels = remember(activeProvider, discoveredModels) {
        val curated = AiProviderCatalog.curatedModelsFor(activeProvider)
        if (discoveredModels.isEmpty()) curated else (discoveredModels + curated).distinctBy { it.id }
    }
    val visibleModels = remember(mergedModels, searchQuery) {
        val q = searchQuery.trim().lowercase()
        if (q.isEmpty()) mergedModels
        else mergedModels.filter { m ->
            m.id.lowercase().contains(q) || m.displayName.lowercase().contains(q)
        }
    }
    val shortModelLabel = remember(selectedModel) {
        selectedModel.substringAfterLast('/').removePrefix("models/")
    }

    Box(modifier = modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 48.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(CtrlCard)
                .border(1.dp, CtrlCyan.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                .clickable { expanded = true }
                .padding(horizontal = if (compact) 8.dp else 12.dp, vertical = 6.dp)
                .testTag(buttonTag),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                if (!compact) {
                    Text(
                        text = "МОДЕЛЬ (${activeProvider.shortBadge.uppercase()})",
                        color = CtrlMuted,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 8.sp
                    )
                }
                Text(
                    text = if (compact) shortModelLabel else selectedModel,
                    color = CtrlCyan,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = if (compact) 10.sp else 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Icon(
                imageVector = Icons.Default.ArrowDropDown,
                contentDescription = "Выбрать модель ИИ",
                tint = CtrlCyan,
                modifier = Modifier.size(20.dp)
            )
        }

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier
                .widthIn(min = 260.dp, max = 330.dp)
                .heightIn(max = 380.dp)
                .background(CtrlCard)
                .border(1.dp, CtrlBorder, RoundedCornerShape(12.dp))
        ) {
            if (mergedModels.size > 10) {
                Box(modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text("Поиск модели...", fontSize = 10.sp, color = CtrlMuted) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("vika_model_search_input"),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = CtrlCyan,
                            unfocusedBorderColor = CtrlBorder,
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White
                        )
                    )
                }
            }
            visibleModels.take(40).forEachIndexed { idx, m ->
                val isCur = selectedModel == m.id
                val vision = AiProviderCatalog.inferVisionSupport(activeProvider, m.id, m.description)
                DropdownMenuItem(
                    modifier = Modifier.testTag("vika_model_option_$idx"),
                    text = {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 6.dp)) {
                                Text(
                                    text = m.id,
                                    color = if (isCur) CtrlGreen else Color.White,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 10.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (m.displayName.isNotBlank() && m.displayName != m.id) {
                                    Text(
                                        text = m.displayName,
                                        color = CtrlMuted,
                                        fontSize = 9.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            VisionSupportBadge(vision)
                            if (isCur) {
                                Spacer(modifier = Modifier.width(4.dp))
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = "Выбрана",
                                    tint = CtrlGreen,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    },
                    onClick = {
                        expanded = false
                        onSelectModel(m.id)
                    }
                )
            }
        }
    }
}

@Composable
internal fun VisionSupportBadge(support: VisionSupport) {
    val color = when (support) {
        VisionSupport.YES -> CtrlGreen
        VisionSupport.NO -> CtrlMuted
        VisionSupport.UNKNOWN -> CtrlAmber
    }
    Surface(
        color = color.copy(alpha = 0.14f),
        shape = RoundedCornerShape(6.dp)
    ) {
        Text(
            text = support.shortRu,
            color = color,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            fontSize = 8.sp,
            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
            maxLines = 1
        )
    }
}

@Composable
internal fun RoleTriangleDropdown(
    activeRole: VikaRolePreset,
    buttonTag: String,
    compact: Boolean,
    modifier: Modifier = Modifier,
    onSelectRole: (VikaRolePreset) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }

    Box(modifier = modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 48.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(CtrlCard)
                .border(1.dp, CtrlAmber.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                .clickable { expanded = true }
                .padding(horizontal = if (compact) 8.dp else 12.dp, vertical = 6.dp)
                .testTag(buttonTag),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                if (!compact) {
                    Text(
                        text = "РОЛЬ / СТИЛЬ ВИКИ",
                        color = CtrlMuted,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 8.sp
                    )
                }
                Text(
                    text = activeRole.titleRu,
                    color = CtrlAmber,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = if (compact) 10.sp else 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Icon(
                imageVector = Icons.Default.ArrowDropDown,
                contentDescription = "Выбрать роль Вики",
                tint = CtrlAmber,
                modifier = Modifier.size(20.dp)
            )
        }

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier
                .widthIn(min = 230.dp, max = 300.dp)
                .background(CtrlCard)
                .border(1.dp, CtrlBorder, RoundedCornerShape(12.dp))
        ) {
            VikaRolePreset.values().forEachIndexed { idx, role ->
                val isCur = role == activeRole
                if (role == VikaRolePreset.CUSTOM && idx > 0) {
                    HorizontalDivider(color = CtrlBorder)
                }
                DropdownMenuItem(
                    modifier = Modifier.testTag("vika_role_option_${role.id}"),
                    text = {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 6.dp)) {
                                Text(
                                    text = role.titleRu,
                                    color = if (isCur) CtrlAmber else Color.White,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 11.sp
                                )
                                Text(
                                    text = role.subtitleRu,
                                    color = CtrlMuted,
                                    fontSize = 9.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (isCur) {
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = "Выбрана",
                                    tint = CtrlAmber,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    },
                    onClick = {
                        expanded = false
                        onSelectRole(role)
                    }
                )
            }
        }
    }
}

@Composable
internal fun ReasoningTriangleDropdown(
    reasoningLevel: ReasoningLevel,
    buttonTag: String,
    compact: Boolean,
    modifier: Modifier = Modifier,
    onSelectReasoning: (ReasoningLevel) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }

    Box(modifier = modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 48.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(CtrlCard)
                .border(1.dp, CtrlCyan.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                .clickable { expanded = true }
                .padding(horizontal = if (compact) 8.dp else 12.dp, vertical = 6.dp)
                .testTag(buttonTag),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                if (!compact) {
                    Text(
                        text = "УРОВЕНЬ РАССУЖДЕНИЯ ИИ",
                        color = CtrlMuted,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 8.sp
                    )
                }
                Text(
                    text = if (compact) "Думка: ${reasoningLevel.shortRu}" else reasoningLevel.titleRu,
                    color = CtrlCyan,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = if (compact) 10.sp else 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Icon(
                imageVector = Icons.Default.ArrowDropDown,
                contentDescription = "Выбрать уровень рассуждения",
                tint = CtrlCyan,
                modifier = Modifier.size(20.dp)
            )
        }

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier
                .widthIn(min = 230.dp, max = 300.dp)
                .background(CtrlCard)
                .border(1.dp, CtrlBorder, RoundedCornerShape(12.dp))
        ) {
            ReasoningLevel.values().forEach { level ->
                val isCur = level == reasoningLevel
                DropdownMenuItem(
                    modifier = Modifier.testTag("vika_reasoning_option_${level.id}"),
                    text = {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 6.dp)) {
                                Text(
                                    text = level.titleRu,
                                    color = if (isCur) CtrlGreen else Color.White,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 11.sp
                                )
                                Text(
                                    text = level.subtitleRu,
                                    color = CtrlMuted,
                                    fontSize = 9.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (isCur) {
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = "Выбран",
                                    tint = CtrlGreen,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    },
                    onClick = {
                        expanded = false
                        onSelectReasoning(level)
                    }
                )
            }
        }
    }
}
