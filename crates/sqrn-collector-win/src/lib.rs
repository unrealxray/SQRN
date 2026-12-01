pub mod icons;
pub mod win32;

use std::collections::HashMap;
use std::path::PathBuf;
use std::sync::{Arc, Mutex};
use std::time::Duration;

use chrono::Local;
use serde::{Deserialize, Serialize};
use tokio::sync::broadcast;
use tracing::{debug, info, warn};

use sqrn_core::{
    categories::{is_mirror_app, normalize_app_id, suggest_category},
    compute_confidence, evaluate_focus_rules, new_uuid_v4, new_uuid_v7_at, now_utc_ms,
    ActivitySegment, AfkConfig, AfkSignal, AfkTracker, ClosedAfkSegment, ConfidenceInput, Device,
    ForegroundApp, GroupBy, Platform, PrivacyMode, RuleDecision, RuleEvalContext, SnoozeTracker,
    SourceKind, SqrnStore,
};

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct CollectorConfig {
    pub device_id: String,
    pub device_name: String,
    pub iana_tz: String,
    pub poll_interval_ms: u64,
    pub icon_cache_dir: PathBuf,
    pub afk_config: AfkConfig,
}

impl CollectorConfig {
    pub fn default_for_local_pc(icon_cache_dir: PathBuf) -> Self {
        let hostname = std::env::var("COMPUTERNAME").unwrap_or_else(|_| "Windows PC".to_string());
        Self {
            device_id: new_uuid_v4(),
            device_name: hostname,
            iana_tz: detect_local_iana_tz(),
            poll_interval_ms: 1000,
            icon_cache_dir,
            afk_config: AfkConfig::default(),
        }
    }
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(tag = "type", rename_all = "snake_case")]
pub enum CollectorEvent {
    ActivityChanged {
        app_id: String,
        app_name: String,
        category_id: String,
    },
    SoftNudgeTriggered {
        rule_id: String,
        rule_name: String,
        app_id: String,
        app_name: String,
        delay_sec: u32,
        snooze_min: u32,
        used_today_min: u32,
        reason: String,
        hwnd_raw: isize,
    },
    HardBlockEnforced {
        rule_id: String,
        rule_name: String,
        app_id: String,
        app_name: String,
        reason: String,
    },
}

pub struct WindowsCollector {
    store: Arc<SqrnStore>,
    config: CollectorConfig,
    boot_id: String,
    tracker: Mutex<AfkTracker>,
    snoozes: Mutex<SnoozeTracker>,
    last_nudge_utc: Mutex<HashMap<String, i64>>,
    events_tx: broadcast::Sender<CollectorEvent>,
    current_app: Mutex<Option<(String, String)>>,
}

impl WindowsCollector {
    pub fn new(store: Arc<SqrnStore>, config: CollectorConfig) -> anyhow::Result<Self> {
        let now = now_utc_ms();
        let dev = Device {
            device_id: config.device_id.clone(),
            name: config.device_name.clone(),
            platform: Platform::Windows,
            os_version: "Windows 11".to_string(),
            app_version: env!("CARGO_PKG_VERSION").to_string(),
            visible_in_stats: true,
            last_seen_utc: now,
            clock_offset_ms: 0,
            clock_uncert_ms: 5000,
            created_utc: now,
        };
        store.upsert_device(&dev, true)?;

        let (events_tx, _) = broadcast::channel(64);
        Ok(Self {
            store,
            tracker: Mutex::new(AfkTracker::new(config.afk_config.clone())),
            snoozes: Mutex::new(SnoozeTracker::new()),
            last_nudge_utc: Mutex::new(HashMap::new()),
            boot_id: new_uuid_v4(),
            config,
            events_tx,
            current_app: Mutex::new(None),
        })
    }

    pub fn subscribe(&self) -> broadcast::Receiver<CollectorEvent> {
        self.events_tx.subscribe()
    }

    pub fn grant_soft_nudge_snooze(&self, rule_id: &str, snooze_min: u32) {
        if let Ok(mut s) = self.snoozes.lock() {
            s.grant_snooze(rule_id, now_utc_ms(), snooze_min);
        }
        if let Ok(mut sent) = self.last_nudge_utc.lock() {
            sent.remove(rule_id);
        }
    }

    pub fn clear_nudge_cooldowns(&self) {
        if let Ok(mut sent) = self.last_nudge_utc.lock() {
            sent.clear();
        }
    }

    pub fn current_activity(&self) -> Option<(String, String)> {
        self.current_app.lock().ok().and_then(|g| g.clone())
    }

