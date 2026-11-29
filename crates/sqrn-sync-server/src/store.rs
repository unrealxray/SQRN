use std::path::Path;
use std::sync::Mutex;

use async_trait::async_trait;
use rusqlite::{params, Connection};
use serde::{Deserialize, Serialize};

use sqrn_core::{
    now_utc_ms, ActivitySegment, AppOverride, Category, Device, FocusRule, PrivacyRule,
    SyncDeltaPayload, UiPreference,
};

#[derive(Debug, Clone, Default, Serialize, Deserialize)]
pub struct PushBatch {
    pub device_id: String,
    #[serde(default)]
    pub devices: Vec<Device>,
    #[serde(default)]
    pub segments: Vec<ActivitySegment>,
    #[serde(default)]
    pub categories: Vec<Category>,
    #[serde(default)]
    pub app_overrides: Vec<AppOverride>,
    #[serde(default)]
    pub ui_preferences: Vec<UiPreference>,
    #[serde(default)]
    pub privacy_rules: Vec<PrivacyRule>,
    #[serde(default)]
    pub focus_rules: Vec<FocusRule>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct PushResult {
    pub accepted: usize,
    pub latest_cursor: u64,
}

/// Pluggable persistence backend for `sqrn-sync-server` (`SqliteSyncStore` in Phase 1 -> `PostgresSyncStore` in SaaS).
#[async_trait]
pub trait SyncStore: Send + Sync {
    async fn register_device(&self, device: Device) -> anyhow::Result<u64>;
    async fn apply_push(&self, batch: PushBatch) -> anyhow::Result<PushResult>;
    async fn pull_delta(
        &self,
        since_cursor: u64,
        exclude_device: Option<&str>,
        limit: usize,
    ) -> anyhow::Result<SyncDeltaPayload>;
    async fn latest_cursor(&self) -> anyhow::Result<u64>;
}

const SYNC_SCHEMA: &str = r#"
PRAGMA journal_mode = WAL;
PRAGMA synchronous = NORMAL;

CREATE TABLE IF NOT EXISTS sync_log (
    cursor         INTEGER PRIMARY KEY AUTOINCREMENT,
    source_device  TEXT NOT NULL,
    entity_type    TEXT NOT NULL,
    entity_key     TEXT NOT NULL,
    payload_json   TEXT NOT NULL,
    created_utc_ms INTEGER NOT NULL
);

CREATE TABLE IF NOT EXISTS dedup_index (
    entity_type TEXT NOT NULL,
    entity_key  TEXT NOT NULL,
    version     INTEGER NOT NULL DEFAULT 1,
    PRIMARY KEY (entity_type, entity_key)
);
"#;

pub struct SqliteSyncStore {
    conn: Mutex<Connection>,
}

impl SqliteSyncStore {
    pub fn open<P: AsRef<Path>>(path: P) -> anyhow::Result<Self> {
        if let Some(p) = path.as_ref().parent() {
            if !p.as_os_str().is_empty() {
                let _ = std::fs::create_dir_all(p);
            }
        }
        let conn = Connection::open(path)?;
        conn.busy_timeout(std::time::Duration::from_secs(5))?;
        conn.execute_batch(SYNC_SCHEMA)?;
        Ok(Self {
            conn: Mutex::new(conn),
        })
    }

    pub fn open_in_memory() -> anyhow::Result<Self> {
        let conn = Connection::open_in_memory()?;
        conn.execute_batch(SYNC_SCHEMA)?;
        Ok(Self {
            conn: Mutex::new(conn),
        })
    }

    fn append_if_newer(
        conn: &Connection,
        source_device: &str,
        entity_type: &str,
        entity_key: &str,
        version: i64,
        payload_json: &str,
        strict_immutable: bool,
    ) -> anyhow::Result<bool> {
        let existing: Option<i64> = conn
            .query_row(
                "SELECT version FROM dedup_index WHERE entity_type = ?1 AND entity_key = ?2",
                params![entity_type, entity_key],
                |r| r.get(0),
            )
            .ok();

        if let Some(cur_ver) = existing {
            if strict_immutable || version < cur_ver {
                return Ok(false);
            }
            conn.execute(
                "UPDATE dedup_index SET version = ?3 WHERE entity_type = ?1 AND entity_key = ?2",
                params![entity_type, entity_key, version],
            )?;
        } else {
            conn.execute(
                "INSERT INTO dedup_index (entity_type, entity_key, version) VALUES (?1, ?2, ?3)",
                params![entity_type, entity_key, version],
            )?;
        }

        conn.execute(
            "INSERT INTO sync_log (source_device, entity_type, entity_key, payload_json, created_utc_ms)
             VALUES (?1, ?2, ?3, ?4, ?5)",
            params![source_device, entity_type, entity_key, payload_json, now_utc_ms()],
        )?;
        Ok(true)
    }

    fn current_cursor_locked(conn: &Connection) -> anyhow::Result<u64> {
        let max_c: Option<i64> =
            conn.query_row("SELECT MAX(cursor) FROM sync_log", [], |r| r.get(0))?;
        Ok(max_c.unwrap_or(0).max(0) as u64)
    }
}

#[async_trait]
impl SyncStore for SqliteSyncStore {
    async fn register_device(&self, device: Device) -> anyhow::Result<u64> {
        let conn = self.conn.lock().map_err(|_| anyhow::anyhow!("lock poisoned"))?;
        let json = serde_json::to_string(&device)?;
        Self::append_if_newer(
            &conn,
            &device.device_id,
            "device",
            &device.device_id,
            device.last_seen_utc,
            &json,
            false,
        )?;
        Self::current_cursor_locked(&conn)
    }

