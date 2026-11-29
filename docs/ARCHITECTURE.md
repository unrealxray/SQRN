# SQRN — System Architecture & Engineering Contract

> **Status:** Approved v2.0 (Phase 1 — Windows MVP + Shared Rust Core + Axum Sync Server + Local Personal API & Offline MCP + Tauri v2 Desktop UI)
> **Owners:** Meret (Product, Architecture, Windows, Orchestration) & Vepa (macOS, iOS, QA/Review)
> **Repository:** `unrealxray/SQRN` (private)

---

## 1. Architectural Decision Record (ADR Summary)

| ID | Decision | Rationale |
|---|---|---|
| **ADR-01** | **Shared Core in Rust (`sqrn-core`) + SQLite WAL** | Single source of truth for Sweep-Line interval algebra, AFK state machine, Data Confidence, Edge Privacy Zones, clock skew, categorization, and local focus rules across Windows, macOS, Android, iOS (via UniFFI), and Sync Server. Eliminates 4× logic divergence. |
| **ADR-02** | **Desktop UI via Tauri v2 (React + TypeScript + Vite + Tailwind)** | ~35 MB RAM using native WebView (WebView2 on Windows, WKWebView on macOS). Single desktop codebase shared between Windows (Phase 1) and macOS (Phase 2). Direct in-process IPC to Rust `sqrn-core` + System Tray popover. |
| **ADR-03** | **Thin Platform Collectors + Native App Icon Extraction** | OS-specific hooks live only in native platform crates/apps (`windows-rs` on Windows, `NSWorkspace`/`CGEventSource` on macOS, `UsageStatsManager.queryEvents()` on Android, `FamilyControls`/`ManagedSettings` on iOS). Collectors extract official app icons natively (`SHGetFileInfoW`/`ExtractIconExW` on Windows, `PackageManager` on Android) into a local icon cache. |
| **ADR-04** | **Local-First Append-Only Telemetry + Idempotent Delta-Sync** | Every device records and computes stats 100% offline. Telemetry uses immutable `UUIDv7` segments with `(device_id, seq_no)` monotonic cursors → conflict-free idempotent upserts. Categories, app overrides, preferences, and rules use LWW versioned snapshots with tombstones. |
| **ADR-05** | **Pluggable `SyncStore` in Axum Sync Server** | Phase 1 runs as a single self-hosted binary/Docker container on `SqliteSyncStore`. Scaling to multi-tenant production swaps the backend adapter to `PostgresSyncStore` + JWT/OAuth without changing client code or wire protocol. |
| **ADR-06** | **Edge Privacy Zones (`DROP` / `MASK`) Before Disk & Sync** | Privacy filters run inside `sqrn-core` *before* SQLite insert and *before* sync outbox enqueue. Neither Sync Server, Personal API, nor MCP Server ever sees dropped or unmasked metadata. |
| **ADR-07** | **Strict User-Space Blocking Only (Kernel/Driver Block Permanently Excluded)** | Only two toggleable per-rule enforcement modes exist: **`Soft Nudge`** (10s mindful delay overlay + 10m snooze) and **`Hard User-Space Block`** (instant window minimize/close in user-space, standard toggle). Kernel drivers / tamper-resistant services are permanently excluded — zero EV-signing costs, zero Defender false positives, zero anti-cheat conflicts. |
| **ADR-08** | **UI Design System v2.1 (No Primary Timeline · Smoked Obsidian Jewel · EN/RU)** | Calm 3-tab desktop UI (`Activity`, `Focus`, `Settings`), Dark (`#0C0D11 / #13151B` + translucent jewel-gradient charts) and Light (`#F5F5F7 / #FFFFFF`) themes, EN/RU switcher from Day 1, approved icon **«Obsidian Prism»** (`design/icon_approved.jpg`), and Sweep-Line-accurate Day (Donut) / Week (Stacked Capsules default + Total only toggle) / Month (Calendar) / Year (GitHub Grid) views with multi-device filter chips. |

---

## 2. High-Level Topology