    /// Runs a single polling tick (also callable directly from unit/integration tests).
    pub fn poll_once(&self) -> anyhow::Result<()> {
        let paused = self
            .store
            .get_sync_state("tracking_paused")?
            .is_some_and(|v| v.eq_ignore_ascii_case("true"));
        if paused {
            let now_mono = win32::monotonic_ms();
            let closed = self
                .tracker
                .lock()
                .unwrap()
                .handle_signal(AfkSignal::Shutdown {
                    now_mono_ms: now_mono,
                    now_utc_ms: now_utc_ms(),
                });
            self.persist_closed_segments(closed)?;
            return Ok(());
        }

        let now_mono = win32::monotonic_ms();
        let now_utc = now_utc_ms();
        let idle_ms = win32::idle_duration_ms();
        let last_input_mono = (now_mono - idle_ms).max(0);

        if let Some(fg) = win32::active_foreground() {
            let exe_lower = fg.exe_name.to_lowercase();
            if exe_lower == "lockapp.exe" || exe_lower == "logonui.exe" {
                let closed = self
                    .tracker
                    .lock()
                    .unwrap()
                    .handle_signal(AfkSignal::SessionLock {
                        now_mono_ms: now_mono,
                        now_utc_ms: now_utc,
                    });
                self.persist_closed_segments(closed)?;
                return Ok(());
            }

            let app_id = normalize_app_id(&fg.exe_name);
            let app_name = friendly_app_name(&fg.exe_name, &app_id);

            // Best-effort extract & cache official native .exe icon and always register app + display_name
            let cached_icon = fg.exe_path.as_ref().and_then(|exe_path| {
                icons::extract_and_cache_icon(exe_path, &app_id, &self.config.icon_cache_dir)
            });
            let _ = self.store.register_observed_app(
                &app_id,
                &app_name,
                cached_icon.as_deref().and_then(|p| p.to_str()),
            );

            let mirror = is_mirror_app(&app_id, &app_name);
            let fg_app = ForegroundApp {
                app_id: app_id.clone(),
                app_name: app_name.clone(),
                window_title: fg.window_title.clone(),
                is_mirror_hint: mirror,
            };

            let closed = self
                .tracker
                .lock()
                .unwrap()
                .handle_signal(AfkSignal::ForegroundChanged {
                    now_mono_ms: now_mono,
                    now_utc_ms: now_utc,
                    last_input_mono_ms: last_input_mono,
                    app: fg_app,
                });
            self.persist_closed_segments(closed)?;

            let mut cur = self.current_app.lock().unwrap();
            let changed = cur.as_ref().is_none_or(|(id, _)| id != &app_id);
            if changed {
                *cur = Some((app_id.clone(), app_name.clone()));
                let cat = self
                    .store
                    .get_app_override(&app_id)?
                    .map(|o| o.category_id)
                    .unwrap_or_else(|| suggest_category(&app_id, &app_name).to_string());
                let _ = self.events_tx.send(CollectorEvent::ActivityChanged {
                    app_id: app_id.clone(),
                    app_name: app_name.clone(),
                    category_id: cat,
                });
            }
            drop(cur);

            // Evaluate local user-space blocking rules (never self-block SQRN itself)
            if fg.pid != std::process::id() && app_id != "sqrn-desktop" {
                self.evaluate_and_enforce(&app_id, &app_name, fg.hwnd_raw, now_mono, now_utc)?;
            }
        }

        let audio_peak = win32::max_active_audio_peak();
        let (closed_tick, checkpoint) = {
            let mut tr = self.tracker.lock().unwrap();
            let ct = tr.handle_signal(AfkSignal::Tick {
                now_mono_ms: now_mono,
                now_utc_ms: now_utc,
                last_input_mono_ms: last_input_mono,
                audio_peak,
                fullscreen_media: false,
            });
            // Periodically checkpoint actively used segment (every 10s when user is active)
            // so real-time UI & DailyLimit rules stay fresh even without window switching.
            let cp = tr.checkpoint_active(now_mono, now_utc, last_input_mono, 10_000);
            (ct, cp)
        };
        self.persist_closed_segments(closed_tick)?;
        if let Some(cp_seg) = checkpoint {
            self.persist_closed_segments(vec![cp_seg])?;
        }
        Ok(())
    }

