# SQRN for Android — Architecture & Design Contract (v1.0)

> **Target Device:** Samsung Galaxy S25 Ultra (One UI 8.5, Android 16 / API 36), minSdk 26 (Android 8.0+), targetSdk 36.
> **Visual Language:** Identical **Smoked Obsidian Jewel** (Dark) + **Calibrated WCAG AA+** (Light) design tokens as SQRN Desktop v2.1, adapted to Material 3, Edge-to-Edge (`WindowInsets`), and ≥ 48dp touch targets.
> **Location:** `E:\O-CTA DevLab\SQRN\apps\android\` (inside the main SQRN repository).

---

## 1. Strategic Architecture Decision (ADR-A1)

### Pure Kotlin Engine (Wire-Compatible with `sqrn-core` & `sqrn-sync-server`) with Pluggable Engine Interface

| Dimension | Decision | Rationale |
|---|---|---|
| **UI Stack** | **Kotlin 2.0.21 + Jetpack Compose (Material 3)** | Matches existing DevLab toolchain (`Gradle 8.11.1`, `AGP 8.7.3`, `compileSdk 36`), zero extra SDK installs required on `C:`/`F:`. |
| **Core Engine** | **`SqrnEngine` interface — Pure Kotlin v1 implementation** (`SweepLine`, `Categories`, `PrivacyFilter`, `RuleEngine`, `StatsAggregator`, `SntpClock`) | 100% mathematically identical to `crates/sqrn-core` (tested against the same Canonical Scenario `150m unique / 40m overlap`), zero ~1.5 GB NDK bloat, fast ~25s APK builds (~9 MB APK). Interface stays cleanly swappable to UniFFI `sqrn-core.so` later without touching UI, Collector, or Widgets. |
| **Local Database** | **Room SQLite (WAL mode)** | Exact 1:1 mirror of `sqrn-core` schema (`devices`, `activity_segments`, `categories`, `app_overrides`, `ui_preferences`, `privacy_rules`, `focus_rules`, `focus_sessions`, `sync_outbox`, `sync_state`). |
| **Widgets** | **Native `AppWidgetProvider` + `RemoteViews` + Hi-DPI `Canvas` Bitmap rendering** | Jetpack Glance lacks a native `Canvas` API; `AppWidgetProvider + RemoteViews + Canvas` lets us render the exact **Smoked Obsidian Jewel** Donut Chart with gaps, anti-aliased strokes, dynamic resizing (`2×2`..`4×4`), and per-widget glass opacity (`0–100%`) cleanly on One UI 8.5. |
| **Blocking (ADR-07)** | **Strictly User-Space (`Soft Nudge` + `Hard User-Space Block`)** | Zero Device Admin / Device Owner / root / anti-uninstall hacks. Normal user toggles at all times. |

---

## 2. Package Architecture (`dev.sqrn.android`)

```text
apps/android/
├── build.gradle.kts
├── settings.gradle.kts
├── gradle.properties
├── local.properties                 (gitignored: sdk.dir=F\:\\Android SDK\\sdk)
└── app/
    ├── build.gradle.kts
    └── src/main/
        ├── AndroidManifest.xml
        ├── res/
        │   ├── drawable/            (vector icons, widget rounded backgrounds)
        │   ├── layout/              (widget_top3.xml, widget_donut.xml)
        │   ├── mipmap-*/            (approved Obsidian Prism adaptive icon)
        │   ├── values/              (themes, strings EN)
        │   ├── values-ru/           (strings RU)
        │   └── xml/                 (widget_top3_info.xml, widget_donut_info.xml, sqrn_accessibility_config.xml)
        └── java/dev/sqrn/android/
            ├── SqrnApp.kt           (DI container, WorkManager init, notification channels)
            ├── MainActivity.kt      (Edge-to-Edge Compose host, deep links from widgets)
            ├── data/
            │   ├── db/              (SqrnDatabase, Entities, DAOs — exact sqrn-core mirror)
            │   ├── model/           (Domain models + Day/Week/Month/Year stats DTOs)
            │   └── repo/            (SqrnRepository — single source of truth + reactive Flows)
            ├── engine/
            │   ├── SweepLine.kt     (Cross-device Unique Active Time & Overlap deduplicator)
            │   ├── Categories.kt    (13 seeded categories + 28 icon keys + soft auto-categorizer)
            │   ├── PrivacyEngine.kt (Edge DROP / MASK filter before DB write & sync)
            │   ├── RuleEngine.kt    (DailyLimit, Schedule incl. overnight, FocusSessionOnly + Snooze)
            │   ├── StatsEngine.kt   (Day/Week/Month/Year aggregators matching Rust sqrn-core)
            │   └── AppInfoCache.kt  (PackageManager official app icons + display names)
            ├── collector/
            │   ├── UsageCollector.kt        (UsageStatsManager.queryEvents() exact event parser)
            │   ├── FocusEnforcerService.kt  (Lightweight Foreground Service + active focus notification)
            │   ├── SqrnFocusTileService.kt  (Quick Settings Tile in notification shade — 1-tap instant Focus)
            │   ├── SqrnAccessibilityService.kt (Optional instant foreground detection + GLOBAL_ACTION_HOME)
            │   └── SoftNudgeOverlay.kt      (WindowManager TYPE_APPLICATION_OVERLAY 10s countdown card)
            ├── sync/
            │   ├── SyncClient.kt    (SNTP /v1/time, /v1/devices/register, /v1/sync/push, /v1/sync/pull)
            │   └── SyncWorker.kt    (WorkManager 15-min periodic sync + widget refresh)
            ├── widget/
            │   ├── Top3WidgetProvider.kt        (2×2 Top-3 + Total hours)
            │   ├── Top3WidgetConfigActivity.kt  (Native Android Widget Menu config: opacity, color, auto-contrast)
            │   ├── Top3WidgetPrefs.kt           (Per-appWidgetId SharedPreferences storage)
            │   ├── DonutWidgetProvider.kt       (Resizable Donut 2×2..4×4 synced with Settings)
            │   └── DonutBitmapRenderer.kt       (Hi-DPI Canvas renderer for obsidian jewel donut)
            └── ui/
                ├── theme/           (SqrnTheme: Dark Smoked Obsidian Jewel + Calibrated Light)
                ├── i18n/            (Live EN / RU dictionary matching Desktop)
                ├── components/      (CategoryIcons — all 28 vectors, AppIcon, DonutCanvas, WeekBars, MonthCal, YearGrid)
                ├── activity/        (ActivityScreen: Day/Week/Month/Year, device chips, collapsible Top-8 Apps)
                ├── focus/           (FocusScreen: Focus Session timer 25/45/60/90m, Active rules CRUD + edit)
                └── settings/        (SettingsScreen: 4 sections — Appearance & Devices, Categories & Colors, Privacy, Sync & Permissions)