```text
+--------------------+   +--------------------+   +--------------------+   +--------------------+
| Windows Collector  |   | macOS Collector    |   | Android Collector  |   | iOS Collector      |
| (Phase 1 · Rust)   |   | (Phase 2 · Swift)  |   | (Phase 2 · Kotlin) |   | (Phase 3 · Swift)  |
+---------+----------+   +---------+----------+   +---------+----------+   +---------+----------+
          |                        |                        | (UniFFI)               | (UniFFI)
          +------------------------+------------------------+------------------------+
                                   | Raw OS Signals, Native Icons & Block Commands
                                   v
                 +---------------------------------------------------+
                 |                sqrn-core (Rust)                   |
                 |  - Edge Privacy Filter (DROP / MASK)              |
                 |  - Soft Auto-Categorizer + Manual App Overrides   |
                 |  - Multi-Signal AFK State Machine + Retro-Trim    |
                 |  - Monotonic + SNTP Clock Skew Normalizer         |
                 |  - Sweep-Line Interval & Stats Engine O(N log N)  |
                 |  - Data Confidence Engine (0.0..1.0 + bitflags)   |
                 |  - Local Rule Evaluator (Soft Nudge / Hard Block) |
                 |  - Local SQLite WAL Store + Sync Outbox           |
                 +------+------------------+------------------+------+
                        |                  |                  |
                        v                  v                  v
              +-----------------+  +---------------+  +-----------------------+
              | Tauri v2 UI     |  | Local API &   |  | sqrn-sync-server      |
              | React + TS      |  | stdio MCP     |  | Axum HTTP + WS        |
              | EN/RU + Tray    |  | 127.0.0.1     |  | SyncStore (SQLite ->  |
              +-----------------+  | Works Offline |  | Postgres in prod)     |
                                   +---------------+  +-----------------------+
```

---

## 3. Monorepo & Cargo Workspace Structure

```text
SQRN/
├── Cargo.toml                       # Cargo workspace root
├── rust-toolchain.toml              # Pinned stable Rust version (1.100.0)
├── docs/
│   └── ARCHITECTURE.md              # This specification
├── design/                          # Approved v2.1 design mockups, renders & icon_approved.jpg
├── crates/
│   ├── sqrn-core/                   # Platform-independent engine + SQLite WAL + property tests
│   │   └── src/
│   │       ├── types.rs             # UtcMs, MonotonicMs, DeviceId, SegmentId, ConfidenceFlags
│   │       ├── storage/             # SQLite WAL migrations, repository, outbox
│   │       ├── categories.rs        # 12 default categories + soft auto-categorization dictionary
│   │       ├── privacy.rs           # Edge Privacy Zones (DROP / MASK + incognito detection)
│   │       ├── afk.rs               # Multi-signal AFK state machine & retroactive trim
│   │       ├── clock.rs             # SNTP 4-timestamp offset estimator & outbox re-anchoring
│   │       ├── confidence.rs        # Deterministic Data Confidence Engine
│   │       ├── timeline.rs          # Sweep-Line Unified Cross-Device Interval Engine & Mirror dedup
│   │       ├── stats.rs             # Day / Week / Month / Year aggregators (device filter + category|app)
│   │       ├── behaviour.rs         # Context switch rate, deep-work blocks, routine patterns
│   │       └── rules.rs             # Adaptive Digital Wellbeing local rule evaluator (Soft/Hard)
│   ├── sqrn-collector-win/          # Windows daemon (Win32 hooks, audio peak, WTS, icon extractor, Soft/Hard blocker)
│   ├── sqrn-sync-client/            # HTTP/WS delta sync + Windows wake-up trigger
│   ├── sqrn-sync-server/            # Axum server + SyncStore trait (SqliteSyncStore)
│   ├── sqrn-api/                    # Local Personal REST API (127.0.0.1:47820)
│   └── sqrn-mcp/                    # Offline-first stdio MCP server for AI agents
├── apps/
│   └── desktop/                     # Tauri v2 shell + React/TS/Tailwind v2.1 UI (EN/RU, Dark/Light, Tray)
└── mobile/                          # Reserved for Phase 2/3 (Android Kotlin/Compose + Widgets, iOS SwiftUI)
```

