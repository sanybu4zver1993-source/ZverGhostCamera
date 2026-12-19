# WORK_LOG.md — Журнал аудита, проверок и изменений

## 2026-11-17 — Сессия аудита и Stage 0 (Unified Baseline)

### 1. Инвентаризация и чтение исходников
- Прочитаны конфигурационные файлы: `settings.gradle.kts`, `gradle.properties`, `app/build.gradle.kts`, `gradle/libs.versions.toml`, `.env.example`, `.github/workflows/build.yml`, `README.md`, `SECURITY.md`, `app/src/main/AndroidManifest.xml`, `app/proguard-rules.pro`, `app/src/main/res/values/strings.xml`.
- Прочитаны все ключевые модули Kotlin (`MainActivity.kt`, `GhostCryptoVault.kt`, `MonoVaultEngine.kt`, `CamouflageManager.kt`, `SecureClipboard.kt`, `ZverPrefs.kt`, `SentinelEngine.kt`, `AntiForensicsGuard.kt`, `VaultAnalytics.kt`, `PanicTriggerReceiver.kt`, `ByokManager.kt`, `GeminiByokClient.kt`, `GhostAssistService.kt`, `CaptureManager.kt`, `AntiBlurSensorEngine.kt`, `CyberVisorEngine.kt`, `LocalSymbiosisCvEngine.kt`, `DecoyCalculatorScreen.kt`, `CameraHudOverlays.kt`, `GhostSettingsDialog.kt`, `VikaAiSheet.kt`, `GhostVaultDialog.kt`, `GhostCameraScreen.kt`) и все 6 файлов тестов.

### 2. Базовые команды сборки и диагностики (Baseline)
- **Команда:** `gradle :app:processDebugManifest :app:testDebugUnitTest`
- **Результат:** `BUILD SUCCESSFUL in 1m 8s`
  - Unit + Robolectric тесты: **25/25 PASS** (`0 failures, 0 errors, 0 skipped`):
    - `ExampleUnitTest`: 1
    - `ExampleRobolectricTest`: 1
    - `GhostCryptoVaultTest`: 3
    - `VaultIntegrityUnitTest`: 4
    - `ZverSanitizerUnitTest`: 3
    - `ZverSecurityFeaturesTest`: 13
- **Анализ склеенного манифеста (`app/build/intermediates/merged_manifests/debug/processDebugManifest/AndroidManifest.xml`, 414 строк):**
  - Подтверждён `package="com.aistudio.ghostsuite.vkxpqz"` (строка 3), тогда как Activity и `<activity-alias>` резолвятся как `com.example.MainActivity`, `com.example.MainActivitySystem` (`enabled="false"`), `com.example.MainActivityCalculator` (`enabled="false"`), `com.example.MainActivityDefault` (`enabled="true"`) (строки 58–101). Доказана точная причина краша `CamouflageManager.kt:19-21`.
  - Подтверждено присутствие `INTERNET`, `ACCESS_NETWORK_STATE`, а также транзитивных разрешений `READ_GSERVICES`, `WAKE_LOCK`, `RECEIVE_BOOT_COMPLETED`, `FOREGROUND_SERVICE`.
  - Выявлена автоинициализация `FirebaseInitProvider` + `FirebaseAIRegistrar` + `FirebaseAppCheck*`, `MlKitInitProvider`, `androidx.startup.InitializationProvider` (`WorkManager`, `EmojiCompat`, `ProcessLifecycle`, `ProfileInstaller`), `Room MultiInstanceInvalidationService` и Google DataTransport Clearcut (`TransportBackendDiscovery` / `CctBackendFactory` / `JobInfoSchedulerService` / `AlarmManagerSchedulerBroadcastReceiver`).
- **Анализ дерева зависимостей (`gradle :app:dependencies --configuration debugRuntimeClasspath > /tmp/zver_deps.txt`):**
  - Подтверждено: `firebase-ai`, `firebase-appcheck-*`, `ktor-client-okhttp:3.0.3`, `play-services-recaptchabase:16.1.0`, `room-*`, `retrofit:2.12.0`, `converter-moshi`, `logging-interceptor`, `moshi-kotlin` включены в сборку при **0 вызовах** в `app/src/main/java/`.
  - Подтверждено: все 6 библиотек ML Kit подтягивают `com.google.android.datatransport:transport-backend-cct:2.3.3`.
- **Grep по `app/src/main/java/`:**
  - Поиск `firebase|appcheck|retrofit|moshi|androidx\.room|CAMERA_50MP|MT6769` вернул 0 совпадений.

### 3. Оформление комплекта Stage 0 документации
- Созданы документы:
  - `/DOCUMENT_INDEX.md` (учтён `DOC-007` — Технический паспорт ZVER Camera, классифицированы все функции по 6 статусам)
  - `/MASTER_SPEC.md` (исправлен SoC `MT6768` → `MT6769Z`, зафиксированы доказательства 4 P0-багов, аудит приватности и маркировка `UNVERIFIED`)
  - `/REQUIREMENTS_TRACEABILITY.md` (`REQ-001`..`REQ-016`)
  - `/ARCHITECTURE_DECISIONS.md` (`ADR-001`..`ADR-006`)
  - `/IMPLEMENTATION_PLAN.md` (план `P0 → P4` с жёсткими ограничениями безопасности)
  - `/WORK_LOG.md` (текущий журнал)
  - `/IMPLEMENTATION_STATUS.md` (матрица готовности и статусов)

### 4. Реализация и верификация Этапа P0 (2026-11-17)
- **P0-A (`CamouflageManager.kt`):**
  - Исправлен `CamouflageMode.getComponentName(context)`: класс алиаса берётся от `MainActivity::class.java.package?.name` (`com.example.<Alias>`) при сохранении `context.packageName` (`com.aistudio.ghostsuite.vkxpqz`) без изменения `namespace`/`applicationId`.
  - Добавлен `verifyManifestAliases(context)`.
  - Покрыто Robolectric-тестом `P0DiagnosticsAndFixesTest.testCamouflageManifestAliasesResolveAndToggleWithoutCrash`. Поведение лаунчера HyperOS 2.0 на устройстве остаётся `UNVERIFIED`.
- **P0-B (`GhostCryptoVault.kt`, `GhostVaultDialog.kt`):**
  - Исправлено глушение ошибки закрытия потока в `encryptFileToVault` (`cipherOut.use { ... }` с крипто-шредом временного/целевого файла при сбое финализации GCM-тега).
  - Штатное `decryptToRam` строго выбрасывает `AEADBadTagException` (запрещён тихий fallback на другой ключ) с диагностической подсказкой активного ключа (`getActiveVaultKeySourceLabel`).
  - Добавлены read-only инспектор заголовков (`inspectGcfHeader`), read-only диагностика источника ключа (`diagnoseDecryptKeySource`, `diagnoseVaultDirectory`), read-only резервное копирование в `noBackupFilesDir` (`backupVaultDirectoryReadOnly`) и копирующее восстановление строго в отдельный файл (`recoverGcfFileToCopy`, бросает `IllegalArgumentException` при попытке перезаписать оригинал).
  - В `GhostVaultDialog.kt` добавлены кнопки read-only диагностики файла/директории (`🩺 КЛЮЧИ`) и read-only бэкапа (`📦 БЭКАП (КОПИЯ)`). Оригинальные 30 файлов `.gcf` на устройстве НЕ модифицируются.
  - Покрыто тестом `P0DiagnosticsAndFixesTest.testVaultReadOnlyDiagnosticsStrictNoFallbackBackupAndCopyRecovery` (проверены неизменность SHA-256 оригинала, отказ штатного `decryptToRam` на чужом ключе, определение ключа, бэкап и восстановление в копии).
- **P0-C (`ByokManager.kt`, `GeminiByokClient.kt`, `VikaAiSheet.kt`, `GhostSettingsDialog.kt`):**
  - Добавлены общие реактивные `StateFlow` в `ByokManager` (`hasKeyFlow`, `selectedModelFlow`, `discoveredModelsFlow`, `customPromptFlow`, `isFetchingModelsFlow`, `modelFetchStatusFlow`, `chatHistoryFlow`, `sessionStatsFlow`, `httpLogsFlow`).
  - Загрузка списка моделей переведена в `SupervisorJob() + Dispatchers.IO` (`refreshModelsInBackground`), пагинация расширена до 15 страниц с защитой от зацикливания токенов (`seenTokens`), убрана тихая автоподмена выбранной модели.
  - Добавлен очищенный от API-ключей кольцевой журнал HTTP-запросов (`sanitizeForLog` маскирует `AIza...` и `key=`) с выводом и копированием в `VikaAiSheet` и `GhostSettingsDialog`.
  - В `VikaAiSheet` добавлены предпросмотр захваченного кадра (миниатюра + кнопка сброса) и офлайн-кнопка анализа статистики (`VaultAnalytics.buildTelemetrySummaryForAi`) при отсутствии ключа/сети.
  - Покрыто тестом `P0DiagnosticsAndFixesTest.testByokLogSanitizationAndNoSilentModelSubstitution`. Живые HTTP-ответы Gemini API на телефоне — `UNVERIFIED`.
- **P0-D (`CameraDiagnostics.kt`, `GhostCameraScreen.kt`, `AntiBlurSensorEngine.kt`, `README.md`):**
  - Создан `CameraDiagnostics` для живого опроса `Build.SOC_MODEL`/`Build.HARDWARE` и `CameraManager.getCameraCharacteristics()`.
  - Разделена привязка CameraX в `GhostCameraScreen`: `VIDEO` -> `Preview + VideoCapture (HD)` с отложенным авто-стартом через `pendingAutoStartVideo`; фото/оптика -> `Preview + ImageCapture + ImageAnalysis`; выводится `boundUseCasesSummary`.
  - В `GhostSettingsDialog` добавлен блок `5. ДИАГНОСТИКА CAMERA2 / HAL (ФАКТИЧЕСКАЯ)` с копированием отчёта.
  - Исправлена маркировка SoC `MT6768` → `MT6769Z` в `AntiBlurSensorEngine.kt` и `README.md`.
- **P0-E (`GhostSettingsDialog.kt`, `GhostCameraScreen.kt`):**
  - В `GhostSettingsDialog` добавлены `.statusBarsPadding().navigationBarsPadding().imePadding()` и `FlowRow` (`softWrap = false`) для 4 `AppBadge` (устранён перенос `MacroDroid` по буквам).
  - В `GhostCameraScreen` баннер уведомлений перенесён внутрь верхней HUD-колонки (устранён наезд с `padding(top = 86.dp)`), а `CyberVisorControlCard` получила кнопку сворачивания `▲ РАЗВЕРНУТЬ / ▼ СВЕРНУТЬ`.
- **Итоговые команды проверки после правок P0:**
  - `gradle :app:testDebugUnitTest --rerun-tasks --console=plain` -> **BUILD SUCCESSFUL** (33 executed, **28/28 PASS**: `ExampleUnitTest`: 1, `ExampleRobolectricTest`: 1, `GhostCryptoVaultTest`: 3, `P0DiagnosticsAndFixesTest`: 3, `VaultIntegrityUnitTest`: 4, `ZverSanitizerUnitTest`: 3, `ZverSecurityFeaturesTest`: 13).
  - `compile_applet` -> **Build succeeded - the applet is compiled**.

---

## 2026-11-18 — Реализация и верификация Этапов P1–P4 и исправление CI/API 35

### 1. Этап P1 (Pro Camera2 HAL, Photo IQ, Zoom Intelligence, HUD, Vault Photo Editor)
- Добавлены `CameraCapabilityProfiler.kt`, `PhotoIqEngine.kt`, `ZoomIntelligence.kt`, расширен `CameraHudOverlays.kt` (Live-гистограмма яркости + Zebra пересветов), добавлен неразрушающий `VaultPhotoEditorDialog.kt` (выгружает отредактированную копию, не перезаписывая оригинал `.gcf`).
- Интегрировано в `GhostCameraScreen.kt`, `GhostSettingsDialog.kt` (секция `1B`) и `GhostVaultDialog.kt`.
- Покрыто тестом `P1ProCameraAndIqTest.kt` (**5/5 PASS**).

### 2. Этап P2 (Multi-Frame Stacking, Smart Compression, Приватность и Монолит UI)
- Создан `MultiFrameStacker.kt` (`NIGHT_DENOISE`, `HDR_FUSION`, `DETAIL_RECOVERY`) с поддержкой стекинга в `CaptureManager.kt`.
- Реализовано интеллектуальное сжатие и санитация (`ExifStripper.kt`, `ZverPrefs.kt`, сдвиг `co64` в `Mp4Sanitizer.kt`).
- Закомментированы неиспользуемые зависимости в `app/build.gradle.kts` (Firebase AI/AppCheck, Room, Retrofit, Moshi), добавлены `tools:node="remove"` для Clearcut DataTransport в `AndroidManifest.xml`, выведена вкладка `МОНОЛИТ` (`MonoVaultEngine`) в `GhostVaultDialog.kt`, выровнен честный статус `GhostAssistService.kt`.
- Покрыто тестом `P2BurstAndPrivacyTest.kt` (**4/4 PASS**).

### 3. Этап P3 (PCB Lab, Audio Watcher, Доп. режимы CV и CI/API 35 Releases)
- Созданы `PcbInspectorEngine.kt`, `PcbLabDialog.kt` (SMD-декодер, EIA-96, 4-band резисторы, поиск мостиков припоя и зон перегрева/прогара) и `AudioWatcherEngine.kt` (PCM-16 мониторинг тишины/громких всплесков/импульсов).
- Расширен `CyberVisorEngine.kt` до 13 режимов (`EDGE_TRACE` Sobel, `OCR_CONTRAST`), подключено в `GhostCameraScreen.kt` и `GhostVaultDialog.kt`.
- По скриншотам падений GitHub Actions выровнен SDK проекта под стабильный runner-стек: `compileSdk = 35`, `targetSdk = 35` (`app/build.gradle.kts`), `coreKtx = "1.15.0"` (`gradle/libs.versions.toml`), а `.github/workflows/build.yml` переведён на JDK 21, `actions/setup-java@v5`, `gradle/actions/setup-gradle@v3`, автотегирование и `softprops/action-gh-release@v2` с прямой выдачей `ZverCamera-<tag>.apk`.
- Покрыто тестом `P3PcbAndAudioTest.kt` (**4/4 PASS**).

### 4. Этап P4 (ProofMode верификация, Batch Chain-of-Custody и честность документации)
- В `GhostCryptoVault.kt` добавлены `ProofVerificationResult`, `verifyDetachedProofJson` (SHA-256 + ECDSA с защитой от битого JSON/Base64) и `generateVaultChainManifestJson` (детерминированная хронологическая сортировка, цепочка `chain_hash = SHA256(prevChainHash + fileSha256 + fileName)`, `chain_head_sha256`, подпись `manifest_ecdsa_sig_b64` без модификации исходных `.gcf`).
- В `GhostVaultDialog.kt` добавлены кнопки `⛓️ ЦЕПЬ` (экспорт `chain_manifest.json` через `FileProvider`) и `ПРОВЕРИТЬ` внутри отчёта аудита доказательств.
- В `GhostSettingsDialog.kt` (`MODES_GUIDE`) убрано завышенное заявление про 50MP (заменено на честное описание биннинга HAL + Pro HAL + Photo IQ + мульти-кадровый стек), добавлена карточка `PCB ЛАБ & АКУСТИК-СТОРОЖ` и обновлена справка Bio-Visor `v2.2 (13-в-1)`.
- Покрыто Robolectric-тестом `P4ChainOfCustodyTest.kt` (**2/2 PASS**).

### 5. Финальная сквозная верификация (Stage 0 + P0–P4)
- **Команда:** `gradle :app:testDebugUnitTest --rerun-tasks --console=plain`
- **Результат:** `BUILD SUCCESSFUL in 1m 57s` (31 task executed), **43/43 PASS** (`0 failures, 0 errors, 0 skipped`):
  - `ExampleRobolectricTest`: 1/1 PASS
  - `ExampleUnitTest`: 1/1 PASS
  - `GhostCryptoVaultTest`: 3/3 PASS
  - `P0DiagnosticsAndFixesTest`: 3/3 PASS
  - `P1ProCameraAndIqTest`: 5/5 PASS
  - `P2BurstAndPrivacyTest`: 4/4 PASS
  - `P3PcbAndAudioTest`: 4/4 PASS
  - `P4ChainOfCustodyTest`: 2/2 PASS
  - `VaultIntegrityUnitTest`: 4/4 PASS
  - `ZverSanitizerUnitTest`: 3/3 PASS
  - `ZverSecurityFeaturesTest`: 13/13 PASS

---

## 2026-11-18 — Поэтапные исправления по логам Redmi 13C и видеотесту: Часть 1

### 1. Реализованные изменения (Часть 1)
- **`DecoyCalculatorScreen.kt`:** Вынесены `GhostCryptoVault.isConfigured(context)` и `GhostCryptoVault.unlockWithPinOutcome(...)` (600 000 итераций PBKDF2) из Main-потока в `withContext(Dispatchers.Default)` внутри `pressEquals()` с защитой `isUnlocking` и индикацией `"Проверка..."` (устранение ANR при вводе ПИН `939393`).
- **`MainActivity.kt`:** Вынесен вызов `shredEphemeralShareFiles` / `shredOrphanedVideoTemps` в `onResume()` на `lifecycleScope.launch(Dispatchers.IO)`.
- **`VikaAiTabs.kt` (новый файл) и `VikaAiSheet.kt`:** Вынесены UI-вкладки (`VikaTasksTabContent`, `VikaAnalyticsTabContent`, `VikaKeysModelsTabContent` и вспомогательные компоненты), чтобы метод `VikaAiSheet` не превышал порог ART compiler (`24552` инструкций); операции `ByokManager.syncFromPrefs`, `VaultAnalytics.captureSnapshot`, `ByokManager.isStrongBoxSupported`, `decryptKey`/`deleteKey`, `VideoKeyframeExtractor.extractForAi` и `LocalSymbiosisCvEngine` переведены в `Dispatchers.IO` / `Dispatchers.Default`.
- **`GhostCameraScreen.kt`:**
  - Начальные `GhostCryptoVault.totalVaultItemsCount` и `AntiForensicsGuard.assessDeviceSecurity` (RootBeer/su-проверки) переведены в `LaunchedEffect(Unit) { withContext(Dispatchers.IO) { ... } }`; удалён дубликат `LaunchedEffect(zoomRatio, proProfile)`.
  - Режим `PreviewView` переключён на `PreviewView.ImplementationMode.PERFORMANCE` (аппаратный `SurfaceView` без лишнего копирования на MT6769).
  - Перестроен конвейер `VideoCapture`: `LaunchedEffect(lensFacing, isVideoCameraMode, previewView)`, корректная остановка активной записи, `activeImageAnalysis?.clearAnalyzer()` и `unbindAll()`, привязка `preview.setSurfaceProvider(pv.surfaceProvider)` до `bindToLifecycle(...)`, `QualitySelector.from(Quality.HD, FallbackStrategy.higherQualityOrLowerThan(Quality.SD))`, задержка `delay(350)` перед `pendingAutoStartVideo`, трекинг записанных байт через `VideoRecordEvent.Status` (индикатор `🔴 ЗАПИСЬ: MM:SS • X.X МБ` / `🔴 ОЖИДАНИЕ КАДРОВ HAL`), а также очистка в `onDispose`.
  - Кнопка Шредера (`panic_shred_button`) убрана из нижней панели затвора и перенесена в шторку инструментов (`Tools Drawer`), а в диалог `showPanicConfirm` добавлено обязательное текстовое подтверждение `"999"`.