```

---

## 3. Accurate Android Telemetry (`UsageStatsManager.queryEvents`)

Why `queryEvents()` instead of `queryUsageStats()`:
- `queryUsageStats()` returns coarse OS-rolled buckets that cannot merge with Windows segments via Sweep-Line and often overcount background/launcher time.
- **`UsageStatsManager.queryEvents(sinceUtcMs, nowUtcMs)`** delivers millisecond-accurate transitions:
  - `ACTIVITY_RESUMED` (API 29+) / `MOVE_TO_FOREGROUND` → opens active segment for `packageName`.
  - `ACTIVITY_PAUSED` / `ACTIVITY_STOPPED` / `MOVE_TO_BACKGROUND` → closes active segment.
  - `SCREEN_NON_INTERACTIVE` / `KEYGUARD_SHOWN` → immediately closes open segment (zero lock-screen leakage, matching our Windows `LockApp` fix!).
  - `SCREEN_INTERACTIVE` / `KEYGUARD_HIDDEN` → resumes tracking only when a real app enters foreground.
- System launcher / SystemUI noise (`com.sec.android.app.launcher`, `com.android.systemui`, `dev.sqrn.android` self-checks where appropriate) are normalized cleanly and never miscounted as blocking targets.
- Every closed segment passes synchronously through `PrivacyEngine` (`DROP` / `MASK`) BEFORE writing to Room SQLite or `sync_outbox`.
- **Canonical cross-device app IDs:** Known cross-platform packages normalize to the same IDs as Desktop (`com.google.android.youtube` → `google.youtube`, `org.telegram.messenger` → `telegram.desktop`, `com.tencent.mm` → `tencent.wechat`, `md.obsidian` → `md.obsidian`, `com.ichi2.anki` → `anki.desktop`, `com.android.chrome` → `google.chrome`) so cross-device totals & overlap combine seamlessly!

---

## 4. Two Distinct Home-Screen Widgets (Exact Product Contract)

### Widget 1: `2×2` Top-3 Apps + Total Hours (`Top3WidgetProvider`)
- **Configuration location:** Strictly inside **Android's Native Widget Menu** (`android:configure=".widget.Top3WidgetConfigActivity"` + `android:widgetFeatures="reconfigurable"`). **Never duplicated inside main App Settings.**
  - On One UI 8.5 (Galaxy S25 Ultra): opens automatically when placing the widget, and re-opens anytime via **Long-press widget → Settings**.
- **Per-Widget Controls (`appWidgetId`-scoped):**
  - **Background Opacity Slider (`0%` clear glass → `100%` solid)**
  - **Background Color Presets:** Obsidian (`#13151B`), Pure Pitch (`#090A0D`), Deep Slate (`#1E2438`), Pine (`#12241D`), Frost Light (`#F5F5F7`), Iris Tint (`#232042`) + custom hex input.
  - **Auto-Contrast Text Toggle:** automatically selects crisp `#F1F2F6` or `#14161D` text based on WCAG relative luminance of chosen background color + opacity.
  - **Live Wallpaper Preview** right inside the Widget Config screen.
