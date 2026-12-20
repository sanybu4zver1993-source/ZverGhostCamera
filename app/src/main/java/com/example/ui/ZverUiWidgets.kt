package com.example.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.ZverColors

/**
 * Circular '?' help button that keeps a sleek visual badge inside a full 48.dp
 * interactive touch target. Tapping opens a dark scrollable M3 AlertDialog.
 */
@Composable
fun CompactInfoHelpButton(
    title: String,
    body: String,
    modifier: Modifier = Modifier,
    accent: Color = ZverColors.Cyan,
    testTag: String? = null,
    dialogTag: String? = null,
    closeButtonTag: String? = null,
    contentDescriptionText: String = "Справка: $title"
) {
    var open by remember { mutableStateOf(false) }

    Box(
        modifier = modifier
            .then(if (testTag != null) Modifier.testTag(testTag) else Modifier)
            .minimumInteractiveComponentSize()
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .clip(CircleShape)
            .semantics { contentDescription = contentDescriptionText }
            .clickable(role = Role.Button) { open = true },
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(22.dp)
                .clip(CircleShape)
                .background(accent.copy(alpha = 0.14f))
                .border(1.dp, accent.copy(alpha = 0.65f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "?",
                color = accent,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
                maxLines = 1
            )
        }
    }

    if (open) {
        AlertDialog(
            onDismissRequest = { open = false },
            modifier = if (dialogTag != null) Modifier.testTag(dialogTag) else Modifier,
            containerColor = ZverColors.Surface,
            shape = RoundedCornerShape(12.dp),
            title = {
                Text(
                    text = title,
                    color = accent,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace
                )
            },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState())
                ) {
                    SelectionContainer {
                        Text(
                            text = body,
                            color = ZverColors.TextPrimary,
                            fontSize = 12.sp,
                            lineHeight = 17.sp
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { open = false },
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .then(if (closeButtonTag != null) Modifier.testTag(closeButtonTag) else Modifier)
                ) {
                    Text(
                        text = "ПОНЯТНО",
                        color = accent,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }
        )
    }
}

/**
 * Collapsible dark card section with a triangle toggle (▼/▶), optional compact badge,
 * and optional inline '?' help button. Preserves a 48.dp minimum header touch target.
 */
@Composable
fun CollapsibleSectionCard(
    title: String,
    modifier: Modifier = Modifier,
    badgeText: String? = null,
    badgeColor: Color = ZverColors.TextMuted,
    accent: Color = ZverColors.Cyan,
    borderColor: Color = ZverColors.Border,
    containerColor: Color = ZverColors.Surface,
    initiallyExpanded: Boolean = false,
    helpTitle: String? = null,
    helpBody: String? = null,
    headerTestTag: String? = null,
    helpTestTag: String? = null,
    helpDialogTag: String? = null,
    contentPadding: PaddingValues = PaddingValues(start = 10.dp, end = 10.dp, bottom = 10.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    var expanded by rememberSaveable(title, headerTestTag) { mutableStateOf(initiallyExpanded) }

    Surface(
        modifier = modifier.fillMaxWidth(),
        color = containerColor,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, if (expanded) accent.copy(alpha = 0.35f) else borderColor)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp)
                    .then(if (headerTestTag != null) Modifier.testTag(headerTestTag) else Modifier)
                    .clickable(role = Role.Button) { expanded = !expanded }
                    .padding(start = 10.dp, end = if (helpBody != null) 2.dp else 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (expanded) "▼" else "▶",
                    color = accent,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = title,
                    color = if (expanded) accent else ZverColors.TextPrimary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (!badgeText.isNullOrBlank()) {
                    Spacer(modifier = Modifier.width(6.dp))
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(badgeColor.copy(alpha = 0.14f))
                            .border(1.dp, badgeColor.copy(alpha = 0.4f), RoundedCornerShape(6.dp))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = badgeText,
                            color = badgeColor,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace,
                            maxLines = 1
                        )
                    }
                }
                if (!helpBody.isNullOrBlank()) {
                    CompactInfoHelpButton(
                        title = helpTitle ?: title,
                        body = helpBody,
                        accent = accent,
                        testTag = helpTestTag,
                        dialogTag = helpDialogTag
                    )
                }
            }

            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(contentPadding),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    content = content
                )
            }
        }
    }
}

/**
 * Visually compact pill button centered inside an accessible 48.dp touch target.
 * Keeps dense toolbars and dialogs neat while passing all accessibility height checks.
 */
@Composable
fun CompactPillButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    containerColor: Color = ZverColors.Cyan,
    contentColor: Color = ZverColors.Obsidian,
    borderColor: Color? = null,
    enabled: Boolean = true,
    visualHeight: Dp = 36.dp,
    fontSize: TextUnit = 10.sp,
    horizontalPadding: Dp = 10.dp,
    testTag: String? = null
) {
    val bg = if (enabled) containerColor else ZverColors.SurfaceElevated
    val fg = if (enabled) contentColor else ZverColors.TextMuted
    val stroke = borderColor?.let {
        BorderStroke(1.dp, if (enabled) it else ZverColors.Border)
    }
    Box(
        modifier = modifier
            .then(if (testTag != null) Modifier.testTag(testTag) else Modifier)
            .minimumInteractiveComponentSize()
            .defaultMinSize(minHeight = 48.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            modifier = Modifier.height(visualHeight),
            color = bg,
            shape = RoundedCornerShape(7.dp),
            border = stroke
        ) {
            Box(
                modifier = Modifier.padding(horizontal = horizontalPadding),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label,
                    color = fg,
                    fontSize = fontSize,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/**
 * Compact header row for inline subsection titles with an optional '?' help button.
 */
@Composable
fun CompactSectionHeaderRow(
    title: String,
    modifier: Modifier = Modifier,
    accent: Color = ZverColors.Cyan,
    helpTitle: String? = null,
    helpBody: String? = null,
    helpTestTag: String? = null,
    helpDialogTag: String? = null,
    trailing: (@Composable () -> Unit)? = null
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            color = accent,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (trailing != null) {
            trailing()
        }
        if (!helpBody.isNullOrBlank()) {
            CompactInfoHelpButton(
                title = helpTitle ?: title,
                body = helpBody,
                accent = accent,
                testTag = helpTestTag,
                dialogTag = helpDialogTag
            )
        }
    }
}