---

## 4. Core Data Model & Time Invariants

### 4.1 Strict Time & Identity Invariants
1. **Durations NEVER use wall-clock subtraction.** Every collector emits a monotonic tick (`MonotonicMs`, from `QueryPerformanceCounter` on Windows, `mach_continuous_time` on Apple, `SystemClock.elapsedRealtime` on Android) alongside a `boot_id`. Duration is always `end_mono_ms - start_mono_ms`.
2. **Storage uses half-open UTC intervals `[start_utc_ms, end_utc_ms)`** (`end_utc_ms > start_utc_ms`) plus `iana_tz` (e.g., `"Asia/Shanghai"`) and `tz_offset_min` (e.g., `480`). DST transitions never distort elapsed durations or create negative intervals; local day grouping (`YYYY-MM-DD`) projects UTC intervals through the stored `iana_tz`.
3. **Every segment keeps raw AND corrected timestamps:**
   - `raw_start_utc_ms`, `raw_end_utc_ms` — device wall clock at capture time.
   - `clock_offset_ms`, `offset_uncertainty_ms` — estimated skew (`server_utc - device_wall`) at sync/capture.
   - `start_utc_ms = raw_start_utc_ms + clock_offset_ms`, `end_utc_ms = raw_end_utc_ms + clock_offset_ms`.

### 4.2 Local SQLite WAL Schema (Core Tables)

