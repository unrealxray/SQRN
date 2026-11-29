pub mod afk;
pub mod behaviour;
pub mod categories;
pub mod clock;
pub mod confidence;
pub mod privacy;
pub mod rules;
pub mod stats;
pub mod storage;
pub mod timeline;
pub mod types;

pub use afk::{AfkConfig, AfkSignal, AfkState, AfkTracker, ClosedAfkSegment, ForegroundApp};
pub use behaviour::analyze_behaviour;
pub use categories::{default_categories, normalize_app_id, suggest_category};
pub use clock::{
    apply_clock_offset, reanchor_outbox_segments, ClockEstimate, ClockEstimator, SntpSample,
};
pub use confidence::{build_confidence_report, compute_confidence, ConfidenceInput};
pub use privacy::{apply_privacy_to_segment, evaluate_privacy, PrivacyDecision, PrivacyInput};
pub use rules::{evaluate_focus_rules, RuleDecision, RuleEvalContext, SnoozeTracker};
pub use stats::{
    compute_day_stats, compute_month_stats, compute_week_stats, compute_year_stats, StatsContext,
};
pub use storage::SqrnStore;
pub use timeline::compute_unified_timeline;
pub use types::*;

#[cfg(test)]
mod tests {
    use super::*;
    use chrono::TimeZone;
    use proptest::prelude::*;
    use std::collections::{BTreeMap, BTreeSet};

    fn utc_ms(y: i32, mo: u32, d: u32, h: u32, m: u32) -> UtcMs {
        chrono::Utc
            .with_ymd_and_hms(y, mo, d, h, m, 0)
            .single()
            .unwrap()
            .timestamp_millis()
    }

    fn make_dev(id: &str, name: &str, platform: Platform) -> Device {
        Device {
            device_id: id.to_string(),
            name: name.to_string(),
            platform,
            os_version: "test".to_string(),
            app_version: "0.1.0".to_string(),
            visible_in_stats: true,
            last_seen_utc: 1_700_000_000_000,
            clock_offset_ms: 0,
            clock_uncert_ms: 50,
            created_utc: 1_700_000_000_000,
        }
    }

    fn make_seg(
        dev: &str,
        seq: i64,
        start: UtcMs,
        end: UtcMs,
        app_id: &str,
        app_name: &str,
        cat: &str,
    ) -> ActivitySegment {
        ActivitySegment {
            segment_id: new_uuid_v7_at(start),
            device_id: dev.to_string(),
            seq_no: seq,
            boot_id: "boot-1".to_string(),
            raw_start_utc_ms: start,
            raw_end_utc_ms: end,
            start_utc_ms: start,
            end_utc_ms: end,
            duration_ms: end - start,
            iana_tz: "UTC".to_string(),
            tz_offset_min: 0,
            activity_state: ActivityState::Active,
            app_id: app_id.to_string(),
            app_name: app_name.to_string(),
            window_title: Some(format!("{app_name} Window")),
            category: cat.to_string(),
            privacy_mode: PrivacyMode::Visible,
            confidence_score: 1.0,
            confidence_flags: ConfidenceFlags::DIRECT_INPUT | ConfidenceFlags::CLOCK_VERIFIED,
            source_kind: SourceKind::Win32Hook,
            is_mirror_hint: false,
            updated_utc_ms: end,
        }
    }

