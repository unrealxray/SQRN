use chrono::{Datelike, TimeZone, Timelike, Utc};
use chrono_tz::Tz;
use regex::RegexBuilder;

use crate::categories::{normalize_app_id, CAT_UNCATEGORIZED};
use crate::types::{
    ActivitySegment, ConfidenceFlags, DailyScheduleWindow, PrivacyAction, PrivacyMode, PrivacyRule,
    UtcMs,
};

pub const PRIVATE_APP_ID: &str = "sqrn.private";
pub const PRIVATE_APP_NAME: &str = "Private Session";

#[derive(Debug, Clone)]
pub struct PrivacyInput<'a> {
    pub app_id: &'a str,
    pub app_name: &'a str,
    pub window_title: Option<&'a str>,
    pub timestamp_utc_ms: UtcMs,
    pub iana_tz: &'a str,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub enum PrivacyDecision {
    Allow,
    Drop {
        rule_id: Option<String>,
        reason: String,
    },
    Mask {
        rule_id: String,
        mask_app: bool,
    },
}

pub fn is_incognito_title(window_title: &str) -> bool {
    let lower = window_title.to_lowercase();
    const MARKERS: &[&str] = &[
        "incognito",
        "inprivate",
        "private browsing",
        "приватный просмотр",
        "режим инкогнито",
        "инкогнито",
        "无痕",
        "隐私浏览",
        "隐私窗口",
    ];
    MARKERS.iter().any(|m| lower.contains(m))
}

pub fn glob_match_ci(pattern: &str, text: &str) -> bool {
    let pat: Vec<char> = pattern.to_lowercase().chars().collect();
    let txt: Vec<char> = text.to_lowercase().chars().collect();

    let (mut p_idx, mut t_idx) = (0usize, 0usize);
    let mut star_idx: Option<usize> = None;
    let mut match_idx: usize = 0;

    while t_idx < txt.len() {
        if p_idx < pat.len() && (pat[p_idx] == '?' || pat[p_idx] == txt[t_idx]) {
            p_idx += 1;
            t_idx += 1;
        } else if p_idx < pat.len() && pat[p_idx] == '*' {
            star_idx = Some(p_idx);
            match_idx = t_idx;
            p_idx += 1;
        } else if let Some(s) = star_idx {
            p_idx = s + 1;
            match_idx += 1;
            t_idx = match_idx;
        } else {
            return false;
        }
    }

    while p_idx < pat.len() && pat[p_idx] == '*' {
        p_idx += 1;
    }

    p_idx == pat.len()
}

pub fn schedule_matches(
    schedule: &DailyScheduleWindow,
    timestamp_utc_ms: UtcMs,
    iana_tz: &str,
) -> bool {
    let Some(utc_dt) = Utc.timestamp_millis_opt(timestamp_utc_ms).single() else {
        return false;
    };
    let tz: Tz = iana_tz.parse().unwrap_or(chrono_tz::UTC);
    let local = utc_dt.with_timezone(&tz);

    let minute = (local.hour() * 60 + local.minute()) as u16;
    let weekday = local.weekday().number_from_monday() as u8;
    let day_ok = |wd: u8| schedule.days_of_week.is_empty() || schedule.days_of_week.contains(&wd);

    if schedule.start_min == schedule.end_min {
        return day_ok(weekday);
    }

    if schedule.start_min < schedule.end_min {
        minute >= schedule.start_min && minute < schedule.end_min && day_ok(weekday)
    } else {
        let prev_weekday = if weekday == 1 { 7 } else { weekday - 1 };
        (minute >= schedule.start_min && day_ok(weekday))
            || (minute < schedule.end_min && day_ok(prev_weekday))
    }
}

fn rule_matches(rule: &PrivacyRule, input: &PrivacyInput<'_>, norm_app_id: &str) -> bool {
    if !rule.enabled || rule.deleted {
        return false;
    }

    let has_app = rule
        .match_app_glob
        .as_deref()
        .is_some_and(|s| !s.trim().is_empty());
    let has_title = rule
        .match_title_rx
        .as_deref()
        .is_some_and(|s| !s.trim().is_empty());
    let has_schedule = rule.schedule.is_some();

    if !has_app && !has_title && !has_schedule {
        return false;
    }

    if let Some(sched) = &rule.schedule {
        if !schedule_matches(sched, input.timestamp_utc_ms, input.iana_tz) {
            return false;
        }
    }

    if let Some(glob) = rule.match_app_glob.as_deref().filter(|s| !s.trim().is_empty()) {
        let matched = glob_match_ci(glob, input.app_id)
            || glob_match_ci(glob, norm_app_id)
            || glob_match_ci(glob, input.app_name);
        if !matched {
            return false;
        }
    }

    if let Some(rx_str) = rule.match_title_rx.as_deref().filter(|s| !s.trim().is_empty()) {
        let Some(title) = input.window_title else {
            return false;
        };
        let Ok(re) = RegexBuilder::new(rx_str).case_insensitive(true).build() else {
            return false;
        };
        if !re.is_match(title) {
            return false;
        }
    }

    true
}

pub fn evaluate_privacy(
    input: &PrivacyInput<'_>,
    rules: &[PrivacyRule],
    ignore_incognito: bool,
) -> PrivacyDecision {
    if ignore_incognito {
        if let Some(title) = input.window_title {
            if is_incognito_title(title) {
                return PrivacyDecision::Drop {
                    rule_id: None,
                    reason: "incognito_auto_drop".to_string(),
                };
            }
        }
    }

    let norm_app_id = normalize_app_id(input.app_id);
    let mut best_mask: Option<(String, bool)> = None;

    for rule in rules {
        if !rule_matches(rule, input, &norm_app_id) {
            continue;
        }
        match rule.mode {
            PrivacyAction::Drop => {
                return PrivacyDecision::Drop {
                    rule_id: Some(rule.rule_id.clone()),
                    reason: format!("privacy_rule:{}", rule.name),
                };
            }
            PrivacyAction::Mask => {
                let mask_app = !rule.mask_title_only;
                match &best_mask {
                    None => best_mask = Some((rule.rule_id.clone(), mask_app)),
                    Some((_, existing_mask_app)) if !existing_mask_app && mask_app => {
                        best_mask = Some((rule.rule_id.clone(), true));
                    }
                    _ => {}
                }
            }
        }
    }

    match best_mask {
        Some((rule_id, mask_app)) => PrivacyDecision::Mask { rule_id, mask_app },
        None => PrivacyDecision::Allow,
    }
}

pub fn apply_privacy_to_segment(
    seg: &mut ActivitySegment,
    rules: &[PrivacyRule],
    ignore_incognito: bool,
) -> PrivacyDecision {
    let input = PrivacyInput {
        app_id: &seg.app_id,
        app_name: &seg.app_name,
        window_title: seg.window_title.as_deref(),
        timestamp_utc_ms: seg.start_utc_ms,
        iana_tz: &seg.iana_tz,
    };

    let decision = evaluate_privacy(&input, rules, ignore_incognito);
    if let PrivacyDecision::Mask { mask_app, .. } = &decision {
        seg.window_title = None;
        seg.privacy_mode = PrivacyMode::Masked;
        seg.confidence_flags.insert(ConfidenceFlags::PRIVACY_MASKED);
        if *mask_app {
            seg.app_id = PRIVATE_APP_ID.to_string();
            seg.app_name = PRIVATE_APP_NAME.to_string();
            seg.category = CAT_UNCATEGORIZED.to_string();
        }
    }
    decision
}
