pub mod migrations;

use std::collections::{BTreeMap, BTreeSet};
use std::path::Path;
use std::str::FromStr;
use std::sync::Mutex;

use rusqlite::{params, Connection, OptionalExtension};

use crate::behaviour::analyze_behaviour;
use crate::categories::{normalize_app_id, suggest_category, CAT_UNCATEGORIZED};
use crate::confidence::build_confidence_report;
use crate::privacy::{apply_privacy_to_segment, PrivacyDecision};
use crate::stats::{
    compute_day_stats, compute_month_stats, compute_week_stats, compute_year_stats, StatsContext,
};
use crate::timeline::compute_unified_timeline;
use crate::types::{
    now_utc_ms, ActivitySegment, ActivityState, AppOverride, BehaviorPatterns, Category,
    ConfidenceFlags, ConfidenceReport, DailyScheduleWindow, DayStats, Device, DeviceId,
    EnforcementMode, FocusCondition, FocusRule, FocusSession, FocusTargetKind, GroupBy,
    MonthStats, OutboxEntityType, OutboxEntry, Platform, PrivacyAction, PrivacyMode, PrivacyRule,
    SourceKind, SqrnError, SummaryReport, ThemeMode, TimelineResult, UiPreference, UtcMs,
    WeekStats, YearStats,
};

pub struct SqrnStore {
    conn: Mutex<Connection>,
}

impl SqrnStore {
    pub fn open<P: AsRef<Path>>(path: P) -> Result<Self, SqrnError> {
        if let Some(parent) = path.as_ref().parent() {
            if !parent.as_os_str().is_empty() {
                let _ = std::fs::create_dir_all(parent);
            }
        }
        let conn = Connection::open(path)?;
        conn.busy_timeout(std::time::Duration::from_secs(5))?;
        migrations::run_migrations(&conn)?;
        Ok(Self {
            conn: Mutex::new(conn),
        })
    }

    pub fn open_in_memory() -> Result<Self, SqrnError> {
        let conn = Connection::open_in_memory()?;
        migrations::run_migrations(&conn)?;
        Ok(Self {
            conn: Mutex::new(conn),
        })
    }