```sql
PRAGMA journal_mode = WAL;
PRAGMA synchronous = NORMAL;
PRAGMA foreign_keys = ON;

CREATE TABLE devices (
    device_id        TEXT PRIMARY KEY,          -- UUIDv4
    name             TEXT NOT NULL,             -- e.g. "ROG Strix G533ZM"
    platform         TEXT NOT NULL,             -- 'windows' | 'macos' | 'android' | 'ios'
    os_version       TEXT NOT NULL,
    app_version      TEXT NOT NULL,
    visible_in_stats INTEGER NOT NULL DEFAULT 1,-- Default visibility in Activity & Widgets
    last_seen_utc    INTEGER NOT NULL,
    clock_offset_ms  INTEGER NOT NULL DEFAULT 0,
    clock_uncert_ms  INTEGER NOT NULL DEFAULT 5000,
    created_utc      INTEGER NOT NULL
);

CREATE TABLE categories (
    category_id     TEXT PRIMARY KEY,           -- 'dev','study','work','comm','social','ent','games','read','browse','faith','create','util','uncategorized' or UUID
    name            TEXT NOT NULL,
    icon_key        TEXT NOT NULL,              -- Semantic vector icon key
    color_dark      TEXT NOT NULL,              -- Hex for Smoked Obsidian Jewel dark theme
    color_light     TEXT NOT NULL,              -- Hex for WCAG AA light theme
    sort_order      INTEGER NOT NULL DEFAULT 0,
    is_system       INTEGER NOT NULL DEFAULT 0,
    version         INTEGER NOT NULL DEFAULT 1,
    deleted         INTEGER NOT NULL DEFAULT 0,
    updated_utc_ms  INTEGER NOT NULL
);

CREATE TABLE app_overrides (
    app_id          TEXT PRIMARY KEY,           -- Canonical normalized ID (e.g. 'jetbrains.intellij', 'md.obsidian')
    category_id     TEXT NOT NULL REFERENCES categories(category_id),
    custom_color    TEXT,                       -- Nullable hex; NULL inherits category color
    display_name    TEXT,                       -- Optional user-friendly override
    icon_cache_path TEXT,                       -- Local PNG extracted from OS executable/APK (never synced as binary blob)
    is_manual       INTEGER NOT NULL DEFAULT 0, -- 1 = user explicitly assigned; 0 = soft dictionary suggestion
    version         INTEGER NOT NULL DEFAULT 1,
    updated_utc_ms  INTEGER NOT NULL
);

CREATE TABLE ui_preferences (
    key             TEXT PRIMARY KEY,           -- 'theme','language','day_group_by','week_mode','widget_donut_group_by'
    value           TEXT NOT NULL,
    version         INTEGER NOT NULL DEFAULT 1,
    updated_utc_ms  INTEGER NOT NULL
);

CREATE TABLE activity_segments (
    segment_id        TEXT PRIMARY KEY,         -- UUIDv7 (time-ordered)
    device_id         TEXT NOT NULL REFERENCES devices(device_id),
    seq_no            INTEGER NOT NULL,         -- Monotonic per-device sequence number
    boot_id           TEXT NOT NULL,
    raw_start_utc_ms  INTEGER NOT NULL,
    raw_end_utc_ms    INTEGER NOT NULL,
    start_utc_ms      INTEGER NOT NULL,         -- Skew-corrected UTC ms
    end_utc_ms        INTEGER NOT NULL,         -- Skew-corrected UTC ms
    duration_ms       INTEGER NOT NULL,         -- From monotonic clock (> 0)
    iana_tz           TEXT NOT NULL,
    tz_offset_min     INTEGER NOT NULL,
    activity_state    TEXT NOT NULL,            -- 'active' | 'passive_media' | 'afk'
    app_id            TEXT NOT NULL,            -- Normalized canonical ID (e.g. 'md.obsidian', 'sqrn.private')
    app_name          TEXT NOT NULL,            -- Display name (e.g. 'Obsidian', 'Private Session')
    window_title      TEXT,                     -- Nullable; NULL when masked
    category          TEXT NOT NULL DEFAULT 'uncategorized',
    privacy_mode      TEXT NOT NULL DEFAULT 'visible', -- 'visible' | 'masked'
    confidence_score  REAL NOT NULL,            -- 0.0..1.0
    confidence_flags  INTEGER NOT NULL,         -- Bitmask
    source_kind       TEXT NOT NULL,            -- 'win32_hook' | 'android_usage_events' | 'macos_workspace' | 'ios_coarse'
    is_mirror_hint    INTEGER NOT NULL DEFAULT 0,
    updated_utc_ms    INTEGER NOT NULL,
    UNIQUE(device_id, seq_no)
);

CREATE INDEX idx_segments_time ON activity_segments(start_utc_ms, end_utc_ms);
CREATE INDEX idx_segments_device_seq ON activity_segments(device_id, seq_no);

CREATE TABLE sync_outbox (
    outbox_id       INTEGER PRIMARY KEY AUTOINCREMENT,
    entity_type     TEXT NOT NULL,              -- 'segment' | 'privacy_rule' | 'focus_rule' | 'device' | 'category' | 'app_override' | 'ui_preference'
    entity_id       TEXT NOT NULL,
    payload_json    TEXT NOT NULL,
    created_utc_ms  INTEGER NOT NULL,
    attempts        INTEGER NOT NULL DEFAULT 0,
    next_retry_utc  INTEGER NOT NULL DEFAULT 0
);

CREATE TABLE sync_state (
    key             TEXT PRIMARY KEY,           -- 'pull_cursor', 'last_sync_utc', 'server_url', 'tracking_paused'
    value           TEXT NOT NULL
);

CREATE TABLE privacy_rules (
    rule_id         TEXT PRIMARY KEY,
    name            TEXT NOT NULL,
    mode            TEXT NOT NULL,              -- 'drop' | 'mask'
    match_app_glob  TEXT,                       -- e.g. 'telegram*', '*bank*'
    match_title_rx  TEXT,                       -- Optional regex on window title
    schedule_json   TEXT,                       -- Optional recurring quiet-time schedule
    enabled         INTEGER NOT NULL DEFAULT 1,
    version         INTEGER NOT NULL DEFAULT 1,
    deleted         INTEGER NOT NULL DEFAULT 0,
    updated_utc_ms  INTEGER NOT NULL
);

CREATE TABLE focus_rules (
    rule_id          TEXT PRIMARY KEY,
    name             TEXT NOT NULL,
    enforcement      TEXT NOT NULL,             -- Strictly 'soft_nudge' | 'hard_block' (user-space only)
    target_kind      TEXT NOT NULL DEFAULT 'app', -- 'app' | 'category'
    target_apps_json TEXT NOT NULL,             -- JSON array of app_id globs or category_ids
    condition_json   TEXT NOT NULL,             -- Daily limit (cross-device), schedule, or focus_only
    nudge_delay_sec  INTEGER NOT NULL DEFAULT 10,
    snooze_min       INTEGER NOT NULL DEFAULT 10,
    enabled          INTEGER NOT NULL DEFAULT 1,
    version          INTEGER NOT NULL DEFAULT 1,
    deleted          INTEGER NOT NULL DEFAULT 0,
    updated_utc_ms   INTEGER NOT NULL
);
```