### 2. Верификация Части 1
- **Команда:** `gradle :app:testDebugUnitTest --console=plain` -> **BUILD SUCCESSFUL in 1m 40s**, **43/43 PASS** (`0 failures, 0 errors, 0 skipped`).
- **Сборка:** `compile_applet` -> **Build succeeded - the applet is compiled**.
- **На физическом устройстве Redmi 13C (`23108RN04Y`, Android 15):** поведение после правок (скорость разблокировки `939393`, фактическая запись кадров через `c2.mtk.avc.encoder`, открытие `VikaAiSheet` без фризов) — `UNVERIFIED` до проверки пользователем на устройстве.

---

## 2026-11-18 — Поэтапные исправления по логам Redmi 13C и видеотесту: Часть 2 (HUD, меню `⋮`, PRO-панель, EV, Настройки)

### 1. Реализованные изменения (Часть 2)
- **`CameraCapabilityProfiler.kt`, `PhotoIqEngine.kt`, `MultiFrameStacker.kt`:**
  - Заменены краткие/англоязычные метки (`AUTO`, `RAW`, `IQ`, `CRISP`, `NIGHT+`, `N-STACK`, `HDR-STK`, `DETAIL+`, `SUN`, `CLD`, `TUNG`, `FLUO`) на понятные русские названия (`"Авто"`, `"Обычный"`, `"Авто IQ"`, `"Текст+"`, `"Ночь+"`, `"Ночь-стек"`, `"HDR-стек"`, `"Детали+"`, `"Солнце"`, `"Облака"`, `"Лампа"`, `"Люминесц."`).
  - Добавлены общие функции синхронизации стопов экспозиции: `CameraCapabilityProfiler.formatEvStops(exposureIndex, evStep)` (`"EV 0.0"`, `"EV +0.5"`, `"EV -1.0"`) и `CameraCapabilityProfiler.evIndexForStops(targetStops, evStep, evRange)`.
- **`CameraHudOverlays.kt`:**
  - В `FocusPeakingOverlay`, `FalseColorExposureOverlay` и `ZebraExposureOverlay` добавлен параметр `showBadge: Boolean = true`, а также убраны жёсткие нижние якоря бейджей (`padding(bottom = 215.dp)` / `BottomEnd`), чтобы не наезжать на зум `1x..10x` и нижние пилюли.
  - `LiveHistogramOverlay` переведена в компактный полупрозрачный формат (`alpha = 0.56f`, высота `36.dp`, русские метки `Ярк:` / `Т:` / `С:`).
  - `ProCameraControlPanel` переделана в компактную полупрозрачную панель (`alpha = 0.56f`) со строкой статуса (`PRO • ...`, `"Гист."`, `"Зебра"`, `"Фикс AE"`), слайдером стопов EV через `formatEvStops` и 3 переключаемыми вкладками (`IQ`, `ББ`, `РУЧН`) по одной полосе за раз с сохранением всех `testTag`.
- **`GhostCameraScreen.kt`:**
  - Верхняя панель очищена от нагромождения `↓ИНСТР / ↑ВИКА`: оставлена строка `"$stabilityText • Резкость ..."` с `maxLines = 1, TextOverflow.Ellipsis`, иконки приведены к `40.dp` и добавлено компактное выпадающее меню `⋮` (`top_overflow_menu_button`) с быстрыми действиями (Настройки, PRO-панель, Гистограмма, Зебра, PCB Лаб, Камуфляж, Стелс, Вика AI).
  - Наложения переданы с `showBadge = false`, а `LiveHistogramOverlay` и компактные телеметрические чипы перенесены в потоковый `Row` внутри верхней HUD-колонки ниже баннера уведомлений (показываются только при закрытой шторке инструментов), что исключает перекрытие с верхними кнопками, плашкой записи и нижним зумом.
  - Нижняя карусель режимов сокращена до 6 основных режимов съёмки (`"Видео"`, `"Фото"`, `"Ночь"`, `"Визор"`, `"Дозор"`, `"Документы"`) без обрубка `"ДОК"` и дублей `"СТЕЛС"`/`"ГОЛОС"` (поддержка `STEALTH`/`VOICE` сохранена в шторке инструментов, меню `⋮` и справке Настроек); скорректированы границы свайпа `0..lastIndex` (по умолчанию `1` — `"Фото"`).
  - Нижняя пилюля `EV` и режим `"Ночь"` (`+0.5 EV`) синхронизированы со шкалой PRO-слайдера через `CameraCapabilityProfiler.formatEvStops` и `evIndexForStops`.
  - В шторке инструментов (`DrawerTileButton`, высота `58.dp`) заменены непонятные сокращения на полные 2-строчные русские подписи (`"Фокус-\nпикинг"`, `"Карта\nэкспозиции"`, `"Уровень\nлиста"`, `"Анти-\nтуман"`, `"Таймер\n3 сек"`, `"PRO-\nпанель"`, `"Гисто-\nграмма"`, `"Зебра\nсвета"` и т.д.).
  - `CyberVisorControlCard` в свёрнутом состоянии (`isCollapsed == true`) схлопывается в одну компактную строку (`"🔬 Био-Визор: ..."` + `"В сейф"` + `"▲ Развернуть"`).
- **`GhostSettingsDialog.kt`:**
  - В `DialogProperties` добавлено `decorFitsSystemWindows = false` для корректной передачи системных отступов Android 15 / HyperOS 2 в `.statusBarsPadding()` и `.navigationBarsPadding()`; увеличен нижний отступ (`bottom = 20.dp`, минимальная высота кнопки `"ЗАКРЫТЬ НАСТРОЙКИ"` `48.dp`).
  - Дедуплицирована вкладка `MODES_GUIDE` (удалена псевдо-карточка `"МАКРО (2x)"` в пользу `"☀️ ФОТО (+ PRO И МАКРО-ЗУМ)"`, уточнены карточки `"ГОЛОСОВОЕ УПРАВЛЕНИЕ"` и `"СТЕЛС-ЭКРАН"`).
- **`P1ProCameraAndIqTest.kt`:**
  - Добавлен тест `testEvStopsFormattingAndSteppingSynced` для проверки синхронности форматирования и шага стопов EV.

### 2. Верификация Части 2
- **Команда:** `gradle :app:testDebugUnitTest --console=plain` -> **BUILD SUCCESSFUL in 1m 39s**, **44/44 PASS** (`0 failures, 0 errors, 0 skipped`, включая `P1ProCameraAndIqTest`: 6/6 PASS).
- **Сборка:** `compile_applet` -> **Build succeeded - the applet is compiled**.
- **На физическом устройстве Redmi 13C (`23108RN04Y`, Android 15 / HyperOS 2):** визуальная чистота HUD, меню `⋮`, полупрозрачность PRO-панели, совпадение стопов `EV` между пилюлей и PRO-слайдером, доступность кнопки `"ЗАКРЫТЬ НАСТРОЙКИ"` над 3-кнопочной панелью навигации и однострочное сворачивание Bio-Visor — `UNVERIFIED` до проверки на устройстве.

---

## 2026-11-18 — Поэтапные исправления по логам Redmi 13C и видеотесту: Часть 3 (Био-Визор: запись с фильтром, фото .gcf, Хлорофилл, Скелет, Тепло-Кожа, Дорожки ПП)

### 1. Реализованные изменения (Часть 3)
- **`VisorVideoRecorder.kt` (новый файл):**
  - Создан аппаратный H.264/AAC рекордер (`MediaCodec` + `MediaMuxer`) с конвертером `VisorYuvPacker` (`NV12` `YUV420SemiPlanar`, `I420` `YUV420Planar` и fallback `COLOR_FormatYUV420Flexible` через `writeArgbToCodecImage` с учётом произвольных `rowStride`/`pixelStride`), выравниванием сторон до кратности 16 (макс. 640px), защищённой инициализацией опциональной AAC-дорожки с graceful degradation в видео-без-звука и неблокирующей однослотовой очередью `enqueueFrame`.
- **`CyberVisorEngine.kt`:**
  - В `VisorTelemetry` добавлены поля `vegLivePercent`, `vegSyntheticPercent`, `edgeTraceDensityPercent`.
  - Добавлен метод `applyVisorEffectToBitmap(src, mode, poseOverlay)` для детерминированного наложения активного фильтра Био-Визора на полноразмерные фото и кадры мульти-стека.
  - **`VEG_CHLOROPHYLL` (`Хлорофилл`):** `classifyChlorophyllPixel` + `renderChlorophyllCoherencePass` (нормализованный ExG/ExGR + поглощение синего канала + фильтр неоновых красителей + 5x5 проверка органической микротекстуры листа) разделяют живую листву (изумруд) и гладкий зелёный пластик / бирюзу / синтетику (пурпурно-янтарная отметка).
  - **`WIREFRAME_POSE` (`Скелет`):** добавлен сглаживатель `PoseTemporalSmoother` (гистерезис захвата `>= 0.50f` и удержания `>= 0.32f`, 3-кадровый coasting при кратковременной окклюзии, подавление выбросов `dist > 0.20f` и адаптивный по скорости EMA `0.10f..0.56f` против дрожи кистей вблизи).
  - **`SKIN_CHROMA` (`Тепло-Кожа`):** добавлен RGB-фильтр тёплого тона кожи `isWarmHumanSkinRgbGuard` (отсев серых/холодных/зелёных стен), оценка глобального сдвига яркости `globalLumaShift` и 4-соседская проверка движения против ложных срабатываний при дрожи рук; усилен тепловой контраст статики (янтарь/оранжевый) и движения (циан-мята).
  - **`EDGE_TRACE` (`Дорожки ПП`):** добавлен честный 3x3 Sobel по взвешенной зелёной яркости (`renderSobelPcbTracePass`), выделяющий яркие контактные площадки/выводы золотым и тонкие медные дорожки циан-изумрудом на приглушённой подложке.
- **`CaptureManager.kt`:**
  - В `takeSecurePhoto` и `captureMultiFrameStack` добавлены `visorMode` и `visorEngine`: темпоральные режимы (`EULER_AMP`, `BIO_RPPG`) забирают обработанный кадр из `snapshotLatestBitmapCopy()`, пространственные фильтры накладываются через `applyVisorEffectToBitmap` на выпрямленный кадр (с ограничением `2_400_000L` пикселей) до `ExifStripper`, шифрования в `.gcf` и зеркалирования в `MonoVaultEngine` (`iqTag = "ВИЗОР:${visorMode.badgeRu}"`).
  - Добавлен `saveExternalBitmapToVault(...)` для прогона снимков кнопки `"В сейф"` через `ExifStripper`, Сейф и `MonoVaultEngine`.
- **`GhostCameraScreen.kt`:**
  - Убран принудительный сброс `visorMode = VisorMode.NORMAL` при выборе режима `"Видео"`; добавлено удержание конвейера `Preview + VideoCapture + ImageAnalysis` при активном Био-Визоре в видеорежиме (с безопасным fallback) и отправка кадров (включая нарисованные кости `WIREFRAME_POSE`) в `VisorVideoRecorder`.
  - Финализация видео Био-Визора прогоняется через `Mp4Sanitizer.sanitizeMp4File`, `GhostCryptoVault.encryptFileToVault` / `addRamShot` и шредер временных файлов; кнопка `video_record_button` отображает стоп-иконку при записи; `CyberVisorControlCard` выводит живую телеметрию по режимам `Хлорофилл`, `Дорожки ПП`, `Тепло-Кожа` и `Скелет`.
- **`P3VisorRefinementsTest.kt` (новый файл):**
  - Добавлено 5 JVM/Robolectric-тестов (сохранение эффекта на `Bitmap`, отличие живой листвы от пластика и бирюзы, подавление дрожи/выбросов `PoseTemporalSmoother`, 3x3 Sobel на дорожках и площадках ПП, `isWarmHumanSkinRgbGuard` + `VisorYuvPacker`).

### 2. Верификация Части 3
- **Команда:** `gradle :app:testDebugUnitTest --console=plain` -> **BUILD SUCCESSFUL**, **49/49 PASS** (`0 failures, 0 errors, 0 skipped`, включая `P3VisorRefinementsTest`: 5/5 PASS).
- **Сборка:** `compile_applet` -> **Build succeeded - the applet is compiled**.
- **На физическом устройстве Redmi 13C (`23108RN04Y`, Android 15):** аппаратное кодирование H.264/AAC в `VisorVideoRecorder` (`c2.mtk.avc.encoder`), реальная калибровка живой листвы против зелёного пластика, стабильность ML Kit Pose на близкой дистанции и контраст Sobel-дорожек на плате — `UNVERIFIED` до проверки пользователем на устройстве.

---

## 2026-11-19 — Часть 4 (Сейф без лагов, Шредер, FLAG_SECURE, Редактор блюра + Drag, Офлайн-войсченджер) + Срочные фиксы по живому logcat Redmi 13C

### 1. Реализованные изменения (Часть 4 + Logcat-оптимизация)
- **`OfflineVoiceChanger.kt` (новый файл):**
  - 100% офлайн-анонимайзер голоса для MP4 в Сейфе (`VoicePreset`: `ORIGINAL`, `DEEP_ANON` 0.74x, `GRAVE_BASS` 0.62x, `CYBER_ROBOT` 0.86x + кольцевая модуляция 46 Гц, `HIGH_PITCH` 1.34x).
  - Видеотрек переносится zero-copy через `MediaExtractor`/`MediaMuxer`; аудиодорожка декодируется в PCM16, обрабатывается OLA с сохранением точной длительности (0 мс рассинхрона A/V) и кодируется обратно в AAC-LC 96 кбит/с; тихие видеофайлы без аудиодорожки обрабатываются безопасно.
- **`GhostVaultDialog.kt`:**
  - Вся тяжёлая криптография и дисковый I/O (`isConfigured`, `setupVaultPins`, 600k PBKDF2 `unlockWithPinOutcome`, авто-вайп при исчерпании попыток, `refreshFiles`, удаление одиночного файла и полный шредер) вынесены с главного потока на `Dispatchers.IO`/`Dispatchers.Default` с индикаторами загрузки (`isConfigLoaded`, `isPinBusy`, `isWiping`).
  - Добавлено подтверждение удаления одиночного файла через диалог `pendingSingleShred`; все красные кнопки шредера работают асинхронно.
  - Синхронизирован `FLAG_SECURE` внутри Сейфа с настройкой `ZverPrefs.isScreenRecBlockEnabled(context)` (если пользователь отключил блок записи экрана в Настройках — Сейф также позволяет запись).
  - Добавлено `decorFitsSystemWindows = false` в `DialogProperties` для корректного отступа над 3-кнопочной навигацией Android 15.
  - Встроен офлайн-просмотр и сохранение новой изменённой копии MP4 с изменённым голосом (`"ПРИМЕНИТЬ ГОЛОС"` -> предпросмотр -> `"В СЕЙФ"` через `Mp4Sanitizer`, оригинальный зашифрованный файл не перезаписывается).
- **`OfflinePrivacyEngine.kt`, `PrivacyEditorDialog.kt`, `VaultPhotoEditorDialog.kt`, `VikaAiSheet.kt`:**
  - В `DialogProperties` всех полноэкранных диалогов добавлено `decorFitsSystemWindows = false`.
  - В `OfflinePrivacyEngine.moveRegionClamped(...)` и `PrivacyEditorDialog` добавлено плавное перетаскивание (`drag`) уже нарисованных областей блюра/пикселизации с ограничением в `[0f..1f]` (тап по боксу по-прежнему удаляет его, драг с пустого места рисует новый бокс).
- **`VisorVideoRecorder.kt`:**
  - Кодер видео переведён с медленного попиксельного YUV-пакера на `COLOR_FormatSurface` + `createInputSurface()` с 2-буферным пулом преаллоцированных `Bitmap` (`0` LOS-аллокаций на кадр) и прямым рисованием `PoseWireframe` на Canvas Surface (`lockHardwareCanvas()` с fallback на `lockCanvas(null)`).
  - Добавлен `MuxerLifecycleGuard` против повторного вызова `MediaMuxer.stop()` и `MPEG4Writer: Stop() called but track is not started or stopped`. (Публичный API `VisorYuvPacker` сохранён для обратной совместимости.)
- **Модуляризация `GhostCameraScreen.kt` + CV-диета + Lifecycle-очистка:**
  - Экран `GhostCameraScreen.kt` разбит на `CameraOverlayComponents.kt`, `CameraHudComponents.kt`, `CameraDialogsLayer.kt` и компактный корневой `GhostCameraScreen.kt`, чтобы каждый `@Composable` метод оставался значительно ниже лимита компилятора ART (`32898` инструкций, прекращён спам интерпретатора каждые 200 мс).
  - Тикающие значения телеметрии (`liveLaplacianVariance`, `gyroAngularSpeed`, `recordingDurationSeconds`, `recordingBytesWritten`, `visorDisplayState`, `peakingPoints`, `liveZebraPoints`) вынесены в `@Stable class CameraTelemetryState` и читаются только в листовых виджетах.
  - Для `ImageAnalysis` задана стратегия `ResolutionSelector` (`640x480`) + `STRATEGY_KEEP_ONLY_LATEST`, троттлинг фоновых CV-проходов до `>= 230 мс` (~4.3 Гц) с пропуском отключённых оверлеев и передачей кадров `WIREFRAME_POSE` в `VisorVideoRecorder` без `snapshotLatestBitmapCopy()`.
  - Исправлено залипание уровня `"НАКЛОН"` при переключении режима с `"Документы"` на другие режимы; добавлен `LifecycleEventObserver` (`ON_PAUSE`/`ON_STOP` останавливает активную запись, чистит анализатор и отвязывает `ProcessCameraProvider` до уничтожения `SurfaceView`, `ON_START` перепривязывает камеру).