    #[test]
    fn canonical_scenario_sweep_line() {
        // ARCHITECTURE.md § 5.1 Mandatory Reference Acceptance Test
        let mut devices = BTreeMap::new();
        devices.insert("win".into(), make_dev("win", "ROG Strix", Platform::Windows));
        devices.insert("and".into(), make_dev("and", "Galaxy S25", Platform::Android));

        let segs = vec![
            make_seg("win", 1, utc_ms(2026, 11, 29, 9, 0), utc_ms(2026, 11, 29, 10, 0), "md.obsidian", "Obsidian", "study"),
            make_seg("win", 2, utc_ms(2026, 11, 29, 10, 0), utc_ms(2026, 11, 29, 10, 30), "valve.steam", "Steam", "games"),
            make_seg("and", 1, utc_ms(2026, 11, 29, 10, 30), utc_ms(2026, 11, 29, 11, 30), "google.youtube", "YouTube", "ent"),
            make_seg("win", 3, utc_ms(2026, 11, 29, 10, 50), utc_ms(2026, 11, 29, 11, 30), "jetbrains.intellij", "IntelliJ IDEA", "dev"),
        ];

        let tl = compute_unified_timeline(
            &segs,
            utc_ms(2026, 11, 29, 0, 0),
            utc_ms(2026, 11, 30, 0, 0),
            &devices,
            None,
        );

        assert_eq!(tl.slices.len(), 4);
        assert_eq!(tl.unique_active_ms, 150 * 60_000);
        assert_eq!(tl.device_time_ms["win"], 130 * 60_000);
        assert_eq!(tl.device_time_ms["and"], 60 * 60_000);
        assert_eq!(tl.overlap_ms, 40 * 60_000);
        assert_eq!(tl.slices[0].duration_ms, 60 * 60_000);
        assert_eq!(tl.slices[1].duration_ms, 30 * 60_000);
        assert_eq!(tl.slices[2].duration_ms, 20 * 60_000);
        assert_eq!(tl.slices[3].duration_ms, 40 * 60_000);
        assert_eq!(tl.slices[3].kind, SliceKind::Multitasking);
    }

    #[test]
    fn afk_retroactive_trim_and_passive_media() {
        let mut tracker = AfkTracker::new(AfkConfig::default());
        let app = ForegroundApp {
            app_id: "md.obsidian".into(),
            app_name: "Obsidian".into(),
            window_title: Some("Notes".into()),
            is_mirror_hint: false,
        };
        let t0 = 1_700_000_000_000i64;
        tracker.handle_signal(AfkSignal::ForegroundChanged {
            now_mono_ms: 0,
            now_utc_ms: t0,
            last_input_mono_ms: 0,
            app: app.clone(),
        });

        // Active until mono=60_000, then idle for 180_000ms (checked at mono=240_000) without audio.
        let closed = tracker.handle_signal(AfkSignal::Tick {
            now_mono_ms: 240_000,
            now_utc_ms: t0 + 240_000,
            last_input_mono_ms: 60_000,
            audio_peak: 0.0,
            fullscreen_media: false,
        });
        assert_eq!(tracker.state(), AfkState::AfkIdle);
        assert_eq!(closed.len(), 1);
        // Retroactively trimmed back to 60_000ms — never inflated by +180s!
        assert_eq!(closed[0].duration_ms, 60_000);
        assert!(closed[0].retroactively_trimmed);

        // Resume and test passive media cap + decay split
        tracker.handle_signal(AfkSignal::ForegroundChanged {
            now_mono_ms: 300_000,
            now_utc_ms: t0 + 300_000,
            last_input_mono_ms: 300_000,
            app,
        });
        let closed_p1 = tracker.handle_signal(AfkSignal::Tick {
            now_mono_ms: 500_000,
            now_utc_ms: t0 + 500_000,
            last_input_mono_ms: 320_000,
            audio_peak: 0.25,
            fullscreen_media: false,
        });
        assert_eq!(tracker.state(), AfkState::PassiveMedia);
        assert_eq!(closed_p1.len(), 1);
        assert_eq!(closed_p1[0].activity_state, ActivityState::Active);

        // Lock cuts immediately
        let closed_lock = tracker.handle_signal(AfkSignal::SessionLock {
            now_mono_ms: 620_000,
            now_utc_ms: t0 + 620_000,
        });
        assert_eq!(tracker.state(), AfkState::AfkLocked);
        assert_eq!(closed_lock.len(), 1);
        assert_eq!(closed_lock[0].activity_state, ActivityState::PassiveMedia);
    }

