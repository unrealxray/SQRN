# SQRN — Screen Quality & Routine Navigator

Local-first cross-device time intelligence, behaviour analytics, and adaptive digital wellbeing system.

## Core Pillars

1. **Unified Time Intelligence** — mathematically accurate cross-device interval union (`Sweep-Line O(N log N)`) separating `Device Time` from `Unique Active Time` and surfacing concurrent activity (`YouTube (Android) + IntelliJ IDEA (Windows)`), presented through calm Day (Donut), Week (Stacked Capsules), Month (Calendar), and Year (GitHub Grid) views with instant multi-device filters.
2. **Behaviour Intelligence** — context switching, deep-work sessions, recurring routines, and a deterministic **Data Confidence Engine**.
3. **Adaptive Digital Wellbeing** — local-first focus rules strictly in user-space (`Soft Nudge` 10s delay overlay & `Hard User-Space Block` instant window close; kernel/driver blocking permanently excluded), synchronized across devices.
4. **Personal API & Offline MCP Server** — loopback HTTP API (`127.0.0.1:47820`) and `stdio` MCP server exposing privacy-filtered insights directly to AI agents.

## Architecture & Design

- Complete engineering specification: [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md)
- Approved UI v2.1 design mockups, renders & icon (`Obsidian Prism`): [`design/`](design/)

## Workspace Layout

- `crates/sqrn-core` — shared Rust engine (SQLite WAL, 12 categories + soft auto-categorizer, Sweep-Line & Day/Week/Month/Year stats, AFK, Confidence, Edge Privacy Zones, Rule Engine, Clock Skew)
- `crates/sqrn-collector-win` — Windows native watcher, `.exe` icon extractor & user-space blocker (`windows-rs`)
- `crates/sqrn-sync-client` — local outbox delta-sync + SNTP clock skew estimator
- `crates/sqrn-sync-server` — Axum sync server with pluggable `SyncStore` (`SQLite` personal-first → `Postgres` production)
- `crates/sqrn-api` — local Personal REST API (`127.0.0.1:47820`)
- `crates/sqrn-mcp` — offline-capable `stdio` MCP server
- `apps/desktop` — Tauri v2 desktop app (React + TypeScript + Tailwind; Dark/Light, EN/RU, Windows 11 System Tray; Windows Phase 1, macOS Phase 2)
- `mobile/` — Phase 2/3 native apps (`Android Kotlin/Compose + Home Screen Widgets`, `iOS SwiftUI`) consuming `sqrn-core` via UniFFI