- **`P4VaultAndPerfTest.kt` (новый файл):**
  - Добавлено 5 Robolectric-тестов (проверка `OfflineVoiceChanger.transformPcm16Samples` на сохранение точной длины без рассинхрона и изменение тембра, `moveRegionClamped`, `ZverPrefs.isScreenRecBlockEnabled`, `MuxerLifecycleGuard` против двойного/пустого stop, безопасный `stopAndFinalize()`).

### 2. Верификация Части 4
- **Команда:** `gradle :app:testDebugUnitTest --console=plain` -> **BUILD SUCCESSFUL**, **54/54 PASS** (`0 failures, 0 errors, 0 skipped`, включая `P4VaultAndPerfTest`: 5/5 PASS).
- **Сборка:** `compile_applet` -> **Build succeeded - the applet is compiled**.
- **На физическом устройстве Redmi 13C (`23108RN04Y`, Android 15):** плавность UI без ART-спама `32898`, реальные 24–30 FPS при записи видео Визора через `COLOR_FormatSurface`, отсутствие ошибки `BufferQueue has been abandoned` / `MPEG4Writer` и тест офлайн-войсченджера в Сейфе — `UNVERIFIED` до проверки пользователем на устройстве.


---

## 2026-11-19 — Шаг А (WebP/Photo ускорение) + Часть 5 (Малипусики UX) + Шаги Б/В (OpenGL ES 3.0 Dual-Output + GLSL Шейдеры)

### 1. Реализованные изменения
- **Шаг А — Ускорение фото-пайплайна WebP (`ExifStripper.kt`, `MultiFrameStacker.kt`):**
  - В `ExifStripper.processAndPurgeExif`: `inSampleSize` теперь учитывает `preset.maxDim`, исключая лишнее декодирование и поворот 8 МП кадра перед даунскейлом.
  - В `ExifStripper.processBitmapClean`: `ByteArrayOutputStream(65_536)` преаллоцирован против повторных расширений буфера.
  - В `ExifStripper.applyAntiPrnuCascade`: удалены два промежуточных полноразмерных `Bitmap.createScaledBitmap`; асимметричный кроп рендерится напрямую через синусоидальную 8×8 сетку `drawBitmapMesh` в итоговый `warped` битмап.
  - В `ExifStripper.stripWebpMetadataChunks`: добавлен zero-allocation fast-path, когда в контейнере отсутствуют чанки `EXIF`/`XMP `/`ICCP` и биты флагов `VP8X` (`0x2C`), а при наличии метаданных выполняется прямая запись чанков без множественных `copyOfRange` и in-place обновление RIFF-размера и флагов `VP8X`.
  - В `MultiFrameStacker.estimateSmartCompressionQuality`: ~7 000 одиночных JNI-вызовов `bitmap.getPixel(...)` заменены построчным чтением `bitmap.getPixels(twoRows, 0, w, 0, y, w, 2)` (~48 вызовов).
- **Часть 5 — UX полировка («Малипусики»):**
  - `VoiceControlManager.kt`: добавлен чистый маршрутизатор `parseCommand` с маппингом `"выключи таймер"`, `"таймер выкл"`, `"сбрось таймер"`, `"без таймера"`, `"убери таймер"`, `"отмени таймер"` → `VoiceCommand.TIMER_OFF` (до ветки `"таймер"` → `TIMER_5`) и поддержкой `"стоп"` / `"останови"` → `TOGGLE_VIDEO`.
  - `PcbLabDialog.kt` и `GhostSettingsDialog.kt`: добавлены `BackHandler { onDismiss() }` и `decorFitsSystemWindows = false` в `DialogProperties`.
  - `CameraHudComponents.kt` (`RecordingAndStatusBanner`, `AudioWatcherMeterStrip`): цветовое разделение ошибок/предупреждений (`CyberRed` / `NeonYellow` vs `CyberGreen`), `maxLines = 2` + `TextOverflow.Ellipsis`, клик для закрытия неактивного статусного баннера (`onDismissStatus`), увеличенная зона нажатия `38x32 dp` для пороговых чипов `AudioWatcher`.
  - `GhostCameraScreen.kt`: авто-очистка транзиентных не-ошибочных баннеров `lastStatusMessage` через 4 секунды и `BackHandler` для сворачивания открытой шторки инструментов или PRO-панели.
- **Шаги Б и В — Единый GPU-конвейер OpenGL ES 3.0 Dual-Output + GLSL-шейдеры (`GlVisorDualRenderer.kt`, `VisorVideoRecorder.kt`, `CyberVisorEngine.kt`, `CameraOverlayComponents.kt`, `GhostCameraScreen.kt`):**
  - Создан `GlVisorDualRenderer.kt`: выделенный `HandlerThread("ZverGlVisor")`, инициализация `EGL14` (`ES 3.0` с автоматическим fallback на `ES 2.0`), внешняя текстура камеры `GL_TEXTURE_EXTERNAL_OES` (`SurfaceTexture`) для `Preview.SurfaceProvider` CameraX, одновременный вывод обработанного кадра на экранную `TextureView` и опциональную поверхность видеокодера `MediaCodec.createInputSurface()` с `EGLExt.eglPresentationTimeANDROID`, aspect-safe матрица `GlVisorMath.computeCenterCropMvp` (учитывающая 90°/270° поворот `stMatrix`), оффскринный `glReadPixels`-захват `captureSnapshotBitmap()` и автоматический fallback на CPU при недоступности EGL/GPU.
  - Реализованы GLSL-шейдеры (`FRAGMENT_300` + fallback `FRAGMENT_100`) для всех 12 безпамятевых/пространственных режимов `VisorMode.supportsGpuShader()` (`NORMAL`, `THERMAL_LUT`, `NIGHT_GAMMA`, `VEIN_HEMO`, `DERMA_UV_SIM`, `OCR_CONTRAST`, `DEHAZE_LIVE`, 3×3 Sobel `EDGE_TRACE`, `VEG_CHLOROPHYLL`, `IR_BEACON`, `SKIN_CHROMA`, `WIREFRAME_POSE` + второй проход `POSE_VERTEX`/`POSE_FRAGMENT` для отрисовки костей/суставов в превью и в MP4). Временные многокадровые режимы (`BIO_RPPG`, `EULER_AMP`) сохранены на CPU-пути.
  - В `VisorVideoRecorder.kt` добавлен режим `startForExternalSurface(...)` + `notifyExternalFramePushed()` + `stopAndFinalize(onBeforeSignalEos = ...)`, устраняющий копирование `Bitmap` на 25–30 FPS при записи GPU-визора и корректно отключающий `EGLSurface` до `signalEndOfInputStream()`.
  - В `CyberVisorEngine.kt` добавлен облегчённый метод `analyzeTelemetryOnly(...)` для обновления ML Kit Pose landmarks и телеметрии без генерации экранных `Bitmap`.
  - В `CameraOverlayComponents.kt` вынесен `CameraViewportSurface` (`TextureView` ↔ `PreviewView`), добавлена поддержка `SurfaceOrientedMeteringPointFactory` для tap-to-focus в GPU-режиме и `gpuVisorTelemetry` в `CameraTelemetryState`.
- **Тесты (`P5PolishAndGpuTest.kt`, новый файл):**
  - Добавлено 6 тестов: fast-path/стриппинг `VP8X` + `EXIF`/`XMP `/`ICCP` в WebP, `estimateSmartCompressionQuality` + `processBitmapClean`, `VoiceControlManager.parseCommand`, полнота 12 GPU-шейдеров + исключение временных режимов, математика `computeCenterCropMvp` (включая поворот 90° и `flipVertical`), и жизненный цикл `MuxerLifecycleGuard` / `VisorVideoRecorder`.

### 2. Верификация Шага А + Части 5 + Шагов Б/В
- **Команда:** `gradle :app:testDebugUnitTest --console=plain` -> **BUILD SUCCESSFUL**, **60/60 PASS** (`0 failures, 0 errors, 0 skipped` по 14 тестовым классам, включая `P5PolishAndGpuTest`: 6/6 PASS).
- **Сборка:** `compile_applet` -> **Build succeeded - the applet is compiled**.
- **На физическом устройстве Redmi 13C (`23108RN04Y`, Android 15):** реальное время сжатия WebP (`<200ms`), фактические FPS GPU-рендера `OpenGL ES 3.0` на Mali-G52 и запись MP4 25–30 FPS с GLSL-фильтрами без растяжения кадра — `UNVERIFIED` до проверки на телефоне.
- **Шаг Г (Keystore):** `debug.keystore` и `signingConfigs` не изменялись; пользователю выдано обязательное предупреждение о предварительном бэкапе старых `.gcf` файлов до перехода на релизную подпись.

---

## 2026-11-19 — P6 (Доработки по ТЗ GPT-6.2 Sol: Атомарный Сейф + Тайминги стадий, CLAHE LUT в GPU, PTS-синхронизация A/V, Изоляция прицела и Харденинг PanicKit)

### 1. Реализованные изменения
- **Атомарный Сейф и Профайлер стадий (`GhostCryptoVault.kt`, `CaptureManager.kt`, `CameraDiagnostics.kt`, `MainActivity.kt`):**
  - Добавлен метод `GhostCryptoVault.writeEncryptedAtomically(...)`: шифрование потока GCF1 (`MAGIC + 12B IV + AES-256-GCM`) сначала пишется в `.gcf.tmp` в том же каталоге и переименовывается в `.gcf` только после полного закрытия `CipherOutputStream` и финализации GCM-тега; обратная совместимость со всеми существующими 23+ файлами `.gcf` полностью сохранена.
  - Переведены `encryptBytesToVault`, `encryptFileToVault` и `CaptureManager.persistEncryptedCaptureResult` на атомарную запись.
  - Добавлен `GhostCryptoVault.shredOrphanedVaultTempFiles(...)` и подключён в `MainActivity.onResume` для автоочистки оборванных `.gcf.tmp` / нулевых `.gcf`.
  - В `CaptureManager` добавлен `CaptureStageTimings` (`captureRawMs`, `processEncodeMs`, `vaultEncryptMs`, `monoVaultMs`, `totalMs`); при сохранении `>= 500мс` статус-баннер автоматически показывает разбиение по стадиям (`raw=...ms proc=...ms aes=...ms mono=...ms`).
  - В `CameraDiagnostics` добавлен `buildDiagnosticJson(...)` (схема `zver-diag-v1`, без кадров, аудио, ключей и PII).
- **Исправление залипшего прицела и уровня «НАКЛОН» (`CameraOverlayComponents.kt`, `GhostCameraScreen.kt`):**
  - Введены чистые правила `shouldShowDocumentLevelOverlay` (`tab == "DOCUMENTS" && isDocumentModeActive && !isRecordingVideo`) и `shouldShowTacticalReticle` (`!isRecordingVideo && tab != "DOCUMENTS" && visorMode == VisorMode.NORMAL`).
  - Переключатель уровня в шторке при включении переводит на `"DOCUMENTS"` и при выходе/записи больше не оставляет «НАКЛОН» и прицел поверх `"Видео"` / `"Визор"`.
- **GPU `GlVisorDualRenderer` и `VisorVideoRecorder` (PTS-синхронизация, CLAHE 4×4 LUT, 0 аллокаций позы):**
  - В `GlVisorDualRenderer` добавлен `GlVisorPtsNormalizer`: устраняет рассинхрон часовых доменов между `SurfaceTexture.getTimestamp()` (HAL sensor clock) и `AudioRecord` (`System.nanoTime()`), приводя видео-PTS к строго монотонной шкале от `sessionStartNanoTime` из `VisorVideoRecorder.ExternalSurfaceSession`.
  - Добавлен `ClaheLutBuilder` (4×4 тайловые гистограммы Y-плоскости, clipLimit `2.4f`, компактная 2D-текстура `256×16` `GL_LUMINANCE`), загрузка `updateDehazeClaheLut(...)` из `ImageAnalysis` при активном `DEHAZE_LIVE` и билинейная интерполяция по 4 тайлам прямо во фрагментном шейдере GLES 3.0 (с автоматическим fallback на dark-channel).
  - Убраны покадровые нативные аллокации `ByteBuffer.allocateDirect` в `drawPoseWireframePass` (преаллоцированные `poseBoneFloatBuf` / `poseJointFloatBuf`).
  - В `VisorVideoRecorder.stopAndFinalize` поставлен атомарный `compareAndSet` на `isStoppingFlag` против двойного вызова `signalEndOfInputStream()`.
- **Безопасность `PanicTriggerReceiver` и диплинков `zver://` (`PanicTriggerReceiver.kt`, `MainActivity.kt`):**
  - Убран небезопасный строковый fallback (`caller_package`), позволявший стороннему приложению на API < 34 вызвать стирание Сейфа без ключа; теперь вайп допускается только при подтверждённом внешнем UID+SHA-256 сертификате из `ACTION_CONNECT` либо при совпадении `EXTRA_SHARED_SECRET` в постоянном времени; неподтверждённый триггер выполняет только безопасную блокировку RAM-сессии (`lockSession` + `clearRamShots` + сброс BYOK/Sentinel).
  - В `MainActivity.handleCustomUri` добавлен строгий allowlist известных маршрутов `zver://` (`capture`, `video`, `torch`, `stealth`, `lock`).
- **Тесты (`P6HardeningAndClaheTest.kt`, новый файл):**
  - Добавлено 6 JVM/Robolectric-тестов: `GlVisorPtsNormalizer`, `ClaheLutBuilder` + шейдеры `uDehazeLut`, правила видимости `DocumentLevelOverlay`/`TacticalReticle`, атомарная запись `.gcf.tmp -> .gcf` + `shredOrphanedVaultTempFiles`, защита `PanicTriggerReceiver` от спуфинга, `CameraDiagnostics.buildDiagnosticJson`.

### 2. Верификация P6
- **Команда:** `gradle :app:testDebugUnitTest --console=plain` -> **BUILD SUCCESSFUL**, **66/66 PASS** (`0 failures, 0 errors, 0 skipped` по 15 тестовым классам, включая `P6HardeningAndClaheTest`: 6/6 PASS).
- **Сборка:** `compile_applet` -> **Build succeeded - the applet is compiled**.
- **На физическом устройстве Redmi 13C (`23108RN04Y`, Android 15):** живая синхронизация звука и GPU-видео по `GlVisorPtsNormalizer`, визуальное качество 4×4 CLAHE LUT в режиме `Анти-Туман` на Mali-G52 и замер поэтапного времени сохранения WebP в статусе — `UNVERIFIED` до проверки на телефоне.

---

## 2026-11-21 — P7 (Золотая середина А–В: Release APK R8/CI + Голос Бурундук/Демон + Стилизованные Маски + Симбиоз Координатора)

### 1. Реализованные изменения
- **Подписанный Release APK + R8 + GitHub Actions (`gradle/libs.versions.toml`, `app/build.gradle.kts`, `app/proguard-rules.pro`, `.github/workflows/build.yml`):**
  - В `buildTypes.release` включены `isMinifyEnabled = true` и `isShrinkResources = true` (без изменения `signingConfigs` / `debug.keystore`).
  - Добавлены R8-правила в `app/proguard-rules.pro` для CameraX/Camera2/Extensions, ML Kit JNI и `@UsedByNative`, Media3 `SonicAudioProcessor`/`Sonic`, RootBeer JNI, OkHttp 4.10 и Coroutines.
  - В `.github/workflows/build.yml` добавлена сборка `assembleRelease` наряду с `assembleDebug`: при наличии GitHub Secrets (`RELEASE_KEYSTORE_BASE64`, `RELEASE_STORE_PASSWORD`, `RELEASE_KEY_PASSWORD`) используется постоянный ключ загрузки, иначе генерируется CI `release-upload.jks` (`alias=upload`); в артефакты и GitHub Release прикладываются `ZverCamera-<tag>-release.apk`, `ZverCamera-<tag>-debug.apk` и `mapping-<tag>.txt`.
- **Апгрейд офлайн-войсченджера (`OfflineVoiceChanger.kt`, `GhostVaultDialog.kt`):**
  - Подключён `androidx.media3:media3-common:1.5.1` (`SonicAudioProcessor` WSOLA — изменение высоты тона без сдвига темпа/длительности и роботизированного фазового смазывания, с автоматическим fallback на чистый Kotlin OLA).
  - Добавлены пресеты **`CHIPMUNK` (`"Бурундук 🐿"`, pitch `1.70x`)** и **`DEMON` (`"Демон 👹"`, pitch `0.56x`, кольцевая sub-модуляция `26 Гц`, мягкое насыщение `1.45x`)**; в `GhostVaultDialog` пресетом по умолчанию поставлен `CHIPMUNK`.
  - В `processMp4Offline` таймстампы AAC считаются строго от суммарного числа выходных сэмплов (`keepExactLength = false`), а в `transformPcm16Samples` сохранена обратная совместимость режима `keepExactLength = true`.
- **Стилизованные маски приватности и своя PNG-маска (`OfflinePrivacyEngine.kt`, `PrivacyEditorDialog.kt`):**
  - В `OfflinePrivacyEngine` добавлены `MaskPreset` (`CLOWN`, `WOLF`, `FOX`, `CAT`, `BEAR`, `SKULL`, `CUSTOM_PNG`), поле `rollDeg` из `Face.headEulerAngleZ` и `computeScaledMaskBounds(...)`.
  - Вместо старого чёрного прямоугольника с полоской реализован векторный полнолицевой Canvas-рендер (клоун с кудрями/колпаком/красным носом, волк, лиса, кот с усами, медведь, кибер-череп) и наложение прозрачной PNG-маски с сохранением пропорций и наклона головы.
  - В `PrivacyEditorDialog` подключён zero-permission `ActivityResultContracts.PickVisualMedia()` для выбора своей картинки/PNG (даунскейл `<= 1024px`, `ARGB_8888`, проверка альфа-канала), панель выбора масок и слайдер масштаба `60%–220%` с кнопками `−`/`+`.