### 4.3 Default Seeded Categories (12 + Uncategorized)
Soft auto-categorization maps known apps (`idea64.exe` → `dev`, `obsidian.exe` → `study`, `steam.exe` → `games`, `telegram.exe` → `comm`, etc.) with `is_manual = 0`. Any manual reassignment sets `is_manual = 1` and overrides all future and historical stats views cleanly via join against `app_overrides`.

| ID | Category | Dark Hex | Light Hex | Icon Key |
|---|---|---|---|---|
| `dev` | Development | `#5E8BFF` | `#3B6EF5` | `cat_dev` |
| `study` | Study | `#34D399` | `#10A372` | `cat_study` |
| `work` | Work | `#22D3EE` | `#0891B2` | `cat_work` |
| `comm` | Communication | `#F5B041` | `#D98218` | `cat_comm` |
| `social` | Social | `#F46A85` | `#E13B60` | `cat_social` |
| `ent` | Entertainment | `#A78BFA` | `#7C58EB` | `cat_ent` |
| `games` | Games | `#FB7D5B` | `#EA5838` | `cat_games` |
| `read` | Reading | `#D9BE8A` | `#9F7F40` | `cat_read` |
| `browse` | Browsing | `#56B4E9` | `#1D8CC8` | `cat_browse` |
| `faith` | Faith | `#E9C85B` | `#B58D14` | `cat_faith` |
| `create` | Creativity | `#E273D9` | `#C03CB5` | `cat_create` |
| `util` | Utilities | `#7E869A` | `#606778` | `cat_util` |
| `uncategorized` | Uncategorized | `#4B5060` | `#949BAD` | `cat_none` |

---

## 5. Core Algorithms

### 5.1 Sweep-Line Unified Cross-Device Engine (`O(N log N)`)

Input: all non-AFK segments overlapping requested range `[query_start, query_end)` filtered by selected `device_ids`, clipped to query bounds.

1. For each segment $s$, emit two endpoints: `(s.start_utc_ms, +1, s)` and `(s.end_utc_ms, -1, s)`.
2. Sort endpoints by `(timestamp ASC, kind ASC)` so closures (`-1`) process before openings (`+1`) at identical timestamps — preventing zero-length phantom overlaps on clean switches (`10:00 Obsidian → 10:00 Steam`).
3. Sweep through distinct timestamps $t_0 < t_1 < \dots < t_m$:
   - Apply all events at $t_i$ to active set $S$.
   - If $S \neq \emptyset$ and $t_{i+1} > t_i$, emit a `UnifiedSlice` over $[t_i, t_{i+1})$ containing all active entries in $S$ (deduplicated per device; if a device reports mirror hint e.g. `scrcpy` while Android is active, mark slice `MirrorDuplicate` rather than `Multitasking`).
4. Merge adjacent `UnifiedSlice`s having identical `(device_id, app_id, privacy_mode)` key sets.
5. Aggregate metrics in a single linear pass over emitted slices:
   - `unique_active_ms` = $\sum_{|S| \ge 1} (t_{i+1} - t_i)$
   - `device_time_ms[d]` = $\sum_{d \in S} (t_{i+1} - t_i)$
   - `overlap_ms` = $\sum_{|S| \ge 2} (t_{i+1} - t_i)$
   - Concurrent label for $|S| \ge 2$: e.g. `40m — IntelliJ IDEA (Windows) + YouTube (Android)`.
