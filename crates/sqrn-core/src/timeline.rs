use std::collections::{BTreeMap, BTreeSet};

use crate::types::{
    ActivitySegment, ActivityState, ConfidenceFlags, Device, DeviceId, PrivacyMode, SliceEntry,
    SliceKind, TimelineResult, UnifiedSlice, UtcMs,
};

#[derive(Debug, Clone)]
struct SweepEvent<'a> {
    ts: UtcMs,
    /// -1 for segment end, +1 for segment start so closures run before openings at equal ts.
    kind: i8,
    idx: usize,
    seg: &'a ActivitySegment,
}

pub fn compute_unified_timeline(
    segments: &[ActivitySegment],
    query_start_utc_ms: UtcMs,
    query_end_utc_ms: UtcMs,
    devices: &BTreeMap<DeviceId, Device>,
    device_filter: Option<&BTreeSet<DeviceId>>,
) -> TimelineResult {
    if query_end_utc_ms <= query_start_utc_ms {
        return TimelineResult {
            slices: Vec::new(),
            unique_active_ms: 0,
            device_time_ms: BTreeMap::new(),
            overlap_ms: 0,
            mirror_dedup_ms: 0,
        };
    }

    let mut events: Vec<SweepEvent<'_>> = Vec::with_capacity(segments.len() * 2);
    for (idx, seg) in segments.iter().enumerate() {
        if seg.activity_state == ActivityState::Afk {
            continue;
        }
        if let Some(allowed) = device_filter {
            if !allowed.contains(&seg.device_id) {
                continue;
            }
        }
        let s = seg.start_utc_ms.max(query_start_utc_ms);
        let e = seg.end_utc_ms.min(query_end_utc_ms);
        if e <= s {
            continue;
        }
        events.push(SweepEvent { ts: s, kind: 1, idx, seg });
        events.push(SweepEvent { ts: e, kind: -1, idx, seg });
    }

    events.sort_by(|a, b| a.ts.cmp(&b.ts).then(a.kind.cmp(&b.kind)).then(a.idx.cmp(&b.idx)));

    let mut active: BTreeMap<usize, &ActivitySegment> = BTreeMap::new();
    let mut raw_slices: Vec<UnifiedSlice> = Vec::new();
    let mut i = 0usize;

    while i < events.len() {
        let t = events[i].ts;
        while i < events.len() && events[i].ts == t {
            let ev = &events[i];
            if ev.kind == -1 {
                active.remove(&ev.idx);
            } else {
                active.insert(ev.idx, ev.seg);
            }
            i += 1;
        }

        if active.is_empty() || i >= events.len() {
            continue;
        }
        let next_t = events[i].ts;
        if next_t <= t {
            continue;
        }

        // Deduplicate per device: keep the latest segment (highest start_utc_ms, then seq_no) per device.
        let mut per_device: BTreeMap<&str, &ActivitySegment> = BTreeMap::new();
        for &seg in active.values() {
            per_device
                .entry(seg.device_id.as_str())
                .and_modify(|cur| {
                    if (seg.start_utc_ms, seg.seq_no) >= (cur.start_utc_ms, cur.seq_no) {
                        *cur = seg;
                    }
                })
                .or_insert(seg);
        }

        let mut entries: Vec<SliceEntry> = per_device
            .values()
            .map(|seg| {
                let dev = devices.get(&seg.device_id);
                SliceEntry {
                    segment_id: seg.segment_id.clone(),
                    device_id: seg.device_id.clone(),
                    device_name: dev.map(|d| d.name.clone()),
                    platform: dev.map(|d| d.platform),
                    app_id: seg.app_id.clone(),
                    app_name: seg.app_name.clone(),
                    window_title: seg.window_title.clone(),
                    category: seg.category.clone(),
                    privacy_mode: seg.privacy_mode,
                    activity_state: seg.activity_state,
                    confidence_score: seg.confidence_score,
                    confidence_flags: seg.confidence_flags,
                    is_mirror_hint: seg.is_mirror_hint,
                }
            })
            .collect();

        // Deterministic ordering: non-mirror first, then device_id, then app_id.
        entries.sort_by(|a, b| {
            a.is_mirror_hint
                .cmp(&b.is_mirror_hint)
                .then(a.device_id.cmp(&b.device_id))
                .then(a.app_id.cmp(&b.app_id))
        });

        let has_mirror = entries.len() >= 2 && entries.iter().any(|e| e.is_mirror_hint);
        let kind = if entries.len() <= 1 {
            SliceKind::Solo
        } else if has_mirror {
            SliceKind::MirrorDuplicate
        } else {
            SliceKind::Multitasking
        };

        let mut flags = ConfidenceFlags::NONE;
        let mut score_sum = 0.0;
        for e in &entries {
            flags |= e.confidence_flags;
            score_sum += e.confidence_score.clamp(0.0, 1.0);
        }
        let confidence_score =
            ((score_sum / entries.len() as f64) * 10_000.0).round() / 10_000.0;
        let duration_ms = next_t - t;
        let label = format_slice_label(&entries, duration_ms);

        raw_slices.push(UnifiedSlice {
            start_utc_ms: t,
            end_utc_ms: next_t,
            duration_ms,
            kind,
            entries,
            confidence_score,
            confidence_flags: flags,
            label,
        });
    }

    // Merge adjacent slices with identical (device_id, app_id, privacy_mode) key sets.
    let mut merged: Vec<UnifiedSlice> = Vec::with_capacity(raw_slices.len());
    for sl in raw_slices {
        if let Some(prev) = merged.last_mut() {
            if prev.end_utc_ms == sl.start_utc_ms
                && prev.kind == sl.kind
                && same_entry_keys(&prev.entries, &sl.entries)
            {
                let total_dur = prev.duration_ms + sl.duration_ms;
                let w_score = (prev.confidence_score * prev.duration_ms as f64
                    + sl.confidence_score * sl.duration_ms as f64)
                    / (total_dur as f64);
                prev.end_utc_ms = sl.end_utc_ms;
                prev.duration_ms = total_dur;
                prev.confidence_score = (w_score * 10_000.0).round() / 10_000.0;
                prev.confidence_flags |= sl.confidence_flags;
                prev.label = format_slice_label(&prev.entries, total_dur);
                continue;
            }
        }
        merged.push(sl);
    }

    let mut unique_active_ms: i64 = 0;
    let mut device_time_ms: BTreeMap<DeviceId, i64> = BTreeMap::new();
    let mut overlap_ms: i64 = 0;
    let mut mirror_dedup_ms: i64 = 0;

    for sl in &merged {
        unique_active_ms += sl.duration_ms;
        for e in &sl.entries {
            *device_time_ms.entry(e.device_id.clone()).or_insert(0) += sl.duration_ms;
        }
        match sl.kind {
            SliceKind::Multitasking => overlap_ms += sl.duration_ms,
            SliceKind::MirrorDuplicate => mirror_dedup_ms += sl.duration_ms,
            SliceKind::Solo => {}
        }
    }

    TimelineResult {
        slices: merged,
        unique_active_ms,
        device_time_ms,
        overlap_ms,
        mirror_dedup_ms,
    }
}

fn same_entry_keys(a: &[SliceEntry], b: &[SliceEntry]) -> bool {
    if a.len() != b.len() {
        return false;
    }
    a.iter().zip(b.iter()).all(|(x, y)| {
        x.device_id == y.device_id
            && x.app_id == y.app_id
            && x.privacy_mode == y.privacy_mode
            && x.privacy_mode != PrivacyMode::Masked
                || (x.device_id == y.device_id
                    && x.app_id == y.app_id
                    && x.privacy_mode == y.privacy_mode)
    })
}

fn format_slice_label(entries: &[SliceEntry], duration_ms: i64) -> String {
    let mins = (duration_ms / 60_000).max(0);
    let parts: Vec<String> = entries
        .iter()
        .map(|e| {
            let plat = e
                .platform
                .map(|p| p.display_name().to_string())
                .or_else(|| e.device_name.clone())
                .unwrap_or_else(|| e.device_id.clone());
            format!("{} ({})", e.app_name, plat)
        })
        .collect();
    if mins > 0 {
        format!("{}m — {}", mins, parts.join(" + "))
    } else {
        parts.join(" + ")
    }
}