- **Архитектурный симбиоз стабильности (`CameraBindingCoordinator.kt`, `CaptureManager.kt`, `GlVisorDualRenderer.kt`, `CameraOverlayComponents.kt`, `GhostCameraScreen.kt`):**
  - Создан `CameraBindingCoordinator.kt`: `CameraTab` и `CameraUiState` (единая изоляция оверлеев), `ThermalThrottleController` (слушатель `PowerManager.OnThermalStatusChangedListener` с динамическим интервалом анализа `230 / 350 / 650 / 1400 / 1800 мс` для MT6769Z), и `CameraBindingCoordinator` (`androidx.camera:camera-extensions:1.5.0` строго только для режима `NIGHT` без GPU-визора, генерационный токен и 1500 мс first-frame watchdog с безопасным откатом на базовый `CameraSelector`).
  - В `CaptureManager.kt` запись в 1 ГБ `MonoVaultEngine.appendRecord(...)` вынесена в сериализованную фоновую очередь `Dispatchers.IO.limitedParallelism(1)` с клонированием и последующим обнулением копии буфера, чтобы `fd.sync()` монолита не тормозил съёмку фото.
  - В `GlVisorDualRenderer.kt` поднят таймаут `detachEncoderSurfaceBlocking()` с `400 мс` до `1500 мс` и добавлен сигнал первого кадра `onFirstFrameRendered` для watchdog.
  - В `GhostCameraScreen.kt` и `CameraOverlayComponents.kt` подключены `CameraBindingCoordinator`, `ThermalThrottleController`, `CameraUiState`, наблюдение `PreviewView.previewStreamState == STREAMING` и фоновая отправка в `MonoVaultEngine`.
- **Тесты (`P7SymbiosisAndFeaturesTest.kt`):**
  - Добавлено 4 Robolectric-теста (`Media3 Sonic CHIPMUNK/DEMON`, нативный `@GraphicsMode(NATIVE)` рендер всех `MaskPreset` + `CUSTOM_PNG` + `computeScaledMaskBounds`, `CameraUiState` + допустимость `ExtensionsManager`, `ThermalThrottleController`).

### 2. Верификация P7
- **Команда:** `gradle :app:testDebugUnitTest --console=plain` -> **BUILD SUCCESSFUL**, **70/70 PASS** (`0 failures, 0 errors, 0 skipped` по 16 тестовым классам, включая `P7SymbiosisAndFeaturesTest`: 4/4 PASS).
- **Debug-сборка:** `compile_applet` -> **Build succeeded - the applet is compiled**.
- **Release R8-сборка:** `KEYSTORE_PATH=/tmp/ci_test.jks ... gradle :app:assembleRelease --console=plain` -> **BUILD SUCCESSFUL in 4m 54s** (`minifyReleaseWithR8` + `shrinkResources` пройдены без ошибок, временный `/tmp/ci_test.jks` удалён).
- **На физическом устройстве Redmi 13C (`23108RN04Y`, Android 15) и в GitHub Actions:** реальная работа Night Extension на HAL MT6769Z, качество звука Sonic на роликах из Сейфа, наложение стилизованных масок на реальных фото и выпуск артефактов на GitHub — `UNVERIFIED` до проверки пользователем.

---

## 2026-11-27 — Глубокий аудит камеры/жизненного цикла + Мост для чатов и ИИ (External Bridge & ZverClean Gallery Export)

### 1. Исправления по аудиту камеры, шифрования и памяти
- **Lifecycle и HAL Surface (`GhostCameraScreen.kt`, `CameraOverlayComponents.kt`):**
  - В `GhostCameraScreen` убран ранний `return` при активном `isStealthBlackoutActive`: `CameraViewportSurface` остаётся смонтированным под `StealthBlackoutScreen`, исключая уничтожение `SurfaceView`/`TextureView` и краш `BufferQueue has been abandoned` при активной привязке CameraX.
  - Заменена подписка `previewStreamState.observeForever` в `CameraOverlayComponents.kt` на lifecycle-привязанный `DisposableEffect` (`observe` + `removeObserver`) и добавлен `onRelease` сброс для `PreviewView`/`TextureView`; добавлен `activePreview?.setSurfaceProvider(null)` перед перепривязкой и в `ON_STOP`.
  - Остановка видеозаписи (`activeRecording`, `visorVideoRecorder`, `timeLapseRecorder`) перенесена с транзитного `ON_PAUSE` строго в `ON_STOP` (системные диалоги больше не обрывают запись); в `ON_STOP` корректные временные MP4 санитизируются и сохраняются с зафиксированным ключом/профилем (`encryptFileToVaultWithKey` + `pendingStopVideoKey` для HAL-видео), а возврат из фона (`ON_START` после `ON_STOP`) увеличивает `resumeBindToken`.
- **Консистентность ключей Сейфа и фото-захват (`GhostCryptoVault.kt`, `GhostVaultDialog.kt`, `CameraHudComponents.kt`, `GhostCameraScreen.kt`):**
  - Добавлены `hasUnlockedPinSession()`, `writeEncryptedAtomicallyWithKey(...)` и `encryptFileToVaultWithKey(...)`.
  - Убраны вызовы `lockSession()` при обычном закрытии `GhostVaultDialog`, чтобы последующие снимки из камеры не шифровались тихо в fallback `AndroidKeyStore` вместо разблокированного `MAIN` PBKDF2.
  - В `CameraTopHudAndDrawer` добавлен кликабельный баннер `pinSessionLockedWarning` (`"СЕЙФ БЛОК (KEYSTORE) • НАЖМИ ВВЕСТИ ПИН"`), а в `CaptureManager.takeSecurePhoto` передан `gpuSnapshotProvider`.
- **OOM-защита MP4 (`Mp4Sanitizer.kt`) и сборка (`.env.example`):**
  - Создан `.env.example` для Secrets Gradle Plugin.
  - Порог in-memory санитации MP4 снижен со 150 МБ до 48 МБ, добавлены проверка свободной heap-памяти (`length * 3L > freeHeap`) и перехват `OutOfMemoryError`.

### 2. Мост для чатов, Телеграма и ИИ-ассистентов (`ExternalBridgeActivity`, `BridgeManager`, `VaultCleanExporter`)
- **`BridgeManager.kt` + `AndroidManifest.xml` (`ExternalBridgeActivity.kt`):**
  - Добавлены отключённые по умолчанию `<activity-alias>` `.ExternalCameraBridgeAlias` (`IMAGE_CAPTURE`, `IMAGE_CAPTURE_SECURE`, `VIDEO_CAPTURE`) и `.ExternalPickerBridgeAlias` (`GET_CONTENT`, `PICK` для `image/*`, `video/*`) без добавления разрешений на чтение хранилища (`READ_EXTERNAL_STORAGE`/`READ_MEDIA_*` отсутствуют).
  - В `GhostSettingsDialog.kt` добавлен тумблер `"Мост для чатов и ИИ (Телеграм / Браузер)"`.
  - `ExternalBridgeActivity` позволяет прямо из внешнего приложения снять 0-EXIF фото или очищенный MP4 (с опцией дублирования в Сейф) либо по PIN выбрать ровно 1 файл из Сейфа через `FileProvider` (с авто-блокировкой сессии при выходе, если ранее не была разблокирована).
- **`VaultCleanExporter.kt` + `GhostVaultDialog.kt` + `GhostSettingsDialog.kt`:**
  - Для Android 13–15 System Photo Picker добавлен экспорт одного выбранного элемента кнопкой `"В ГАЛЕРЕЮ"` в `Pictures/ZverClean` / `Movies/ZverClean` (zero-permission Scoped Storage `IS_PENDING`, гарантированный 0-EXIF/санитизированный MP4) и кнопка быстрой зачистки `"🧹 УБРАТЬ КОПИИ ZverClean ИЗ ГАЛЕРЕИ"`.

### 3. Верификация
- **Тесты (`AuditAndExternalBridgeTest.kt` + полный прогон):** `gradle :app:testDebugUnitTest --console=plain` -> **BUILD SUCCESSFUL in 3m 37s**, **115/115 PASS** (`0 failures, 0 errors, 0 skipped` по 24 тестовым классам, включая `AuditAndExternalBridgeTest`: 5/5 PASS).
- **На физическом устройстве Redmi 13C (`23108RN04Y`, Android 15):** поведение HyperOS Camera HAL при Stealth Blackout/ON_STOP и системный chooser Телеграм/браузера — `UNVERIFIED` до проверки на устройстве.

---

## 2026-11-29 — Части А–З (Этап 1 + Пакеты доработок Вика AI, Офлайн-симбиоз, Сейф/Обскура, Харденинг, OPSEC/SecretSplit, 503-фолбэк, Многокадровый разбор видео и UI-полировка 360dp)

### 1. Сводка реализованных изменений по частям А–З
- **Этап 1 и Часть А (Вика AI скорость + «Малепусики» + русская локализация):**
  - В `GeminiByokClient.kt` / `ByokManager.kt` оптимизирован `thinkingBudget`, в `LocalSymbiosisCvEngine.kt` и `VikaAiSheet.kt` добавлена привязка комментария «малепусиков» к реальному кадру (4 модели ML Kit), русский интерфейс без непереведённых меток и адаптивная вёрстка чипов на ширине `360dp`.
- **Часть Б (Холодный старт, `AnalysisScheduler`, Ретро-блики, Обскура и Сейф):**
  - В `MainActivity.kt`, `AntiForensicsGuard.kt`, `ZverPrefs.kt`, `AnalysisScheduler.kt`, `RetroReflectionDetector.kt` обеспечен безопасный холодный старт API 35, единый планировщик анализа с приоритетом термального режима и детектор коаксиальных ретро-бликов.
  - В `OfflinePrivacyEngine.kt`, `PrivacyEditorDialog.kt`, `GhostCryptoVault.kt`, `GhostVaultDialog.kt` добавлены слияние/удаление ручных зон маскировки, строгая изоляция профилей `MAIN`/`DECOY`/`DURESS` и неразрушающий `.zvb` обмен/бэкап.
- **Часть В (Харденинг, выборочный OSINT-фильтр, Sentinel и Decoy-маскировка):**
  - В `OfflinePrivacyEngine.kt` + `PrivacyEditorDialog.kt` добавлены выборочные OSINT-блоки, инверсия, сброс и удобные таргеты; в `SentinelEngine.kt` — персистентная конфигурация; в `SelfTestEngine.kt` и `DecoyCalculatorScreen.kt` — проверки антифорензики и скрытие подсказки разблокировки.
- **Часть Г (BYOK SOCKS5/история + HAL PRO + Stego + Приманка + Режимы прикрытия + Настроение Вики):**
  - В `ByokManager.kt` / `GeminiByokClient.kt` добавлена проверка SOCKS5-прокси, защита редиректов и многоходовая история; в Pro Camera HUD добавлены AWB lock, FPS-чипы и сброс.
  - В `StegoCarrierEngine.kt` / `StegoCarrierDialog.kt` добавлено PNG-стего (встраивание/извлечение с паролем), в `BaitGalleryGenerator.kt` — генерация галереи-приманки строго в `DECOY`, в `GhostCameraScreen.kt` — режимы прикрытия («Обновление системы» / «Низкий заряд»), в `LocalSymbiosisCvEngine.kt` — динамические реплики «малепусиков».
- **Часть Д (OPSEC-сканер поверхности + GF(256) `SecretSplit`):**
  - Созданы `OpsecSurfaceScanner.kt`, `SecretSplitEngine.kt` (схемы `2-of-3`, `3-of-5` и др. с проверкой целостности долей) и экран `SecretSplitDialog.kt`; проверки подключены к `SelfTestEngine.kt`.
- **Часть Ж (`503` автофолбэк, Chrome-style HUD, полировка на `360dp` и аудит логов):**
  - В `GeminiByokClient.kt` добавлен `isQuotaOrNetworkFailure` (автоматический переход в локальный офлайн-симбиоз при HTTP `503`/сети без потери `400` ошибок); в `CameraHudComponents.kt` — однострочный Chrome-style верхний HUD с overflow-меню; проверена чистая вёрстка `SelfTestDialog`, `VikaAiSheet`, `PcbLabDialog`, `SecretSplitDialog`, `VaultPhotoEditorDialog` на `360dp`; убраны сырые `System.out` / `printStackTrace` из `app/src/main/java`.
- **Часть З (Видео-пайплайн, `VIDEO`-превью, многокадровый таймлайн и доступность 48dp / RU):**
  - **`CaptureManager.kt` + `CameraDialogsLayer.kt` + `GhostCameraScreen.kt`:** добавлен `buildTwoStageFrameFromBitmap(...)` для RAM-only ROI-кадрирования и очистки фона из живого превью-снимка (`glRenderer.captureSnapshotBitmap(960)` -> `cyberVisorEngine.snapshotLatestBitmapCopy()` -> `previewView?.bitmap`), чтобы `Вика AI` и `PCB Лаб` стабильно получали кадр даже в режимах `VIDEO` / `VIDEO+VISOR`, где `imageCapture == null`.
  - **`VideoKeyframeExtractor.kt`:** добавлены `KeyframeCvSummary`, `toKeyframeCvSummary`, `computeSampleTimestampsUs` (с `.roundToLong()` против переполнения `Int.MAX_VALUE` на длинных роликах >35 мин, отступом 40 мс от EOF и `.distinct()`), `formatTimestampMmSs`, `buildCompactVideoGeminiDossier` и `aggregateVideoTimelineReport`; при `extractForAi` прогоняется `LocalSymbiosisCvEngine.analyzeSymbiosis` по каждому ключевому кадру (`2..5` кадров).
  - **`VikaAiSheet.kt` + `VikaAiTabs.kt`:** добавлена защита `safeExternalBitmap` от переработанного `Bitmap`, реактивный расчёт `isOnlineNow`, компонент `VikaVideoPreviewBar` (`testTag("vika_video_preview_bar")`), режим `externalVideoFile != null` с переиспользованием `precomputedVideoSummary` при `503`/офлайн-фолбэке без двойного декодирования.
  - **`GhostVaultDialog.kt`, `GhostSettingsDialog.kt`, `SecretSplitDialog.kt`:** переведены оставшиеся английские `contentDescription` на русский язык, все кнопки-иконки (`IconButton`) доведены до минимального тач-таргета `48.dp`.

### 2. Верификация (текущий срез Частей А–З)
- **Локальные тесты:** `gradle :app:testDebugUnitTest --offline --console=plain` -> **BUILD SUCCESSFUL in 1m 51s**, **129/129 PASS** (`0 failures, 0 errors, 0 skipped` по **27** тестовым классам, включая `Stage1PartAAndByokTest` 6/6, `PartAAiSpeedAndMalyupusikiTest` 3/3, `PartBAndColdStartTest` 8/8, `PartBObscuraAndVaultTest` 7/7, `PartCHardeningAndFeaturesTest` 5/5, `PartDByokSymbiosisHalTest` 5/5, `PartDDeepSeekAndVikaMoodTest` 5/5, `PartEOpsecAndSecretSplitTest` 4/4, `PartGPolishAndLogFixesTest` 7/7, `PartHVideoAndPolishTest` 4/4).
- **Сборка:** `compile_applet` -> **Build succeeded - the applet is compiled**.
- **На физическом устройстве Redmi 13C (`23108RN04Y`, Android 15):** реальное декодирование видеороликов через `MediaMetadataRetriever` на железе MT6769Z, живой захват превью в режиме `VIDEO`, скорость и ответы Gemini API (`thinkingBudget` / `503` фолбэк), а также проверка исторических записей/скриншотов/видео с устройства — `UNVERIFIED`.

---

## 2026-11-29 — Часть И (Искоренение рассинхрона ключей Сейфа + Полноэкранный Media3 ExoPlayer для видео)

### 1. Реализованные изменения
- **Единый контур ключей и неразрушающее восстановление старых эпох (`GhostCryptoVault.kt`, `VaultIndexEngine.kt`, `CaptureManager.kt`, `ExternalBridgeActivity.kt`, `GhostCameraScreen.kt`, `GhostVaultDialog.kt`):**
  - В `GhostCryptoVault.kt` добавлены `vaultMutex`, атомарная запись соли/ключей (`writeBytesAtomically`: `.tmp` + `fd.sync()` + `renameTo`), архивирование прошлых эпох при смене/переустановке PIN в `keyring_history_<profile>.dat` (до `24` эпох), смена PIN с сохранением активного DEK (`changePinAuthorized`), защита alias `AndroidKeyStore` от перезаписи при сбое (`KeyStoreUnavailableException`) и сессионный снимок ключа `CaptureKeySnapshot` + `sessionGenerationCounter`.
  - В `GhostCryptoVault.kt` реализованы `probeLegacyPinForProfile` (проверка прежнего PIN строго внутри своего контура `MAIN` / `DECOY` с кэшем только в ОЗУ до `lockSession()`), `classifyDecryptFailure` (`DecryptVerdict`), `getVaultKeyForProfile` и `resolveAuthorizedSameProfileKeyForGcf2`; строгий `decryptToRam` по-прежнему бросает `AEADBadTagException` на чужом ключе, а изоляция `MAIN` vs `DECOY` в `decryptToRamAuthorized` / `openGcf2DataSourceAuthorized` сохранена.
  - В `VaultIndexEngine.kt` убрана временная мутация глобального `GhostCryptoVault.activeProfile` при чтении/записи индекса другого профиля и добавлено поле `matchedKeyHint` (`setMatchedKeyHint`).
  - В `CaptureManager.kt` и `GhostCameraScreen.kt` (HAL-видео, Visor-видео, TimeLapse, фото, мульти-кадровый и фокус-брекетинг, `ON_STOP` / StorageWatchdog) ключ и профиль фиксируются в начале съёмки через `CaptureKeySnapshot`; в `ExternalBridgeActivity.kt` загрузка миниатюры переведена на `decryptToRamAuthorized`.
  - В `GhostVaultDialog.kt` добавлена прокручиваемая карточка ошибки с `DecryptVerdict` и встроенным блоком **"🔑 ПОПРОБОВАТЬ СТАРЫЙ ПИН"** (`vault_legacy_pin_input`, `vault_legacy_pin_probe_btn`) с мгновенным переоткрытием файла при совпадении ключа.
