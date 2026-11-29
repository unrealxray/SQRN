use std::sync::{Arc, Mutex};
use std::time::Duration;

use reqwest::Client;
use serde::{Deserialize, Serialize};
use tracing::debug;

use sqrn_core::{
    now_utc_ms, reanchor_outbox_segments, ActivitySegment, AppOverride, Category, ClockEstimate,
    ClockEstimator, Device, FocusRule, OutboxEntityType, PrivacyRule, SntpSample, SqrnStore,
    SyncDeltaPayload, UiPreference,
};

#[derive(Debug, Clone)]
pub struct SyncClientConfig {
    pub server_url: String,
    pub device_id: String,
    pub boot_id: String,
    pub auth_token: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct SyncCycleReport {
    pub clock_estimate: ClockEstimate,
    pub pushed_count: usize,
    pub pulled_segments: usize,
    pub pulled_cursor: u64,
    pub latency_ms: i64,
}

#[derive(Debug, Deserialize)]
struct ServerTime {
    t2_server_recv_ms: i64,
    t3_server_send_ms: i64,
}

#[derive(Debug, Serialize)]
struct PushPayload {
    device_id: String,
    devices: Vec<Device>,
    segments: Vec<ActivitySegment>,
    categories: Vec<Category>,
    app_overrides: Vec<AppOverride>,
    ui_preferences: Vec<UiPreference>,
    privacy_rules: Vec<PrivacyRule>,
    focus_rules: Vec<FocusRule>,
}

#[derive(Debug, Deserialize)]
struct PushResp {
    accepted: usize,
    #[allow(dead_code)]
    latest_cursor: u64,
}

pub struct SyncClient {
    store: Arc<SqrnStore>,
    config: SyncClientConfig,
    http: Client,
    clock: Mutex<ClockEstimator>,
}

impl SyncClient {
    pub fn new(store: Arc<SqrnStore>, config: SyncClientConfig) -> anyhow::Result<Self> {
        let http = Client::builder()
            .timeout(Duration::from_secs(10))
            .no_proxy() // Safe for local/Tailscale endpoints even when system proxy is active
            .build()?;
        Ok(Self {
            store,
            config,
            http,
            clock: Mutex::new(ClockEstimator::default()),
        })
    }

    fn apply_auth(&self, req: reqwest::RequestBuilder) -> reqwest::RequestBuilder {
        if let Some(tok) = self.config.auth_token.as_deref().filter(|s| !s.is_empty()) {
            req.bearer_auth(tok)
        } else {
            req
        }
    }

    /// Runs SNTP 4-timestamp handshake against `GET /v1/time` and updates rolling median offset.
    pub async fn sync_clock(&self) -> anyhow::Result<ClockEstimate> {
        let url = format!("{}/v1/time", self.config.server_url.trim_end_matches('/'));
        let t1 = now_utc_ms();
        let resp: ServerTime = self.apply_auth(self.http.get(&url)).send().await?.error_for_status()?.json().await?;
        let t4 = now_utc_ms();

        let est = self.clock.lock().unwrap().record_sample(SntpSample {
            t1_client_send_ms: t1,
            t2_server_recv_ms: resp.t2_server_recv_ms,
            t3_server_send_ms: resp.t3_server_send_ms,
            t4_client_recv_ms: t4,
        });
        Ok(est)
    }