    #[test]
    fn edge_privacy_drop_mask_and_incognito() {
        let store = SqrnStore::open_in_memory().unwrap();
        let dev = make_dev("win", "ROG Strix", Platform::Windows);
        store.upsert_device(&dev, false).unwrap();

        // Add DROP rule for banking and MASK rule for telegram
        store
            .upsert_privacy_rule(
                &PrivacyRule {
                    rule_id: "r-drop".into(),
                    name: "Banking".into(),
                    mode: PrivacyAction::Drop,
                    match_app_glob: Some("*bank*".into()),
                    match_title_rx: None,
                    schedule: None,
                    mask_title_only: false,
                    enabled: true,
                    version: 1,
                    deleted: false,
                    updated_utc_ms: 1000,
                },
                false,
            )
            .unwrap();
        store
            .upsert_privacy_rule(
                &PrivacyRule {
                    rule_id: "r-mask".into(),
                    name: "Telegram".into(),
                    mode: PrivacyAction::Mask,
                    match_app_glob: Some("*telegram*".into()),
                    match_title_rx: None,
                    schedule: None,
                    mask_title_only: false,
                    enabled: true,
                    version: 1,
                    deleted: false,
                    updated_utc_ms: 1000,
                },
                false,
            )
            .unwrap();

        let s_drop = make_seg("win", 1, utc_ms(2026, 11, 29, 9, 0), utc_ms(2026, 11, 29, 9, 10), "mybank.exe", "MyBank", "util");
        let d1 = store.record_segment_with_privacy(s_drop, true).unwrap();
        assert!(matches!(d1, PrivacyDecision::Drop { .. }));

        let mut s_incog = make_seg("win", 2, utc_ms(2026, 11, 29, 9, 10), utc_ms(2026, 11, 29, 9, 20), "chrome.exe", "Chrome", "browse");
        s_incog.window_title = Some("Secret - Incognito".into());
        let d2 = store.record_segment_with_privacy(s_incog, true).unwrap();
        assert!(matches!(d2, PrivacyDecision::Drop { .. }));

        let s_mask = make_seg("win", 3, utc_ms(2026, 11, 29, 9, 20), utc_ms(2026, 11, 29, 9, 40), "telegram.exe", "Telegram", "comm");
        let d3 = store.record_segment_with_privacy(s_mask, true).unwrap();
        assert!(matches!(d3, PrivacyDecision::Mask { .. }));

        let stored = store.query_segments(0, i64::MAX).unwrap();
        assert_eq!(stored.len(), 1);
        assert_eq!(stored[0].app_id, "sqrn.private");
        assert_eq!(stored[0].app_name, "Private Session");
        assert_eq!(stored[0].window_title, None);
        assert_eq!(stored[0].privacy_mode, PrivacyMode::Masked);
        // Only the 1 masked segment hit the outbox — dropped ones left zero trace!
        assert_eq!(store.count_outbox().unwrap(), 1);
    }

    #[test]
    fn sntp_clock_skew_and_reanchor() {
        let mut est = ClockEstimator::default();
        // Server is +1200ms ahead of client wall clock, RTT = 40ms
        for _ in 0..5 {
            est.record_sample(SntpSample {
                t1_client_send_ms: 10_000,
                t2_server_recv_ms: 11_220,
                t3_server_send_ms: 11_220,
                t4_client_recv_ms: 10_040,
            });
        }
        let cur = est.current_estimate();
        assert_eq!(cur.offset_ms, 1200);
        assert_eq!(cur.rtt_ms, 40);
        assert_eq!(cur.uncertainty_ms, 50);
        assert!(est.needs_reanchor());

        let seg = make_seg("win", 1, 10_000, 70_000, "md.obsidian", "Obsidian", "study");
        let mut entries = vec![OutboxEntry {
            outbox_id: 1,
            entity_type: OutboxEntityType::Segment,
            entity_id: seg.segment_id.clone(),
            payload_json: serde_json::to_string(&seg).unwrap(),
            created_utc_ms: 70_000,
            attempts: 0,
            next_retry_utc: 0,
        }];
        let n = reanchor_outbox_segments(&mut entries, "boot-1", &cur).unwrap();
        assert_eq!(n, 1);
        let updated: ActivitySegment = serde_json::from_str(&entries[0].payload_json).unwrap();
        assert_eq!(updated.start_utc_ms, 11_200);
        assert_eq!(updated.end_utc_ms, 71_200);
    }