    fn evaluate_and_enforce(
        &self,
        app_id: &str,
        app_name: &str,
        hwnd_raw: isize,
        now_mono: i64,
        now_utc: i64,
    ) -> anyhow::Result<()> {
        let rules = self.store.list_focus_rules(false)?;
        if rules.is_empty() {
            return Ok(());
        }
        let cat_id = self
            .store
            .get_app_override(app_id)?
            .map(|o| o.category_id)
            .unwrap_or_else(|| suggest_category(app_id, app_name).to_string());

        let today = Local::now().format("%Y-%m-%d").to_string();
        let in_flight_ms = self
            .tracker
            .lock()
            .unwrap()
            .open_elapsed_ms(now_mono)
            .filter(|(open_id, _)| *open_id == app_id)
            .map(|(_, ms)| ms)
            .unwrap_or(0);

        let (app_ms, cat_ms) = match self.store.get_day_stats(
            &today,
            &self.config.iana_tz,
            GroupBy::Category,
            None,
        ) {
            Ok(stats) => {
                let am = stats
                    .apps
                    .iter()
                    .find(|a| a.app_id == app_id)
                    .map(|a| a.duration_ms)
                    .unwrap_or(0)
                    + in_flight_ms;
                let cm = stats
                    .donut_slices
                    .iter()
                    .find(|s| s.id == cat_id)
                    .map(|s| s.duration_ms)
                    .unwrap_or(0)
                    + in_flight_ms;
                (am, cm)
            }
            Err(_) => (in_flight_ms, in_flight_ms),
        };

        let active_sess = self.store.active_focus_session()?;
        let mut snoozes = self.snoozes.lock().unwrap();
        snoozes.clear_expired(now_utc);

        let ctx = RuleEvalContext {
            app_id,
            app_name,
            category_id: &cat_id,
            now_utc_ms: now_utc,
            iana_tz: &self.config.iana_tz,
            app_usage_today_ms: app_ms,
            category_usage_today_ms: cat_ms,
            active_focus_session: active_sess.as_ref(),
        };

        match evaluate_focus_rules(&rules, &ctx, &snoozes) {
            RuleDecision::Allow => {}
            RuleDecision::SoftNudge {
                rule_id,
                rule_name,
                delay_sec,
                snooze_min,
                reason,
            } => {
                // Cooldown prevents re-emitting and resetting the 10s countdown every 1s tick
                let mut sent_map = self.last_nudge_utc.lock().unwrap();
                let recently_sent = sent_map
                    .get(&rule_id)
                    .is_some_and(|&ts| now_utc - ts < 12_000);
                if !recently_sent {
                    sent_map.insert(rule_id.clone(), now_utc);
                    debug!("Soft Nudge triggered for {app_name} by rule {rule_name}");
                    let _ = self.events_tx.send(CollectorEvent::SoftNudgeTriggered {
                        rule_id,
                        rule_name,
                        app_id: app_id.to_string(),
                        app_name: app_name.to_string(),
                        delay_sec,
                        snooze_min,
                        used_today_min: (app_ms / 60_000).max(0) as u32,
                        reason,
                        hwnd_raw,
                    });
                }
            }
            RuleDecision::HardBlock {
                rule_id,
                rule_name,
                reason,
            } => {
                info!("Hard User-Space Block enforced on {app_name} ({reason})");
                let _ = win32::enforce_hard_block_window(hwnd_raw);
                let _ = self.events_tx.send(CollectorEvent::HardBlockEnforced {
                    rule_id,
                    rule_name,
                    app_id: app_id.to_string(),
                    app_name: app_name.to_string(),
                    reason,
                });
            }
        }
        Ok(())
    }

    pub fn flush_shutdown(&self) -> anyhow::Result<()> {
        let closed = self
            .tracker
            .lock()
            .unwrap()
            .handle_signal(AfkSignal::Shutdown {
                now_mono_ms: win32::monotonic_ms(),
                now_utc_ms: now_utc_ms(),
            });
        self.persist_closed_segments(closed)
    }