    async fn apply_push(&self, batch: PushBatch) -> anyhow::Result<PushResult> {
        let conn = self.conn.lock().map_err(|_| anyhow::anyhow!("lock poisoned"))?;
        let mut accepted = 0usize;

        for d in &batch.devices {
            let json = serde_json::to_string(d)?;
            if Self::append_if_newer(&conn, &batch.device_id, "device", &d.device_id, d.last_seen_utc, &json, false)? {
                accepted += 1;
            }
        }
        for seg in &batch.segments {
            let key = format!("{}:{}", seg.device_id, seg.seq_no);
            let json = serde_json::to_string(seg)?;
            if Self::append_if_newer(&conn, &batch.device_id, "segment", &key, 1, &json, true)? {
                accepted += 1;
            }
        }
        for c in &batch.categories {
            let json = serde_json::to_string(c)?;
            if Self::append_if_newer(&conn, &batch.device_id, "category", &c.category_id, c.version, &json, false)? {
                accepted += 1;
            }
        }
        for o in &batch.app_overrides {
            let json = serde_json::to_string(o)?;
            if Self::append_if_newer(&conn, &batch.device_id, "app_override", &o.app_id, o.version, &json, false)? {
                accepted += 1;
            }
        }
        for p in &batch.ui_preferences {
            let json = serde_json::to_string(p)?;
            if Self::append_if_newer(&conn, &batch.device_id, "ui_preference", &p.key, p.version, &json, false)? {
                accepted += 1;
            }
        }
        for r in &batch.privacy_rules {
            let json = serde_json::to_string(r)?;
            if Self::append_if_newer(&conn, &batch.device_id, "privacy_rule", &r.rule_id, r.version, &json, false)? {
                accepted += 1;
            }
        }
        for r in &batch.focus_rules {
            let json = serde_json::to_string(r)?;
            if Self::append_if_newer(&conn, &batch.device_id, "focus_rule", &r.rule_id, r.version, &json, false)? {
                accepted += 1;
            }
        }

        let latest_cursor = Self::current_cursor_locked(&conn)?;
        Ok(PushResult {
            accepted,
            latest_cursor,
        })
    }

    async fn pull_delta(
        &self,
        since_cursor: u64,
        exclude_device: Option<&str>,
        limit: usize,
    ) -> anyhow::Result<SyncDeltaPayload> {
        let conn = self.conn.lock().map_err(|_| anyhow::anyhow!("lock poisoned"))?;
        let lim = limit.clamp(1, 2000) as i64;
        let excl = exclude_device.unwrap_or("");

        let mut stmt = conn.prepare(
            "SELECT cursor, entity_type, payload_json
             FROM sync_log
             WHERE cursor > ?1 AND source_device != ?2
             ORDER BY cursor ASC LIMIT ?3",
        )?;

        let mut payload = SyncDeltaPayload {
            cursor: since_cursor,
            ..Default::default()
        };

        let rows = stmt.query_map(params![since_cursor as i64, excl, lim], |r| {
            Ok((
                r.get::<_, i64>(0)? as u64,
                r.get::<_, String>(1)?,
                r.get::<_, String>(2)?,
            ))
        })?;

        for row in rows {
            let (cursor, et, json) = row?;
            if cursor > payload.cursor {
                payload.cursor = cursor;
            }
            match et.as_str() {
                "device" => {
                    if let Ok(v) = serde_json::from_str(&json) {
                        payload.devices.push(v);
                    }
                }
                "segment" => {
                    if let Ok(v) = serde_json::from_str(&json) {
                        payload.segments.push(v);
                    }
                }
                "category" => {
                    if let Ok(v) = serde_json::from_str(&json) {
                        payload.categories.push(v);
                    }
                }
                "app_override" => {
                    if let Ok(v) = serde_json::from_str(&json) {
                        payload.app_overrides.push(v);
                    }
                }
                "ui_preference" => {
                    if let Ok(v) = serde_json::from_str(&json) {
                        payload.ui_preferences.push(v);
                    }
                }
                "privacy_rule" => {
                    if let Ok(v) = serde_json::from_str(&json) {
                        payload.privacy_rules.push(v);
                    }
                }
                "focus_rule" => {
                    if let Ok(v) = serde_json::from_str(&json) {
                        payload.focus_rules.push(v);
                    }
                }
                _ => {}
            }
        }

        // Even if excluded rows advanced the server cursor, reflect latest cursor if empty pull
        let latest = Self::current_cursor_locked(&conn)?;
        if payload.cursor == since_cursor && latest > since_cursor {
            payload.cursor = latest;
        }
        Ok(payload)
    }

    async fn latest_cursor(&self) -> anyhow::Result<u64> {
        let conn = self.conn.lock().map_err(|_| anyhow::anyhow!("lock poisoned"))?;
        Self::current_cursor_locked(&conn)
    }
}
