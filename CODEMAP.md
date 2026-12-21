# Goke（工课）Codemap

> **Token Guard**: Discovery first (`agy-fast` `batch_search` with explicit `cwd`, or `csearch` `search_code` for semantic lookup). For unfamiliar or `>200`-line `.kt`/`.kts`/`.swift` files, read outlines **before** targeted `read_file` slices (`<= 120-200` lines; never page sequentially). Android copy lookup: `rg -l "<text>" app/src/main/res` -> `rg -n "<key>"` (`strings.xml` & `DESIGN.md` are excluded from `.csearch`).

## 1. Unified Module & Directory Index

| Module / Path | Scope & Key Config | Responsibility |
|---|---|---|
| `:core` (`core/`) | Pure Kotlin JVM (Java 17, JUnit 5) | Domain models, `ChangeSet`, recurrence/agenda (`EventExpander`, `CourseExpander`, `Agenda`), `JxfwSync`, `ParcelRuleEngine`, ICS/XLSX import-export, `CalendarBridge`, `CampusContracts` + `UnavailableCampusAdapters` |
| `:app` (`app/`) | Android (`compileSdk=37`, `minSdk=26`, `targetSdk=36`; flavors `direct` / `store`) | Compose M3 Expressive UI (`ui/`), handwritten SQLite WAL (`MintDb.kt`), `SecretStore`, `SettingsStore`, WorkManager sync, 6 Widgets, System Calendar sync, LAN Web (`lanweb/`), Local MCP (`mcp/`), `store` strips SMS/install perms |
| `:adapters` (`adapters/`) | Optional private Android lib (auto-wired in `settings.gradle.kts`) | Private `PrivateCampusAdapterFactory` (`RealJxfwAdapter`, `RealTzcsAdapter`, `RealHotWaterAdapter`, `StrVault`) |
| `:benchmark` (`benchmark/`) | `com.android.test` Macrobenchmark (`app.goke.bench`) | Physical-device Startup / TabSwitch / Navigation / Today / Timetable / Calendar / Todo benchmarks |
| `ios/GokeCore/` | Swift 6 SPM (`CSQLite`, `GokeCoreModel`, `GokeCore`) | Linux + iOS testable domain models, wire `_t` JSON, SQLite WAL (`SQLiteStore`, `RepositoryActor`), recurrence/agenda, ICS/XLSX, `QuickAddParser`, `CampusContracts` + fallback |
| `ios/GokeShared/` | Swift 6 SPM (`GokeShared`) | Shared App + Widget primitives: `GokeTheme.swift`, `AppGroupContainer.swift`, `GokeClassActivityAttributes.swift`, `GokePerformancePolicy.swift` |
| `ios/GokeAdapterLoader/` | Swift 6 SPM (`GokeAdapterLoader`) | Conditional bridge: links `adapters/ios/GokeAdapters/` & sets `GOKE_HAS_PRIVATE_ADAPTERS` when present; else `UnavailableCampusAdapterFactory` |
| `adapters/ios/GokeAdapters/` | Optional private Swift 6 SPM (`GokeAdapters`) | Private `PrivateCampusAdapterFactory`: `Jxfw/` (`JxfwClient`, `CasAuthClient`, `JwcwxClient`, `TzcsClient`, `AESCrypto`), `HotWater/` (BLE + API) |
| `ios/GokeApp/` & `ios/GokeWidgetExtension/` | `ios/project.yml` (XcodeGen CI) + `ios/Package.swift` / `ios/xtool.yml` (Linux xtool) | iOS 17+ native SwiftUI app (`app.goke.ios`) & WidgetKit/ActivityKit/AppIntents extension (`app.goke.ios.widget`, `APPLICATION_EXTENSION_API_ONLY`) |
| `landing/` & `app/.../lanweb/` | Zero-build static site & embedded JDK `ServerSocket` (`:17531`) | Marketing site + `altstore.json`; `LanWebServer.kt` (`:17531`, strict zero-CDN CSP; UI `ComingSoonScreen`, no `lanweb/app/` assets in repo) |
| `scripts/` & `docs/` | Python/Shell tooling & architecture/design docs | `check_strings.py`, `check_ui_rules.py`, `extract_changelog.py`, `sync_ios_version.py`, `generate_altstore_source.py`, `xbuild.sh`; `docs/{architecture,testing,DEPENDENCIES}.md`, `docs/specs/`, `docs/adr/` |

## 2. Entry Points & UI Mapping