    #[test]
    fn stats_day_week_month_year_and_custom_color() {
        let store = SqrnStore::open_in_memory().unwrap();
        store.upsert_device(&make_dev("win", "ROG Strix", Platform::Windows), false).unwrap();
        store.upsert_device(&make_dev("and", "Galaxy S25", Platform::Android), false).unwrap();

        // Assign custom color to Obsidian
        store
            .upsert_app_override(
                &AppOverride {
                    app_id: "md.obsidian".into(),
                    category_id: "study".into(),
                    custom_color: Some("#A78BFA".into()),
                    display_name: Some("Obsidian".into()),
                    icon_cache_path: None,
                    is_manual: true,
                    version: 2,
                    updated_utc_ms: 2000,
                },
                false,
            )
            .unwrap();

        store
            .record_segment_with_privacy(
                make_seg("win", 1, utc_ms(2026, 11, 29, 9, 0), utc_ms(2026, 11, 29, 10, 0), "obsidian.exe", "Obsidian", "study"),
                false,
            )
            .unwrap();
        store
            .record_segment_with_privacy(
                make_seg("and", 1, utc_ms(2026, 11, 29, 10, 0), utc_ms(2026, 11, 29, 10, 30), "youtube", "YouTube", "ent"),
                false,
            )
            .unwrap();

        let day = store.get_day_stats("2026-11-29", "UTC", GroupBy::App, None).unwrap();
        assert_eq!(day.unique_active_ms, 90 * 60_000);
        assert_eq!(day.apps[0].app_id, "md.obsidian");
        assert_eq!(day.apps[0].color, "#A78BFA");

        // Filter to Android only
        let mut only_and = BTreeSet::new();
        only_and.insert("and".to_string());
        let day_and = store
            .get_day_stats("2026-11-29", "UTC", GroupBy::Category, Some(&only_and))
            .unwrap();
        assert_eq!(day_and.unique_active_ms, 30 * 60_000);

        let wk = store.get_week_stats("2026-11-23", "UTC", None).unwrap();
        assert_eq!(wk.days.len(), 7);
        assert_eq!(wk.total_unique_active_ms, 90 * 60_000);

        let mo = store.get_month_stats(2026, 11, "UTC", None).unwrap();
        assert_eq!(mo.days.len(), 30);
        assert_eq!(mo.active_days, 1);

        let yr = store.get_year_stats(2026, "UTC", None).unwrap();
        assert_eq!(yr.grid_days.len(), 365);
        assert_eq!(yr.monthly_bars.len(), 12);
        assert_eq!(yr.total_unique_active_ms, 90 * 60_000);
    }