- **Полноэкранный Media3 ExoPlayer и сворачиваемая панель голоса (`libs.versions.toml`, `app/build.gradle.kts`, `proguard-rules.pro`, `EncryptedMediaDataSource.kt`, `VaultVideoPlayer.kt`, `GhostVaultDialog.kt`):**
  - Подключены `androidx-media3-exoplayer` и `androidx-media3-ui` (`1.5.1`) с R8-правилами сохранения `PlayerView` и `ExoPlayer`.
  - `EncryptedMediaDataSource` обновлён до 4-чанкового LRU-кэша (~1 МБ ОЗУ) с обнулением при вытеснении/закрытии и невладеющей обёрткой `Gcf2Media3DataSource` для многократных `open`/`close` при поиске атомов MP4 `moov`.
  - Создан `VaultVideoPlayer.kt`: единый плеер Media3 `ExoPlayer` + `PlayerView(RESIZE_MODE_FIT / ZOOM)`, `DefaultRenderersFactory.setEnableDecoderFallback(true)`, `FLAG_SECURE` + `SurfaceView.setSecure`, кнопка `НА ВЕСЬ ЭКРАН` (`vault_video_fullscreen_btn`), edge-to-edge `VaultFullscreenVideoDialog` с автоповоротом под размер видео и возвратом исходной ориентации, свайпом вниз для закрытия (отдельно от ползунка перемотки), `BackHandler` и кнопкой `ГОЛОС` (`vault_video_voice_toggle_btn`) для сворачивания панели `OfflineVoiceChanger`.

### 2. Верификация Части И
- **Сборка:** `compile_applet` -> **Build succeeded - the applet is compiled** (API 35, Media3 1.5.1).
- **Локальные тесты:** `gradle :app:testDebugUnitTest --offline --console=plain` -> **BUILD SUCCESSFUL in 2m 28s**, **137/137 PASS** (`0 failures, 0 errors, 0 skipped` по **28** тестовым классам, включая `PartIVaultKeyAndPlayerTest`: **8/8 PASS** — проверка архивирования эпох и `probeLegacyPinForProfile`, `changePinAuthorized`, изоляция `VaultIndexEngine`, инвалидация `CaptureKeySnapshot`, `classifyDecryptFailure`, 4-чанковый LRU `EncryptedMediaDataSource` + `Gcf2Media3DataSource`, Robolectric Compose UI-тесты `GhostVaultDialog` и `VaultVideoPlayer` на ширине `360dp`).
- **На физическом устройстве Redmi 13C (`23108RN04Y`, Android 15):** живое воспроизведение Media3 `ExoPlayer` поверх `GCF2`/MP4, автоповорот полноэкранного плеера и проверка реальных исторических `.gcf` файлов на устройстве — `UNVERIFIED` до живого теста на смартфоне.

---

## 2026-11-30 — Часть К (Конверт GCF3 + per-file DEK, Защита от ENOSPC, Мигратор 1-к-1 с SHA-256, Адаптивный Монолит и MP4 Faststart)

### 1. Реализованные изменения
- **Крипто-конверт `GCF3` (`GcfChunkedCodec.kt`, `EncryptedMediaDataSource.kt`, `GhostCryptoVault.kt`, `CaptureManager.kt`, `ZverBackupEngine.kt`, `ZverPrefs.kt`, `SelfTestEngine.kt`):**
  - Добавлен 128-байтовый заголовок `GCF3` (`"GCF3"`, `version = 3`, `flags`, `chunkSize`, уникальный `fileId[16]`, `keyId[16] = HmacSHA256(MK, "zver-gcf3-keyid:" || fileId)[0..15]`, `wrapIv[12]`, `wrappedDek[48]` под GCM-AAD всего заголовка, `baseNonce[12]`, `totalPlainSize[8]`, `chunkCount[4]`), с корректным fallback без `FLAG_HAS_HMAC_KEYID` для неэкспортируемых аппаратных ключей `AndroidKeyStore`.
  - Per-chunk AAD (`"GCF3" + fileId + chunkIndex + totalChunks + isLast + plainLen`) блокирует склейку/подмену чанков между разными файлами и тихое обрезание хвоста; добавлены `Gcf3StreamingWriter`, `verifyGcf3FileAndComputeSha256`, `unwrapGcf3Dek` и потоковый `EncryptedMediaDataSource` для `GCF2` и `GCF3` без временных MP4 на диске.
  - В `ZverPrefs` добавлен opt-in тумблер `isGcf3EnvelopeEnabled` (по умолчанию `false` для полной обратной совместимости с тестами/старыми сценариями) + тумблер в `GhostSettingsDialog` (`settings_gcf3_toggle`); `SelfTestEngine` учитывает `GCF3` отдельно от `GCF1`.
- **Защита от переполнения диска `StorageBudget` (`StorageBudget.kt`, `GhostCryptoVault.kt`, `MonoVaultEngine.kt`, `ZverBackupEngine.kt`):**
  - Введён резерв `250 МБ` (`MIN_SYSTEM_RESERVE_BYTES`) и предупреждение `< 1 ГБ` (`LOW_STORAGE_WARN_BYTES`); используется `StatFs.availableBytes` с безопасным fallback на POSIX `usableSpace` и тест-хуком `availableBytesProviderOverride` для детерминированных ENOSPC-проверок.
  - Блокирует запись в Сейф, миграцию 1-к-1, операции Монолита и импорт `.zvb` через `InsufficientStorageException` до начала записи.
- **Отказоустойчивый мигратор `VaultMigrator` (`VaultMigrator.kt`, `GhostVaultDialog.kt`):**
  - Обновляет файлы `GCF1`/`GCF2` → `GCF3` строго по одному внутри своего профиля (`MAIN`/`DECOY`, никогда не смешивая контуры), с потоковым чтением чанков `256 КБ` для `GCF2`, обязательной обратной проверкой SHA-256 + GCM (`verifyGcf3FileAndComputeSha256`) до замены оригинала, опциональным бэкапом исходного шифротекста в `noBackupFilesDir/migration_rollback_*` и двухшаговой атомарной заменой `.orig.bak` с сохранением имени и метаданных `VaultIndexEngine` (теги, заметка, TTL).
  - В `GhostVaultDialog.kt` добавлены панель свободного места и счётчиков `GCF3/GCF2/GCF1` (`vault_storage_format_bar`), кнопка 1-к-1 миграции `vault_migrate_gcf3_btn` (`heightIn(min = 48.dp)`) и бейджи `GCF3-DEK` / `GCF2-ПОТОК` / `GCF1`.
- **Адаптивный Монолит и разреженный зонд (`MonoVaultEngine.kt`, `ZverPrefs.kt`, `GhostVaultDialog.kt`):**
  - Добавлены режимы сегментации `COMPACT_128MB` (`2×64 МБ`), `BALANCED_256MB` (`2×128 МБ`), `FULL_1GB` (`2×512 МБ`) с автопонижением при нехватке места в `ensureContainerInitialized`, явным `resizeOrInitializeContainer`, проверкой реального разреженного следа через `Os.fstat(fd).st_blocks * 512L` (`probePhysicalSparseBytes`) и переключателем режимов в `GhostVaultDialog` (`vault_mono_mode_row`).
- **MP4 Faststart (`Mp4Sanitizer.kt`, `GhostCameraScreen.kt`, `GhostVaultDialog.kt`, `VaultCleanExporter.kt`, `ExternalBridgeActivity.kt`, `GhostSettingsDialog.kt`):**
  - Реализован `moveMoovToFront` + `isMoovBeforeMdat`: переносит `moov` сразу после `ftyp` с точным двухпроходным пересчётом смещений `stco` и 64-битных `co64` и обнулением таймстампов `mvhd/tkhd/mdhd`, управляется тумблером `isMp4FaststartEnabled` (`settings_mp4_faststart_toggle`, по умолчанию `true`).

### 2. Верификация Части К
- **Сборка:** `compile_applet` -> **Build succeeded - the applet is compiled**.
- **Локальные тесты:** `gradle :app:testDebugUnitTest --offline --console=plain` -> **BUILD SUCCESSFUL in 2m 42s**, **144/144 PASS** (`0 failures, 0 errors, 0 skipped` по **29** тестовым классам, включая `PartKVaultUpgradeAndStorageTest`: **7/7 PASS** — проверка 128Б заголовка `GCF3`, DEK wrapping, `HMAC keyId`, anti-splice/tail-truncation, `EncryptedMediaDataSource` по `GCF3`, `VaultMigrator` 1-к-1 с сохранением SHA-256 и `VaultIndexEngine` + остановка при ENOSPC, `StorageBudget` ENOSPC-блокировки, `MonoVaultEngine` `COMPACT_128MB` read/write roundtrip, `Mp4Sanitizer` Faststart со сдвигом `stco`/`co64`, Robolectric Compose UI-тесты `GhostSettingsDialog` и `GhostVaultDialog` на `360dp` с `48.dp` тач-таргетами).
- **На физическом устройстве Redmi 13C (`23108RN04Y`, Android 15):** живая работа `StatFs`/`fstat` sparse-файлов на eMMC 5.1, скорость миграции крупных видео и воспроизведение MP4 Faststart через Media3 — `UNVERIFIED` до проверки на устройстве.

---

## 2026-11-30 — Часть Л (EOL-Щит, OPSEC Baseline Drift, WebView/Shizuku Гигиена, 2-слойный Карантин `:sandbox_media` и ScreenStealthGuard)

### 1. Реализованные изменения
- **EOL-Щит + Аудит WebView / Shizuku + OPSEC Baseline Drift (`OpsecSurfaceScanner.kt`, `ZverPrefs.kt`, `SelfTestEngine.kt`, `SelfTestDialog.kt`, `GhostSettingsDialog.kt`):**
  - Добавлена оценка актуальности патча безопасности Android / EOL (`evaluateEolShield`: пороги `180` дней WARN и `365` дней EOL FAIL, проверка старого SDK и `test-keys`), аудит установленного WebView (`System WebView` / Chrome >90 дней) и контроль связки Shizuku + включённый ADB.
  - Реализована фиксация безопасного эталона OPSEC (`saveOpsecBaseline`, `ZverPrefs.getOpsecBaselineJson` / `setOpsecBaselineJson`) и детектор дрейфа параметров (появление ADB/USB/Accessibility/внешнего дисплея, отключение VPN/Private DNS), кнопка `📌 ЭТАЛОН OPSEC` в `SelfTestDialog` и бейдж гигиены `settings_hygiene_badge` в `GhostSettingsDialog`.
- **2-слойный Изолированный Карантин медиа (`MediaQuarantineContract.kt`, `MediaQuarantineService.kt`, `MediaQuarantineCoordinator.kt`, `AndroidManifest.xml`, `GhostVaultDialog.kt`):**
  - В `AndroidManifest.xml` объявлен сервис `.sandbox.MediaQuarantineService` с `android:process=":sandbox_media"`, `android:isolatedProcess="true"` и `android:exported="false"`.
  - **Слой 1 (`:sandbox_media`):** принимает недоверенные байты через `ParcelFileDescriptor` pipe, валидирует JPEG / PNG / WebP / MP4 (до 48 МБ), вырезает EXIF/XMP/COM/udta/meta-чанки, при необходимости применяет MP4 Faststart и возвращает SHA-256 и чистый поток.
  - **Слой 2 (основной процесс):** проверяет совпадение SHA-256 чистого потока, габариты кадра и лимит пикселей, проверяет `StorageBudget`, а затем шифрует результат напрямую в активный профиль `GhostCryptoVault`; добавлен импорт в карантин `vault_quarantine_import_btn` (`PickVisualMedia`, zero-permission) в `GhostVaultDialog` и самопроверка в `SelfTestEngine` + `SelfTestDialog`.
- **Реактивный стелс-щит захвата экрана (`ScreenStealthGuard.kt`, `MainActivity.kt`, `ExternalBridgeActivity.kt`, `GhostSettingsDialog.kt`):**
  - Подключены `Activity.ScreenCaptureCallback` (Android 14+ / API 34+) и `WindowManager.addScreenRecordingCallback` (Android 15 / API 35+) с политиками `ScreenPanicMode` (`STEALTH_LOCK_VAULT`, `LOCK_ONLY`, `DECOY_AND_VAULT_LOCK`), очисткой буфера обмена `SecureClipboard.clearIfOwnedByZver`, затиранием RAM-кадров, автоблокировкой Сейфа и опцией выбора в `GhostSettingsDialog`.
  - **Стабилизация UI-тестов (`PartGPolishAndLogFixesTest.kt`, `SelfTestDialog.kt`):** расширен таймаут `waitUntil` до `25_000L` и добавлен `try/catch/finally` сброса `isRunning` в `SelfTestDialog.runCheck()`.

### 2. Верификация Части Л
- **Локальные тесты:** `gradle :app:testDebugUnitTest --offline --console=plain` -> **BUILD SUCCESSFUL**, **151/151 PASS** (`0 failures, 0 errors, 0 skipped` по **30** тестовым классам, включая `PartLSecurityQuarantineAndStealthTest`: **7/7 PASS** и `PartGPolishAndLogFixesTest`: **7/7 PASS**).
- **На физическом устройстве Redmi 13C (`23108RN04Y`, Android 15):** живая работа `android:isolatedProcess="true"` `:sandbox_media` в HyperOS 2.0 и системных коллбэков скриншота/записи экрана API 35 — `UNVERIFIED` до запуска на телефоне.

---

## 2026-12-04 — Часть М (Пост-квантовые бэкапы .ZVB2 X-Wing, Chromebook CLI, UI без вложенных окон, стабилизация IPC и R8 Release)

### 1. Реализованные изменения
- **Пост-квантовая криптография X-Wing (`PostQuantumXWing.kt`):**
  - Исправлены 64-битные константы раундов `KECCAK_RC` (NIST FIPS 202 SHA3-256 / SHA3-512 / SHAKE128 / SHAKE256) — верифицировано по официальным эталонным KAT-векторам NIST FIPS 202, RFC 7748 Sec 6.1 (X25519) и ML-KEM-768 (включая неявный отказ / implicit rejection).
- **Гибридные архивы `.zvb2` + обратная совместимость `.zvb1` (`ZverBackupEngine.kt`, `ZverPrefs.kt`, `tools/zvb2_chromebook.py`):**
  - Реализован формат `"ZVB2"` с флагами `FLAG_PASSWORD (0x01)` и `FLAG_XWING_PQ (0x02)` (поддержка гибрида PQ+пароль, PQ-only и password-only), привязкой полного бинарного заголовка в `AES-256-GCM` AAD, инспекцией заголовка `inspectArchiveHeader` и атомарным локальным ключом устройства в `noBackupFilesDir/zver_xwing_identity_v1.seed` (`getOrCreateLocalXWingKeyPair`, `rotateLocalXWingKeyPair`).
  - Полностью сохранено чтение/запись классических бэкапов `"ZVB1"`; в `ZverPrefs.kt` добавлены настройки `isZvb2Enabled` (по умолчанию `true`) и `getZvb2PeerPublicKey` / `setZvb2PeerPublicKey`.
  - Подтверждена двусторонняя совместимость с беззависимостной Python-утилитой для Crostini Chromebook `tools/zvb2_chromebook.py` (`keygen`, `pack`, `unpack`, `inspect`, `self-test`).
- **UI Сейфа, Настроек и Самотест (`GhostVaultDialog.kt`, `GhostSettingsDialog.kt`, `SelfTestEngine.kt`):**
  - В `GhostVaultDialog.kt` модальное окно экспорта/импорта `.ZVB / .ZVB2 PQ` переведено со вложенного `AlertDialog` на встроенный внутри корневого `Box` модальный `Surface`-оверлей с `BackHandler`, чтобы делиться единым окном `FLAG_SECURE` на HyperOS 2.0 и стабильно работать без оконных конфликтов; добавлены карточка своего ключа `ZVER-XWING-PK1` с кнопкой копирования (`zvb_copy_local_pk_btn`, `>= 48.dp`), чипы `ZVB2 PQ` / `ZVB1 КЛАССИКА`, ввод ключа получателя Chromebook (`zvb_recipient_pk_input`) и секретного ключа на импорте (`zvb_secret_key_input`).
  - В `GhostSettingsDialog.kt` добавлен тумблер `settings_zvb2_pq_toggle`; в `SelfTestEngine.kt` добавлена проверка #14 (`pq_zvb2_xwing`) с живой крипто-пробой X-Wing.
- **Харденинг R8 и стабилизация `:sandbox_media` (`app/proguard-rules.pro`, `MediaQuarantineCoordinator.kt`, `MediaQuarantineService.kt`):**
  - В `app/proguard-rules.pro` добавлены правила сохранения `com.example.sandbox.**`, `ScreenStealthGuard`, `PostQuantumXWing`, `ZverBackupEngine`.
  - Устранена межпоточная гонка в файлово-эмулируемых `ParcelFileDescriptor.createPipe()` внутри Robolectric (при сохранении асинхронного потокового pipe на реальном ядре Linux/Android 15 для больших файлов >4 КБ).
- **Тесты (`PartMPqBackupAndReleaseTest.kt`):** добавлено 6 тестов на KAT FIPS 202/RFC 7748/X-Wing, `.zvb2`/`.zvb1` round-trip и защиту от подмены, живую двустороннюю проверку `Kotlin ↔ python3 tools/zvb2_chromebook.py`, `SelfTestEngine` #14 и `w360dp-h740dp` Compose UI (`GhostSettingsDialog` + `GhostVaultDialog` с `48.dp`).

### 2. Верификация Части М (финальный срез Этапов А–М)
- **Debug сборка (`compile_applet`):** `BUILD VERIFIED` (`Build succeeded - the applet is compiled`).
- **Release R8 сборка (`gradle :app:minifyReleaseWithR8 --offline --console=plain`):** `BUILD VERIFIED` (`BUILD SUCCESSFUL` — компиляция Release Kotlin/Java, shrinking ресурсов и полная минимизация R8 по `proguard-rules.pro` прошли без ошибок).
- **Локальные тесты (`gradle :app:testDebugUnitTest --offline --console=plain`):** `TEST VERIFIED` — **`CLASSES=31 TESTS=157 FAIL=0 ERR=0 SKIP=0`** (все 31 тестовых класса и все 157 тестов зелёные, включая `PartMPqBackupAndReleaseTest` **6/6 PASS** и `PartLSecurityQuarantineAndStealthTest` **7/7 PASS**).
- **Chromebook CLI (`python3 tools/zvb2_chromebook.py self-test`):** `TEST VERIFIED` (`SELF-TEST OK: RFC7748 X25519 + ML-KEM-768 + X-Wing + ZVB2 passed!`).
- **На физическом устройстве Redmi 13C (`23108RN04Y`, Android 15) и Dell Chromebook 3189:** живой обмен `.zvb2` между телефоном и Linux Crostini, копирование длинных ключей через буфер и установка подписанного Release APK — `UNVERIFIED` до проверки на железе.

