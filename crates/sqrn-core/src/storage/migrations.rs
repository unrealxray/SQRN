use rusqlite::Connection;

use crate::categories::default_categories;
use crate::types::{now_utc_ms, SqrnError};

const SCHEMA_V1: &str = r#"
PRAGMA journal_mode = WAL;
PRAGMA synchronous = NORMAL;
PRAGMA foreign_keys = ON;

CREATE TABLE IF NOT EXISTS devices (
    device_id        TEXT PRIMARY KEY,
    name             TEXT NOT NULL,
    platform         TEXT NOT NULL,
    os_version       TEXT NOT NULL,
    app_version      TEXT NOT NULL,
    visible_in_stats INTEGER NOT NULL DEFAULT 1,
    last_seen_utc    INTEGER NOT NULL,
    clock_offset_ms  INTEGER NOT NULL DEFAULT 0,
    clock_uncert_ms  INTEGER NOT NULL DEFAULT 5000,
    created_utc      INTEGER NOT NULL
);

CREATE TABLE IF NOT EXISTS categories (
    category_id     TEXT PRIMARY KEY,
    name            TEXT NOT NULL,
    icon_key        TEXT NOT NULL,
    color_dark      TEXT NOT NULL,
    color_light     TEXT NOT NULL,
    sort_order      INTEGER NOT NULL DEFAULT 0,
    is_system       INTEGER NOT NULL DEFAULT 0,
    version         INTEGER NOT NULL DEFAULT 1,
    deleted         INTEGER NOT NULL DEFAULT 0,
    updated_utc_ms  INTEGER NOT NULL
);

CREATE TABLE IF NOT EXISTS app_overrides (
    app_id          TEXT PRIMARY KEY,
    category_id     TEXT NOT NULL REFERENCES categories(category_id),
    custom_color    TEXT,
    display_name    TEXT,
    icon_cache_path TEXT,
    is_manual       INTEGER NOT NULL DEFAULT 0,
    version         INTEGER NOT NULL DEFAULT 1,
    updated_utc_ms  INTEGER NOT NULL
);

CREATE TABLE IF NOT EXISTS ui_preferences (
    key             TEXT PRIMARY KEY,
    value           TEXT NOT NULL,
    version         INTEGER NOT NULL DEFAULT 1,
    updated_utc_ms  INTEGER NOT NULL
);

CREATE TABLE IF NOT EXISTS activity_segments (
    segment_id        TEXT PRIMARY KEY,
    device_id         TEXT NOT NULL REFERENCES devices(device_id),
    seq_no            INTEGER NOT NULL,
    boot_id           TEXT NOT NULL,
    raw_start_utc_ms  INTEGER NOT NULL,
    raw_end_utc_ms    INTEGER NOT NULL,
    start_utc_ms      INTEGER NOT NULL,
    end_utc_ms        INTEGER NOT NULL,
    duration_ms       INTEGER NOT NULL,
    iana_tz           TEXT NOT NULL,
    tz_offset_min     INTEGER NOT NULL,
    activity_state    TEXT NOT NULL,
    app_id            TEXT NOT NULL,
    app_name          TEXT NOT NULL,
    window_title      TEXT,
    category          TEXT NOT NULL DEFAULT 'uncategorized',
    privacy_mode      TEXT NOT NULL DEFAULT 'visible',
    confidence_score  REAL NOT NULL,
    confidence_flags  INTEGER NOT NULL,
    source_kind       TEXT NOT NULL,
    is_mirror_hint    INTEGER NOT NULL DEFAULT 0,
    updated_utc_ms    INTEGER NOT NULL,
    UNIQUE(device_id, seq_no)
);

CREATE INDEX IF NOT EXISTS idx_segments_time ON activity_segments(start_utc_ms, end_utc_ms);
CREATE INDEX IF NOT EXISTS idx_segments_device_seq ON activity_segments(device_id, seq_no);

CREATE TABLE IF NOT EXISTS sync_outbox (
    outbox_id       INTEGER PRIMARY KEY AUTOINCREMENT,
    entity_type     TEXT NOT NULL,
    entity_id       TEXT NOT NULL,
    payload_json    TEXT NOT NULL,
    created_utc_ms  INTEGER NOT NULL,
    attempts        INTEGER NOT NULL DEFAULT 0,
    next_retry_utc  INTEGER NOT NULL DEFAULT 0
);

CREATE TABLE IF NOT EXISTS sync_state (
    key             TEXT PRIMARY KEY,
    value           TEXT NOT NULL
);

CREATE TABLE IF NOT EXISTS privacy_rules (
    rule_id         TEXT PRIMARY KEY,
    name            TEXT NOT NULL,
    mode            TEXT NOT NULL,
    match_app_glob  TEXT,
    match_title_rx  TEXT,
    schedule_json   TEXT,
    mask_title_only INTEGER NOT NULL DEFAULT 0,
    enabled         INTEGER NOT NULL DEFAULT 1,
    version         INTEGER NOT NULL DEFAULT 1,
    deleted         INTEGER NOT NULL DEFAULT 0,
    updated_utc_ms  INTEGER NOT NULL
);

CREATE TABLE IF NOT EXISTS focus_rules (
    rule_id          TEXT PRIMARY KEY,
    name             TEXT NOT NULL,
    enforcement      TEXT NOT NULL,
    target_kind      TEXT NOT NULL DEFAULT 'app',
    target_apps_json TEXT NOT NULL,
    condition_json   TEXT NOT NULL,
    nudge_delay_sec  INTEGER NOT NULL DEFAULT 10,
    snooze_min       INTEGER NOT NULL DEFAULT 10,
    enabled          INTEGER NOT NULL DEFAULT 1,
    version          INTEGER NOT NULL DEFAULT 1,
    deleted          INTEGER NOT NULL DEFAULT 0,
    updated_utc_ms   INTEGER NOT NULL
);

CREATE TABLE IF NOT EXISTS focus_sessions (
    session_id         TEXT PRIMARY KEY,
    profile            TEXT NOT NULL,
    started_utc_ms     INTEGER NOT NULL,
    planned_end_utc_ms INTEGER,
    ended_utc_ms       INTEGER,
    active             INTEGER NOT NULL DEFAULT 1
);
"#;

pub fn run_migrations(conn: &Connection) -> Result<(), SqrnError> {
    conn.execute_batch(SCHEMA_V1)?;

    let now = now_utc_ms();
    for cat in default_categories(now) {
        conn.execute(
            "INSERT OR IGNORE INTO categories
             (category_id, name, icon_key, color_dark, color_light, sort_order, is_system, version, deleted, updated_utc_ms)
             VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, ?10)",
            rusqlite::params![
                cat.category_id,
                cat.name,
                cat.icon_key,
                cat.color_dark,
                cat.color_light,
                cat.sort_order,
                if cat.is_system { 1 } else { 0 },
                cat.version,
                if cat.deleted { 1 } else { 0 },
                cat.updated_utc_ms,
            ],
        )?;
    }

    let default_prefs: &[(&str, &str)] = &[
        ("theme", "dark"),
        ("language", "en"),
        ("day_group_by", "category"),
        ("week_mode", "stacked"),
        ("widget_donut_group_by", "category"),
        ("ignore_incognito", "true"),
        ("local_api_enabled", "true"),
        ("sync_server_url", "http://127.0.0.1:47821"),
    ];
    for &(k, v) in default_prefs {
        conn.execute(
            "INSERT OR IGNORE INTO ui_preferences (key, value, version, updated_utc_ms)
             VALUES (?1, ?2, 1, ?3)",
            rusqlite::params![k, v, now],
        )?;
    }

    Ok(())
}
