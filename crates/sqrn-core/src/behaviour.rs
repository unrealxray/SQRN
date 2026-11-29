use std::collections::BTreeMap;

use chrono::{TimeZone, Timelike, Utc};
use chrono_tz::Tz;

use crate::categories::{CAT_DEV, CAT_STUDY, CAT_WORK};
use crate::types::{
    ActivitySegment, ActivityState, AppTransition, BehaviorPatterns, DeepWorkBlock,
    HourlyFocusBucket,
};

pub const MIN_DEEP_WORK_MS: i64 = 25 * 60 * 1000;
pub const MAX_DEEP_WORK_GAP_MS: i64 = 2 * 60 * 1000;
pub const MAX_TRANSITION_GAP_MS: i64 = 5 * 60 * 1000;

fn is_focus_category(cat: &str) -> bool {
    matches!(cat, CAT_DEV | CAT_STUDY | CAT_WORK)
}

pub fn analyze_behaviour(
    segments: &[ActivitySegment],
    iana_tz: &str,
    days_analyzed: u32,
) -> BehaviorPatterns {
    let tz: Tz = iana_tz.parse().unwrap_or(chrono_tz::UTC);

    let mut ordered: Vec<&ActivitySegment> = segments
        .iter()
        .filter(|s| s.activity_state != ActivityState::Afk && s.duration_ms > 0)
        .collect();
    ordered.sort_by_key(|s| (s.start_utc_ms, s.end_utc_ms));

    let mut total_active_ms: i64 = 0;
    let mut total_context_switches: u32 = 0;
    let mut hourly_active = [0i64; 24];
    let mut hourly_deep = [0i64; 24];
    let mut transitions: BTreeMap<(String, String), (String, String, u32, i64)> = BTreeMap::new();

    // Track per-device previous app for context switches and transitions.
    let mut last_by_device: BTreeMap<&str, &ActivitySegment> = BTreeMap::new();

    // Track deep-work block aggregation.
    let mut deep_work_blocks: Vec<DeepWorkBlock> = Vec::new();
    let mut cur_dw: Option<(i64, i64, BTreeMap<String, i64>, BTreeMap<String, (String, i64)>)> =
        None;

    let flush_dw = |cur: &mut Option<(
        i64,
        i64,
        BTreeMap<String, i64>,
        BTreeMap<String, (String, i64)>,
    )>,
                    blocks: &mut Vec<DeepWorkBlock>| {
        if let Some((start, end, cats, apps)) = cur.take() {
            let dur = end - start;
            if dur >= MIN_DEEP_WORK_MS {
                let primary_category = cats
                    .into_iter()
                    .max_by_key(|(_, d)| *d)
                    .map(|(k, _)| k)
                    .unwrap_or_else(|| CAT_DEV.to_string());
                let (primary_app_id, primary_app_name) = apps
                    .into_iter()
                    .max_by_key(|(_, (_, d))| *d)
                    .map(|(id, (name, _))| (id, name))
                    .unwrap_or_else(|| ("unknown".to_string(), "Unknown".to_string()));
                blocks.push(DeepWorkBlock {
                    start_utc_ms: start,
                    end_utc_ms: end,
                    duration_ms: dur,
                    primary_category,
                    primary_app_id,
                    primary_app_name,
                });
            }
        }
    };

    for seg in &ordered {
        total_active_ms += seg.duration_ms;

        if let Some(dt) = Utc.timestamp_millis_opt(seg.start_utc_ms).single() {
            let hour = dt.with_timezone(&tz).hour() as usize;
            hourly_active[hour] += seg.duration_ms;
            if is_focus_category(&seg.category) {
                hourly_deep[hour] += seg.duration_ms;
            }
        }

        if let Some(prev) = last_by_device.insert(seg.device_id.as_str(), seg) {
            let gap = (seg.start_utc_ms - prev.end_utc_ms).max(0);
            if prev.app_id != seg.app_id && gap <= MAX_TRANSITION_GAP_MS {
                total_context_switches += 1;
                let key = (prev.app_id.clone(), seg.app_id.clone());
                let entry = transitions.entry(key).or_insert_with(|| {
                    (prev.app_name.clone(), seg.app_name.clone(), 0, 0)
                });
                entry.2 += 1;
                entry.3 += gap;
            }
        }

        if is_focus_category(&seg.category) {
            let can_extend = cur_dw
                .as_ref()
                .is_some_and(|(_, end, _, _)| seg.start_utc_ms - *end <= MAX_DEEP_WORK_GAP_MS);
            if !can_extend {
                flush_dw(&mut cur_dw, &mut deep_work_blocks);
                let mut cats = BTreeMap::new();
                cats.insert(seg.category.clone(), seg.duration_ms);
                let mut apps = BTreeMap::new();
                apps.insert(seg.app_id.clone(), (seg.app_name.clone(), seg.duration_ms));
                cur_dw = Some((seg.start_utc_ms, seg.end_utc_ms, cats, apps));
            } else if let Some((_, end, cats, apps)) = cur_dw.as_mut() {
                if seg.end_utc_ms > *end {
                    *end = seg.end_utc_ms;
                }
                *cats.entry(seg.category.clone()).or_insert(0) += seg.duration_ms;
                let ae = apps
                    .entry(seg.app_id.clone())
                    .or_insert_with(|| (seg.app_name.clone(), 0));
                ae.1 += seg.duration_ms;
            }
        } else {
            flush_dw(&mut cur_dw, &mut deep_work_blocks);
        }
    }
    flush_dw(&mut cur_dw, &mut deep_work_blocks);

    let total_deep_work_ms: i64 = deep_work_blocks.iter().map(|b| b.duration_ms).sum();
    let hours = (total_active_ms as f64) / 3_600_000.0;
    let context_switches_per_hour = if hours > 0.001 {
        ((total_context_switches as f64 / hours) * 100.0).round() / 100.0
    } else {
        0.0
    };

    let hourly_profile: Vec<HourlyFocusBucket> = (0..24)
        .map(|h| {
            let a = hourly_active[h];
            let d = hourly_deep[h];
            let focus_score = if a > 0 {
                ((d as f64 / a as f64) * 1000.0).round() / 1000.0
            } else {
                0.0
            };
            HourlyFocusBucket {
                hour: h as u8,
                active_ms: a,
                deep_work_ms: d,
                focus_score,
            }
        })
        .collect();

    let mut ranked_hours: Vec<&HourlyFocusBucket> = hourly_profile
        .iter()
        .filter(|b| b.deep_work_ms >= 10 * 60 * 1000)
        .collect();
    ranked_hours.sort_by(|a, b| {
        b.deep_work_ms
            .cmp(&a.deep_work_ms)
            .then_with(|| a.hour.cmp(&b.hour))
    });
    let peak_focus_hours: Vec<u8> = ranked_hours.into_iter().take(3).map(|b| b.hour).collect();

    let mut habitual_transitions: Vec<AppTransition> = transitions
        .into_iter()
        .map(|((from_id, to_id), (from_name, to_name, count, gap_sum))| AppTransition {
            from_app_id: from_id,
            from_app_name: from_name,
            to_app_id: to_id,
            to_app_name: to_name,
            count,
            avg_gap_ms: if count > 0 { gap_sum / count as i64 } else { 0 },
        })
        .collect();
    habitual_transitions.sort_by(|a, b| b.count.cmp(&a.count));
    habitual_transitions.truncate(10);

    BehaviorPatterns {
        days_analyzed,
        total_active_ms,
        total_context_switches,
        context_switches_per_hour,
        deep_work_blocks,
        total_deep_work_ms,
        peak_focus_hours,
        hourly_profile,
        habitual_transitions,
    }
}