### Android (`app/src/main/java/app/goke/`)
- **Entry & Shell**: `GokeApp.kt` -> `MainActivity.kt` -> `GokeTheme` -> `ui/GokeRoot.kt` (`RouteStackHost` / `RouteContent`) & `ui/Nav.kt`.
- **5 Tabs (`Nav.kt`)**: `TODAY`, `TIMETABLE` (default), `CALENDAR`, `TODO`, `ME`.
- **30 `Route`s (`Nav.kt`, exhaustive dispatch)**: `EditTimetable`, `Appearance`, `TimetableStyle`, `Preferences`, `Reminders`, `Widgets`, `Permission` (-> `ReliabilityScreen`), `Trash`, `History`, `Parcel`, `HotWater`, `HotWaterBills`, `Mcp`, `LanWeb`, `Periods`, `About`, `Data`, `TimetableShare`, `CalendarSync`, `Jxfw`, `JxfwNotices`, `Grades`, `Exams`, `PhysicalTest`, `Classroom`, `CourseSelection`, `Reliability`, plus data classes `Import(uri)`, `CourseEdit(...)`, `TodoEdit(...)`.
- **Screens (`ui/screens/`)**:
  - Core tabs: `TodayScreen.kt`, `TimetableScreen.kt`, `CalendarScreen.kt`, `TodoScreen.kt` (`TodoRows.kt`, `TodoModel.kt`, `TodoSheets.kt`, `QuickAddBar.kt`), `SettingsScreens.kt` (`Settings`/`Appearance`/`Preferences`/`Reminders`/`About` + `SettingsSearch.kt`).
  - Editors & Timetable: `TodoEditScreen.kt`, `EventTimeSheet.kt`, `CourseEditScreen.kt`, `EditTimetableScreen.kt` (`EditTimetable`/`Periods`), `TimetableStyleScreen.kt`, `TimetableShareScreen.kt`.
  - Campus & Tools: `JxfwScreen.kt`, `JxfwNoticesScreen.kt`, `GradesScreen.kt`, `ExamsScreen.kt`, `PhysicalTestScreen.kt`, `ClassroomScreen.kt`, `CourseSelectionScreen.kt`, `HotWaterScreen.kt`, `HotWaterBillsScreen.kt`, `SyncScreen.kt` (`CalendarSyncScreen`), `WidgetsScreen.kt`, `McpScreen.kt`, `LanWebScreen.kt`, `DataScreens.kt` (`Data`/`Import`), `ManageScreens.kt` (`Parcel`/`Trash`/`History`), `ParcelRules.kt`, `ReliabilityScreen.kt`.
- **6 Desktop Widgets (`widget/` + `res/xml/widget_*_info.xml`, `RemoteViews` no Glance)**: `TodayWidgetProvider`, `ScheduleWidgetProvider`, `TodoWidgetProvider`, `ParcelWidgetProvider`, `NextWidgetProvider`, `HotWaterWidgetProvider` (+ `WidgetKit.kt`, `WidgetActionActivity.kt`, `WidgetOverlayActivity.kt`).

### iOS (`ios/GokeApp/Sources/` & `ios/GokeWidgetExtension/Sources/`)
- **Entry & Shell**: `App/GokeApp.swift` (`@main`, Quick Actions delegates) -> `App/RootTabView.swift` (native `TabView`, lazy `visitedTabs`, per-tab `NavigationStack`, unified `.sheet`, `.gokeToastHost()`).
- **5 Tabs (`GokeTab`)**: `.today`, `.timetable` (default), `.calendar`, `.todo`, `.me`.
- **Router (`App/AppRouter.swift` + `RootScreensWiring.swift`)**:
  - **24 `GokeRoute`s**: `editTimetable`, `periods`, `courseDetail`, `courseEdit`, `todoEdit`, `eventEdit`, `jxfw`, `jxfwNotices`, `courseSelection`, `grades`, `physicalTest`, `classrooms`, `hotWater`, `hotWaterBills`, `calendarSync`, `dataManagement`, `importFile`, `trash`, `history`, `reliability`, `appearance`, `preferences`, `reminders`, `about`.
  - **9 `GokeSheet`s**: `quickAdd`, `batchAdd`, `courseEdit`, `todoEdit`, `eventEdit`, `morningTidy`, `rescheduleTask`, `importFile`, `timetableExport`.
- **Features (`Features/`)**: `Today/`, `Timetable/` (`TimetableView`, `CourseDetailAndEditViews`), `Calendar/` (`CalendarView`, `EventEditView`), `Todo/` (`TodoView`, `TodoEditView`, `QuickAddSheet`, `TodoAttachmentStore`, `GokeWhenPanel`), `Me/`, `Campus/` (`JxfwViews`, `JxfwNoticesView`, `CourseSelectionView`, `HotWaterView`), `Sync/` (`SyncAndCalendarViews`), `Settings/` (`SettingsAndDataViews`, `AppUpdateManager`, `AppUpdateSheet`).
- **Widgets & Live Activity (`GokeWidgetBundle.swift` + `WidgetSnapshotProvider.swift`)**: 5 widgets (`TodayOverviewWidget`, `NextClassWidget`, `WeeklyTimetableWidget`, `TodoChecklistWidget`, `HotWaterWidget`) + iOS 18 `QuickAddControlWidget` + `GokeClassLiveActivity` (Dynamic Island).

## 3. Core Cross-Platform Invariants

