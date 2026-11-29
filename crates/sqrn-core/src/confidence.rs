use std::collections::BTreeMap;

use crate::types::{
    ActivitySegment, ActivityState, ConfidenceAnomaly, ConfidenceFlags, ConfidenceReport,
    SourceKind, UtcMs,
};

pub const LOW_CONFIDENCE_THRESHOLD: f64 = 0.90;
pub const PASSIVE_FIRST_BAND_MS: i64 = 900_000;

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct ConfidenceInput {
    pub source_kind: SourceKind,
    pub activity_state: ActivityState,
    pub passive_elapsed_ms: i64,
    pub clock_uncertainty_ms: i64,
    pub gap_recovered: bool,
    pub privacy_masked: bool,
    pub retroactively_trimmed: bool,
}

impl Default for ConfidenceInput {
    fn default() -> Self {
        Self {
            source_kind: SourceKind::Win32Hook,
            activity_state: ActivityState::Active,
            passive_elapsed_ms: 0,
            clock_uncertainty_ms: 100,
            gap_recovered: false,
            privacy_masked: false,
            retroactively_trimmed: false,
        }
    }
}

pub fn compute_confidence(input: &ConfidenceInput) -> (f64, ConfidenceFlags) {
    let mut flags = ConfidenceFlags::NONE;

    if input.activity_state == ActivityState::PassiveMedia {
        flags.insert(ConfidenceFlags::PASSIVE_MEDIA);
        if input.passive_elapsed_ms > PASSIVE_FIRST_BAND_MS {
            flags.insert(ConfidenceFlags::PASSIVE_MEDIA_LONG);
        }
        if input.source_kind == SourceKind::IosCoarse {
            flags.insert(ConfidenceFlags::COARSE_IOS);
        }
    } else {
        match input.source_kind {
            SourceKind::Win32Hook | SourceKind::MacosWorkspace => {
                flags.insert(ConfidenceFlags::DIRECT_INPUT);
            }
            SourceKind::AndroidUsageEvents => {
                flags.insert(ConfidenceFlags::OS_USAGE_EVENTS);
            }
            SourceKind::IosCoarse => {
                flags.insert(ConfidenceFlags::COARSE_IOS);
            }
        }
    }

    if input.clock_uncertainty_ms < 250 {
        flags.insert(ConfidenceFlags::CLOCK_VERIFIED);
    } else if input.clock_uncertainty_ms >= 2000 {
        flags.insert(ConfidenceFlags::CLOCK_UNVERIFIED);
    }

    if input.gap_recovered {
        flags.insert(ConfidenceFlags::GAP_RECOVERED);
    }
    if input.privacy_masked {
        flags.insert(ConfidenceFlags::PRIVACY_MASKED);
    }
    if input.retroactively_trimmed {
        flags.insert(ConfidenceFlags::RETRO_TRIMMED);
    }

    let score = recompute_confidence_from_flags(flags);
    (score, flags)
}

pub fn recompute_confidence_from_flags(flags: ConfidenceFlags) -> f64 {
    let mut score: f64 = if flags.contains(ConfidenceFlags::COARSE_IOS) {
        0.60
    } else if flags.contains(ConfidenceFlags::PASSIVE_MEDIA_LONG) {
        0.65
    } else if flags.contains(ConfidenceFlags::PASSIVE_MEDIA) {
        0.85
    } else if flags.contains(ConfidenceFlags::OS_USAGE_EVENTS) {
        0.95
    } else {
        1.00
    };

    if flags.contains(ConfidenceFlags::CLOCK_UNVERIFIED) {
        score -= 0.12;
    }
    if flags.contains(ConfidenceFlags::GAP_RECOVERED) {
        score -= 0.20;
    }

    round4(score.clamp(0.0, 1.0))
}

pub fn explain_flags(flags: ConfidenceFlags) -> Vec<String> {
    let mut reasons = Vec::new();
    if flags.contains(ConfidenceFlags::PASSIVE_MEDIA_LONG) {
        reasons.push("Extended passive media playback without user input (15-30m)".to_string());
    } else if flags.contains(ConfidenceFlags::PASSIVE_MEDIA) {
        reasons.push("Passive media playback without user input (0-15m)".to_string());
    }
    if flags.contains(ConfidenceFlags::CLOCK_UNVERIFIED) {
        reasons.push("Offline device clock skew unverified (uncertainty >= 2000ms)".to_string());
    }
    if flags.contains(ConfidenceFlags::GAP_RECOVERED) {
        reasons.push("Telemetry gap recovered after daemon crash or OS kill".to_string());
    }
    if flags.contains(ConfidenceFlags::COARSE_IOS) {
        reasons.push("Coarse iOS DeviceActivity threshold estimate".to_string());
    }
    if flags.contains(ConfidenceFlags::OS_USAGE_EVENTS) && reasons.is_empty() {
        reasons.push("Derived from Android UsageStatsManager events".to_string());
    }
    if flags.contains(ConfidenceFlags::PRIVACY_MASKED) {
        reasons.push("Metadata masked by Edge Privacy Zone (duration valid)".to_string());
    }
    if flags.contains(ConfidenceFlags::RETRO_TRIMMED) {
        reasons.push("Segment end retroactively trimmed to last input timestamp".to_string());
    }
    if reasons.is_empty() {
        reasons.push("Low confidence score reported for segment".to_string());
    }
    reasons
}

pub fn build_confidence_report(
    segments: &[ActivitySegment],
    from_utc_ms: UtcMs,
    to_utc_ms: UtcMs,
) -> ConfidenceReport {
    let mut total_dur: i128 = 0;
    let mut weighted_score: f64 = 0.0;
    let mut flag_counts: BTreeMap<String, usize> = BTreeMap::new();
    let mut anomalies = Vec::new();

    for seg in segments {
        if seg.activity_state == ActivityState::Afk {
            continue;
        }
        let dur = seg.duration_ms.max(0);
        total_dur += dur as i128;
        weighted_score += seg.confidence_score.clamp(0.0, 1.0) * (dur as f64);

        for name in seg.confidence_flags.names() {
            *flag_counts.entry(name.to_string()).or_insert(0) += 1;
        }

        if seg.confidence_score < LOW_CONFIDENCE_THRESHOLD {
            anomalies.push(ConfidenceAnomaly {
                segment_id: Some(seg.segment_id.clone()),
                device_id: Some(seg.device_id.clone()),
                start_utc_ms: seg.start_utc_ms,
                end_utc_ms: seg.end_utc_ms,
                score: round4(seg.confidence_score),
                flags: seg.confidence_flags,
                reasons: explain_flags(seg.confidence_flags),
            });
        }
    }

    let overall_score = if total_dur > 0 {
        round4((weighted_score / (total_dur as f64)).clamp(0.0, 1.0))
    } else {
        1.0
    };

    let counted = segments
        .iter()
        .filter(|s| s.activity_state != ActivityState::Afk)
        .count();

    ConfidenceReport {
        from_utc_ms,
        to_utc_ms,
        overall_score,
        total_segments: counted,
        low_confidence_segments: anomalies.len(),
        flag_counts,
        anomalies,
    }
}

fn round4(v: f64) -> f64 {
    (v * 10_000.0).round() / 10_000.0
}