    fn persist_closed_segments(&self, closed: Vec<ClosedAfkSegment>) -> anyhow::Result<()> {
        if closed.is_empty() {
            return Ok(());
        }
        let tz_offset_min = Local::now().offset().local_minus_utc() / 60;
        let devices = self.store.list_devices()?;
        let (clock_offset_ms, clock_uncert_ms) = devices
            .iter()
            .find(|d| d.device_id == self.config.device_id)
            .map(|d| (d.clock_offset_ms, d.clock_uncert_ms))
            .unwrap_or((0, 5000));

        for c in closed {
            let seq_no = self.store.next_seq_no(&self.config.device_id)?;
            let (score, flags) = compute_confidence(&ConfidenceInput {
                source_kind: SourceKind::Win32Hook,
                activity_state: c.activity_state,
                passive_elapsed_ms: c.passive_elapsed_ms,
                clock_uncertainty_ms: clock_uncert_ms,
                gap_recovered: false,
                privacy_masked: false,
                retroactively_trimmed: c.retroactively_trimmed,
            });
            let start_utc = c.raw_start_utc_ms + clock_offset_ms;
            let end_utc = c.raw_end_utc_ms + clock_offset_ms;
            let seg = ActivitySegment {
                segment_id: new_uuid_v7_at(start_utc),
                device_id: self.config.device_id.clone(),
                seq_no,
                boot_id: self.boot_id.clone(),
                raw_start_utc_ms: c.raw_start_utc_ms,
                raw_end_utc_ms: c.raw_end_utc_ms,
                start_utc_ms: start_utc,
                end_utc_ms: end_utc,
                duration_ms: c.duration_ms,
                iana_tz: self.config.iana_tz.clone(),
                tz_offset_min,
                activity_state: c.activity_state,
                app_id: c.app_id,
                app_name: c.app_name,
                window_title: c.window_title,
                category: "uncategorized".to_string(),
                privacy_mode: PrivacyMode::Visible,
                confidence_score: score,
                confidence_flags: flags,
                source_kind: SourceKind::Win32Hook,
                is_mirror_hint: c.is_mirror_hint,
                updated_utc_ms: now_utc_ms(),
            };
            let _ = self.store.record_segment_with_privacy(seg, true)?;
        }
        Ok(())
    }

    pub async fn run_loop(self: Arc<Self>, mut shutdown_rx: tokio::sync::watch::Receiver<bool>) {
        let interval = Duration::from_millis(self.config.poll_interval_ms.max(250));
        loop {
            tokio::select! {
                _ = shutdown_rx.changed() => {
                    if *shutdown_rx.borrow() {
                        let _ = self.flush_shutdown();
                        break;
                    }
                }
                _ = tokio::time::sleep(interval) => {
                    if let Err(e) = self.poll_once() {
                        warn!("collector poll error: {e}");
                    }
                }
            }
        }
    }
}

pub fn friendly_app_name(raw_exe: &str, canonical_id: &str) -> String {
    match canonical_id {
        "jetbrains.intellij" => "IntelliJ IDEA".into(),
        "microsoft.vscode" => "VS Code".into(),
        "md.obsidian" => "Obsidian".into(),
        "google.chrome" => "Chrome".into(),
        "microsoft.edge" => "Microsoft Edge".into(),
        "mozilla.firefox" => "Firefox".into(),
        "telegram.desktop" => "Telegram".into(),
        "tencent.wechat" => "WeChat".into(),
        "valve.steam" => "Steam".into(),
        "anki.desktop" => "Anki".into(),
        "notion.app" => "Notion".into(),
        "discord.app" => "Discord".into(),
        "spotify.app" => "Spotify".into(),
        "figma.app" => "Figma".into(),
        "octa.praytime" => "Praytime".into(),
        _ => {
            let base = raw_exe
                .strip_suffix(".exe")
                .or_else(|| raw_exe.strip_suffix(".EXE"))
                .unwrap_or(raw_exe);
            let mut chars = base.chars();
            match chars.next() {
                Some(first) => first.to_uppercase().collect::<String>() + chars.as_str(),
                None => "Unknown".into(),
            }
        }
    }
}

pub fn detect_local_iana_tz() -> String {
    let offset_min = Local::now().offset().local_minus_utc() / 60;
    match offset_min {
        480 => "Asia/Shanghai".into(),
        300 => "Asia/Ashgabat".into(),
        180 => "Europe/Moscow".into(),
        0 => "UTC".into(),
        _ => "UTC".into(),
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn collector_registers_device_and_friendly_names() {
        let store = Arc::new(SqrnStore::open_in_memory().unwrap());
        let dir = tempfile::tempdir().unwrap();
        let cfg = CollectorConfig::default_for_local_pc(dir.path().to_path_buf());
        let collector = WindowsCollector::new(store.clone(), cfg).unwrap();
        assert_eq!(store.list_devices().unwrap().len(), 1);
        assert_eq!(
            friendly_app_name("idea64.exe", "jetbrains.intellij"),
            "IntelliJ IDEA"
        );
        assert_eq!(friendly_app_name("notepad.exe", "util.notepad"), "Notepad");
        collector.flush_shutdown().unwrap();
    }
}