6. **Stats Aggregators (`stats.rs`)** project Sweep-Line results cleanly into:
   - **Day:** `unique_active_ms`, `device_time_ms`, `overlap_ms`, delta vs 14-day average, donut slices (`group_by = category | app` with resolved custom colors), sorted app list with device icons.
   - **Week:** 7 daily buckets (Mon–Sun), per-day category breakdown (capsule stacks) + totals + 7-day average + delta vs previous week.
   - **Month:** calendar day cells (total ms, heat tier 0..4, proportional category strip) + heaviest/lightest day + category breakdown.
   - **Year:** 365/366-day GitHub contribution grid (heat tier 0..4) + 12 monthly category stacks + annual totals/averages.

#### Mandatory Reference Acceptance Test (Canonical Scenario)
- `09:00–10:00` Windows `Obsidian` (60m)
- `10:00–10:30` Windows `Steam` (30m)
- `10:30–11:30` Android `YouTube` (60m total: 20m solo + 40m concurrent)
- `10:50–11:30` Windows `IntelliJ IDEA` (40m concurrent)

Expected Sweep-Line output:
- Slice 1: `09:00–10:00` (`60m`) — `[Obsidian (Windows)]`
- Slice 2: `10:00–10:30` (`30m`) — `[Steam (Windows)]`
- Slice 3: `10:30–10:50` (`20m`) — `[YouTube (Android)]`
- Slice 4: `10:50–11:30` (`40m`) — `[IntelliJ IDEA (Windows) + YouTube (Android)]` (`Multitasking`)
- Totals: **`Unique Active Time = 2h 30m (150m)`**, `Device Windows = 2h 10m (130m)`, `Device Android = 1h 00m (60m)`, `Overlap = 40m`.

### 5.2 Multi-Signal AFK State Machine (with Retroactive Trimming)

States: `ACTIVE` → `PASSIVE_MEDIA` → `AFK_IDLE` / `AFK_LOCKED`.

- **Immediate `AFK_LOCKED`:** OS session lock (`WTS_SESSION_LOCK`), screen off, sleep/hibernate (`PBT_APMSUSPEND`). Immediate cut at exact event timestamp.
- **`ACTIVE` → `PASSIVE_MEDIA`:** When input idle (`GetLastInputInfo`) exceeds `idle_threshold` (default **180s**), check active media signal (Windows `IAudioSessionManager2` peak > `0.005` on foreground/browser/player process, or fullscreen media heuristic).
  - If media active: transition to `PASSIVE_MEDIA` up to `passive_media_cap` (default **30m** without input, configurable), applying gradual confidence decay.
  - If no media active: transition to `AFK_IDLE` and **retroactively trim** the closing `ACTIVE` segment end back to `last_input_mono_ms`.
- **Resume:** Any keyboard/mouse input or session unlock immediately opens a new `ACTIVE` segment.

### 5.3 Data Confidence Engine

Every segment and unified slice computes a deterministic `confidence_score ∈ [0.0, 1.0]` plus explicit explanation bitflags:

| Signal / Condition | Flag | Score Impact |
|---|---|---|
| Direct input + foreground hook (`Win32` / `NSWorkspace`) | `DIRECT_INPUT` | Base `1.00` |
| Android `UsageStatsManager.queryEvents` + screen on | `OS_USAGE_EVENTS` | Base `0.95` |
| Passive media playback without input (0–15m / 15–30m) | `PASSIVE_MEDIA` | `0.85` → `0.65` |
| Clock skew verified via SNTP (`uncertainty < 250ms`) | `CLOCK_VERIFIED` | `0.00` |
| Offline clock drift unverified (`uncertainty >= 2000ms`) | `CLOCK_UNVERIFIED` | `-0.12` |
| Daemon recovered gap after crash/OS kill | `GAP_RECOVERED` | `-0.20` |
| Coarse iOS `DeviceActivity` threshold estimate | `COARSE_IOS` | Base `0.60` |
| Privacy Zone `MASK` applied | `PRIVACY_MASKED` | `0.00` (time valid; metadata hidden) |