- **No ViewModel (Android & iOS)**: Android injects state via `LocalApp` / `LocalActions` / `LocalNav`; iOS injects `@MainActor @Observable` stores (`AppContainer`, `AppRouter`, `ActionDispatcher`, `AppSettingsStore`) via `.environment(...)`.
- **Unified `ChangeSet` Pipeline & SQLite WAL**: All user mutations go through `Actions.commit(ChangeSet)` (Android) or `ActionDispatcher.commit(_:)` -> `RepositoryActor` (iOS) to persist SQLite WAL (`MintDb.kt` / `SQLiteStore`), keep undo/redo history, and trigger reminders/widgets. Android background/widget writes wait `app.repo.ready.first { it }` then call `app.repo.commit(cs)`.
- **Task Dedup**: Android deduplicates parcel tasks via `Task.extra` under `Mutex` (`ParcelCapture.kt`) and campus imports via deterministic prefix IDs + tombstone preservation (`JxfwSync.kt`).
- **Background Work & Secrets**: Android periodic jobs use `WorkManager` (`PeriodicSync.kt`, `HotWaterArrearsWorker.kt`); secrets live in `SecretStore.kt` (Android Keystore AES-256-GCM) and `KeychainStore.swift` (iOS Keychain), never in plain prefs.
- **Minimalist Native UI ([DESIGN.md](DESIGN.md))**: Auto system dynamic color (fallback default blue `#2B6CB0` / `#8FB8EE`) & 8 botanical course color pairs, zero tap haptics. Android uses Compose M3 Expressive (`mintClickable`/`mintPressable`, `MintScreen`/`MintBottomSheet`, synced `Theme.kt` <-> `colors.xml`); iOS uses pure native SwiftUI (`GokeTheme.native`, `NativeKit`, `List`/`Form`, toolbar `+`, no Material FAB).
- **Private Adapter Boundary**: Public repo holds only `CampusContracts` & `UnavailableCampusAdapters` fallback; private protocol implementations live strictly in `adapters/` (Android `:adapters` + iOS `adapters/ios/GokeAdapters/` via `GOKE_HAS_PRIVATE_ADAPTERS`).

## 4. Hot Large Files (Outline First — Never Read Whole)

- **Android (`>30KB`)**: `TimetableScreen.kt` (197K), `WidgetOverlayActivity.kt` (111K), `values/strings.xml` (110K), `SettingsScreens.kt` (96K), `ClassroomScreen.kt` (95K), `GokeIcons.kt` (92K), `CourseSelectionScreen.kt` (76K), `TodoEditScreen.kt` (65K), `QuickAddBar.kt` (61K), `CourseEditScreen.kt` (56K), `TimetableStyleScreen.kt` (51K), `GokeRoot.kt` (50K), `EventTimeSheet.kt` (49K), `WidgetsScreen.kt` (48K), `FormKit.kt` / `Kit.kt` (47K), `CalendarScreen.kt` (44K), `PhysicalTestScreen.kt` (43K), `LocalMcpTools.kt` / `TodayScreen.kt` (40K), `TodoScreen.kt` (37K), `DataScreens.kt` (36K), `EditTimetableScreen.kt` (35K), `LanWebServer.kt` / `HotWaterScreen.kt` (33K).
- **iOS (`>20KB`)**: `TimetableView.swift` (158K), `SettingsAndDataViews.swift` (148K), `CourseDetailAndEditViews.swift` (136K), `TodoEditView.swift` (128K), `JxfwViews.swift` (109K), `JxfwSyncMapper.swift` (70K), `TodoView.swift` (66K), `TodayView.swift` (65K), `CourseSelectionView.swift` (61K), `QuickAddSheet.swift` (52K), `HotWaterView.swift` (48K), `TodoAttachmentStore.swift` (45K), `CalendarView.swift` (44K), `ReminderScheduler.swift` (43K), `Record.swift` (40K), `WidgetSnapshotProvider.swift` (39K), `MeView.swift` (38K), `AppContainer.swift` (37K), `ICSCodec.swift` (35K), `AgendaEngine.swift` / `NextClassWidget.swift` (34K), `GokeTheme.swift` / `TimetableLayout.swift` / `QuickAddParser.swift` (32K), `MintComponents.swift` (31K).

## 5. Build, Lint & Test Cheatsheet

- **Android Tests & Build**: `./gradlew :core:test` · `./gradlew :app:testDebugUnitTest` (shots in `app/build/shots/`) · `./gradlew :adapters:testDebugUnitTest` · `./gradlew :app:assembleDebug` (`assembleDirectDebug` / `assembleStoreDebug`) · `./gradlew spotlessCheck` (`spotlessApply`) · `./gradlew :benchmark:connectedBenchmarkAndroidTest`
- **Lint & Release Scripts**: `python3 scripts/check_ui_rules.py` · `python3 scripts/check_strings.py --unused` · `python3 scripts/extract_changelog.py <tag> --changelog CHANGELOG.md`
- **iOS Tests, Build & Release**: `cd ios/GokeCore && swift test` · `cd ios/GokeAdapterLoader && swift test` · `cd ios && xcodegen generate` · `cd ios && xtool dev` (`xtool dev build -c release --ipa`) · `python3 scripts/sync_ios_version.py --check` (`--write`) · `python3 scripts/generate_altstore_source.py --from-github-releases`