    fn lock(&self) -> Result<std::sync::MutexGuard<'_, Connection>, SqrnError> {
        self.conn.lock().map_err(|_| SqrnError::LockPoisoned)
    }

    fn enqueue_outbox_locked(
        conn: &Connection,
        entity_type: OutboxEntityType,
        entity_id: &str,
        payload_json: &str,
    ) -> Result<(), SqrnError> {
        conn.execute(
            "INSERT INTO sync_outbox (entity_type, entity_id, payload_json, created_utc_ms, attempts, next_retry_utc)
             VALUES (?1, ?2, ?3, ?4, 0, 0)",
            params![entity_type.as_str(), entity_id, payload_json, now_utc_ms()],
        )?;
        Ok(())
    }

    // ---------- Devices ----------

    pub fn upsert_device(&self, device: &Device, enqueue_sync: bool) -> Result<(), SqrnError> {
        let conn = self.lock()?;
        conn.execute(
            "INSERT INTO devices
             (device_id, name, platform, os_version, app_version, visible_in_stats, last_seen_utc, clock_offset_ms, clock_uncert_ms, created_utc)
             VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, ?10)
             ON CONFLICT(device_id) DO UPDATE SET
               name = excluded.name,
               platform = excluded.platform,
               os_version = excluded.os_version,
               app_version = excluded.app_version,
               visible_in_stats = excluded.visible_in_stats,
               last_seen_utc = MAX(devices.last_seen_utc, excluded.last_seen_utc),
               clock_offset_ms = excluded.clock_offset_ms,
               clock_uncert_ms = excluded.clock_uncert_ms",
            params![
                device.device_id,
                device.name,
                device.platform.as_str(),
                device.os_version,
                device.app_version,
                if device.visible_in_stats { 1 } else { 0 },
                device.last_seen_utc,
                device.clock_offset_ms,
                device.clock_uncert_ms,
                device.created_utc,
            ],
        )?;
        if enqueue_sync {
            let json = serde_json::to_string(device)?;
            Self::enqueue_outbox_locked(&conn, OutboxEntityType::Device, &device.device_id, &json)?;
        }
        Ok(())
    }

    pub fn set_device_visibility(
        &self,
        device_id: &str,
        visible_in_stats: bool,
    ) -> Result<Device, SqrnError> {
        let conn = self.lock()?;
        let changed = conn.execute(
            "UPDATE devices SET visible_in_stats = ?2 WHERE device_id = ?1",
            params![device_id, if visible_in_stats { 1 } else { 0 }],
        )?;
        if changed == 0 {
            return Err(SqrnError::NotFound(format!("device {device_id}")));
        }
        drop(conn);
        let devices = self.list_devices()?;
        let dev = devices
            .into_iter()
            .find(|d| d.device_id == device_id)
            .ok_or_else(|| SqrnError::NotFound(format!("device {device_id}")))?;
        let conn = self.lock()?;
        let json = serde_json::to_string(&dev)?;
        Self::enqueue_outbox_locked(&conn, OutboxEntityType::Device, &dev.device_id, &json)?;
        Ok(dev)
    }

    pub fn list_devices(&self) -> Result<Vec<Device>, SqrnError> {
        let conn = self.lock()?;
        let mut stmt = conn.prepare(
            "SELECT device_id, name, platform, os_version, app_version, visible_in_stats,
                    last_seen_utc, clock_offset_ms, clock_uncert_ms, created_utc
             FROM devices ORDER BY created_utc ASC, name ASC",
        )?;
        let rows = stmt.query_map([], |row| {
            let plat_s: String = row.get(2)?;
            Ok(Device {
                device_id: row.get(0)?,
                name: row.get(1)?,
                platform: Platform::from_str(&plat_s).unwrap_or(Platform::Windows),
                os_version: row.get(3)?,
                app_version: row.get(4)?,
                visible_in_stats: row.get::<_, i64>(5)? != 0,
                last_seen_utc: row.get(6)?,
                clock_offset_ms: row.get(7)?,
                clock_uncert_ms: row.get(8)?,
                created_utc: row.get(9)?,
            })
        })?;
        let mut out = Vec::new();
        for r in rows {
            out.push(r?);
        }
        Ok(out)
    }

    pub fn next_seq_no(&self, device_id: &str) -> Result<i64, SqrnError> {
        let conn = self.lock()?;
        let max_seq: Option<i64> = conn.query_row(
            "SELECT MAX(seq_no) FROM activity_segments WHERE device_id = ?1",
            params![device_id],
            |r| r.get(0),
        )?;
        Ok(max_seq.unwrap_or(0) + 1)
    }

    // ---------- Categories ----------

    pub fn list_categories(&self) -> Result<Vec<Category>, SqrnError> {
        let conn = self.lock()?;
        let mut stmt = conn.prepare(
            "SELECT category_id, name, icon_key, color_dark, color_light, sort_order,
                    is_system, version, deleted, updated_utc_ms
             FROM categories WHERE deleted = 0 ORDER BY sort_order ASC, name ASC",
        )?;
        let rows = stmt.query_map([], |row| {
            Ok(Category {
                category_id: row.get(0)?,
                name: row.get(1)?,
                icon_key: row.get(2)?,
                color_dark: row.get(3)?,
                color_light: row.get(4)?,
                sort_order: row.get(5)?,
                is_system: row.get::<_, i64>(6)? != 0,
                version: row.get(7)?,
                deleted: row.get::<_, i64>(8)? != 0,
                updated_utc_ms: row.get(9)?,
            })
        })?;
        let mut out = Vec::new();
        for r in rows {
            out.push(r?);
        }
        Ok(out)
    }

    pub fn upsert_category(&self, cat: &Category, enqueue_sync: bool) -> Result<(), SqrnError> {
        let conn = self.lock()?;
        conn.execute(
            "INSERT INTO categories
             (category_id, name, icon_key, color_dark, color_light, sort_order, is_system, version, deleted, updated_utc_ms)
             VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, ?10)
             ON CONFLICT(category_id) DO UPDATE SET
               name = excluded.name,
               icon_key = excluded.icon_key,
               color_dark = excluded.color_dark,
               color_light = excluded.color_light,
               sort_order = excluded.sort_order,
               version = excluded.version,
               deleted = excluded.deleted,
               updated_utc_ms = excluded.updated_utc_ms
             WHERE excluded.version >= categories.version",
            params![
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
        if enqueue_sync {
            let json = serde_json::to_string(cat)?;
            Self::enqueue_outbox_locked(
                &conn,
                OutboxEntityType::Category,
                &cat.category_id,
                &json,
            )?;
        }
        Ok(())
    }

    // ---------- App Overrides ----------

    pub fn list_app_overrides(&self) -> Result<Vec<AppOverride>, SqrnError> {
        let conn = self.lock()?;
        // Merge explicit/cached app_overrides with any apps observed in activity_segments
        // and backfill missing display_name from the most recent observed segment name.
        let mut stmt = conn.prepare(
            "WITH latest_names AS (
                SELECT app_id, app_name, MAX(end_utc_ms) AS last_seen
                FROM activity_segments
                WHERE privacy_mode != 'masked' AND app_id != 'sqrn.private'
                GROUP BY app_id
             )
             SELECT o.app_id, o.category_id, o.custom_color,
                    COALESCE(NULLIF(o.display_name, ''), ln.app_name) AS resolved_name,
                    o.icon_cache_path, o.is_manual, o.version, o.updated_utc_ms
             FROM app_overrides o
             LEFT JOIN latest_names ln ON ln.app_id = o.app_id
             UNION ALL
             SELECT ln.app_id,
                    'uncategorized' AS category_id,
                    NULL AS custom_color,
                    ln.app_name AS resolved_name,
                    NULL AS icon_cache_path,
                    0 AS is_manual,
                    1 AS version,
                    ln.last_seen AS updated_utc_ms
             FROM latest_names ln
             WHERE NOT EXISTS (SELECT 1 FROM app_overrides o WHERE o.app_id = ln.app_id)",
        )?;
        let rows = stmt.query_map([], |row| {
            let app_id: String = row.get(0)?;
            let mut category_id: String = row.get(1)?;
            let display_name: Option<String> = row.get(3)?;
            let is_manual = row.get::<_, i64>(5)? != 0;
            if !is_manual && category_id == CAT_UNCATEGORIZED {
                let hint = display_name.as_deref().unwrap_or(&app_id);
                let suggested = suggest_category(&app_id, hint);
                if suggested != CAT_UNCATEGORIZED {
                    category_id = suggested.to_string();
                }
            }
            Ok(AppOverride {
                app_id,
                category_id,
                custom_color: row.get(2)?,
                display_name,
                icon_cache_path: row.get(4)?,
                is_manual,
                version: row.get(6)?,
                updated_utc_ms: row.get(7)?,
            })
        })?;
        let mut out = Vec::new();
        for r in rows {
            out.push(r?);
        }
        out.sort_by(|a, b| {
            let na = a.display_name.as_deref().unwrap_or(&a.app_id).to_lowercase();
            let nb = b.display_name.as_deref().unwrap_or(&b.app_id).to_lowercase();
            na.cmp(&nb)
        });
        Ok(out)
    }

    pub fn get_app_override(&self, app_id: &str) -> Result<Option<AppOverride>, SqrnError> {
        let conn = self.lock()?;
        let row = conn
            .query_row(
                "SELECT app_id, category_id, custom_color, display_name, icon_cache_path,
                        is_manual, version, updated_utc_ms
                 FROM app_overrides WHERE app_id = ?1",
                params![app_id],
                |row| {
                    Ok(AppOverride {
                        app_id: row.get(0)?,
                        category_id: row.get(1)?,
                        custom_color: row.get(2)?,
                        display_name: row.get(3)?,
                        icon_cache_path: row.get(4)?,
                        is_manual: row.get::<_, i64>(5)? != 0,
                        version: row.get(6)?,
                        updated_utc_ms: row.get(7)?,
                    })
                },
            )
            .optional()?;
        Ok(row)
    }

    pub fn upsert_app_override(
        &self,
        ov: &AppOverride,
        enqueue_sync: bool,
    ) -> Result<(), SqrnError> {
        let conn = self.lock()?;
        conn.execute(
            "INSERT INTO app_overrides
             (app_id, category_id, custom_color, display_name, icon_cache_path, is_manual, version, updated_utc_ms)
             VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8)
             ON CONFLICT(app_id) DO UPDATE SET
               category_id = excluded.category_id,
               custom_color = excluded.custom_color,
               display_name = COALESCE(excluded.display_name, app_overrides.display_name),
               icon_cache_path = COALESCE(excluded.icon_cache_path, app_overrides.icon_cache_path),
               is_manual = excluded.is_manual,
               version = excluded.version,
               updated_utc_ms = excluded.updated_utc_ms
             WHERE excluded.version >= app_overrides.version",
            params![
                ov.app_id,
                ov.category_id,
                ov.custom_color,
                ov.display_name,
                ov.icon_cache_path,
                if ov.is_manual { 1 } else { 0 },
                ov.version,
                ov.updated_utc_ms,
            ],
        )?;
        if enqueue_sync {
            let mut sync_ov = ov.clone();
            sync_ov.icon_cache_path = None; // Local icon path is never synced
            let json = serde_json::to_string(&sync_ov)?;
            Self::enqueue_outbox_locked(
                &conn,
                OutboxEntityType::AppOverride,
                &ov.app_id,
                &json,
            )?;
        }
        Ok(())
    }

    pub fn set_app_icon_path(&self, app_id: &str, icon_cache_path: &str) -> Result<(), SqrnError> {
        self.register_observed_app(app_id, app_id, Some(icon_cache_path))
    }

    /// Registers an observed app immediately with its friendly display name and optional cached icon,
    /// without overwriting any user-chosen category or custom color.
    pub fn register_observed_app(
        &self,
        app_id: &str,
        display_name: &str,
        icon_cache_path: Option<&str>,
    ) -> Result<(), SqrnError> {
        let conn = self.lock()?;
        let nice_name = (!display_name.is_empty() && display_name != app_id).then_some(display_name);
        let updated = conn.execute(
            "UPDATE app_overrides
             SET icon_cache_path = COALESCE(?2, icon_cache_path),
                 display_name = COALESCE(NULLIF(display_name, ''), ?3)
             WHERE app_id = ?1",
            params![app_id, icon_cache_path, nice_name],
        )?;
        if updated == 0 {
            let cat = suggest_category(app_id, display_name);
            conn.execute(
                "INSERT INTO app_overrides
                 (app_id, category_id, custom_color, display_name, icon_cache_path, is_manual, version, updated_utc_ms)
                 VALUES (?1, ?2, NULL, ?3, ?4, 0, 1, ?5)",
                params![app_id, cat, nice_name.or(Some(display_name)), icon_cache_path, now_utc_ms()],
            )?;
        }
        Ok(())
    }

    // ---------- UI Preferences ----------

    pub fn list_preferences(&self) -> Result<Vec<UiPreference>, SqrnError> {
        let conn = self.lock()?;
        let mut stmt = conn.prepare(
            "SELECT key, value, version, updated_utc_ms FROM ui_preferences ORDER BY key ASC",
        )?;
        let rows = stmt.query_map([], |row| {
            Ok(UiPreference {
                key: row.get(0)?,
                value: row.get(1)?,
                version: row.get(2)?,
                updated_utc_ms: row.get(3)?,
            })
        })?;
        let mut out = Vec::new();
        for r in rows {
            out.push(r?);
        }
        Ok(out)
    }

    pub fn get_preference(&self, key: &str) -> Result<Option<String>, SqrnError> {
        let conn = self.lock()?;
        let val = conn
            .query_row(
                "SELECT value FROM ui_preferences WHERE key = ?1",
                params![key],
                |r| r.get(0),
            )
            .optional()?;
        Ok(val)
    }

    pub fn set_preference(
        &self,
        key: &str,
        value: &str,
        enqueue_sync: bool,
    ) -> Result<UiPreference, SqrnError> {
        let conn = self.lock()?;
        let cur_ver: i64 = conn
            .query_row(
                "SELECT version FROM ui_preferences WHERE key = ?1",
                params![key],
                |r| r.get(0),
            )
            .optional()?
            .unwrap_or(0);
        let pref = UiPreference {
            key: key.to_string(),
            value: value.to_string(),
            version: cur_ver + 1,
            updated_utc_ms: now_utc_ms(),
        };
        conn.execute(
            "INSERT INTO ui_preferences (key, value, version, updated_utc_ms)
             VALUES (?1, ?2, ?3, ?4)
             ON CONFLICT(key) DO UPDATE SET
               value = excluded.value,
               version = excluded.version,
               updated_utc_ms = excluded.updated_utc_ms",
            params![pref.key, pref.value, pref.version, pref.updated_utc_ms],
        )?;
        if enqueue_sync {
            let json = serde_json::to_string(&pref)?;
            Self::enqueue_outbox_locked(
                &conn,
                OutboxEntityType::UiPreference,
                &pref.key,
                &json,
            )?;
        }
        Ok(pref)
    }

    pub fn upsert_preference_lww(&self, pref: &UiPreference) -> Result<(), SqrnError> {
        let conn = self.lock()?;
        conn.execute(
            "INSERT INTO ui_preferences (key, value, version, updated_utc_ms)
             VALUES (?1, ?2, ?3, ?4)
             ON CONFLICT(key) DO UPDATE SET
               value = excluded.value,
               version = excluded.version,
               updated_utc_ms = excluded.updated_utc_ms
             WHERE excluded.version >= ui_preferences.version",
            params![pref.key, pref.value, pref.version, pref.updated_utc_ms],
        )?;
        Ok(())
    }

    // ---------- Privacy Rules ----------

    pub fn list_privacy_rules(&self, include_deleted: bool) -> Result<Vec<PrivacyRule>, SqrnError> {
        let conn = self.lock()?;
        let sql = if include_deleted {
            "SELECT rule_id, name, mode, match_app_glob, match_title_rx, schedule_json,
                    mask_title_only, enabled, version, deleted, updated_utc_ms
             FROM privacy_rules ORDER BY updated_utc_ms ASC"
        } else {
            "SELECT rule_id, name, mode, match_app_glob, match_title_rx, schedule_json,
                    mask_title_only, enabled, version, deleted, updated_utc_ms
             FROM privacy_rules WHERE deleted = 0 ORDER BY updated_utc_ms ASC"
        };
        let mut stmt = conn.prepare(sql)?;
        let rows = stmt.query_map([], |row| {
            let mode_s: String = row.get(2)?;
            let sched_json: Option<String> = row.get(5)?;
            let schedule: Option<DailyScheduleWindow> = sched_json
                .as_deref()
                .and_then(|s| serde_json::from_str(s).ok());
            Ok(PrivacyRule {
                rule_id: row.get(0)?,
                name: row.get(1)?,
                mode: PrivacyAction::from_str(&mode_s).unwrap_or(PrivacyAction::Mask),
                match_app_glob: row.get(3)?,
                match_title_rx: row.get(4)?,
                schedule,
                mask_title_only: row.get::<_, i64>(6)? != 0,
                enabled: row.get::<_, i64>(7)? != 0,
                version: row.get(8)?,
                deleted: row.get::<_, i64>(9)? != 0,
                updated_utc_ms: row.get(10)?,
            })
        })?;
        let mut out = Vec::new();
        for r in rows {
            out.push(r?);
        }
        Ok(out)
    }

    pub fn upsert_privacy_rule(
        &self,
        rule: &PrivacyRule,
        enqueue_sync: bool,
    ) -> Result<(), SqrnError> {
        let conn = self.lock()?;
        let sched_json = match &rule.schedule {
            Some(s) => Some(serde_json::to_string(s)?),
            None => None,
        };
        conn.execute(
            "INSERT INTO privacy_rules
             (rule_id, name, mode, match_app_glob, match_title_rx, schedule_json, mask_title_only, enabled, version, deleted, updated_utc_ms)
             VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, ?10, ?11)
             ON CONFLICT(rule_id) DO UPDATE SET
               name = excluded.name,
               mode = excluded.mode,
               match_app_glob = excluded.match_app_glob,
               match_title_rx = excluded.match_title_rx,
               schedule_json = excluded.schedule_json,
               mask_title_only = excluded.mask_title_only,
               enabled = excluded.enabled,
               version = excluded.version,
               deleted = excluded.deleted,
               updated_utc_ms = excluded.updated_utc_ms
             WHERE excluded.version >= privacy_rules.version",
            params![
                rule.rule_id,
                rule.name,
                rule.mode.as_str(),
                rule.match_app_glob,
                rule.match_title_rx,
                sched_json,
                if rule.mask_title_only { 1 } else { 0 },
                if rule.enabled { 1 } else { 0 },
                rule.version,
                if rule.deleted { 1 } else { 0 },
                rule.updated_utc_ms,
            ],
        )?;
        if enqueue_sync {
            let json = serde_json::to_string(rule)?;
            Self::enqueue_outbox_locked(
                &conn,
                OutboxEntityType::PrivacyRule,
                &rule.rule_id,
                &json,
            )?;
        }
        Ok(())
    }

    // ---------- Focus Rules & Sessions ----------

    pub fn list_focus_rules(&self, include_deleted: bool) -> Result<Vec<FocusRule>, SqrnError> {
        let conn = self.lock()?;
        let sql = if include_deleted {
            "SELECT rule_id, name, enforcement, target_kind, target_apps_json, condition_json,
                    nudge_delay_sec, snooze_min, enabled, version, deleted, updated_utc_ms
             FROM focus_rules ORDER BY updated_utc_ms ASC"
        } else {
            "SELECT rule_id, name, enforcement, target_kind, target_apps_json, condition_json,
                    nudge_delay_sec, snooze_min, enabled, version, deleted, updated_utc_ms
             FROM focus_rules WHERE deleted = 0 ORDER BY updated_utc_ms ASC"
        };
        let mut stmt = conn.prepare(sql)?;
        let rows = stmt.query_map([], |row| {
            let enf_s: String = row.get(2)?;
            let kind_s: String = row.get(3)?;
            let apps_s: String = row.get(4)?;
            let cond_s: String = row.get(5)?;
            let target_apps: Vec<String> = serde_json::from_str(&apps_s).unwrap_or_default();
            let condition: FocusCondition =
                serde_json::from_str(&cond_s).unwrap_or(FocusCondition::FocusSessionOnly {
                    profile: None,
                });
            Ok(FocusRule {
                rule_id: row.get(0)?,
                name: row.get(1)?,
                enforcement: EnforcementMode::from_str(&enf_s)
                    .unwrap_or(EnforcementMode::SoftNudge),
                target_kind: FocusTargetKind::from_str(&kind_s).unwrap_or(FocusTargetKind::App),
                target_apps,
                condition,
                nudge_delay_sec: row.get::<_, i64>(6)?.max(0) as u32,
                snooze_min: row.get::<_, i64>(7)?.max(1) as u32,
                enabled: row.get::<_, i64>(8)? != 0,
                version: row.get(9)?,
                deleted: row.get::<_, i64>(10)? != 0,
                updated_utc_ms: row.get(11)?,
            })
        })?;
        let mut out = Vec::new();
        for r in rows {
            out.push(r?);
        }
        Ok(out)
    }

    pub fn upsert_focus_rule(&self, rule: &FocusRule, enqueue_sync: bool) -> Result<(), SqrnError> {
        let conn = self.lock()?;
        let apps_json = serde_json::to_string(&rule.target_apps)?;
        let cond_json = serde_json::to_string(&rule.condition)?;
        conn.execute(
            "INSERT INTO focus_rules
             (rule_id, name, enforcement, target_kind, target_apps_json, condition_json,
              nudge_delay_sec, snooze_min, enabled, version, deleted, updated_utc_ms)
             VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, ?10, ?11, ?12)
             ON CONFLICT(rule_id) DO UPDATE SET
               name = excluded.name,
               enforcement = excluded.enforcement,
               target_kind = excluded.target_kind,
               target_apps_json = excluded.target_apps_json,
               condition_json = excluded.condition_json,
               nudge_delay_sec = excluded.nudge_delay_sec,
               snooze_min = excluded.snooze_min,
               enabled = excluded.enabled,
               version = excluded.version,
               deleted = excluded.deleted,
               updated_utc_ms = excluded.updated_utc_ms
             WHERE excluded.version >= focus_rules.version",
            params![
                rule.rule_id,
                rule.name,
                rule.enforcement.as_str(),
                rule.target_kind.as_str(),
                apps_json,
                cond_json,
                rule.nudge_delay_sec as i64,
                rule.snooze_min as i64,
                if rule.enabled { 1 } else { 0 },
                rule.version,
                if rule.deleted { 1 } else { 0 },
                rule.updated_utc_ms,
            ],
        )?;
        if enqueue_sync {
            let json = serde_json::to_string(rule)?;
            Self::enqueue_outbox_locked(
                &conn,
                OutboxEntityType::FocusRule,
                &rule.rule_id,
                &json,
            )?;
        }
        Ok(())
    }

    pub fn start_focus_session(
        &self,
        profile: &str,
        duration_min: Option<u32>,
    ) -> Result<FocusSession, SqrnError> {
        let now = now_utc_ms();
        let planned_end = duration_min.map(|m| now + (m as i64) * 60_000);
        let sess = FocusSession {
            session_id: crate::types::new_uuid_v4(),
            profile: profile.to_string(),
            started_utc_ms: now,
            planned_end_utc_ms: planned_end,
            ended_utc_ms: None,
            active: true,
        };
        let conn = self.lock()?;
        conn.execute(
            "UPDATE focus_sessions SET active = 0, ended_utc_ms = ?1 WHERE active = 1",
            params![now],
        )?;
        conn.execute(
            "INSERT INTO focus_sessions (session_id, profile, started_utc_ms, planned_end_utc_ms, ended_utc_ms, active)
             VALUES (?1, ?2, ?3, ?4, NULL, 1)",
            params![
                sess.session_id,
                sess.profile,
                sess.started_utc_ms,
                sess.planned_end_utc_ms,
            ],
        )?;
        Ok(sess)
    }

    pub fn stop_focus_session(&self) -> Result<Option<FocusSession>, SqrnError> {
        let active = self.active_focus_session()?;
        let now = now_utc_ms();
        let conn = self.lock()?;
        conn.execute(
            "UPDATE focus_sessions SET active = 0, ended_utc_ms = ?1 WHERE active = 1",
            params![now],
        )?;
        Ok(active.map(|mut s| {
            s.active = false;
            s.ended_utc_ms = Some(now);
            s
        }))
    }

    pub fn active_focus_session(&self) -> Result<Option<FocusSession>, SqrnError> {
        let conn = self.lock()?;
        let row = conn
            .query_row(
                "SELECT session_id, profile, started_utc_ms, planned_end_utc_ms, ended_utc_ms, active
                 FROM focus_sessions WHERE active = 1 ORDER BY started_utc_ms DESC LIMIT 1",
                [],
                |row| {
                    Ok(FocusSession {
                        session_id: row.get(0)?,
                        profile: row.get(1)?,
                        started_utc_ms: row.get(2)?,
                        planned_end_utc_ms: row.get(3)?,
                        ended_utc_ms: row.get(4)?,
                        active: row.get::<_, i64>(5)? != 0,
                    })
                },
            )
            .optional()?;
        if let Some(sess) = row {
            if let Some(end) = sess.planned_end_utc_ms {
                if now_utc_ms() >= end {
                    conn.execute(
                        "UPDATE focus_sessions SET active = 0, ended_utc_ms = ?2 WHERE session_id = ?1",
                        params![sess.session_id, end],
                    )?;
                    return Ok(None);
                }
            }
            return Ok(Some(sess));
        }
        Ok(None)
    }

    // ---------- Segments (with Edge Privacy & Soft Categorization) ----------

    /// Runs Edge Privacy Zones + soft auto-categorization synchronously BEFORE any SQLite write or outbox enqueue.
    pub fn record_segment_with_privacy(
        &self,
        mut seg: ActivitySegment,
        enqueue_sync: bool,
    ) -> Result<PrivacyDecision, SqrnError> {
        seg.app_id = normalize_app_id(&seg.app_id);

        let rules = self.list_privacy_rules(false)?;
        let ignore_incognito = self
            .get_preference("ignore_incognito")?
            .map(|v| v.eq_ignore_ascii_case("true"))
            .unwrap_or(true);

        let decision = apply_privacy_to_segment(&mut seg, &rules, ignore_incognito);
        if matches!(decision, PrivacyDecision::Drop { .. }) {
            // Strictly dropped in memory: zero writes to SQLite, zero outbox entries.
            return Ok(decision);
        }

        // Resolve category from manual override or soft auto-categorizer.
        if seg.privacy_mode != PrivacyMode::Masked || seg.app_id != crate::privacy::PRIVATE_APP_ID {
            if let Some(ov) = self.get_app_override(&seg.app_id)? {
                seg.category = ov.category_id;
            } else {
                let suggested = suggest_category(&seg.app_id, &seg.app_name);
                seg.category = suggested.to_string();
                let auto_ov = AppOverride {
                    app_id: seg.app_id.clone(),
                    category_id: suggested.to_string(),
                    custom_color: None,
                    display_name: Some(seg.app_name.clone()),
                    icon_cache_path: None,
                    is_manual: false,
                    version: 1,
                    updated_utc_ms: seg.updated_utc_ms,
                };
                // Best-effort insert without overwriting any concurrent manual override
                let _ = self.insert_auto_override_if_missing(&auto_ov);
            }
        } else {
            seg.category = CAT_UNCATEGORIZED.to_string();
        }

        self.insert_segment(&seg, enqueue_sync)?;
        Ok(decision)
    }

    fn insert_auto_override_if_missing(&self, ov: &AppOverride) -> Result<(), SqrnError> {
        let conn = self.lock()?;
        conn.execute(
            "INSERT OR IGNORE INTO app_overrides
             (app_id, category_id, custom_color, display_name, icon_cache_path, is_manual, version, updated_utc_ms)
             VALUES (?1, ?2, NULL, ?3, NULL, 0, 1, ?4)",
            params![ov.app_id, ov.category_id, ov.display_name, ov.updated_utc_ms],
        )?;
        Ok(())
    }

    /// Idempotent upsert keyed by `(device_id, seq_no)` / `segment_id`.
    pub fn insert_segment(
        &self,
        seg: &ActivitySegment,
        enqueue_sync: bool,
    ) -> Result<bool, SqrnError> {
        if seg.duration_ms <= 0 || seg.end_utc_ms <= seg.start_utc_ms {
            return Err(SqrnError::InvalidInput(
                "segment duration must be strictly positive".to_string(),
            ));
        }
        let conn = self.lock()?;
        let inserted = conn.execute(
            "INSERT OR IGNORE INTO activity_segments
             (segment_id, device_id, seq_no, boot_id, raw_start_utc_ms, raw_end_utc_ms,
              start_utc_ms, end_utc_ms, duration_ms, iana_tz, tz_offset_min, activity_state,
              app_id, app_name, window_title, category, privacy_mode, confidence_score,
              confidence_flags, source_kind, is_mirror_hint, updated_utc_ms)
             VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, ?10, ?11, ?12, ?13, ?14, ?15, ?16, ?17, ?18, ?19, ?20, ?21, ?22)",
            params![
                seg.segment_id,
                seg.device_id,
                seg.seq_no,
                seg.boot_id,
                seg.raw_start_utc_ms,
                seg.raw_end_utc_ms,
                seg.start_utc_ms,
                seg.end_utc_ms,
                seg.duration_ms,
                seg.iana_tz,
                seg.tz_offset_min,
                seg.activity_state.as_str(),
                seg.app_id,
                seg.app_name,
                seg.window_title,
                seg.category,
                seg.privacy_mode.as_str(),
                seg.confidence_score,
                seg.confidence_flags.bits() as i64,
                seg.source_kind.as_str(),
                if seg.is_mirror_hint { 1 } else { 0 },
                seg.updated_utc_ms,
            ],
        )?;
        if inserted > 0 && enqueue_sync {
            let json = serde_json::to_string(seg)?;
            Self::enqueue_outbox_locked(
                &conn,
                OutboxEntityType::Segment,
                &seg.segment_id,
                &json,
            )?;
        }
        Ok(inserted > 0)
    }

    pub fn query_segments(
        &self,
        from_utc_ms: UtcMs,
        to_utc_ms: UtcMs,
    ) -> Result<Vec<ActivitySegment>, SqrnError> {
        let conn = self.lock()?;
        let mut stmt = conn.prepare(
            "SELECT segment_id, device_id, seq_no, boot_id, raw_start_utc_ms, raw_end_utc_ms,
                    start_utc_ms, end_utc_ms, duration_ms, iana_tz, tz_offset_min, activity_state,
                    app_id, app_name, window_title, category, privacy_mode, confidence_score,
                    confidence_flags, source_kind, is_mirror_hint, updated_utc_ms
             FROM activity_segments
             WHERE end_utc_ms > ?1 AND start_utc_ms < ?2
             ORDER BY start_utc_ms ASC, seq_no ASC",
        )?;
        let rows = stmt.query_map(params![from_utc_ms, to_utc_ms], |row| {
            let state_s: String = row.get(11)?;
            let priv_s: String = row.get(16)?;
            let src_s: String = row.get(19)?;
            Ok(ActivitySegment {
                segment_id: row.get(0)?,
                device_id: row.get(1)?,
                seq_no: row.get(2)?,
                boot_id: row.get(3)?,
                raw_start_utc_ms: row.get(4)?,
                raw_end_utc_ms: row.get(5)?,
                start_utc_ms: row.get(6)?,
                end_utc_ms: row.get(7)?,
                duration_ms: row.get(8)?,
                iana_tz: row.get(9)?,
                tz_offset_min: row.get(10)?,
                activity_state: ActivityState::from_str(&state_s).unwrap_or(ActivityState::Active),
                app_id: row.get(12)?,
                app_name: row.get(13)?,
                window_title: row.get(14)?,
                category: row.get(15)?,
                privacy_mode: PrivacyMode::from_str(&priv_s).unwrap_or(PrivacyMode::Visible),
                confidence_score: row.get(17)?,
                confidence_flags: ConfidenceFlags::from_bits_truncate(
                    row.get::<_, i64>(18)?.max(0) as u32,
                ),
                source_kind: SourceKind::from_str(&src_s).unwrap_or(SourceKind::Win32Hook),
                is_mirror_hint: row.get::<_, i64>(20)? != 0,
                updated_utc_ms: row.get(21)?,
            })
        })?;
        let mut out = Vec::new();
        for r in rows {
            out.push(r?);
        }
        Ok(out)
    }

    // ---------- Sync Outbox & State ----------

    pub fn pending_outbox(&self, limit: usize) -> Result<Vec<OutboxEntry>, SqrnError> {
        let conn = self.lock()?;
        let now = now_utc_ms();
        let mut stmt = conn.prepare(
            "SELECT outbox_id, entity_type, entity_id, payload_json, created_utc_ms, attempts, next_retry_utc
             FROM sync_outbox
             WHERE next_retry_utc <= ?1
             ORDER BY outbox_id ASC LIMIT ?2",
        )?;
        let rows = stmt.query_map(params![now, limit as i64], |row| {
            let et_s: String = row.get(1)?;
            Ok(OutboxEntry {
                outbox_id: row.get(0)?,
                entity_type: OutboxEntityType::from_str(&et_s)
                    .unwrap_or(OutboxEntityType::Segment),
                entity_id: row.get(2)?,
                payload_json: row.get(3)?,
                created_utc_ms: row.get(4)?,
                attempts: row.get(5)?,
                next_retry_utc: row.get(6)?,
            })
        })?;
        let mut out = Vec::new();
        for r in rows {
            out.push(r?);
        }
        Ok(out)
    }

    pub fn count_outbox(&self) -> Result<usize, SqrnError> {
        let conn = self.lock()?;
        let n: i64 = conn.query_row("SELECT COUNT(*) FROM sync_outbox", [], |r| r.get(0))?;
        Ok(n.max(0) as usize)
    }

    pub fn ack_outbox(&self, outbox_ids: &[i64]) -> Result<(), SqrnError> {
        if outbox_ids.is_empty() {
            return Ok(());
        }
        let conn = self.lock()?;
        for id in outbox_ids {
            conn.execute("DELETE FROM sync_outbox WHERE outbox_id = ?1", params![id])?;
        }
        Ok(())
    }

    pub fn update_outbox_payload(&self, outbox_id: i64, payload_json: &str) -> Result<(), SqrnError> {
        let conn = self.lock()?;
        conn.execute(
            "UPDATE sync_outbox SET payload_json = ?2 WHERE outbox_id = ?1",
            params![outbox_id, payload_json],
        )?;
        Ok(())
    }

    pub fn mark_outbox_retry(&self, outbox_id: i64, backoff_ms: i64) -> Result<(), SqrnError> {
        let conn = self.lock()?;
        conn.execute(
            "UPDATE sync_outbox SET attempts = attempts + 1, next_retry_utc = ?2 WHERE outbox_id = ?1",
            params![outbox_id, now_utc_ms() + backoff_ms],
        )?;
        Ok(())
    }

    pub fn get_sync_state(&self, key: &str) -> Result<Option<String>, SqrnError> {
        let conn = self.lock()?;
        let val = conn
            .query_row(
                "SELECT value FROM sync_state WHERE key = ?1",
                params![key],
                |r| r.get(0),
            )
            .optional()?;
        Ok(val)
    }

    pub fn set_sync_state(&self, key: &str, value: &str) -> Result<(), SqrnError> {
        let conn = self.lock()?;
        conn.execute(
            "INSERT INTO sync_state (key, value) VALUES (?1, ?2)
             ON CONFLICT(key) DO UPDATE SET value = excluded.value",
            params![key, value],
        )?;
        Ok(())
    }

    // ---------- High-Level Queries (Timeline, Stats, Summary, Confidence, Patterns) ----------

    fn load_maps(
        &self,
    ) -> Result<
        (
            BTreeMap<DeviceId, Device>,
            BTreeMap<String, Category>,
            BTreeMap<String, AppOverride>,
            ThemeMode,
        ),
        SqrnError,
    > {
        let devices = self
            .list_devices()?
            .into_iter()
            .map(|d| (d.device_id.clone(), d))
            .collect();
        let categories = self
            .list_categories()?
            .into_iter()
            .map(|c| (c.category_id.clone(), c))
            .collect();
        let overrides = self
            .list_app_overrides()?
            .into_iter()
            .map(|o| (o.app_id.clone(), o))
            .collect();
        let theme = self
            .get_preference("theme")?
            .and_then(|t| ThemeMode::from_str(&t).ok())
            .unwrap_or(ThemeMode::Dark);
        Ok((devices, categories, overrides, theme))
    }

    fn effective_device_filter(
        devices: &BTreeMap<DeviceId, Device>,
        explicit: Option<&BTreeSet<DeviceId>>,
    ) -> Option<BTreeSet<DeviceId>> {
        if let Some(f) = explicit {
            return Some(f.clone());
        }
        if devices.is_empty() {
            return None;
        }
        let visible: BTreeSet<DeviceId> = devices
            .values()
            .filter(|d| d.visible_in_stats)
            .map(|d| d.device_id.clone())
            .collect();
        Some(visible)
    }

    pub fn get_timeline(
        &self,
        from_utc_ms: UtcMs,
        to_utc_ms: UtcMs,
        device_filter: Option<&BTreeSet<DeviceId>>,
    ) -> Result<TimelineResult, SqrnError> {
        let (devices, _, _, _) = self.load_maps()?;
        let eff = Self::effective_device_filter(&devices, device_filter);
        let segs = self.query_segments(from_utc_ms, to_utc_ms)?;
        Ok(compute_unified_timeline(
            &segs,
            from_utc_ms,
            to_utc_ms,
            &devices,
            eff.as_ref(),
        ))
    }

    pub fn get_day_stats(
        &self,
        date: &str,
        iana_tz: &str,
        group_by: GroupBy,
        device_filter: Option<&BTreeSet<DeviceId>>,
    ) -> Result<DayStats, SqrnError> {
        let (devices, categories, app_overrides, theme) = self.load_maps()?;
        let eff = Self::effective_device_filter(&devices, device_filter);
        let tz = crate::stats::parse_tz(iana_tz)?;
        let d = crate::stats::parse_date(date)?;
        let hist_start_date = d
            .checked_sub_days(chrono::Days::new(14))
            .unwrap_or(d);
        let (q_start, _) = crate::stats::local_day_bounds_utc_ms(hist_start_date, tz);
        let (_, q_end) = crate::stats::local_day_bounds_utc_ms(d, tz);
        let segs = self.query_segments(q_start, q_end)?;
        let ctx = StatsContext {
            devices: &devices,
            categories: &categories,
            app_overrides: &app_overrides,
            theme,
        };
        compute_day_stats(&segs, date, iana_tz, group_by, eff.as_ref(), &ctx)
    }

    pub fn get_week_stats(
        &self,
        week_start: &str,
        iana_tz: &str,
        device_filter: Option<&BTreeSet<DeviceId>>,
    ) -> Result<WeekStats, SqrnError> {
        let (devices, categories, app_overrides, theme) = self.load_maps()?;
        let eff = Self::effective_device_filter(&devices, device_filter);
        let tz = crate::stats::parse_tz(iana_tz)?;
        let ws = crate::stats::parse_date(week_start)?;
        let prev_ws = ws.checked_sub_days(chrono::Days::new(7)).unwrap_or(ws);
        let we = ws.checked_add_days(chrono::Days::new(6)).unwrap_or(ws);
        let (q_start, _) = crate::stats::local_day_bounds_utc_ms(prev_ws, tz);
        let (_, q_end) = crate::stats::local_day_bounds_utc_ms(we, tz);
        let segs = self.query_segments(q_start, q_end)?;
        let ctx = StatsContext {
            devices: &devices,
            categories: &categories,
            app_overrides: &app_overrides,
            theme,
        };
        compute_week_stats(&segs, week_start, iana_tz, eff.as_ref(), &ctx)
    }

    pub fn get_month_stats(
        &self,
        year: i32,
        month: u32,
        iana_tz: &str,
        device_filter: Option<&BTreeSet<DeviceId>>,
    ) -> Result<MonthStats, SqrnError> {
        let (devices, categories, app_overrides, theme) = self.load_maps()?;
        let eff = Self::effective_device_filter(&devices, device_filter);
        let tz = crate::stats::parse_tz(iana_tz)?;
        let first = chrono::NaiveDate::from_ymd_opt(year, month, 1)
            .ok_or_else(|| SqrnError::InvalidDate(format!("{year}-{month:02}")))?;
        let next_m = if month == 12 {
            chrono::NaiveDate::from_ymd_opt(year + 1, 1, 1)
        } else {
            chrono::NaiveDate::from_ymd_opt(year, month + 1, 1)
        }
        .ok_or_else(|| SqrnError::InvalidDate(format!("{year}-{month:02}")))?;
        let (q_start, _) = crate::stats::local_day_bounds_utc_ms(first, tz);
        let (q_end, _) = crate::stats::local_day_bounds_utc_ms(next_m, tz);
        let segs = self.query_segments(q_start, q_end)?;
        let ctx = StatsContext {
            devices: &devices,
            categories: &categories,
            app_overrides: &app_overrides,
            theme,
        };
        compute_month_stats(&segs, year, month, iana_tz, eff.as_ref(), &ctx)
    }

    pub fn get_year_stats(
        &self,
        year: i32,
        iana_tz: &str,
        device_filter: Option<&BTreeSet<DeviceId>>,
    ) -> Result<YearStats, SqrnError> {
        let (devices, categories, app_overrides, theme) = self.load_maps()?;
        let eff = Self::effective_device_filter(&devices, device_filter);
        let tz = crate::stats::parse_tz(iana_tz)?;
        let jan1 = chrono::NaiveDate::from_ymd_opt(year, 1, 1)
            .ok_or_else(|| SqrnError::InvalidDate(year.to_string()))?;
        let next_jan1 = chrono::NaiveDate::from_ymd_opt(year + 1, 1, 1)
            .ok_or_else(|| SqrnError::InvalidDate(year.to_string()))?;
        let (q_start, _) = crate::stats::local_day_bounds_utc_ms(jan1, tz);
        let (q_end, _) = crate::stats::local_day_bounds_utc_ms(next_jan1, tz);
        let segs = self.query_segments(q_start, q_end)?;
        let ctx = StatsContext {
            devices: &devices,
            categories: &categories,
            app_overrides: &app_overrides,
            theme,
        };
        compute_year_stats(&segs, year, iana_tz, eff.as_ref(), &ctx)
    }

    pub fn get_summary_report(
        &self,
        from_utc_ms: UtcMs,
        to_utc_ms: UtcMs,
        iana_tz: &str,
        device_filter: Option<&BTreeSet<DeviceId>>,
    ) -> Result<SummaryReport, SqrnError> {
        let (devices, categories, app_overrides, theme) = self.load_maps()?;
        let eff = Self::effective_device_filter(&devices, device_filter);
        let segs = self.query_segments(from_utc_ms, to_utc_ms)?;
        let tl = compute_unified_timeline(&segs, from_utc_ms, to_utc_ms, &devices, eff.as_ref());

        // Compute top apps & category totals via a synthetic single-range day helper
        let ctx = StatsContext {
            devices: &devices,
            categories: &categories,
            app_overrides: &app_overrides,
            theme,
        };
        let total_device_time_ms: i64 = tl.device_time_ms.values().sum();
        let filtered_segs: Vec<ActivitySegment> = segs
            .into_iter()
            .filter(|s| eff.as_ref().is_none_or(|f| f.contains(&s.device_id)))
            .collect();
        let days = (((to_utc_ms - from_utc_ms).max(1) + 86_399_999) / 86_400_000) as u32;
        let beh = analyze_behaviour(&filtered_segs, iana_tz, days.max(1));
        let conf = build_confidence_report(&filtered_segs, from_utc_ms, to_utc_ms);

        // Reuse compute_day_stats's aggregation indirectly by inspecting slices
        let mut app_totals: BTreeMap<String, (String, String, i64, BTreeSet<DeviceId>, BTreeSet<Platform>)> =
            BTreeMap::new();
        let mut cat_totals_map: BTreeMap<String, i64> = BTreeMap::new();
        for sl in &tl.slices {
            let n = sl.entries.len().max(1) as i64;
            for e in &sl.entries {
                let cat_id = ctx
                    .app_overrides
                    .get(&e.app_id)
                    .map(|o| o.category_id.clone())
                    .unwrap_or_else(|| e.category.clone());
                *cat_totals_map.entry(cat_id.clone()).or_insert(0) += sl.duration_ms / n;
                let entry = app_totals
                    .entry(e.app_id.clone())
                    .or_insert_with(|| (e.app_name.clone(), cat_id, 0, BTreeSet::new(), BTreeSet::new()));
                entry.2 += sl.duration_ms;
                entry.3.insert(e.device_id.clone());
                if let Some(p) = e.platform {
                    entry.4.insert(p);
                }
            }
        }
        let cat_sum: i64 = cat_totals_map.values().sum();
        let mut category_totals: Vec<crate::types::DonutSlice> = cat_totals_map
            .into_iter()
            .map(|(cid, dur)| {
                let c = ctx.categories.get(&cid);
                let dark = c.map(|x| x.color_dark.clone()).unwrap_or_else(|| "#4B5060".into());
                let light = c.map(|x| x.color_light.clone()).unwrap_or_else(|| "#949BAD".into());
                crate::types::DonutSlice {
                    id: cid.clone(),
                    label: c.map(|x| x.name.clone()).unwrap_or(cid),
                    color: if theme == ThemeMode::Dark { dark.clone() } else { light.clone() },
                    color_dark: dark,
                    color_light: light,
                    icon_key: c.map(|x| x.icon_key.clone()),
                    duration_ms: dur,
                    share: if cat_sum > 0 { dur as f64 / cat_sum as f64 } else { 0.0 },
                }
            })
            .collect();
        category_totals.sort_by(|a, b| b.duration_ms.cmp(&a.duration_ms));

        let app_sum: i64 = app_totals.values().map(|v| v.2).sum();
        let mut top_apps: Vec<crate::types::AppUsageRow> = app_totals
            .into_iter()
            .map(|(aid, (name, cid, dur, devs, plats))| {
                let c = ctx.categories.get(&cid);
                let ov = ctx.app_overrides.get(&aid);
                let dark = ov
                    .and_then(|o| o.custom_color.clone())
                    .or_else(|| c.map(|x| x.color_dark.clone()))
                    .unwrap_or_else(|| "#4B5060".into());
                let light = ov
                    .and_then(|o| o.custom_color.clone())
                    .or_else(|| c.map(|x| x.color_light.clone()))
                    .unwrap_or_else(|| "#949BAD".into());
                crate::types::AppUsageRow {
                    app_id: aid,
                    app_name: ov.and_then(|o| o.display_name.clone()).unwrap_or(name),
                    category_id: cid.clone(),
                    category_name: c.map(|x| x.name.clone()).unwrap_or(cid),
                    color: if theme == ThemeMode::Dark { dark.clone() } else { light.clone() },
                    color_dark: dark,
                    color_light: light,
                    custom_color: ov.and_then(|o| o.custom_color.clone()),
                    icon_cache_path: ov.and_then(|o| o.icon_cache_path.clone()),
                    duration_ms: dur,
                    share: if app_sum > 0 { dur as f64 / app_sum as f64 } else { 0.0 },
                    device_ids: devs.into_iter().collect(),
                    platforms: plats.into_iter().collect(),
                }
            })
            .collect();
        top_apps.sort_by(|a, b| b.duration_ms.cmp(&a.duration_ms));

        Ok(SummaryReport {
            from_utc_ms,
            to_utc_ms,
            iana_tz: iana_tz.to_string(),
            unique_active_ms: tl.unique_active_ms,
            total_device_time_ms,
            device_time_ms: tl.device_time_ms,
            overlap_ms: tl.overlap_ms,
            top_apps,
            category_totals,
            context_switches_per_hour: beh.context_switches_per_hour,
            deep_work_blocks: beh.deep_work_blocks.len(),
            confidence_score: conf.overall_score,
        })
    }

    pub fn get_confidence_report(
        &self,
        from_utc_ms: UtcMs,
        to_utc_ms: UtcMs,
    ) -> Result<ConfidenceReport, SqrnError> {
        let segs = self.query_segments(from_utc_ms, to_utc_ms)?;
        Ok(build_confidence_report(&segs, from_utc_ms, to_utc_ms))
    }

    pub fn get_patterns(
        &self,
        days: u32,
        iana_tz: &str,
    ) -> Result<BehaviorPatterns, SqrnError> {
        let to = now_utc_ms();
        let from = to - (days.max(1) as i64) * 86_400_000;
        let segs = self.query_segments(from, to)?;
        Ok(analyze_behaviour(&segs, iana_tz, days.max(1)))
    }
}