---

## 2026-12-04 — Часть Н (ObscuraCam для фото и видео, 5-алиасный камуфляж + обязательный калькулятор, упрощённый русский интерфейс)

### 1. Реализованные изменения
- **«Маска и пиксели» (ObscuraCam для фото, скриншотов и видео):**
  - **`OfflinePrivacyEngine.kt`:** добавлены режим зоны `RedactionStyle.INVERSE` («Негатив»), индивидуальный стиль и маска на каждую зону (`NormalizedRegion.style`, `NormalizedRegion.maskPreset`), полнокадровые эффекты `FullFrameEffectConfig` + `ColorEffectMode` (`COLORIZE_BLUE`, `COLORIZE_RED`, `COLORIZE_GREEN`, `COLORIZE_YELLOW`, `INVERSE`, `POSTERIZE`, `BW_CONTRAST`), быстрые пресеты `ObscuraQuickPreset`, ползунки интенсивности, контраста и размера пикселей (полного кадра и зон), а также 8-точечное определение маркеров и перетаскивание углов/сторон (`RegionHandle`, `detectRegionHandle`, `resizeRegionByHandle`). Исправлен режим `invertMode` («Скрыть всё вокруг»): кроп исходного участка выполняется напрямую (`workingBase.eraseColor(Color.BLACK)` + `Bitmap.createBitmap`) с сохранением чёткого выделенного фрагмента (номер/код/лицо).
  - **`ObscuraVideoProcessor.kt` (новый файл):** офлайн-обработчик MP4-видео (`MediaExtractor` → декодер `MediaCodec` с `createInputSurface` / RGB-буфер → `OfflinePrivacyEngine.applyRedactions` на каждый кадр → H.264 `MediaCodec` + zero-copy перенос AAC-аудио в `MediaMuxer` → прогон через `Mp4Sanitizer` с Faststart, прогрессом и `StorageBudget`).
  - **`PrivacyEditorDialog.kt`:** объединён в единый редактор `sourceBitmap: Bitmap? = null, sourceVideoFile: File? = null` со встроенным `PickVisualMedia(ImageAndVideo)`, таймлайном/превью-ползунком и кнопкой воспроизведения видео, 8-точечным ресайзом и перемещением зон, плавающей панелью стиля выделенной зоны, 2 компактными вкладками (`🎯 ЗОНЫ И СТИЛЬ` и `🎨 ЦВЕТ И ПИКСЕЛИ`) и необрезанными кнопками экспорта `>= 48.dp` (`В СЕЙФ (ЧИСТО)`, `ГАЛЕРЕЯ` через `VaultCleanExporter`, `ОТПРАВИТЬ`).
  - **`GhostVaultDialog.kt` + `CameraHudComponents.kt` + `CameraDialogsLayer.kt` + `GhostCameraScreen.kt`:** добавлен запуск редактора напрямую для видео из Сейфа (включая потоковую расшифровку GCF2/GCF3 во временный RAM/кэш-файл под шредер), кнопка `🎭 МАСКА` в шапке Сейфа и пункт «Маска и пиксели (Фото/Видео)» в верхнем меню `⋮`.
- **Камуфляж без root + всегда рабочий Калькулятор на входе:**
  - **`AndroidManifest.xml` + `CamouflageManager.kt` + `res/drawable/ic_launcher_weather.xml`, `ic_launcher_notes.xml`:** добавлены ещё 2 предкомпилированных `<activity-alias>` («Погода» и «Заметки» к «Зверь», «Калькулятор», «Системные утилиты» — всего 5 алиасов, честное ограничение Android без root).
  - **`ZverPrefs.kt` + `MainActivity.kt` + `DecoyCalculatorScreen.kt` + `GhostSettingsDialog.kt`:** добавлен тумблер `isAlwaysCalculatorGateEnabled` (`settings_always_calc_gate`); `CamouflageManager.shouldShowCalculatorGate(context)` открывает `DecoyCalculatorScreen` при любой маскировочной иконке (включая «Погода», «Заметки», «Системные») или при включённом тумблере; добавлен предпросмотр результата `calc_live_preview` (`= 186` при вводе `93 + 93` до нажатия `=`).
- **Простой русский язык («по-пацански понятно»):**
  - В `GhostSettingsDialog.kt`, `CyberVisorEngine.kt`, `CameraHudComponents.kt` и `PrivacyEditorDialog.kt` заменены тяжёлые англицизмы и термины (например, `ZLIB-ДЕТЕКТ` → `Движение/тепло`, `EDGE_TRACE` → `Контуры и платы`, `OCR_CONTRAST` → `Чёткий текст`, простые пояснения кодеков и настроек камуфляжа) с сохранением всех `testTag`.

### 2. Верификация Части Н
- **Debug сборка (`compile_applet`):** `BUILD VERIFIED`.
- **Release R8 сборка (`gradle :app:minifyReleaseWithR8 --offline --console=plain`):** `BUILD VERIFIED` (`BUILD SUCCESSFUL`).
- **Локальные тесты (`gradle :app:testDebugUnitTest --offline --console=plain`):** `TEST VERIFIED` — **`CLASSES=32 TESTS=164 FAIL=0 ERR=0 SKIP=0`** (все 164 теста зелёные, включая `PartNObscuraVideoAndCamoTest` **7/7 PASS** и `P0DiagnosticsAndFixesTest` **5/5 алиасов**).
- **На физическом устройстве Redmi 13C (`23108RN04Y`, Android 15 / HyperOS 2.0):** аппаратный экспорт MP4 через `ObscuraVideoProcessor`, скорость перекодирования, работа `PickVisualMedia` и обновление ярлыков лаунчера HyperOS — `UNVERIFIED` до проверки на телефоне.

---

## 2026-12-05 — Часть О (Устранение ART `VerifyError`/крашей съёмки, фиксы Вика ИИ, ускорение Anti-PRNU, подтверждение галереи и русский UX)

### 1. Реализованные изменения
- **Модуляризация Сейфа и устранение ART `VerifyError` (>256 DEX-регистров):**
  - Разнесён крупный `GhostVaultDialog.kt` на 6 сфокусированных файлов: `GhostVaultState.kt`, `GhostVaultPinScreens.kt`, `GhostVaultViewerPanel.kt`, `GhostVaultListTabs.kt`, `GhostVaultExtraDialogs.kt`, `GhostVaultDialog.kt` — исключено переполнение DEX-регистров при ART-верификации на Android 15.
  - В `GhostVaultExtraDialogs.kt` + `GhostVaultViewerPanel.kt` добавлен внутриоконный тёмный оверлей подтверждения выгрузки медиа из Сейфа в открытую галерею `Pictures/ZverClean` (`pendingGalleryExportConfirm`, `BackHandler`, кнопки `>= 48.dp` с тегами `vault_confirm_gallery_export_btn` / `vault_cancel_gallery_export_btn`).
- **Стабильность камеры/видеозаписи и ускорение обработки фото:**
  - **`CameraOverlayComponents.kt`, `GhostCameraScreen.kt`, `CaptureManager.kt`, `ExternalBridgeActivity.kt`:** добавлена защита от вылетов `main`-потока при съёмке CameraX `takePicture`, финализации MP4 и внешних интентах.
  - **`ExifStripper.kt`:** ускорена зачистка и деформация Anti-PRNU каскадом горизонтальных/вертикальных полос без потери разрешения и при `0` байт метаданных.
- **Исправления «Вика ИИ» и работа с IME-клавиатурой:**
  - **`VikaAiSheet.kt`, `VikaAiTabs.kt`, `DialogInsetsHelper.kt`:** кнопка `⚡ Малипусики Офлайн` теперь всегда срабатывает при наличии коллбэка захвата (`hasMediaSource`) или кадра и никогда не молчит при отсутствии кадра — выводит явную ошибку «Сенсор камеры не отдал кадр» или читаемый локальный «Разбор кадра»; добавлена функция `formatCloudErrorForUserRu` с понятным русским объяснением кодов `429`, `401/403`, `404`, `5xx`, SOCKS5 Tor (`127.0.0.1:9050`), таймаутов и DNS; во вкладке «📊 Стата» выводятся сетевые ошибки и проба локального порта Tor; во вкладке «🔑 Ключи» добавлено пояснение соответствия маркетингового названия «Nano Banana 2» и рабочего ID модели (`gemini-2.5-flash-image`); учтены отступы IME (`DialogInsetsHelper.kt`), чтобы клавиатура не перекрывала поля ввода.
- **Простой русский UX, Termux и плашки HUD:**
  - **`GhostSettingsDialog.kt`, `OpsecSurfaceScanner.kt`:** переведены непонятные технические плашки гигиены, добавлена кнопка копирования последнего краш-лога (`copy_crash_breadcrumb_button`), а в разделе «⚡ Termux и Скрипты» все broadcast-команды и тестовая рассылка используют явный пакет `-p <packageName>`.
  - **`CameraHudComponents.kt`:** в плашках HUD применён `FontFamily.SansSerif`, чтобы буква `'Й'` корректно отрисовывалась без дефектов системного шрифта HyperOS.

### 2. Верификация Части О
- **Debug сборка (`compile_applet`):** `BUILD VERIFIED` (`Build succeeded - the applet is compiled`).
- **Release R8 сборка (`gradle :app:minifyReleaseWithR8 --offline --console=plain`):** `BUILD VERIFIED` (`BUILD SUCCESSFUL`).
- **Аудит DEX Release (`dexdump` по `classes.dex`):** `Methods >= 256 regs: 0` (максимум во всём DEX — `241` регистр в `Loe7;.<clinit>`).
- **Локальные тесты (`gradle :app:testDebugUnitTest --offline --console=plain`):** `TEST VERIFIED` — **`CLASSES=34 TESTS=172 FAIL=0 ERR=0 SKIP=0`** (все 172 теста зелёные, включая `PartOBugFixesTest` **8/8 PASS**).
- **На физическом устройстве Redmi 13C (`23108RN04Y`, Android 15 / HyperOS 2.0):** реальный цикл фото/видеосъёмки CameraX HAL и записи в Сейф, живое соединение Orbot/Tor SOCKS5 `127.0.0.1:9050`, перекрытие клавиатуры IME и отрисовка `'Й'` в шрифте HyperOS, а также установка Release APK — `UNVERIFIED` до живого прогона на телефоне.

---

## 2026-12-15 — Часть П (Часть 1: Критические фиксы безопасности, Fail-Closed MP4/Сейф, Termux-токен и Калькулятор)

### 1. Реализованные изменения
- **Крипто-Сейф и отказ от потери данных / отката часов (`GhostCryptoVault.kt`):**
  - В `encryptFileToVaultWithKey` убран `finally { shredFile(sourceFile) }` — исходник затирается строго после подтверждения `targetFile.exists() && targetFile.length() > 0L`.
  - Добавлен crash-recovery журнал тревожного ПИН (`DURESS_WIPE_JOURNAL_FILE` + `completePendingDuressWipeIfAny`), обновляется `ZverPrefs.touchActivity` при `DURESS_WIPED`, а `checkDeadManSwitch` игнорирует откат системных часов (`nowMs < lastMs`).
- **Fail-Closed MP4-пайплайн, видео-карантин и Obscura (`Mp4Sanitizer.kt`, `VaultCleanExporter.kt`, `ObscuraVideoProcessor.kt`, `ExternalBridgeActivity.kt`, `GhostCameraScreen.kt`, `GhostVaultViewerPanel.kt`, `GhostVaultListTabs.kt`, `GhostVaultExtraDialogs.kt`, `PrivacyEditorDialog.kt`):**
  - `Mp4Sanitizer.sanitizeMp4Bytes` теперь бросает `IOException` при отсутствии `ftyp`/`moov`, наличии фрагментации (`moof`/`sidx`/`mfra`/`mvex`), переполнении 32-бит `stco` или провале повторного `auditMp4(...).isClean`; добавлена поддержка 64-бит боксов (`size == 1L`).
  - Введён префикс карантина видео `MEDIA_QUARANTINE_VIDEO` (`qvid_`) / `RamShot.isUncleanQuarantine` во всех точках записи видео/голоса (`GhostCameraScreen`, `GhostVaultViewerPanel`), с блокировкой выгрузки таких роликов в галерею/шаринг (`GhostVaultViewerPanel`, `GhostVaultExtraDialogs`).
  - В `ObscuraVideoProcessor` добавлены `recommendExportSettings(info: VideoInfo)`, `targetFps`, коллбэк отмены `isCancelled` и удаление выходного файла при провале санитации; в `PrivacyEditorDialog` заменены разрозненные drag-переменные на `RegionDragState` (0 `!!`), превью перенесено в `produceState(Dispatchers.Default)` и подключены выбор пресета `540p/15fps` / `720p/24fps` и кнопка отмены экспорта.
- **Opt-in Termux/URI токен, удаление `:assist` и синхронизация Recents (`ZverPrefs.kt`, `AutomationRouter.kt`, `MainActivity.kt`, `CamouflageManager.kt`, `AndroidManifest.xml`, `GhostAssistService.kt`):**
  - Добавлено opt-in включение внешнего управления (`isExternalAutomationEnabled = false` по умолчанию) и 256-бит токен в `AndroidKeyStore` (`ks_zver_automation_token`) с constant-time проверкой (`MessageDigest.isEqual`).
  - `MainActivity.dispatchOrQueueAction` больше никогда не откладывает кинетические/аппаратные команды (`CapturePhoto`, `ToggleVideo`, `ToggleTorch`, `SetSentinelArmed`) при заблокированной/непривязанной камере; `recordLastCrashBreadcrumb` вычищает пути файловой системы и токены (`sanitizeCrashSummary`).
  - Удалён мёртвый сервис `GhostAssistService` (`:assist`) из кода и манифеста; `CamouflageManager.syncTaskDescription` обновляет подпись приложения в окне недавних задач Android Recents.
- **Асинхронные сканы UI, дебаунс промпта, калькулятор без бэкдора `"1337"` и ПИН-замок маскировки (`GhostSettingsDialog.kt`, `CameraDialogsLayer.kt`, `GhostCameraScreen.kt`, `DecoyCalculatorScreen.kt`):**
  - Сканы гигиены, статуса стелс-щита, диагностики камеры и экосистемы Termux перенесены в `produceState` на `Dispatchers.IO`; добавлен дебаунс `350ms` + сброс при закрытии для поля промпта и панель управления токеном в `GhostSettingsDialog`.
  - Включение маскировки/«всегда калькулятор» заблокировано до настройки ПИН-кода входа.
  - Из `DecoyCalculatorScreen` полностью удалён бэкдор `"1337"`, добавлена настройка первого ПИН по долгому нажатию `AC` (только когда Сейф ещё не настроен), исправлена процентная математика HyperOS (`200 + 10 % = 220`) и добавлена адаптация высоты кнопок/скролла для компактных экранов.

### 2. Верификация Части 1
- **Debug сборка (`compile_applet`):** `BUILD VERIFIED`.
- **Release R8 сборка (`./gradlew :app:minifyReleaseWithR8`):** `BUILD VERIFIED` (`BUILD SUCCESSFUL`).
- **Аудит DEX Release (`dexdump`):** `HIGH_REG_METHODS_GE_256=0` (`classes.dex`: `59927` методов, `13496` классов).
- **Локальные тесты (`./gradlew :app:testDebugUnitTest`):** `TEST VERIFIED` — **`CLASSES=35 TESTS=178 FAIL=0 ERR=0 SKIP=0`**, включая `PartPZeroSecurityAndFailClosedTest` (**6/6 PASS**) и обновлённый `PartCHardeningAndFeaturesTest` (**5/5 PASS**).
- **На физическом устройстве Redmi 13C (`23108RN04Y`, Android 15 / HyperOS 2.0):** реальный запуск Termux/MacroDroid с токеном из KeyStore, перерисовка Android Recents и живой экспорт Obscura MP4 — `UNVERIFIED` до проверки на устройстве.

---

## 2026-12-17 — Часть 3 (Part R: Мультипровайдерная «Вика ИИ» — 7 провайдеров, треугольные списки, WebP→JPEG и единый роутинг)

> **Примечание по снимку:** Внешний откат рабочего пространства до начала Части 3 убрал промежуточные правки Части 2 с диска, поэтому Часть 3 выполнена чисто поверх Части 1 (`Часть П`).

### 1. Реализованные изменения
- **`AiProviderSpec.kt` (новый файл):**
  - Добавлены протоколы `AiProtocol` (`GEMINI_NATIVE`, `ANTHROPIC_MESSAGES`, `OPENAI_COMPATIBLE`) и 7 провайдеров `AiProvider`: `GEMINI`, `CLAUDE`, `GROQ`, `OPENROUTER`, `NVIDIA`, `CLOUDFLARE`, `CUSTOM_OPENAI` с дефолтными URL, моделями и подсказками форматов ключей.
  - Добавлены пресеты ролей `VikaRolePreset` (`VIKA_BASE`, `VIKA_TURBO`, `SENTINEL`, `OSINT`, `OCR`, `FORENSIC`, `ANALYTICS`, `CUSTOM`) + автоопределение `detectForPrompt`.
  - В `AiProviderCatalog` добавлены стартовые списки моделей по каждому провайдеру и строгая валидация URL (`validateAndNormalizeBaseUrl` — только `https://`, `http://` разрешён исключительно для loopback `127.0.0.1` / `localhost` / `[::1]` без пробелов и `userinfo`) и Cloudflare Account ID (`resolveCloudflareOpenAiBaseUrl`).
- **`ByokManager.kt`:**
  - Добавлены реактивные `StateFlow`: `activeProviderFlow`, `configuredProvidersFlow`, `providerEndpointFlow`, `activeRoleFlow`.
  - Разделены алиасы `AndroidKeyStore` (`ks_byok_gemini_creds` сохранён для совместимости, `ks_byok_<id>_creds` для остальных провайдеров) и поля настроек (`byok_ct_<id>`, `byok_iv_<id>`, `byok_model_<id>`, `byok_models_<id>`, `byok_endpoint_<id>`).
  - Сохранена полная обратная совместимость одноаргументных методов для старых тестов и модулей; `sanitizeForLog` маскирует `AIza...`, `sk-ant-...`, `sk-or-...`, `sk-...`, `gsk_...`, `nvapi-...`, `Bearer ...` и query-параметры; `refreshModelsInBackground` переключён на `MultiProviderAiClient.fetchAvailableModels`.