    /// Full fast-sync cycle: SNTP handshake -> re-anchor outbox if skew > 500ms -> push -> pull.
    pub async fn sync_once(&self) -> anyhow::Result<SyncCycleReport> {
        let start = now_utc_ms();
        let est = self.sync_clock().await?;

        // Re-anchor unconfirmed segments from current boot if clock skew exceeds 500ms
        let mut pending = self.store.pending_outbox(500)?;
        if est.offset_ms.abs() > sqrn_core::clock::REANCHOR_THRESHOLD_MS && !pending.is_empty() {
            let reanchored = reanchor_outbox_segments(&mut pending, &self.config.boot_id, &est)?;
            if reanchored > 0 {
                for entry in &pending {
                    if entry.entity_type == OutboxEntityType::Segment {
                        self.store
                            .update_outbox_payload(entry.outbox_id, &entry.payload_json)?;
                    }
                }
            }
        }

        // Push outbox batch
        let mut pushed_count = 0usize;
        if !pending.is_empty() {
            let mut batch = PushPayload {
                device_id: self.config.device_id.clone(),
                devices: Vec::new(),
                segments: Vec::new(),
                categories: Vec::new(),
                app_overrides: Vec::new(),
                ui_preferences: Vec::new(),
                privacy_rules: Vec::new(),
                focus_rules: Vec::new(),
            };
            let mut ids = Vec::with_capacity(pending.len());
            for entry in &pending {
                ids.push(entry.outbox_id);
                match entry.entity_type {
                    OutboxEntityType::Device => {
                        if let Ok(v) = serde_json::from_str(&entry.payload_json) {
                            batch.devices.push(v);
                        }
                    }
                    OutboxEntityType::Segment => {
                        if let Ok(v) = serde_json::from_str(&entry.payload_json) {
                            batch.segments.push(v);
                        }
                    }
                    OutboxEntityType::Category => {
                        if let Ok(v) = serde_json::from_str(&entry.payload_json) {
                            batch.categories.push(v);
                        }
                    }
                    OutboxEntityType::AppOverride => {
                        if let Ok(v) = serde_json::from_str(&entry.payload_json) {
                            batch.app_overrides.push(v);
                        }
                    }
                    OutboxEntityType::UiPreference => {
                        if let Ok(v) = serde_json::from_str(&entry.payload_json) {
                            batch.ui_preferences.push(v);
                        }
                    }
                    OutboxEntityType::PrivacyRule => {
                        if let Ok(v) = serde_json::from_str(&entry.payload_json) {
                            batch.privacy_rules.push(v);
                        }
                    }
                    OutboxEntityType::FocusRule => {
                        if let Ok(v) = serde_json::from_str(&entry.payload_json) {
                            batch.focus_rules.push(v);
                        }
                    }
                }
            }

            let push_url = format!("{}/v1/sync/push", self.config.server_url.trim_end_matches('/'));
            let resp: PushResp = self
                .apply_auth(self.http.post(&push_url).json(&batch))
                .send()
                .await?
                .error_for_status()?
                .json()
                .await?;
            pushed_count = resp.accepted;
            self.store.ack_outbox(&ids)?;
        }

        // Pull remote deltas
        let since: u64 = self
            .store
            .get_sync_state("pull_cursor")?
            .and_then(|v| v.parse().ok())
            .unwrap_or(0);
        let pull_url = format!(
            "{}/v1/sync/pull?since_cursor={}&exclude_device={}&limit=500",
            self.config.server_url.trim_end_matches('/'),
            since,
            self.config.device_id
        );
        let delta: SyncDeltaPayload = self
            .apply_auth(self.http.get(&pull_url))
            .send()
            .await?
            .error_for_status()?
            .json()
            .await?;

        let pulled_segments = self.apply_remote_delta(&delta)?;
        self.store
            .set_sync_state("pull_cursor", &delta.cursor.to_string())?;
        self.store
            .set_sync_state("last_sync_utc", &now_utc_ms().to_string())?;

        let latency_ms = (now_utc_ms() - start).max(1);
        debug!("sync_once complete: pushed={pushed_count} pulled_segs={pulled_segments} cursor={}", delta.cursor);
        Ok(SyncCycleReport {
            clock_estimate: est,
            pushed_count,
            pulled_segments,
            pulled_cursor: delta.cursor,
            latency_ms,
        })
    }