### 5.4 Clock Skew Correction (SNTP-Style)

On every sync handshake, client sends `t1`; server records `t2` (recv) and `t3` (send); client records `t4` (recv):
- Round-trip delay: $\delta = (t_4 - t_1) - (t_3 - t_2)$
- Estimated offset: $\theta = \frac{(t_2 - t_1) + (t_3 - t_4)}{2}$
- Uncertainty bound: $u = \max(50\text{ ms}, \delta / 2)$

Maintain a rolling median over the last 5 samples. If $|\theta| > 500\text{ ms}$, unconfirmed segments in `sync_outbox` from the current `boot_id` are re-anchored (`start_utc_ms = raw_start_utc_ms + theta`) before push.

### 5.5 Edge Privacy Zones

Evaluated synchronously in `sqrn-core` upon receiving raw OS collector signals:
- **`DROP`:** Signal is dropped in RAM. Zero writes to SQLite, zero outbox entries, zero traces. Also auto-triggered for browser Incognito/InPrivate titles when enabled.
- **`MASK`:** Segment is stored with `app_id = "sqrn.private"` (or app kept with `window_title = NULL` for title-only mask), `app_name = "Private Session"`, `privacy_mode = "masked"`. `Unique Active Time` remains accurate while sensitive metadata never touches SQLite, Sync Server, Personal API, or MCP.

---

## 6. Sync Protocol & Scaling Path

### Wire Endpoints (`sqrn-sync-server`, Axum)
- `GET /v1/health` — liveness & schema version
- `GET /v1/time` — SNTP-style server timestamps (`t2`, `t3`)
- `POST /v1/devices/register` — register/update device metadata
- `POST /v1/sync/push` — idempotent batch upload of `activity_segments` + versioned `privacy_rules` / `focus_rules` / `categories` / `app_overrides` / `ui_preferences` (auth via `Authorization: Bearer <token>`)
- `GET /v1/sync/pull?since_cursor=<u64>&exclude_device=<uuid>&limit=500` — incremental delta pull of other devices' segments & updated configuration entities
- `WS /v1/sync/stream` — lightweight wakeup signal (`{"type":"delta_available","cursor":...}`) so an open PC receives phone updates in <300 ms

### Fast Sync on PC Wake
`sqrn-sync-client` subscribes to Windows `PBT_APMRESUMEAUTOMATIC` and network-online events → runs `GET /v1/time` → flushes `sync_outbox` (`POST /v1/sync/push`) → pulls remote deltas (`GET /v1/sync/pull`) → notifies Tauri UI to refresh immediately.

### Personal-First → Production Scale
`sqrn-sync-server` depends strictly on an async trait `SyncStore`:
- **Phase 1 (Personal-First):** `SqliteSyncStore` (single binary or single Docker container, zero external DB maintenance, runs on any VPS or home box via Tailscale).
- **Production / SaaS Backlog:** Implement `PostgresSyncStore` + JWT/OAuth2 user isolation behind Caddy/Cloudflare. Clients and wire protocol stay **100% unchanged**.

---

## 7. Local Personal API & Offline MCP Server

### Local Personal API (`http://127.0.0.1:47820`, `sqrn-api`)
Always available locally (even 100% offline), bound strictly to loopback, optional bearer token:
- `GET /api/v1/status` — daemon state, current activity, sync status, clock offset, pause state
- `GET /api/v1/stats/day?date=YYYY-MM-DD&devices=...&group_by=category|app&tz=<iana>`
- `GET /api/v1/stats/week?week_start=YYYY-MM-DD&devices=...&tz=<iana>`
- `GET /api/v1/stats/month?year=YYYY&month=MM&devices=...&tz=<iana>`
- `GET /api/v1/stats/year?year=YYYY&devices=...&tz=<iana>`
- `GET /api/v1/timeline?from=<iso>&to=<iso>&tz=<iana>` — raw Sweep-Line slices for power queries
- `GET /api/v1/summary?from=<iso>&to=<iso>&tz=<iana>` — Device Time vs Unique Active Time, overlap, top apps, context switches
- `GET /api/v1/confidence?from=<iso>&to=<iso>` — Data Confidence score + flagged anomalies
- `GET /api/v1/patterns?days=14` — peak focus hours, habitual app sequences, distraction triggers
- `GET/PUT /api/v1/categories`, `GET/PUT /api/v1/apps/overrides`, `GET/PUT /api/v1/preferences`, `GET/PATCH /api/v1/devices`
- `GET /api/v1/apps/icon/:app_id` — cached PNG official app icon
- `GET/POST/PATCH/DELETE /api/v1/rules/privacy` & `/api/v1/rules/focus`
- `POST /api/v1/focus/start` / `POST /api/v1/focus/stop` / `POST /api/v1/tracking/pause`