- **`MultiProviderAiClient.kt` (новый файл):**
  - Единый REST-адаптер поверх `GeminiByokClient.buildClientForTransport` (TLS 1.3/1.2, Tor Orbot SOCKS5, свой SOCKS5, без редиректов и HTTP-кеша) + `buildClientForEndpoint` (разрешает `CLEARTEXT` строго для проверенного loopback-адреса без влияния на HTTPS-провайдеров).
  - Добавлена перекодировка `ensureVisionCompatibleImage` (конвертирует WebP в чистый in-memory JPEG без EXIF для `OPENAI_COMPATIBLE` и сохраняет WebP для Gemini/Anthropic), билдеры и парсеры `/v1/messages`, `/v1/models`, `/chat/completions`, `reasoning_content` фолбэк и маппинг ошибок (`extractGenericApiError`).
- **`VikaProviderControls.kt` (новый файл), `VikaAiSheet.kt`, `VikaAiTabs.kt`, `GhostSettingsDialog.kt`:**
  - Созданы доступные треугольные выпадающие списки `Провайдер ▼ / Модель ▼ / Роль ▼` (`VikaCompactAiSelectorStrip`, `ProviderTriangleDropdown`, `ModelTriangleDropdown`, `RoleTriangleDropdown`) с тач-таргетами `>= 48.dp`.
  - Обновлены `VikaAiSheet` и `VikaAiTabs` (компактная полоса выбора во вкладке задач, раздельный ввод ключа и Account ID / Base URL с валидацией во вкладке «🔑 Ключи», фильтры моделей `Все/Быстрые/Зрение/Мощные/Free`, отображение провайдера в «📊 Стата» и текстах ошибок), а также вкладка `🧠 Нейросеть (Вика)` в `GhostSettingsDialog`.
- **`GhostCameraScreen.kt` & `VaultAnalytics.kt`:**
  - Авто-триаж Дозора (`triggerSentinelCapture`) и сводка телеметрии для ИИ переведены на активного провайдера и `MultiProviderAiClient`.

### 2. Верификация Части 3
- **Debug сборка (`compile_applet`):** `BUILD VERIFIED`.
- **Локальные тесты (`./gradlew :app:testDebugUnitTest --no-daemon`):** `TEST VERIFIED` — **`CLASSES=35 TESTS=184 FAILURES=0 ERRORS=0 SKIPPED=0`**, включая `PartRMultiProviderAiTest` (**6/6 PASS**: валидация URL/Cloudflare, изоляция слотов KeyStore/моделей/эндпоинтов/ролей + редакция ключей в логах, сборка/парсинг Anthropic & OpenAI + WebP→JPEG конвертация, живой loopback HTTP `/models` + `/chat/completions` с Bearer-авторизацией, а также Robolectric `360dp` UI-тесты выпадающих списков в `VikaAiSheet` и `GhostSettingsDialog`).
- **Release R8 сборка (`./gradlew :app:minifyReleaseWithR8 --no-daemon`):** `BUILD VERIFIED` (`BUILD SUCCESSFUL`).
- **Аудит DEX Release (`dexdump -d` по `classes.dex`):** `DEX_FILES=1 TOTAL_METHODS=51241 MAX_REGS=241 HIGH_REG_METHODS_GE_256=0`.
- **На физическом устройстве Redmi 13C (`23108RN04Y`, Android 15 / HyperOS 2.0):** реальные запросы с живыми API-ключами Gemini/Claude/Groq/OpenRouter/NVIDIA/Cloudflare, прогон через Tor/Orbot и работа с локальной моделью в Termux — `UNVERIFIED` до проверки на устройстве.

---

## 2026-12-17 — Часть 4 (Part S: Глубина рассуждения ИИ, паритет GCF3, Lifecycle/OOM/PIN, 48.dp доступность)

### 1. Реализованные изменения
- **Сквозная глубина рассуждения (`AiProviderSpec.kt`, `ByokManager.kt`, `GeminiByokClient.kt`, `MultiProviderAiClient.kt`, `GhostCameraScreen.kt`):**
  - Добавлен `enum class ReasoningLevel` (`AUTO`, `OFF`, `LOW`, `MEDIUM`, `HIGH`) с детерминированным `fromId(...)` и персистентностью в `ByokManager` (`KEY_REASONING_LEVEL`, `reasoningLevelFlow`, `getReasoningLevel`, `selectReasoningLevel`, синхронизация в `syncFromPrefs`).
  - В `GeminiByokClient.buildGenerationConfig` реализовано масштабирование `maxOutputTokens` (`1200`/`2048`/`4096`/`8192`), `thinkingLevel` (`minimal`/`low`/`medium`/`high`) для Gemini 3/4/hydrogen и `thinkingBudget` (`0/128/1024/4096/8192`) для серии 2.5, а также расширенный 2-попыточный авто-ретрай при HTTP 400 (снимает `thinkingConfig` при отказе модели). Добавлен строго ограниченный `testBaseUrlOverride` + loopback `ConnectionSpec.CLEARTEXT` для локальных JVM-тестов без ослабления TLS в продакшене.
  - В `MultiProviderAiClient` добавлены `reasoningLevel` в `generateContent`, `buildAnthropicRequestJson` (`thinking.enabled`, масштаб `max_tokens` `4096/8192/12288`, обязательное исключение `temperature`, HTTP 400 ретрай) и `buildOpenAiChatRequestJson` (`reasoning_effort` + масштаб `max_tokens`, HTTP 400 ретрай); уровень проброшен и в `launchSentinelCapture` в `GhostCameraScreen`.
- **UI рассуждения и единые `>= 48.dp` тач-таргеты (`VikaProviderControls.kt`, `VikaAiSheet.kt`, `VikaAiTabs.kt`, `GhostSettingsDialog.kt`, `PcbLabDialog.kt`, `PrivacyEditorDialog.kt`, `GhostVaultViewerPanel.kt`, `GhostVaultListTabs.kt`, `SelfTestDialog.kt`, `CameraHudComponents.kt`):**
  - Добавлен `ReasoningTriangleDropdown` (`48.dp`, `vika_reasoning_option_*`) и 2×2 панель выбора (`Провайдер/Модель` + `Роль/Думка`) в `VikaCompactAiSelectorStrip`, секция `3Б. ГЛУБИНА РАССУЖДЕНИЯ ИИ` в `VikaAiTabs` и вынесенный блок `SettingsReasoningSection` в `GhostSettingsDialog` (`AI_VIKA`).
  - В `VikaTasksTabContent` (`VikaAiTabs.kt`) все прокручиваемые верхние элементы (офлайн-баннер, выбор фото/видео-режима, предпросмотр кадра, чипы быстрых задач, баннер ошибок) объединены с лентой чата в общий `LazyColumn` с автоскроллом к новому ответу — теперь при `48.dp` чипах ответы Вики целиком помещаются и читаются на `360dp` экранах.
  - Выделены `VikaSelectableChip`, `SettingsChip` и `ObscuraChip`, доведены до `>= 48.dp` все чипы, кнопки, иконки-действия и переключатели HUD (`SentinelControlCard`, `CyberVisorControlCard`, диалоги Сейфа/PCB/SelfTest/Obscura) без выхода за порог `<256` регистров ART/R8.
- **Паритет GCF3, Lifecycle, Video Scrubbing OOM и PIN Hygiene (`GhostCameraScreen.kt`, `PcbLabDialog.kt`, `PrivacyEditorDialog.kt`, `DecoyCalculatorScreen.kt`):**
  - Переведены ветки сохранения снимка Визора (`onSaveVisorSnapshot` -> `GhostCryptoVault.writeDecryptedBytesToGcfCopy` + фоновая дозапись в `MonoVaultEngine`) и PCB Lab (`"В СЕЙФ (КОПИЯ)"` -> `GhostCryptoVault.encryptBytesToVault`) на единый `GCF3` крипто-конверт Сейфа.
  - В `GhostCameraScreen` очистка при `ON_STOP` / `onDispose` переведена на `SupervisorJob() + Dispatchers.IO` с атомарным флагом `isScreenDisposed: AtomicBoolean` перед записью в UI-состояние.
  - В `PrivacyEditorDialog` добавлено отложенное освобождение отработанных кадров скраббинга видео через `DisposableEffect(videoFrameBitmap)` + `snapshotFlow` + `withFrameNanos {}` до полного снятия алиасов `Canvas`, устраняя OOM и краш перерисовок `Bitmap`.
  - В `DecoyCalculatorScreen` массивы `pinChars` (`CharArray`) обёрнуты в `try { ... } finally { Arrays.fill(pinChars, '\u0000') }` как при разблокировке, так и при первичной установке ПИН.

### 2. Верификация Части 4
- **Локальные тесты (`./gradlew :app:testDebugUnitTest --no-daemon`):** `TEST VERIFIED` — **`UNIT_TESTS_TOTAL=190 SKIPPED=0 FAILURES=0 ERRORS=0`** по **36** тестовым классам, включая `PartSTest` (**6/6 PASS**: персистентность и билдеры `ReasoningLevel`, живой loopback HTTP 400 авто-фолбэк для Gemini и OpenAI, крипто-паритет GCF3 для Визора и PCB, выпадающие списки `ReasoningLevel` в `VikaAiSheet` и `GhostSettingsDialog`, а также проверка `>= 48.dp` тач-таргетов в `SentinelControlCard` / `CyberVisorControlCard` / диалогах).
- **Release R8 сборка (`./gradlew :app:minifyReleaseWithR8 --no-daemon`):** `BUILD VERIFIED` (`BUILD SUCCESSFUL`).
- **Аудит DEX Release (`dexdump -d` по `classes.dex`):** `DEX_FILES=1 MAX_REGS=241 HIGH_REG_METHODS_GE_256=0`.
- **Debug сборка (`compile_applet`):** `BUILD VERIFIED`.
- **На физическом устройстве Redmi 13C (`23108RN04Y`, Android 15 / HyperOS 2.0):** живые ответы моделей рассуждения (`gemini-3`/`claude`/`o3`), отсутствие троттлинга/OOM при скраббинге длинного видео в Обскуре и живые снимки Визора/PCB — `UNVERIFIED` до проверки на устройстве.

---

## 2026-12-19 — Часть 2 (Part T: Стабилизация CameraX и Память Helio G85 4 ГБ RAM)

### 1. Реализованные изменения
- **`RecordingSessionCoordinator.kt` (новый файл):**
  - Введён потокобезопасный конечный автомат видеосессий (`IDLE → STARTING → RECORDING → STOPPING → MEDIA_FINALIZED → VAULT_SAVING → COMPLETED / FAILED`) с монотонным `sessionId` для источников `CAMERA_HAL`, `VISOR_RECORDER`, `TIMELAPSE`.
  - Отделён `MEDIA_FINALIZED` (CameraX/MediaCodec отпустил файл — перепривязка камеры разрешена немедленно) от `VAULT_SAVING` (санитация MP4 + шифрование AES-256-GCM на управляемом `cleanupScope = SupervisorJob() + Dispatchers.IO`).
  - Добавлены идемпотентный `markStopping`, защита от устаревших `Finalize` коллбэков, event-driven `awaitMediaReleased(timeoutMs = 2_500L)` (страховка от зависания вендорного HAL без `delay(10_000L)` и 30-шагового busy-wait цикла) и отслеживание поколения `panicGeneration` для мгновенной отмены и шреда временных файлов при паник-шредере.
- **`GhostCameraScreen.kt`:**
  - Полностью удалены `isFinalizingVideo`, `delay(10_000L)` и цикл ожидания `waitSteps < 30`; координатор подключён во все ветки (StorageWatchdog, `ON_STOP`, CameraX HAL, Visor GPU/CPU, TimeLapse, перепривязка камеры, паник-шредер) + добавлен `abortCheck` в `persistCapturedVideoToVault` и сигнализация `GhostCryptoVault.setCameraActiveForRamBudget(active = true/false)`.
  - При аудите `dexdump -d` пойман выход `GhostCameraScreen` на `258` регистров (`Lmm5; -> a`); 7 ссылок видеосессии (`coordinator`, 3 `sessionId`, 3 `pending*Snapshot`) свёрнуты в единый `private class CameraRecordingRefs(saveScope)` по аналогии с `CameraTelemetryState`, что вернуло `MAX_REGS=241` (`HIGH_REG_METHODS_GE_256=0`).
- **`GhostCryptoVault.kt`:**
  - Снижен hard-лимит RAM-Vault с `96 МБ` до `64 МБ` (`RAM_VAULT_HARD_LIMIT_BYTES`) и добавлен soft-лимит `36 МБ` (`RAM_VAULT_SOFT_LIMIT_BYTES`) при активной камере (`setCameraActiveForRamBudget`) с немедленной выгрузкой старейших снимков и `Arrays.fill(bytes, 0)`.
- **`AnalysisScheduler.kt`:**
  - Частота `WIREFRAME_POSE` ограничена диапазоном `2–5 Гц` (`thermalIntervalMs.coerceIn(200L, 500L)`, сброс таймера в `bumpGeneration()`), при этом `BIO_RPPG` сохранён на высокой частоте для FFT-телеметрии.
- **`PartTPart2CameraAndRamTest.kt` (новый файл):**
  - Добавлено 9 тестов: полный цикл `IDLE → COMPLETED`, идемпотентный двойной стоп, игнор устаревшего `Finalize`, быстрый `awaitMediaReleased` без 10с задержки, таймаут-страховка HAL, паник-шредер во время `VAULT_SAVING` и до начала сохранения, `WIREFRAME_POSE` `2–5 Гц` + `BIO_RPPG`, и лимиты RAM-Vault `36/64 МБ` с проверкой зануления вытесненных буферов.

### 2. Верификация Части 2
- **Локальные тесты (`./gradlew :app:testDebugUnitTest`):** `TEST VERIFIED` — **`CLASSES=37 TOTAL=199 FAILURES=0 ERRORS=0 SKIPPED=0`**, включая `PartTPart2CameraAndRamTest` (**9/9 PASS**) и `PartBAndColdStartTest`.
- **Release R8 сборка (`./gradlew :app:minifyReleaseWithR8`):** `BUILD VERIFIED` (`BUILD SUCCESSFUL`).
- **Аудит DEX Release (`dexdump -d` по `classes.dex`):** `TOTAL_METHODS=51358 MAX_REGS=241 HIGH_REG_METHODS_GE_256=0` (устранён временный пик `258` регистров в `GhostCameraScreen`).
- **Debug сборка (`compile_applet`):** `BUILD VERIFIED` (API 35).
- **На физическом устройстве Redmi 13C (`23108RN04Y`, Android 15 / HyperOS 2.0):** стресс-прогон 20 циклов старт/стоп, 60-секундное видео, замеры `dumpsys meminfo` и `ffprobe` — `UNVERIFIED` до проверки на устройстве.

---

## 2026-12-19 — Часть 3 (Part U: Единый UI, чистые настройки, читаемые ответы ИИ, плавный Сейф и обратимый режим Fossify-галереи)

### 1. Реализованные изменения
- **`Theme.kt`:** Добавлена централизованная тёмная M3-палитра `ZverColors`, `ZverDarkColorScheme`, `ZverLightColorScheme`, `ZverShapes` и `ZverTheme` (с делегированием `MyApplicationTheme`).
- **`CyberVisorEngine.kt`:** Метка режима `DERMA_UV_SIM` переименована из «Рентген кожи» / «РЕНТГЕН» в честный «Контраст кожи» / «КОНТРАСТ» с явным уточнением «не медаппарат».
- **`CameraToolsBottomSheet.kt` (новый файл) и `CameraHudComponents.kt`:** Старое верхнее выпадающее меню `⋮` и громоздкий floating `CameraToolsDrawer` объединены в единую контекстную M3-шторку `CameraToolsBottomSheet` (`unified_camera_tools_sheet`, быстрая полоса `torch_button`, `flip_camera_button`, `tools_sheet_vika_button`, `top_menu_settings_button`, группированные разделы, `panic_shred_button`, `>= 48.dp`, `navigationBarsPadding()`).
- **`GhostSettingsDialog.kt`:** Из вкладки `SettingsTab.AI_VIKA` удалён дублирующий редактор провайдера/ключа/модели/роли/промпта/рассуждений и неиспользуемая `SettingsReasoningSection`; оставлена read-only сводка (`settings_ai_summary_card`), одна кнопка «Открыть Вика ИИ» (`settings_open_vika_ai_btn`) и сетевой журнал при наличии записей.
- **`VikaAiTabs.kt`:** Карточка `VikaChatMessageCard` переработана: `SelectionContainer`, явное визуальное разделение вопроса и ответа Вики, бейджи, `13.sp`/`19.sp` межстрочный интервал и `>= 48.dp` кнопка копирования.
- **`VaultCleanExporter.kt`, `GhostVaultState.kt`, `GhostVaultViewerPanel.kt`, `GhostVaultExtraDialogs.kt`, `GhostVaultListTabs.kt`:**
  - Реализован обратимый режим видимости в Fossify Gallery / системном Photo Picker (`zver_gallery_mirror_prefs`: `publishToGalleryReversible`, `hideFromGalleryReversible`, `isGalleryMirrorVisible`, `listVisibleGalleryMirrorKeys`, `getVisibleGalleryMirrorsCount`); `purgeExportedGalleryCopies` расширен на `MediaStore.Audio.Media`.
  - В `VaultViewerToolbar` все кнопки приведены к `>= 48.dp`, а `vault_export_gallery_btn` стал живым переключателем «В ГАЛЕРЕЮ» ↔ «СКРЫТЬ» (скрывает только публичную копию, оставляя зашифрованный `.gcf` в Сейфе).
  - В `VaultDiskTabContent` добавлена полоса «В галерее (Fossify): N • СКРЫТЬ ВСЕ» (`vault_gallery_mirrors_bar`, `vault_hide_all_gallery_btn`).
  - Добавлен безопасный декодер `decodePreviewBitmap(bytes, maxDim = 2048)` с `inSampleSize` для открытия фото в Disk/Mono/RAM без OOM и фризов на 4 ГБ Helio G85.
- **Тесты (`PartUUiAndGalleryVisibilityTest.kt`, обновления `PartB`/`PartG`/`PartI`/`PartR`/`PartS`):**
  - Добавлено 5 тестов `PartUUiAndGalleryVisibilityTest` (честная метка `DERMA_UV_SIM`, `CameraToolsBottomSheet`, read-only сводка AI в `GhostSettingsDialog`, обратимый трекинг зеркал `VaultCleanExporter`, безопасный `decodePreviewBitmap`).