    fn apply_remote_delta(&self, delta: &SyncDeltaPayload) -> anyhow::Result<usize> {
        for d in &delta.devices {
            self.store.upsert_device(d, false)?;
        }
        for c in &delta.categories {
            self.store.upsert_category(c, false)?;
        }
        for o in &delta.app_overrides {
            self.store.upsert_app_override(o, false)?;
        }
        for p in &delta.ui_preferences {
            self.store.upsert_preference_lww(p)?;
        }
        for r in &delta.privacy_rules {
            self.store.upsert_privacy_rule(r, false)?;
        }
        for r in &delta.focus_rules {
            self.store.upsert_focus_rule(r, false)?;
        }
        let mut inserted = 0usize;
        for seg in &delta.segments {
            if self.store.insert_segment(seg, false)? {
                inserted += 1;
            }
        }
        Ok(inserted)
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use chrono::TimeZone;
    use sqrn_core::{
        new_uuid_v7_at, ActivityState, ConfidenceFlags, GroupBy, Platform, PrivacyMode, SourceKind,
    };
    use sqrn_sync_server::{build_router, SqliteSyncStore, SyncAppState};

    fn utc_ms(y: i32, mo: u32, d: u32, h: u32, m: u32) -> i64 {
        chrono::Utc
            .with_ymd_and_hms(y, mo, d, h, m, 0)
            .single()
            .unwrap()
            .timestamp_millis()
    }

    #[tokio::test]
    async fn two_device_delta_sync_converges_canonical_scenario() {
        // Spin up real Axum sync server on random loopback port
        let srv_store = Arc::new(SqliteSyncStore::open_in_memory().unwrap());
        let router = build_router(SyncAppState::new(srv_store, Some("secret-tok".into())));
        let listener = tokio::net::TcpListener::bind("127.0.0.1:0").await.unwrap();
        let addr = listener.local_addr().unwrap();
        tokio::spawn(async move {
            axum::serve(listener, router).await.unwrap();
        });
        let server_url = format!("http://{addr}");

        // Device A (Windows) & Device B (Android)
        let store_win = Arc::new(SqrnStore::open_in_memory().unwrap());
        let store_and = Arc::new(SqrnStore::open_in_memory().unwrap());

        let dev_win = Device {
            device_id: "win-1".into(),
            name: "ROG Strix".into(),
            platform: Platform::Windows,
            os_version: "Win11".into(),
            app_version: "0.1.0".into(),
            visible_in_stats: true,
            last_seen_utc: 1000,
            clock_offset_ms: 0,
            clock_uncert_ms: 50,
            created_utc: 1000,
        };
        let dev_and = Device {
            device_id: "and-1".into(),
            name: "Galaxy S25".into(),
            platform: Platform::Android,
            os_version: "Android 16".into(),
            app_version: "0.1.0".into(),
            visible_in_stats: true,
            last_seen_utc: 1000,
            clock_offset_ms: 0,
            clock_uncert_ms: 50,
            created_utc: 1000,
        };
        store_win.upsert_device(&dev_win, true).unwrap();
        store_and.upsert_device(&dev_and, true).unwrap();

        // Windows records IntelliJ 10:50-11:30 (40m); Android records YouTube 10:30-11:30 (60m)
        let seg_win = ActivitySegment {
            segment_id: new_uuid_v7_at(utc_ms(2026, 11, 29, 10, 50)),
            device_id: "win-1".into(),
            seq_no: 1,
            boot_id: "b-win".into(),
            raw_start_utc_ms: utc_ms(2026, 11, 29, 10, 50),
            raw_end_utc_ms: utc_ms(2026, 11, 29, 11, 30),
            start_utc_ms: utc_ms(2026, 11, 29, 10, 50),
            end_utc_ms: utc_ms(2026, 11, 29, 11, 30),
            duration_ms: 40 * 60_000,
            iana_tz: "UTC".into(),
            tz_offset_min: 0,
            activity_state: ActivityState::Active,
            app_id: "jetbrains.intellij".into(),
            app_name: "IntelliJ IDEA".into(),
            window_title: Some("SQRN".into()),
            category: "dev".into(),
            privacy_mode: PrivacyMode::Visible,
            confidence_score: 1.0,
            confidence_flags: ConfidenceFlags::DIRECT_INPUT,
            source_kind: SourceKind::Win32Hook,
            is_mirror_hint: false,
            updated_utc_ms: utc_ms(2026, 11, 29, 11, 30),
        };
        let seg_and = ActivitySegment {
            segment_id: new_uuid_v7_at(utc_ms(2026, 11, 29, 10, 30)),
            device_id: "and-1".into(),
            seq_no: 1,
            boot_id: "b-and".into(),
            raw_start_utc_ms: utc_ms(2026, 11, 29, 10, 30),
            raw_end_utc_ms: utc_ms(2026, 11, 29, 11, 30),
            start_utc_ms: utc_ms(2026, 11, 29, 10, 30),
            end_utc_ms: utc_ms(2026, 11, 29, 11, 30),
            duration_ms: 60 * 60_000,
            iana_tz: "UTC".into(),
            tz_offset_min: 0,
            activity_state: ActivityState::Active,
            app_id: "google.youtube".into(),
            app_name: "YouTube".into(),
            window_title: None,
            category: "ent".into(),
            privacy_mode: PrivacyMode::Visible,
            confidence_score: 0.95,
            confidence_flags: ConfidenceFlags::OS_USAGE_EVENTS,
            source_kind: SourceKind::AndroidUsageEvents,
            is_mirror_hint: false,
            updated_utc_ms: utc_ms(2026, 11, 29, 11, 30),
        };

        store_win.record_segment_with_privacy(seg_win, true).unwrap();
        store_and.record_segment_with_privacy(seg_and, true).unwrap();

        let client_win = SyncClient::new(
            store_win.clone(),
            SyncClientConfig {
                server_url: server_url.clone(),
                device_id: "win-1".into(),
                boot_id: "b-win".into(),
                auth_token: Some("secret-tok".into()),
            },
        )
        .unwrap();
        let client_and = SyncClient::new(
            store_and.clone(),
            SyncClientConfig {
                server_url,
                device_id: "and-1".into(),
                boot_id: "b-and".into(),
                auth_token: Some("secret-tok".into()),
            },
        )
        .unwrap();

        // Android pushes -> Windows pushes & pulls -> Android pulls
        let r1 = client_and.sync_once().await.unwrap();
        assert_eq!(r1.pushed_count, 2);
        let r2 = client_win.sync_once().await.unwrap();
        assert_eq!(r2.pushed_count, 2);
        assert_eq!(r2.pulled_segments, 1);
        let r3 = client_and.sync_once().await.unwrap();
        assert_eq!(r3.pulled_segments, 1);

        // Both devices now compute IDENTICAL cross-device stats: 60m unique, 40m overlap!
        let stats_win = store_win
            .get_day_stats("2026-11-29", "UTC", GroupBy::Category, None)
            .unwrap();
        let stats_and = store_and
            .get_day_stats("2026-11-29", "UTC", GroupBy::Category, None)
            .unwrap();
        assert_eq!(stats_win.unique_active_ms, 60 * 60_000);
        assert_eq!(stats_win.overlap_ms, 40 * 60_000);
        assert_eq!(stats_win.unique_active_ms, stats_and.unique_active_ms);
        assert_eq!(stats_win.overlap_ms, stats_and.overlap_ms);
    }
}
