use std::collections::VecDeque;

use serde::{Deserialize, Serialize};

use crate::confidence::recompute_confidence_from_flags;
use crate::types::{
    ActivitySegment, ConfidenceFlags, OutboxEntityType, OutboxEntry, SqrnError, UtcMs,
};

pub const DEFAULT_WINDOW_SIZE: usize = 5;
pub const MIN_UNCERTAINTY_MS: i64 = 50;
pub const UNVERIFIED_DEFAULT_UNCERTAINTY_MS: i64 = 5000;
pub const REANCHOR_THRESHOLD_MS: i64 = 500;

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub struct SntpSample {
    pub t1_client_send_ms: UtcMs,
    pub t2_server_recv_ms: UtcMs,
    pub t3_server_send_ms: UtcMs,
    pub t4_client_recv_ms: UtcMs,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub struct ClockEstimate {
    pub offset_ms: i64,
    pub rtt_ms: i64,
    pub uncertainty_ms: i64,
    pub sample_count: usize,
}

impl Default for ClockEstimate {
    fn default() -> Self {
        Self {
            offset_ms: 0,
            rtt_ms: 0,
            uncertainty_ms: UNVERIFIED_DEFAULT_UNCERTAINTY_MS,
            sample_count: 0,
        }
    }
}

#[derive(Debug, Clone, Copy)]
struct ComputedSample {
    offset_ms: i64,
    rtt_ms: i64,
    uncertainty_ms: i64,
}

#[derive(Debug, Clone)]
pub struct ClockEstimator {
    window_size: usize,
    samples: VecDeque<ComputedSample>,
}

impl Default for ClockEstimator {
    fn default() -> Self {
        Self::new(DEFAULT_WINDOW_SIZE)
    }
}

impl ClockEstimator {
    pub fn new(window_size: usize) -> Self {
        let cap = window_size.max(1);
        Self {
            window_size: cap,
            samples: VecDeque::with_capacity(cap),
        }
    }

    pub fn compute_single(sample: SntpSample) -> ClockEstimate {
        let t1 = sample.t1_client_send_ms as i128;
        let t2 = sample.t2_server_recv_ms as i128;
        let t3 = sample.t3_server_send_ms as i128;
        let t4 = sample.t4_client_recv_ms as i128;

        let rtt = ((t4 - t1) - (t3 - t2)).max(0) as i64;
        let offset = (((t2 - t1) + (t3 - t4)) / 2) as i64;
        let uncertainty = MIN_UNCERTAINTY_MS.max(rtt / 2);

        ClockEstimate {
            offset_ms: offset,
            rtt_ms: rtt,
            uncertainty_ms: uncertainty,
            sample_count: 1,
        }
    }

    pub fn record_sample(&mut self, sample: SntpSample) -> ClockEstimate {
        let single = Self::compute_single(sample);
        if self.samples.len() >= self.window_size {
            self.samples.pop_front();
        }
        self.samples.push_back(ComputedSample {
            offset_ms: single.offset_ms,
            rtt_ms: single.rtt_ms,
            uncertainty_ms: single.uncertainty_ms,
        });
        self.current_estimate()
    }

    pub fn current_estimate(&self) -> ClockEstimate {
        if self.samples.is_empty() {
            return ClockEstimate::default();
        }
        let offsets: Vec<i64> = self.samples.iter().map(|s| s.offset_ms).collect();
        let rtts: Vec<i64> = self.samples.iter().map(|s| s.rtt_ms).collect();
        let uncerts: Vec<i64> = self.samples.iter().map(|s| s.uncertainty_ms).collect();

        ClockEstimate {
            offset_ms: median_i64(offsets),
            rtt_ms: median_i64(rtts),
            uncertainty_ms: median_i64(uncerts),
            sample_count: self.samples.len(),
        }
    }

    pub fn needs_reanchor(&self) -> bool {
        self.samples.len() > 0 && self.current_estimate().offset_ms.abs() > REANCHOR_THRESHOLD_MS
    }

    pub fn reset(&mut self) {
        self.samples.clear();
    }
}

fn median_i64(mut vals: Vec<i64>) -> i64 {
    vals.sort_unstable();
    let mid = vals.len() / 2;
    if vals.len() % 2 == 1 {
        vals[mid]
    } else {
        ((vals[mid - 1] as i128 + vals[mid] as i128) / 2) as i64
    }
}

pub fn apply_clock_offset(segment: &mut ActivitySegment, offset_ms: i64, uncertainty_ms: i64) {
    segment.start_utc_ms = segment.raw_start_utc_ms + offset_ms;
    segment.end_utc_ms = segment.raw_end_utc_ms + offset_ms;

    segment.confidence_flags.remove(ConfidenceFlags::CLOCK_VERIFIED);
    segment.confidence_flags.remove(ConfidenceFlags::CLOCK_UNVERIFIED);

    if uncertainty_ms < 250 {
        segment.confidence_flags.insert(ConfidenceFlags::CLOCK_VERIFIED);
    } else if uncertainty_ms >= 2000 {
        segment.confidence_flags.insert(ConfidenceFlags::CLOCK_UNVERIFIED);
    }

    segment.confidence_score = recompute_confidence_from_flags(segment.confidence_flags);
}

pub fn reanchor_outbox_segments(
    entries: &mut [OutboxEntry],
    current_boot_id: &str,
    estimate: &ClockEstimate,
) -> Result<usize, SqrnError> {
    if estimate.offset_ms.abs() <= REANCHOR_THRESHOLD_MS {
        return Ok(0);
    }

    let mut updated = 0usize;
    for entry in entries.iter_mut() {
        if entry.entity_type != OutboxEntityType::Segment {
            continue;
        }
        let mut seg: ActivitySegment = serde_json::from_str(&entry.payload_json)?;
        if seg.boot_id != current_boot_id {
            continue;
        }
        apply_clock_offset(&mut seg, estimate.offset_ms, estimate.uncertainty_ms);
        entry.payload_json = serde_json::to_string(&seg)?;
        updated += 1;
    }

    Ok(updated)
}