### Local `stdio` MCP Server (`sqrn-mcp`)
Reads directly from local `sqrn-core` SQLite WAL, works **completely offline**, strictly respects Privacy Zones:
- `sqrn_get_stats(period: "day"|"week"|"month"|"year", date?, devices?, group_by?, tz?)`
- `sqrn_get_summary(range, tz?)`
- `sqrn_get_patterns(days?)`
- `sqrn_get_confidence_report(range)`
- `sqrn_list_devices()`
- `sqrn_manage_focus(action: "status"|"start"|"stop", duration_min?, profile?)`

---

## 8. Phased Delivery Plan & Subagent Orchestration

### Phase 1 — Windows MVP + Multi-Device Ready Core (Current Target)
1. **Wave 1 (Foundation):** Cargo workspace + `sqrn-core` (SQLite WAL, 12 categories + soft auto-categorizer, Sweep-Line engine, Day/Week/Month/Year stats aggregators, AFK state machine, Confidence Engine, Clock Skew, Edge Privacy Zones, Rule Engine) + full unit & `proptest` suite including Canonical Scenario test.
2. **Wave 2 (Parallel Verticals):**
   - `sqrn-collector-win` (Win32 foreground hook, idle, `IAudioSessionManager2`, WTS lock/resume, native `.exe` icon extractor, user-space Soft Nudge / Hard Block)
   - `sqrn-sync-server` + `sqrn-sync-client` (Axum + `SqliteSyncStore` + SNTP + 2-device delta-sync integration test)
   - `sqrn-api` + `sqrn-mcp` (loopback REST API + `stdio` MCP server)
3. **Wave 3 (Desktop App & QA):** Tauri v2 Desktop App (`apps/desktop`) implementing approved v2.1 design (Dark/Light, EN/RU, 3 tabs, Activity Day/Week/Month/Year, Focus Soft/Hard, Settings 4 sub-tabs, Windows 11 System Tray popover, approved Obsidian Prism icon) + end-to-end Playwright visual QA.

### Phase 2 — Android (with Widgets) & macOS Expansion
- **Android (Kotlin + Jetpack Compose + Glance + UniFFI):**
  - `UsageStatsManager.queryEvents()` + official app icons (`PackageManager`) + `sqrn-core` via UniFFI.
  - **Widget 1 (`2×2` Top-3 + Total Hours):** configured in Android's native **Widget Configuration Menu** (opacity slider `0–100%`, background color/tint, auto-contrast — stored locally per `appWidgetId` in Glance `DataStore`).
  - **Widget 2 (Resizable Donut Chart):** syncs `By Categories` / `By Apps` and custom category/app colors from Settings.
- **macOS (Vepa + shared Tauri v2 UI):** thin Swift/Rust collector (`NSWorkspace` + `CGEventSource`) feeding `sqrn-core`, reusing `apps/desktop`.

### Phase 3 / Backlog
- **iOS:** SwiftUI + `FamilyControls` / `ManagedSettings` + UniFFI (once Apple Developer Account is active; coarse timeline confidence flags already supported in `sqrn-core`).
- Browser Extension (Chrome/Edge/Firefox) for domain/URL tracking & duplicate-video detection.
- Direct LAN/Tailscale P2P sync (mDNS).
- Multi-tenant SaaS (`PostgresSyncStore`, OAuth/JWT, E2EE).