- **Rendered Content:** Today's Unique Active Time (`6h 42m`), `Today` caption, and **Top-3 apps** with their **official Android app icons** (`PackageManager`), name, and duration. Tap opens SQRN → `Activity (Day)`.

### Widget 2: Resizable Donut Chart (`DonutWidgetProvider`)
- **Configuration location:** **Main App Settings (`Settings → Appearance & Devices` & `Categories & Colors`)** — zero separate widget config clutter.
  - Automatically reflects `widget_donut_group_by` (`By Categories` | `By Apps`), selected visible devices, and all custom category / per-app colors (synced from Windows PC too!).
- **Adaptive Resizing (`onAppWidgetOptionsChanged`):**
  - **Compact (`2×2` / `2×3`):** Centered Hi-DPI Smoked Obsidian Jewel Donut with total time inside + subtle header tag (`Categories` / `Apps`).
  - **Wide (`4×2` / `3×2`):** Left Hi-DPI Donut + right Top-4 legend with color dots, labels, and percentages/durations.
  - **Large (`4×3` / `4×4`):** Full Donut + extended Top-6 legend + device summary footer (`Galaxy S25 + ROG Strix · 40m overlap`).
- **Auto-Refresh:** Updates immediately whenever Settings/Colors change, on every sync cycle, and every 15 minutes via WorkManager / system widget alarm.

---

## 5. User-Space Focus & Blocking on Android (`Soft Nudge` & `Hard Block`)

Strictly **2 user-space modes** (matching Desktop ADR-07):
1. **`Soft Nudge`:**
   - Triggered when a guarded app comes to foreground and a rule fires (`DailyLimit`, `Schedule`, or `FocusSessionOnly`).
   - Requires `SYSTEM_ALERT_WINDOW` (*Display over other apps*).
   - Renders a sleek floating overlay card (`SoftNudgeOverlay`) with the app's **official Android icon**, circular **10-second countdown ring**, **`Close <App>`** (returns immediately to Home screen) and **`Allow 10m`** (unlocks at 0s, writes 10m snooze to `SnoozeTracker`).
2. **`Hard User-Space Block`:**
   - Immediately sends user back to Home (`AccessibilityService.GLOBAL_ACTION_HOME`, with fallback to `Intent.ACTION_MAIN / CATEGORY_HOME`) and shows a clean full-screen calm block card (*"<App> is blocked by your rule"* + *"Back to Home"*).
