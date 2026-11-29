use std::collections::BTreeMap;

use serde::{Deserialize, Serialize};

use crate::categories::normalize_app_id;
use crate::privacy::{glob_match_ci, schedule_matches};
use crate::types::{
    EnforcementMode, FocusCondition, FocusRule, FocusSession, FocusTargetKind, UtcMs,
};

#[derive(Debug, Clone)]
pub struct RuleEvalContext<'a> {
    pub app_id: &'a str,
    pub app_name: &'a str,
    pub category_id: &'a str,
    pub now_utc_ms: UtcMs,
    pub iana_tz: &'a str,
    /// Cross-device usage accumulated today for this app (ms).
    pub app_usage_today_ms: i64,
    /// Cross-device usage accumulated today for this category (ms).
    pub category_usage_today_ms: i64,
    pub active_focus_session: Option<&'a FocusSession>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(tag = "action", rename_all = "snake_case")]
pub enum RuleDecision {
    Allow,
    SoftNudge {
        rule_id: String,
        rule_name: String,
        delay_sec: u32,
        snooze_min: u32,
        reason: String,
    },
    HardBlock {
        rule_id: String,
        rule_name: String,
        reason: String,
    },
}

/// Tracks temporary snoozes granted after completing a Soft Nudge countdown.
#[derive(Debug, Clone, Default)]
pub struct SnoozeTracker {
    /// rule_id -> snooze_until_utc_ms
    until: BTreeMap<String, UtcMs>,
}

impl SnoozeTracker {
    pub fn new() -> Self {
        Self::default()
    }

    pub fn grant_snooze(&mut self, rule_id: &str, now_utc_ms: UtcMs, snooze_min: u32) {
        let dur_ms = (snooze_min.max(1) as i64) * 60_000;
        self.until.insert(rule_id.to_string(), now_utc_ms + dur_ms);
    }

    pub fn is_snoozed(&self, rule_id: &str, now_utc_ms: UtcMs) -> bool {
        self.until.get(rule_id).is_some_and(|&exp| now_utc_ms < exp)
    }

    pub fn clear_expired(&mut self, now_utc_ms: UtcMs) {
        self.until.retain(|_, exp| *exp > now_utc_ms);
    }
}

fn target_matches(rule: &FocusRule, ctx: &RuleEvalContext<'_>, norm_app_id: &str) -> bool {
    match rule.target_kind {
        FocusTargetKind::Category => rule
            .target_apps
            .iter()
            .any(|t| t.eq_ignore_ascii_case(ctx.category_id)),
        FocusTargetKind::App => rule.target_apps.iter().any(|pat| {
            glob_match_ci(pat, ctx.app_id)
                || glob_match_ci(pat, norm_app_id)
                || glob_match_ci(pat, ctx.app_name)
        }),
    }
}

fn condition_triggered(rule: &FocusRule, ctx: &RuleEvalContext<'_>) -> Option<String> {
    match &rule.condition {
        FocusCondition::DailyLimit { max_minutes } => {
            let limit_ms = (*max_minutes as i64) * 60_000;
            let used_ms = match rule.target_kind {
                FocusTargetKind::App => ctx.app_usage_today_ms,
                FocusTargetKind::Category => ctx.category_usage_today_ms,
            };
            if used_ms >= limit_ms {
                let used_min = used_ms / 60_000;
                Some(format!("Daily limit reached ({used_min}m / {max_minutes}m)"))
            } else {
                None
            }
        }
        FocusCondition::Schedule { windows } => {
            if windows
                .iter()
                .any(|w| schedule_matches(w, ctx.now_utc_ms, ctx.iana_tz))
            {
                Some("Scheduled focus block active".to_string())
            } else {
                None
            }
        }
        FocusCondition::FocusSessionOnly { profile } => {
            let sess = ctx.active_focus_session?;
            if !sess.active {
                return None;
            }
            if let Some(end) = sess.planned_end_utc_ms {
                if ctx.now_utc_ms >= end {
                    return None;
                }
            }
            if let Some(req_prof) = profile.as_deref().filter(|p| !p.is_empty()) {
                if !sess.profile.eq_ignore_ascii_case(req_prof) {
                    return None;
                }
            }
            Some(format!("Focus session '{}' active", sess.profile))
        }
    }
}

/// Evaluates all enabled focus rules strictly in user-space (`HardBlock` takes precedence over `SoftNudge`).
pub fn evaluate_focus_rules(
    rules: &[FocusRule],
    ctx: &RuleEvalContext<'_>,
    snoozes: &SnoozeTracker,
) -> RuleDecision {
    let norm_app_id = normalize_app_id(ctx.app_id);
    let mut soft_candidate: Option<RuleDecision> = None;

    for rule in rules {
        if !rule.enabled || rule.deleted {
            continue;
        }
        if !target_matches(rule, ctx, &norm_app_id) {
            continue;
        }
        let Some(reason) = condition_triggered(rule, ctx) else {
            continue;
        };

        match rule.enforcement {
            EnforcementMode::HardBlock => {
                return RuleDecision::HardBlock {
                    rule_id: rule.rule_id.clone(),
                    rule_name: rule.name.clone(),
                    reason,
                };
            }
            EnforcementMode::SoftNudge => {
                if snoozes.is_snoozed(&rule.rule_id, ctx.now_utc_ms) {
                    continue;
                }
                if soft_candidate.is_none() {
                    soft_candidate = Some(RuleDecision::SoftNudge {
                        rule_id: rule.rule_id.clone(),
                        rule_name: rule.name.clone(),
                        delay_sec: rule.nudge_delay_sec,
                        snooze_min: rule.snooze_min,
                        reason,
                    });
                }
            }
        }
    }

    soft_candidate.unwrap_or(RuleDecision::Allow)
}
