package com.example

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.example.assist.AiProvider
import com.example.assist.ByokManager
import com.example.assist.CascadeConfig
import com.example.assist.TransportRoutePolicy
import com.example.ui.CollapsibleSectionCard
import com.example.ui.CompactInfoHelpButton
import com.example.ui.CompactPillButton
import com.example.ui.GhostSettingsDialog
import com.example.ui.GhostVaultUiState
import com.example.ui.PcbLabDialog
import com.example.ui.SecretSplitDialog
import com.example.ui.SelfTestDialog
import com.example.ui.SettingsTab
import com.example.ui.StegoCarrierDialog
import com.example.ui.VaultContourTabsRow
import com.example.ui.VaultTab
import com.example.ui.VikaEngineSheet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w360dp-h800dp")
class PartXUiCompactionAndHelpTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Test
    fun compactInfoHelpButton_has48dpTouchTargetAndOpensHelpDialog() {
        composeTestRule.setContent {
            CompactInfoHelpButton(
                title = "Тестовая справка",
                body = "Подробное описание режима без перегрузки экрана.",
                testTag = "test_help_btn",
                dialogTag = "test_help_dialog",
                closeButtonTag = "test_help_close_btn"
            )
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("test_help_btn")
            .assertIsDisplayed()
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Подробное описание режима без перегрузки экрана.").assertIsDisplayed()
        composeTestRule.onNodeWithTag("test_help_close_btn")
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Подробное описание режима без перегрузки экрана.").assertDoesNotExist()
    }

    @Test
    fun collapsibleSectionCard_togglesContentAndShowsHelpDialog() {
        composeTestRule.setContent {
            CollapsibleSectionCard(
                title = "СВОРАЧИВАЕМЫЙ БЛОК",
                initiallyExpanded = false,
                helpTitle = "Помощь по блоку",
                helpBody = "Текст подсказки внутри AlertDialog.",
                headerTestTag = "collapse_header",
                helpTestTag = "collapse_help_btn"
            ) {
                Text("Скрытое содержимое")
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Скрытое содержимое").assertDoesNotExist()
        composeTestRule.onNodeWithTag("collapse_header")
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Скрытое содержимое").assertIsDisplayed()

        composeTestRule.onNodeWithTag("collapse_help_btn")
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Текст подсказки внутри AlertDialog.").assertIsDisplayed()
    }

    @Test
    fun compactPillButton_enforces48dpTouchTarget() {
        var clicked = false
        composeTestRule.setContent {
            CompactPillButton(
                label = "ВКЛ",
                onClick = { clicked = true },
                visualHeight = 32.dp,
                testTag = "compact_pill_btn"
            )
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("compact_pill_btn")
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        composeTestRule.waitForIdle()

        assertTrue(clicked)
    }

    @Test
    fun ghostSettingsDialog_sectionsCollapseAndHelpDialogsOpen() {
        composeTestRule.setContent {
            GhostSettingsDialog(
                onDismiss = {},
                onStatusMessage = {}
            )
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("settings_sec3_header")
            .performScrollTo()
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)
        composeTestRule.onNodeWithTag("settings_sec4_header")
            .performScrollTo()
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)

        // Expand section 4 to verify inner camouflage button reveals cleanly
        composeTestRule.onNodeWithTag("settings_sec4_header").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_open_selftest_btn")
            .performScrollTo()
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)

        // Verify Modes Guide '?' help dialog opens
        composeTestRule.onNodeWithText(SettingsTab.MODES_GUIDE.titleRu).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_modes_help_btn")
            .assertIsDisplayed()
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("О режимах камеры ZVER").assertIsDisplayed()
    }

    @Test
    fun pcbLabDialog_compact3BandDropdowns_updateResistanceCalculation() {
        composeTestRule.setContent {
            PcbLabDialog(
                initialBitmap = null,
                onSavedToVault = {},
                onDismiss = {}
            )
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("pcb_header_help_btn")
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)
        composeTestRule.onNodeWithTag("pcb_band1_btn")
            .performScrollTo()
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)
        composeTestRule.onNodeWithTag("pcb_band2_btn")
            .performScrollTo()
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)
        composeTestRule.onNodeWithTag("pcb_bandmult_btn")
            .performScrollTo()
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)

        // Change Band 1 from Brown to Yellow ("Жёлтый", unique label) via compact dropdown
        composeTestRule.onNodeWithTag("pcb_band1_btn").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Жёлтый").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("ИТОГ: 4", substring = true).assertIsDisplayed()
    }

    @Test
    fun stegoCarrierDialog_enforces48dpTargetsAndHelpPopup() {
        val dummyBmp = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        try {
            composeTestRule.setContent {
                StegoCarrierDialog(
                    sourceBitmap = dummyBmp,
                    onSavedToVault = {},
                    onDismiss = {}
                )
            }
            composeTestRule.waitForIdle()

            composeTestRule.onNodeWithTag("stego_header_help_btn")
                .assertWidthIsAtLeast(48.dp)
                .assertHeightIsAtLeast(48.dp)
                .performClick()
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithText("Стего-контейнер (PixelKnot)").assertIsDisplayed()
            composeTestRule.onNodeWithText("ПОНЯТНО").performClick()
            composeTestRule.waitForIdle()

            composeTestRule.onNodeWithTag("stego_mode_embed")
                .assertIsDisplayed()
                .assertHeightIsAtLeast(48.dp)
            composeTestRule.onNodeWithTag("stego_mode_extract")
                .assertIsDisplayed()
                .assertHeightIsAtLeast(48.dp)
                .performClick()
            composeTestRule.waitForIdle()

            composeTestRule.onNodeWithTag("stego_pick_external_btn")
                .assertIsDisplayed()
                .assertHeightIsAtLeast(48.dp)
            composeTestRule.onNodeWithTag("stego_extract_btn")
                .assertIsDisplayed()
                .assertHeightIsAtLeast(48.dp)
        } finally {
            dummyBmp.recycle()
        }
    }

    @Test
    fun secretSplitDialog_compactPillsAndHelpPopup() {
        composeTestRule.setContent {
            SecretSplitDialog(
                onStatusMessage = {},
                onDismiss = {}
            )
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("split_header_help_btn")
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Сплит-ключ GF256 (Шамир)").assertIsDisplayed()
        composeTestRule.onNodeWithText("ПОНЯТНО").performClick()
        composeTestRule.waitForIdle()

        listOf(
            "split_mode_create",
            "split_mode_combine",
            "split_scheme_2_3",
            "split_scheme_2_4",
            "split_scheme_3_5"
        ).forEach { tag ->
            composeTestRule.onNodeWithTag(tag)
                .assertIsDisplayed()
                .assertHeightIsAtLeast(48.dp)
        }

        composeTestRule.onNodeWithTag("split_scheme_3_5").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("РАЗБИТЬ (3/5)").assertIsDisplayed()
    }

    @Test
    fun selfTestDialog_headerHelpAndExpandableDiagnosticItems() {
        composeTestRule.setContent {
            SelfTestDialog(
                boundUseCasesSummary = "Preview + ImageCapture",
                eglRecordableOk = true,
                onStatusMessage = {},
                onDismiss = {}
            )
        }
        composeTestRule.waitUntil(timeoutMillis = 25_000L) {
            composeTestRule.onAllNodes(hasText("ПРОФИЛЬ ОЗУ 4 ГБ")).fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("selftest_header_help_btn")
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Самодиагностика ZVER").assertIsDisplayed()
        composeTestRule.onNodeWithText("ПОНЯТНО").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("selftest_item_0")
            .assertIsDisplayed()
            .performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("📌 ЭТАЛОН").assertIsDisplayed()
        composeTestRule.onNodeWithText("🧪 ПЕСОЧНИЦА").assertIsDisplayed()
        composeTestRule.onNodeWithText("КОПИЯ").assertIsDisplayed()
        composeTestRule.onNodeWithText("ПОВТОР").assertIsDisplayed()
    }

    @Test
    fun vikaEngineSheet_collapsedCascadeExpandsAndHelpOpens() {
        composeTestRule.setContent {
            VikaEngineSheet(
                context = context,
                activeProvider = AiProvider.GEMINI,
                configuredProviders = setOf(AiProvider.GEMINI),
                keyCounts = mapOf(AiProvider.GEMINI to 0),
                keyPool = emptyList(),
                providerRoutePolicies = emptyMap<AiProvider, TransportRoutePolicy>(),
                cascadeConfig = CascadeConfig(),
                transportConfig = ByokManager.ProxyTransportConfig(),
                onSelectProvider = {},
                onStatusMessage = {},
                onDismiss = {}
            )
        }
        composeTestRule.waitForIdle()

        // Cascade is collapsed initially
        composeTestRule.onNodeWithTag("vika_cascade_allow_gemini").assertDoesNotExist()
        composeTestRule.onNodeWithTag("vika_engine_cascade_header")
            .performScrollTo()
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("vika_cascade_allow_gemini")
            .performScrollTo()
            .assertIsDisplayed()

        // Pool help popup opens
        composeTestRule.onNodeWithTag("vika_engine_pool_help_btn")
            .performScrollTo()
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Мультиключевой пул Gemini").assertIsDisplayed()
    }

    @Test
    fun vaultContourTabsRow_48dpTargetsAndSwitchesTabs() {
        lateinit var capturedState: GhostVaultUiState
        composeTestRule.setContent {
            val state = remember {
                GhostVaultUiState(
                    forceSetupFlow = false,
                    initialUnlockedProfile = null,
                    initialActiveTab = VaultTab.DISK
                ).also { capturedState = it }
            }
            VaultContourTabsRow(state = state)
        }
        composeTestRule.waitForIdle()

        listOf("vault_tab_disk", "vault_tab_ram", "vault_tab_monolith").forEach { tag ->
            composeTestRule.onNodeWithTag(tag)
                .assertIsDisplayed()
                .assertHeightIsAtLeast(48.dp)
        }

        composeTestRule.onNodeWithTag("vault_tab_monolith").performClick()
        composeTestRule.waitForIdle()
        assertEquals(VaultTab.MONOLITH, capturedState.activeTab)
    }
}