3. **Quick Settings Tile (Instant Focus from Notification Shade — `SqrnFocusTileService`):**
   - Native Android `TileService` (`android.permission.BIND_QUICK_SETTINGS_TILE`) with 1-click prompt via `StatusBarManager.requestAddTileService()` (API 33+) inside `Focus` / `Settings`.
   - **Tap:** instantly starts/stops Focus Session (using user's default duration, e.g. 45m), updates tile state (`STATE_ACTIVE` / `STATE_INACTIVE`) and live `tile.subtitle` (`44m left` / `Off`), and triggers immediate sync to PC.
   - **Long-press (`ACTION_QS_TILE_PREFERENCES`):** opens SQRN directly on the `Focus` tab.
4. **Graceful Permission Degradation (Android Engineer SOP Rule #4):**
   - **Level 1 (Only `Usage Access`):** Full analytics (Day/Week/Month/Year), both Widgets, Categories/Colors, Privacy Zones, and PC Sync work 100%.
   - **Level 2 (+ `Display over other apps`):** Enables `Soft Nudge` 10s floating overlay.
   - **Level 3 (+ Optional `SQRN Focus Helper` AccessibilityService):** Instant (<150ms) zero-polling detection + instant `Hard User-Space Block` home redirect. Never reads screen text, notifications, or passwords (`canRetrieveWindowContent="false"`).

### Material 3 & `impeccable` Android Ergonomics Rules
- **One-handed ergonomics (Galaxy S25 Ultra 6.9″):** primary `+ New rule` action uses a native Material 3 **Extended FAB** at bottom-right; rule editor, 28-icon category picker, and privacy rule editor use **`ModalBottomSheet`** (swipe-down + Predictive Back) instead of centered web modals.
- **Native M3 Controls:** `SingleChoiceSegmentedButtonRow`, `FilterChip`, `Switch`, `NavigationBar` (compact) / `NavigationRail` (expanded), `Snackbar` for transient feedback — all touch targets strictly **≥ 48×48dp** with **≥ 8dp** gaps, `sp` typography scaling (`font_scale 1.3` safe), and full `WindowInsets` Edge-to-Edge.
- **Activity Navigation:** Date stepper (`< Today, 1 Dec >`) + horizontal swipe between days/weeks; clean tap-to-inspect Month cells (number + heat + category strip, exact total shown below on selection so `font_scale 1.3` never clips).

---

## 6. Cross-Device Sync with Windows PC (`sqrn-sync-server`)

- Speaks the exact Phase 1 HTTP JSON contract (`crates/sqrn-sync-server`):
  - `GET /v1/time` → SNTP offset $\theta$ & uncertainty $u$ (re-anchors outbox if $|\theta| > 500\text{ ms}$).
  - `POST /v1/devices/register` → registers `Galaxy S25 Ultra` (`platform: "android"`, `os_version: "Android 16"`).
  - `POST /v1/sync/push` → pushes new Android segments + modified rules/categories/overrides/preferences.
  - `GET /v1/sync/pull` → pulls Windows (`ROG Strix`) segments and desktop config updates.
- Supports **LAN IP** (`http://192.168.x.x:47821`), **Tailscale IP** (`http://100.x.y.z:47821`), or custom HTTPS VPS URL configured right inside `Settings → Sync & Permissions`.
- Works **100% offline** when no sync server is configured (local-first).

---

## 7. Phased Implementation Order (Step-by-Step)

1. **Step A1 — Design & Architecture Approval (Current):** Review this spec + 3 rendered mobile UI/Widget sheets.
2. **Step A2 — Gradle Scaffolding + Core Engine & Room DB:** Project setup (`apps/android`), Room entities/DAOs, `SweepLine`, `Categories`, `PrivacyEngine`, `RuleEngine`, `StatsEngine` + JUnit unit tests (including Canonical Scenario `150m unique / 40m overlap`).
3. **Step A3 — Android Collector + Sync Client:** `UsageCollector` (`queryEvents`), `AppInfoCache`, `SyncClient` + `SyncWorker`, `SqrnRepository`.
4. **Step A4 — Compose UI (All 3 Tabs + Dark/Light + EN/RU):** `ActivityScreen` (Day/Week/Month/Year + collapsible Top-8), `FocusScreen` (Session timer + CRUD/Edit rules), `SettingsScreen` (Appearance, Categories+28 icons, Privacy, Sync & Permissions).
5. **Step A5 — Focus Enforcer + Both Home-Screen Widgets:** `SoftNudgeOverlay`, `SqrnAccessibilityService`, `Top3WidgetProvider` + `Top3WidgetConfigActivity`, `DonutWidgetProvider` + `DonutBitmapRenderer`.
6. **Step A6 — APK Build & Verification:** Build signed debug/release `.apk` via Gradle, verify zero lint/runtime crashes, and optionally install directly onto Galaxy S25 Ultra via ADB (`adb install`) if connected!