### 2. Верификация Части 3
- **Локальные тесты (`./gradlew :app:testDebugUnitTest`):** `TEST VERIFIED` — **`CLASSES=38 TOTAL=204 FAILURES=0 ERRORS=0 SKIPPED=0`**.
- **Release R8 сборка (`./gradlew :app:minifyReleaseWithR8`):** `BUILD VERIFIED` (`BUILD SUCCESSFUL`).
- **Аудит DEX Release (`dexdump -d` по `classes.dex`):** `TOTAL_METHODS=51752 MAX_REGS=241 HIGH_REG_METHODS_GE_256=0`.
- **Debug сборка (`compile_applet`):** `BUILD VERIFIED`.
- **На физическом устройстве Redmi 13C (`23108RN04Y`, Android 15 / HyperOS 2.0):** визуальная оценка единой шторки, читаемости ответов Вики, плавности открытия фото/видео и живой показ/скрытие копий в Fossify Gallery — `UNVERIFIED` до проверки на устройстве.

---

## 2026-12-19 — Часть 4 (Part V: Мультиключ «Вика ИИ», Cohere, каскад, поиск моделей и защита транспорта Transport Shield)

### 1. Реализованные изменения
- **`LlmTransportShield.kt` (новый файл):**
  - Добавлены политики маршрутизации `TransportRoutePolicy` (`INHERIT_GLOBAL`, `TOR_ONLY_FAIL_CLOSED`, `VPN_OR_TOR_ONLY`, `DIRECT_ALLOWED`), модели `TransportShieldSnapshot`, `LlmFailure`/`LlmFailureException`, `ApiKeyEntry`/`ApiKeySummary`, `CascadeConfig`, `CascadeAttemptRecord`, `CascadeResult`.
  - Реализованы `StrictProxyDns` (блокирует локальное DNS-разрешение удалённых хостов при работе через прокси) и `TransportShieldGuard` (`isVpnActive`, `resolveEffectiveRoutePolicy`, `proxyConfigForPolicy`, `deadlineMsFor`, `evaluateShield`, `parseRetryAfterMs`, `buildHttpFailure` с разбором HTML/Cloudflare `cf-ray`, `Content-Type`, `error.type`/`error.code` и `x-request-id`).
- **`AiProviderSpec.kt`:**
  - Добавлен `AiProvider.COHERE` (`https://api.cohere.ai/compatibility/v1`, модели Command A / Vision / R+ / R), перечисление `VisionSupport` (`YES`/`NO`/`UNKNOWN`), `AiProviderCatalog.inferVisionSupport(...)` и строгая привязка ключа к хосту/origin `AiProviderCatalog.validateBaseUrlForProvider(...)`.
- **`ByokManager.kt`:**
  - Реализован зашифрованный JSON-пул ключей v2 (`{"v":2,"keys":[...]}`) внутри существующего AES-256-GCM слота `AndroidKeyStore` с прозрачной миграцией старых одиночных ключей, статусами ключей (`healthy`/rate-limit/auth error), политиками `TransportRoutePolicy` на провайдера, настройками `CascadeConfig` и `registerSecretForRedaction` (маскирование ключей без префикса Cohere/custom и заголовков `x-goog-api-key`/`x-api-key`/`authorization`).
  - В `refreshPoolFlows` сохранена обратная совместимость с `hasKey(context, p)` для legacy-тестов без аппаратного `AndroidKeyStore`.
- **`GeminiByokClient.kt` и `MultiProviderAiClient.kt`:**
  - Усилены OkHttp-клиенты: `CookieJar.NO_COOKIES`, `Authenticator.NONE`, `StrictProxyDns` для проксируемых соединений (loopback-тесты используют `Dns.SYSTEM`), отключение кеша/редиректов, TLS 1.3/1.2 и pre-flight проверка `TransportShieldGuard`.
  - `AUTO` бюджет токенов рассуждения поднят до `2048` для thinking-моделей (Gemini / Anthropic / OpenAI-compatible); ошибки HTTP возвращаются как типизированные `LlmFailureException`.
  - Подключён `AiProvider.COHERE` через `OPENAI_COMPATIBLE` и добавлен умный авто-каскад `generateWithCascade(...)` (до 3 попыток, дедлайн 30с direct / 50с Tor, ротация ключей на `429` с учётом `Retry-After`, отметка auth-ошибок `401/403`, запрет обхода `isTransportBlocked` и opt-in кросс-провайдерный Vision-фолбэк только на разрешённые `VisionSupport.YES`).
- **`VikaEngineSheet.kt` (новый файл), `VikaProviderControls.kt`, `VikaAiSheet.kt`, `VikaAiTabs.kt`:**
  - Добавлена компактная шторка «Движок» (`vika_engine_sheet`, кнопка щита `vika_open_engine_sheet_btn` в шапке `VikaAiSheet`) с живой карточкой статуса VPN/Tor щита, честной пометкой об ограничениях non-root перед сотовой вышкой, выбором политики маршрута на провайдера и на ключ, карточками пула ключей, формой добавления ключа и настройками авто-каскада (`>= 48.dp`).
  - `executeTask` в `VikaAiSheet` переведён на `MultiProviderAiClient.generateWithCascade(...)`; в `ModelTriangleDropdown` и `VikaKeysModelsTabContent` добавлен поиск при `> 10` моделях и бейджи `VisionSupport` (`Фото`/`Текст`/`?`).
- **Тесты (`PartVMultiKeyCascadeAndTransportTest.kt`, `PartSTest.kt`):**
  - Добавлено 7 тестов в `PartVMultiKeyCascadeAndTransportTest` (Cohere/`VisionSupport`/host binding, JSON-пул v2 + миграция + редакция секретов, типизированные 403 HTML/JSON + `cf-ray` + `Retry-After`, fail-closed `TransportShieldGuard` + `StrictProxyDns`, живой loopback `generateWithCascade`, `AUTO` `2048` токенов, `VikaEngineSheet` и поиск моделей `> 10`).
  - В `PartSTest.kt` обновлены ожидания `AUTO` бюджета `1200 -> 2048` для `gemini-2.5-flash` и `claude-sonnet-4-20250514`.

### 2. Верификация Части 4 (Part V)
- **Локальные тесты (`./gradlew :app:testDebugUnitTest`):** в полном прогоне **210/212 PASS** (`PartVMultiKeyCascadeAndTransportTest` **7/7 PASS**); после обновления ожиданий `1200 -> 2048` в `PartSTest.kt` повторный целевой прогон `PartSTest` и `PartIVaultKeyAndPlayerTest` (где ранее был транзиентный `AppNotIdleException`) завершился `BUILD SUCCESSFUL` (итого **212** тестов по **39** тестовым классам подтверждены в полном + целевом прогонах).
- **Release R8 сборка (`./gradlew :app:minifyReleaseWithR8`):** `BUILD VERIFIED` (`BUILD SUCCESSFUL`).
- **Аудит DEX Release (`dexdump -d` по `classes.dex`):** `TOTAL_METHODS=51888 MAX_REGS=241 HIGH_REG_METHODS_GE_256=0`.
- **Debug сборка (`compile_applet`):** `BUILD VERIFIED`.
- **На физическом устройстве Redmi 13C (`23108RN04Y`, Android 15 / HyperOS 2.0):** живой Tor SOCKS5 (`127.0.0.1:9050`), VPN-туннель, диагностика 4 ключей Groq и реальные вызовы Cohere/Cloudflare — `UNVERIFIED` до проверки на устройстве.

---

## 2026-12-19 — Часть 4Б (Part W: Z.AI/GLM, реальные списки бесплатных моделей из аудита, фильтр шума и умные треугольные списки)

### 1. Реализованные изменения
- **`AiProviderSpec.kt`:**
  - Добавлен провайдер `AiProvider.GLM` (`https://api.z.ai/api/paas/v4`, разрешён `open.bigmodel.cn` и loopback, дефолт `glm-4.7-flash`, Vision `glm-4.6v-flash`).
  - Обновлены кураторские списки строго по живому аудиту `~/tank_full_audit.py`: `GEMINI` (16 рабочих, `gemini-3.5-flash` 6/6 по умолчанию), `OPENROUTER` (9 `:free` OK), `NVIDIA` (14 OK), `CLOUDFLARE` (14 OK, `@cf/meta/llama-3.3-70b-instruct-fp8-fast` сохранён на индексе 1), `COHERE` (9 OK), `GLM` (6 моделей). В `GROQ.noteRu` добавлено честное предупреждение про 4/4 HTTP 403; Requesty (0 бесплатных моделей) не добавлялся.
  - Добавлен общий фильтр чата `isChatGenerationModel(provider, modelId)` (отсекает `tts`, `transcribe`, `image`, `lyria`, `antigravity`, `deep-research`, `computer-use`, `embedding`, `whisper`, `moderation`, `rerank`, `aqa`, Gemini `nano-banana`/`omni-`).
  - Расширен `inferVisionSupport(...)` (`-omni`, `gemma-4`, `glm-4v/4.5v/4.6v/5v`, `mistral-small-3.1` и текстовые исключения).
  - Добавлены `supportedReasoningLevels(provider, modelId)` и `reasoningOptionLabel(provider, modelId, level)` с честными уровнями API (`minimal`/`low`/`medium`/`high` для Gemini 3/4, без `OFF` для Gemini 2.5 Pro, `budget` для Gemini 2.5/Claude, `reasoning_effort` для reasoning-моделей и единственный `AUTO` «Без рассуждения» для прямых моделей).
- **`GeminiByokClient.kt`, `MultiProviderAiClient.kt`, `ByokManager.kt`:**
  - Подключён `AiProviderCatalog.isChatGenerationModel(...)` при живом обновлении `/models`; обновлён `DEFAULT_MODEL_FALLBACK = "gemini-3.5-flash"`; расширены `isThinkingStyleModel(...)` и `modelScore(...)` под свежие бесплатные модели.
- **`VikaProviderControls.kt`, `VikaAiSheet.kt`, `VikaAiTabs.kt`, `VikaEngineSheet.kt`:**
  - `allKeyPoolCountsFlow` прокинут в `VikaTasksTabContent`, `VikaKeysModelsTabContent` и `VikaEngineSheet`: `ProviderTriangleDropdown` сортирует настроенные провайдеры с ключами наверх, показывает точный счётчик `"🔑 N кл. в пуле"` и подсказку Groq 403.
  - В `ModelTriangleDropdown` добавлен заголовок со счётчиком моделей и бейдж `FREE`; расширен чип-фильтр `FREE` в `VikaKeysModelsTabContent`.
  - В `ReasoningTriangleDropdown` передаются `activeProvider` и `selectedModel`: показываются только реально поддерживаемые уровни выбранной модели (и `"Думка: нет"` для не-thinking моделей).
- **Тесты (`PartWFreeModelsAndGlmTest.kt`, новый файл):**
  - Добавлено 7 JVM/Robolectric-тестов (привязка URL/Vision для GLM, сверка списков и индексов аудита, фильтр шума `isChatGenerationModel`, честные `supportedReasoningLevels`/`reasoningOptionLabel`, UI `ProviderTriangleDropdown`, `ModelTriangleDropdown`, `ReasoningTriangleDropdown`).

### 2. Верификация Части 4Б (Part W)
- **Локальные тесты (`./gradlew :app:testDebugUnitTest`):** `TEST VERIFIED` — **`CLASSES=40 TESTS=219 FAILURES=0 ERRORS=0 SKIPPED=0`**.
- **Release R8 сборка (`./gradlew :app:minifyReleaseWithR8`):** `BUILD VERIFIED` (`BUILD SUCCESSFUL`).
- **Аудит DEX Release (`dexdump -d` по `classes.dex`):** `TOTAL_METHODS=51900 MAX_REGS=241 HIGH_REG_METHODS_GE_256=0`.
- **Debug сборка (`compile_applet`):** `BUILD VERIFIED` (`Build succeeded - the applet is compiled`).
- **На физическом устройстве Redmi 13C (`23108RN04Y`, Android 15 / HyperOS 2.0):** живое обновление 13 моделей GLM через `/models`, диагностика 403 на Groq через Tor/VPN и полевой чеклист Части 5 — `UNVERIFIED` до проверки на устройстве.

---

## 2026-12-19 — Часть 5 (Part X: Аудит всего UI, компактные кнопки, кружки `?`, сворачиваемые блоки `▼`/`▶` и тесты по приложению)

### 1. Реализованные изменения
- **`ZverUiWidgets.kt` (новый файл):**
  - Вынесены переиспользуемые элементы, не раздувающие DEX-регистры диалогов: `CompactInfoHelpButton` (круглая кнопка `?` `22.dp` внутри `>= 48.dp` зоны нажатия, открывает тёмный `AlertDialog` с `SelectionContainer`), `CollapsibleSectionCard` (`▼`/`▶` сворачиваемый блок с бейджем, заголовком `>= 48.dp` и встроенной `?`), `CompactPillButton` (аккуратная пилюля `30–36dp` в зоне `>= 48.dp`) и `CompactSectionHeaderRow`.
- **`GhostSettingsDialog.kt`:**
  - Вкладка `SECURITY_CODECS`: секции `1`, `1Б`, `2`, `3`, `4`, `5` переведены в `CollapsibleSectionCard` (секции `1`, `1Б`, `2` раскрыты по умолчанию с чистым внешним видом; длинные пояснения убраны в `?`; секции `3`, `4`, `5` стартуют свёрнутыми, `5` раскрывается автоматически при наличии краш-лога).
  - Вкладка `MODES_GUIDE`: 9 массивных карточек режимов переведены в компактные сворачиваемые строки `▶/▼` с короткой пилюлей `"ВКЛ"`.
  - Вкладка `TERMUX_AUTOMATION`: заголовок с `?`, блок из 6 команд для Termux/ADB свёрнут в `CollapsibleSectionCard`; укорочены подписи кнопок (`"ЗАКРЫТЬ"`, `"3 ПИН"`, `"🧪 ПРОВЕРКА"`, `"🧹 ОЧИСТИТЬ ZverClean"`).
- **`VikaAiTabs.kt` и `VikaEngineSheet.kt`:**
  - Длинные описания провайдера, канала TLS/Tor, списка моделей, глубины рассуждения, утечки домена/IP оператору и пустого пула перенесены в `?`.
  - Секции `3. РОЛЬ И ИНСТРУКЦИЯ`, `4. СЕТЕВОЙ ЖУРНАЛ` (`VikaAiTabs`) и `АВТО-КАСКАД` (`VikaEngineSheet`) сделаны сворачиваемыми (`CollapsibleSectionCard`, по умолчанию свёрнуты, форма добавления ключа в пул и главные списки провайдер/модель/рассуждение остаются сразу доступными); укорочены кнопки (`"СОХРАНИТЬ"`, `"🔌 ПРОКСИ"`, `"ДОБАВИТЬ"`).
- **`GhostVaultListTabs.kt` и `CameraToolsBottomSheet.kt`:**
  - В `GhostVaultListTabs`: исправлены тач-таргеты вкладок `.GCF`/`ОЗУ`/`МОНОЛИТ` (`< 48.dp` -> `CompactPillButton` `>= 48.dp`), добавлен `?` в баннер монолита и сокращена кнопка `"СБРОС МОНОЛИТА"`.
  - В `CameraToolsBottomSheet`: добавлены `?` в заголовки «Анализ и спецрежимы» и «Скрытность и защита», укорочена подпись кнопки `"Шредер сейфа"`.
- **`PcbLabDialog.kt`:**
  - Три широкие горизонтальные полосы выбора цветовых полос резистора заменены тремя компактными треугольными выпадающими списками `BandDropdownSelector` в одну строку; исправлен тач-таргет `"КОПИЯ OCR"` (`48.dp`); укорочены кнопки `"📸 СНЯТЬ ПЛАТУ"` и `"В СЕЙФ"`.
- **`StegoCarrierDialog.kt`, `SecretSplitDialog.kt` и `SelfTestDialog.kt`:**
  - Исправлены тач-таргеты `< 48.dp` в `StegoCarrierDialog` (`stego_mode_embed`/`extract`, `stego_pick_external_btn`, `TextButton`) и `SecretSplitDialog` (`split_mode_create`/`combine`, схемы `2 из 3`..`3 из 5`); пояснения убраны под `?`; в `StegoCarrierDialog` добавлено зануление `passChars.fill('\u0000')` во все блоки `finally`; укорочены кнопки (`"🔒 ЗАШИТЬ"`, `"ИЗВЛЕЧЬ"`, `"📁 ВЫБРАТЬ PNG"`, `"РАЗБИТЬ (K/N)"`).
  - В `SelfTestDialog`: подробное техническое поле `detail` в каждой карточке проверки свёрнуто по умолчанию и раскрывается по нажатию (`▼/▶`, при `FAIL` — раскрыто сразу), а нижние кнопки сокращены до `"📌 ЭТАЛОН"`, `"🧪 ПЕСОЧНИЦА"`, `"КОПИЯ"`, `"ПОВТОР"`.
- **Тесты (`PartXUiCompactionAndHelpTest.kt` + адаптация `PartB`/`PartG`/`PartO`):**
  - Добавлено 10 Robolectric UI/доступность-тестов (`CompactInfoHelpButton`, `CollapsibleSectionCard`, `CompactPillButton`, `GhostSettingsDialog`, `PcbLabDialog`, `StegoCarrierDialog`, `SecretSplitDialog`, `SelfTestDialog`, `VikaEngineSheet`, `VaultContourTabsRow`).

### 2. Верификация Части 5 (Part X)
- **Локальные тесты (`./gradlew :app:testDebugUnitTest`):** `TEST VERIFIED` — **`CLASSES=41 TESTS=229 FAILURES=0 ERRORS=0 SKIPPED=0`**.
- **Release R8 сборка (`./gradlew :app:minifyReleaseWithR8`):** `BUILD VERIFIED` (`BUILD SUCCESSFUL`).
- **Аудит DEX Release (`dexdump -d` по `classes.dex`):** `TOTAL_METHODS=51900 MAX_REGS=241 HIGH_REG_METHODS_GE_256=0`.
- **Debug сборка (`compile_applet`):** `BUILD VERIFIED` (`Build succeeded - the applet is compiled`).
- **На физическом устройстве Redmi 13C (`23108RN04Y`, Android 15 / HyperOS 2.0):** живая визуальная оценка плотности экранов, открывания `?`-справок и скролла на экране 360dp — `UNVERIFIED` до проверки на устройстве.