    #[test]
    fn focus_soft_nudge_snooze_and_hard_block() {
        let soft = FocusRule {
            rule_id: "r1".into(),
            name: "YouTube Limit".into(),
            enforcement: EnforcementMode::SoftNudge,
            target_kind: FocusTargetKind::App,
            target_apps: vec!["*youtube*".into()],
            condition: FocusCondition::DailyLimit { max_minutes: 45 },
            nudge_delay_sec: 10,
            snooze_min: 10,
            enabled: true,
            version: 1,
            deleted: false,
            updated_utc_ms: 1000,
        };
        let hard = FocusRule {
            rule_id: "r2".into(),
            name: "Steam Focus".into(),
            enforcement: EnforcementMode::HardBlock,
            target_kind: FocusTargetKind::App,
            target_apps: vec!["*steam*".into()],
            condition: FocusCondition::FocusSessionOnly { profile: None },
            nudge_delay_sec: 0,
            snooze_min: 10,
            enabled: true,
            version: 1,
            deleted: false,
            updated_utc_ms: 1000,
        };
        let rules = vec![soft, hard];
        let mut snoozes = SnoozeTracker::new();
        let now = utc_ms(2026, 11, 29, 10, 0);

        let ctx_yt = RuleEvalContext {
            app_id: "google.youtube",
            app_name: "YouTube",
            category_id: "ent",
            now_utc_ms: now,
            iana_tz: "UTC",
            app_usage_today_ms: 46 * 60_000,
            category_usage_today_ms: 46 * 60_000,
            active_focus_session: None,
        };
        assert!(matches!(
            evaluate_focus_rules(&rules, &ctx_yt, &snoozes),
            RuleDecision::SoftNudge { delay_sec: 10, .. }
        ));

        snoozes.grant_snooze("r1", now, 10);
        assert_eq!(evaluate_focus_rules(&rules, &ctx_yt, &snoozes), RuleDecision::Allow);

        let sess = FocusSession {
            session_id: "s1".into(),
            profile: "study".into(),
            started_utc_ms: now - 60_000,
            planned_end_utc_ms: Some(now + 45 * 60_000),
            ended_utc_ms: None,
            active: true,
        };
        let ctx_steam = RuleEvalContext {
            app_id: "valve.steam",
            app_name: "Steam",
            category_id: "games",
            now_utc_ms: now,
            iana_tz: "UTC",
            app_usage_today_ms: 0,
            category_usage_today_ms: 0,
            active_focus_session: Some(&sess),
        };
        assert!(matches!(
            evaluate_focus_rules(&rules, &ctx_steam, &snoozes),
            RuleDecision::HardBlock { .. }
        ));
    }

    #[test]
    fn sqlite_wal_idempotent_segment_upsert() {
        let store = SqrnStore::open_in_memory().unwrap();
        store.upsert_device(&make_dev("win", "ROG Strix", Platform::Windows), false).unwrap();
        let seg = make_seg("win", 1, utc_ms(2026, 11, 29, 9, 0), utc_ms(2026, 11, 29, 9, 30), "code.exe", "VS Code", "dev");
        assert!(store.insert_segment(&seg, true).unwrap());
        // Duplicate (device_id, seq_no) must be silently ignored (idempotent!)
        assert!(!store.insert_segment(&seg, true).unwrap());
        assert_eq!(store.query_segments(0, i64::MAX).unwrap().len(), 1);
        assert_eq!(store.count_outbox().unwrap(), 1);
    }

    proptest! {
        #[test]
        fn sweep_line_invariants(
            intervals in proptest::collection::vec((0u8..3, 0i64..1000, 1i64..200), 1..25)
        ) {
            let mut devices = BTreeMap::new();
            for d in 0..3 {
                let id = format!("d{d}");
                devices.insert(id.clone(), make_dev(&id, &id, Platform::Windows));
            }
            let segs: Vec<ActivitySegment> = intervals
                .into_iter()
                .enumerate()
                .map(|(i, (d, s, len))| {
                    make_seg(&format!("d{d}"), i as i64 + 1, s * 1000, (s + len) * 1000, "md.obsidian", "Obsidian", "study")
                })
                .collect();

            let tl = compute_unified_timeline(&segs, 0, 2_000_000, &devices, None);
            let sum_dev: i64 = tl.device_time_ms.values().sum();
            let max_dev: i64 = tl.device_time_ms.values().copied().max().unwrap_or(0);

            prop_assert!(tl.unique_active_ms <= sum_dev);
            prop_assert!(tl.unique_active_ms >= max_dev);
            for sl in &tl.slices {
                prop_assert!(sl.duration_ms > 0);
                prop_assert_eq!(sl.end_utc_ms - sl.start_utc_ms, sl.duration_ms);
            }
        }
    }
}
