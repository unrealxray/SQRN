use std::collections::{BTreeMap, BTreeSet};

use chrono::{Datelike, Days, NaiveDate, TimeZone};
use chrono_tz::Tz;

use crate::categories::CAT_UNCATEGORIZED;
use crate::timeline::compute_unified_timeline;
use crate::types::{
    ActivitySegment, AppOverride, AppUsageRow, Category, DayBarBucket, DayStats, Device, DeviceId,
    DonutSlice, GroupBy, MonthDayCell, MonthStats, Platform, SqrnError, ThemeMode, UtcMs,
    WeekStats, YearGridDay, YearMonthBar, YearStats,
};

pub struct StatsContext<'a> {
    pub devices: &'a BTreeMap<DeviceId, Device>,
    pub categories: &'a BTreeMap<String, Category>,
    pub app_overrides: &'a BTreeMap<String, AppOverride>,
    pub theme: ThemeMode,
}

pub fn parse_tz(iana_tz: &str) -> Result<Tz, SqrnError> {
    iana_tz
        .parse::<Tz>()
        .map_err(|_| SqrnError::InvalidTimezone(iana_tz.to_string()))
}

pub fn parse_date(date_str: &str) -> Result<NaiveDate, SqrnError> {
    NaiveDate::parse_from_str(date_str, "%Y-%m-%d")
        .map_err(|_| SqrnError::InvalidDate(date_str.to_string()))
}

pub fn local_day_bounds_utc_ms(date: NaiveDate, tz: Tz) -> (UtcMs, UtcMs) {
    let start_naive = date.and_hms_opt(0, 0, 0).expect("valid midnight");
    let next_date = date.succ_opt().expect("valid next date");
    let end_naive = next_date.and_hms_opt(0, 0, 0).expect("valid midnight");
    let start = tz
        .from_local_datetime(&start_naive)
        .earliest()
        .or_else(|| tz.from_local_datetime(&start_naive).latest())
        .map(|dt| dt.timestamp_millis())
        .unwrap_or_else(|| start_naive.and_utc().timestamp_millis());
    let end = tz
        .from_local_datetime(&end_naive)
        .earliest()
        .or_else(|| tz.from_local_datetime(&end_naive).latest())
        .map(|dt| dt.timestamp_millis())
        .unwrap_or_else(|| end_naive.and_utc().timestamp_millis());
    (start, end)
}

pub fn heat_level_for_ms(ms: i64) -> u8 {
    if ms <= 0 {
        0
    } else if ms < 2 * 3_600_000 {
        1
    } else if ms < 4 * 3_600_000 {
        2
    } else if ms < 6 * 3_600_000 {
        3
    } else {
        4
    }
}

fn resolve_category<'a>(
    app_id: &str,
    fallback_cat: &str,
    ctx: &'a StatsContext<'a>,
) -> (&'a str, String, String, String, Option<String>) {
    let cat_id = ctx
        .app_overrides
        .get(app_id)
        .map(|o| o.category_id.as_str())
        .unwrap_or(fallback_cat);
    if let Some(c) = ctx.categories.get(cat_id) {
        return (
            c.category_id.as_str(),
            c.name.clone(),
            c.color_dark.clone(),
            c.color_light.clone(),
            Some(c.icon_key.clone()),
        );
    }
    if let Some(c) = ctx.categories.get(CAT_UNCATEGORIZED) {
        return (
            c.category_id.as_str(),
            c.name.clone(),
            c.color_dark.clone(),
            c.color_light.clone(),
            Some(c.icon_key.clone()),
        );
    }
    (
        CAT_UNCATEGORIZED,
        "Uncategorized".to_string(),
        "#4B5060".to_string(),
        "#949BAD".to_string(),
        Some("cat_none".to_string()),
    )
}

fn pick_theme_color(dark: &str, light: &str, custom: Option<&str>, theme: ThemeMode) -> String {
    if let Some(c) = custom {
        return c.to_string();
    }
    match theme {
        ThemeMode::Dark => dark.to_string(),
        ThemeMode::Light => light.to_string(),
    }
}

struct AggregatedUsage {
    cat_slices: Vec<DonutSlice>,
    app_slices: Vec<DonutSlice>,
    apps: Vec<AppUsageRow>,
    confidence_score: f64,
}

fn aggregate_slices(
    timeline_slices: &[crate::types::UnifiedSlice],
    ctx: &StatsContext<'_>,
) -> AggregatedUsage {
    // Accumulate app durations (proportional split across concurrent non-mirror apps so totals sum to unique_active_ms,
    // while preserving per-app full duration for AppUsageRow).
    struct AppAcc {
        name: String,
        cat_id: String,
        cat_name: String,
        cat_dark: String,
        cat_light: String,
        custom_color: Option<String>,
        icon_cache_path: Option<String>,
        duration_ms: i64,
        weighted_ms: f64,
        devices: BTreeSet<DeviceId>,
        platforms: BTreeSet<Platform>,
    }

    let mut apps_map: BTreeMap<String, AppAcc> = BTreeMap::new();
    let mut cat_weighted: BTreeMap<String, (String, String, String, Option<String>, f64)> =
        BTreeMap::new();
    let mut conf_num = 0.0f64;
    let mut conf_den = 0i64;

    for sl in timeline_slices {
        conf_num += sl.confidence_score * sl.duration_ms as f64;
        conf_den += sl.duration_ms;

        // Exclude mirror duplicates from double attribution.
        let primary_entries: Vec<&crate::types::SliceEntry> = if sl.entries.len() >= 2
            && sl.entries.iter().any(|e| e.is_mirror_hint)
            && sl.entries.iter().any(|e| !e.is_mirror_hint)
        {
            sl.entries.iter().filter(|e| !e.is_mirror_hint).collect()
        } else {
            sl.entries.iter().collect()
        };

        let weight = if primary_entries.is_empty() {
            0.0
        } else {
            sl.duration_ms as f64 / primary_entries.len() as f64
        };

        for e in primary_entries {
            let (cat_id, cat_name, cat_dark, cat_light, cat_icon) =
                resolve_category(&e.app_id, &e.category, ctx);
            let ov = ctx.app_overrides.get(&e.app_id);
            let disp_name = ov
                .and_then(|o| o.display_name.clone())
                .unwrap_or_else(|| e.app_name.clone());
            let custom_color = ov.and_then(|o| o.custom_color.clone());
            let icon_cache_path = ov.and_then(|o| o.icon_cache_path.clone());

            let entry = apps_map.entry(e.app_id.clone()).or_insert_with(|| AppAcc {
                name: disp_name,
                cat_id: cat_id.to_string(),
                cat_name: cat_name.clone(),
                cat_dark: cat_dark.clone(),
                cat_light: cat_light.clone(),
                custom_color,
                icon_cache_path,
                duration_ms: 0,
                weighted_ms: 0.0,
                devices: BTreeSet::new(),
                platforms: BTreeSet::new(),
            });
            entry.duration_ms += sl.duration_ms;
            entry.weighted_ms += weight;
            entry.devices.insert(e.device_id.clone());
            if let Some(p) = e.platform {
                entry.platforms.insert(p);
            }

            let ce = cat_weighted
                .entry(cat_id.to_string())
                .or_insert_with(|| (cat_name, cat_dark, cat_light, cat_icon, 0.0));
            ce.4 += weight;
        }
    }

    let total_cat: f64 = cat_weighted.values().map(|v| v.4).sum();
    let mut cat_slices: Vec<DonutSlice> = cat_weighted
        .into_iter()
        .map(|(id, (label, dark, light, icon_key, dur_f))| {
            let dur = dur_f.round() as i64;
            let share = if total_cat > 0.0 { dur_f / total_cat } else { 0.0 };
            DonutSlice {
                id,
                label,
                color: pick_theme_color(&dark, &light, None, ctx.theme),
                color_dark: dark,
                color_light: light,
                icon_key,
                duration_ms: dur,
                share: (share * 10_000.0).round() / 10_000.0,
            }
        })
        .collect();
    cat_slices.sort_by(|a, b| b.duration_ms.cmp(&a.duration_ms));

    let total_app_dur: i64 = apps_map.values().map(|a| a.duration_ms).sum();
    let total_app_w: f64 = apps_map.values().map(|a| a.weighted_ms).sum();

    let mut apps: Vec<AppUsageRow> = apps_map
        .iter()
        .map(|(app_id, a)| {
            let color = pick_theme_color(
                &a.cat_dark,
                &a.cat_light,
                a.custom_color.as_deref(),
                ctx.theme,
            );
            let share = if total_app_dur > 0 {
                a.duration_ms as f64 / total_app_dur as f64
            } else {
                0.0
            };
            AppUsageRow {
                app_id: app_id.clone(),
                app_name: a.name.clone(),
                category_id: a.cat_id.clone(),
                category_name: a.cat_name.clone(),
                color,
                color_dark: a
                    .custom_color
                    .clone()
                    .unwrap_or_else(|| a.cat_dark.clone()),
                color_light: a
                    .custom_color
                    .clone()
                    .unwrap_or_else(|| a.cat_light.clone()),
                custom_color: a.custom_color.clone(),
                icon_cache_path: a.icon_cache_path.clone(),
                duration_ms: a.duration_ms,
                share: (share * 10_000.0).round() / 10_000.0,
                device_ids: a.devices.iter().cloned().collect(),
                platforms: a.platforms.iter().copied().collect(),
            }
        })
        .collect();
    apps.sort_by(|a, b| b.duration_ms.cmp(&a.duration_ms));

    let mut app_slices: Vec<DonutSlice> = apps_map
        .into_iter()
        .map(|(app_id, a)| {
            let dark = a.custom_color.clone().unwrap_or_else(|| a.cat_dark.clone());
            let light = a
                .custom_color
                .clone()
                .unwrap_or_else(|| a.cat_light.clone());
            let share = if total_app_w > 0.0 {
                a.weighted_ms / total_app_w
            } else {
                0.0
            };
            DonutSlice {
                id: app_id,
                label: a.name,
                color: pick_theme_color(&dark, &light, a.custom_color.as_deref(), ctx.theme),
                color_dark: dark,
                color_light: light,
                icon_key: None,
                duration_ms: a.weighted_ms.round() as i64,
                share: (share * 10_000.0).round() / 10_000.0,
            }
        })
        .collect();
    app_slices.sort_by(|a, b| b.duration_ms.cmp(&a.duration_ms));

    let confidence_score = if conf_den > 0 {
        ((conf_num / conf_den as f64) * 10_000.0).round() / 10_000.0
    } else {
        1.0
    };

    AggregatedUsage {
        cat_slices,
        app_slices,
        apps,
        confidence_score,
    }
}

pub fn compute_day_stats(
    segments: &[ActivitySegment],
    date_str: &str,
    iana_tz: &str,
    group_by: GroupBy,
    device_filter: Option<&BTreeSet<DeviceId>>,
    ctx: &StatsContext<'_>,
) -> Result<DayStats, SqrnError> {
    let tz = parse_tz(iana_tz)?;
    let date = parse_date(date_str)?;
    let (start_ms, end_ms) = local_day_bounds_utc_ms(date, tz);

    let tl = compute_unified_timeline(segments, start_ms, end_ms, ctx.devices, device_filter);
    let agg = aggregate_slices(&tl.slices, ctx);

    // 14-day trailing average (excluding the target date itself, averaging active days).
    let mut hist_sum = 0i64;
    let mut hist_days = 0i64;
    for back in 1..=14 {
        if let Some(prev_date) = date.checked_sub_days(Days::new(back)) {
            let (ps, pe) = local_day_bounds_utc_ms(prev_date, tz);
            let ptl = compute_unified_timeline(segments, ps, pe, ctx.devices, device_filter);
            if ptl.unique_active_ms > 0 {
                hist_sum += ptl.unique_active_ms;
                hist_days += 1;
            }
        }
    }
    let avg_14d_ms = if hist_days > 0 {
        Some(hist_sum / hist_days)
    } else {
        None
    };
    let delta_vs_14d_ms = avg_14d_ms.map(|avg| tl.unique_active_ms - avg);
    let delta_vs_14d_pct = match (avg_14d_ms, delta_vs_14d_ms) {
        (Some(avg), Some(delta)) if avg > 0 => {
            Some(((delta as f64 / avg as f64) * 1000.0).round() / 10.0)
        }
        _ => None,
    };

    let donut_slices = match group_by {
        GroupBy::Category => agg.cat_slices,
        GroupBy::App => agg.app_slices,
    };

    Ok(DayStats {
        date: date.format("%Y-%m-%d").to_string(),
        iana_tz: iana_tz.to_string(),
        group_by,
        unique_active_ms: tl.unique_active_ms,
        device_time_ms: tl.device_time_ms,
        overlap_ms: tl.overlap_ms,
        avg_14d_ms,
        delta_vs_14d_ms,
        delta_vs_14d_pct,
        donut_slices,
        apps: agg.apps,
        confidence_score: agg.confidence_score,
    })
}

pub fn compute_week_stats(
    segments: &[ActivitySegment],
    week_start_str: &str,
    iana_tz: &str,
    device_filter: Option<&BTreeSet<DeviceId>>,
    ctx: &StatsContext<'_>,
) -> Result<WeekStats, SqrnError> {
    let tz = parse_tz(iana_tz)?;
    let start_date = parse_date(week_start_str)?;
    let end_date = start_date
        .checked_add_days(Days::new(6))
        .ok_or_else(|| SqrnError::InvalidDate(week_start_str.to_string()))?;

    let mut days = Vec::with_capacity(7);
    let mut total_unique = 0i64;
    let mut active_day_count = 0i64;

    for offset in 0..7u64 {
        let d = start_date.checked_add_days(Days::new(offset)).unwrap();
        let (ds, de) = local_day_bounds_utc_ms(d, tz);
        let dtl = compute_unified_timeline(segments, ds, de, ctx.devices, device_filter);
        let dagg = aggregate_slices(&dtl.slices, ctx);
        total_unique += dtl.unique_active_ms;
        if dtl.unique_active_ms > 0 {
            active_day_count += 1;
        }
        days.push(DayBarBucket {
            date: d.format("%Y-%m-%d").to_string(),
            weekday: d.weekday().number_from_monday() as u8,
            unique_active_ms: dtl.unique_active_ms,
            overlap_ms: dtl.overlap_ms,
            category_slices: dagg.cat_slices,
        });
    }

    let (ws_ms, _) = local_day_bounds_utc_ms(start_date, tz);
    let (_, we_ms) = local_day_bounds_utc_ms(end_date, tz);
    let week_tl = compute_unified_timeline(segments, ws_ms, we_ms, ctx.devices, device_filter);
    let week_agg = aggregate_slices(&week_tl.slices, ctx);

    // Previous week comparison
    let prev_start = start_date.checked_sub_days(Days::new(7));
    let prev_week_total_ms = prev_start.map(|ps| {
        let pe = ps.checked_add_days(Days::new(6)).unwrap();
        let (s, _) = local_day_bounds_utc_ms(ps, tz);
        let (_, e) = local_day_bounds_utc_ms(pe, tz);
        compute_unified_timeline(segments, s, e, ctx.devices, device_filter).unique_active_ms
    });
    let prev_week_total_ms = prev_week_total_ms.filter(|&v| v > 0);
    let delta_vs_prev_week_ms = prev_week_total_ms.map(|p| total_unique - p);
    let delta_vs_prev_week_pct = match (prev_week_total_ms, delta_vs_prev_week_ms) {
        (Some(p), Some(d)) if p > 0 => Some(((d as f64 / p as f64) * 1000.0).round() / 10.0),
        _ => None,
    };

    let daily_avg_ms = if active_day_count > 0 {
        total_unique / active_day_count
    } else {
        0
    };

    Ok(WeekStats {
        week_start: start_date.format("%Y-%m-%d").to_string(),
        week_end: end_date.format("%Y-%m-%d").to_string(),
        iana_tz: iana_tz.to_string(),
        days,
        total_unique_active_ms: total_unique,
        daily_avg_ms,
        prev_week_total_ms,
        delta_vs_prev_week_ms,
        delta_vs_prev_week_pct,
        device_time_ms: week_tl.device_time_ms,
        overlap_ms: week_tl.overlap_ms,
        category_totals: week_agg.cat_slices,
        top_apps: week_agg.apps,
    })
}

fn days_in_month(year: i32, month: u32) -> Result<u32, SqrnError> {
    let first = NaiveDate::from_ymd_opt(year, month, 1)
        .ok_or_else(|| SqrnError::InvalidDate(format!("{year}-{month:02}")))?;
    let next = if month == 12 {
        NaiveDate::from_ymd_opt(year + 1, 1, 1)
    } else {
        NaiveDate::from_ymd_opt(year, month + 1, 1)
    }
    .ok_or_else(|| SqrnError::InvalidDate(format!("{year}-{month:02}")))?;
    Ok((next - first).num_days() as u32)
}

pub fn compute_month_stats(
    segments: &[ActivitySegment],
    year: i32,
    month: u32,
    iana_tz: &str,
    device_filter: Option<&BTreeSet<DeviceId>>,
    ctx: &StatsContext<'_>,
) -> Result<MonthStats, SqrnError> {
    let tz = parse_tz(iana_tz)?;
    let n_days = days_in_month(year, month)?;
    let first_day = NaiveDate::from_ymd_opt(year, month, 1).unwrap();
    let last_day = NaiveDate::from_ymd_opt(year, month, n_days).unwrap();

    let mut days = Vec::with_capacity(n_days as usize);
    let mut total_unique = 0i64;
    let mut active_days = 0u32;
    let mut heaviest_day: Option<MonthDayCell> = None;
    let mut lightest_active_day: Option<MonthDayCell> = None;

    for dom in 1..=n_days {
        let d = NaiveDate::from_ymd_opt(year, month, dom).unwrap();
        let (ds, de) = local_day_bounds_utc_ms(d, tz);
        let dtl = compute_unified_timeline(segments, ds, de, ctx.devices, device_filter);
        let dagg = aggregate_slices(&dtl.slices, ctx);
        let cell = MonthDayCell {
            date: d.format("%Y-%m-%d").to_string(),
            day_of_month: dom,
            weekday: d.weekday().number_from_monday() as u8,
            unique_active_ms: dtl.unique_active_ms,
            heat_level: heat_level_for_ms(dtl.unique_active_ms),
            category_strip: dagg.cat_slices,
        };
        total_unique += cell.unique_active_ms;
        if cell.unique_active_ms > 0 {
            active_days += 1;
            if heaviest_day
                .as_ref()
                .is_none_or(|h| cell.unique_active_ms > h.unique_active_ms)
            {
                heaviest_day = Some(cell.clone());
            }
            if lightest_active_day
                .as_ref()
                .is_none_or(|l| cell.unique_active_ms < l.unique_active_ms)
            {
                lightest_active_day = Some(cell.clone());
            }
        }
        days.push(cell);
    }

    let (ms_start, _) = local_day_bounds_utc_ms(first_day, tz);
    let (_, ms_end) = local_day_bounds_utc_ms(last_day, tz);
    let mtl = compute_unified_timeline(segments, ms_start, ms_end, ctx.devices, device_filter);
    let magg = aggregate_slices(&mtl.slices, ctx);

    let daily_avg_ms = if active_days > 0 {
        total_unique / active_days as i64
    } else {
        0
    };

    Ok(MonthStats {
        year,
        month,
        iana_tz: iana_tz.to_string(),
        days,
        total_unique_active_ms: total_unique,
        daily_avg_ms,
        active_days,
        heaviest_day,
        lightest_active_day,
        category_totals: magg.cat_slices,
        top_apps: magg.apps,
    })
}

pub fn compute_year_stats(
    segments: &[ActivitySegment],
    year: i32,
    iana_tz: &str,
    device_filter: Option<&BTreeSet<DeviceId>>,
    ctx: &StatsContext<'_>,
) -> Result<YearStats, SqrnError> {
    let tz = parse_tz(iana_tz)?;
    let jan1 = NaiveDate::from_ymd_opt(year, 1, 1)
        .ok_or_else(|| SqrnError::InvalidDate(year.to_string()))?;
    let dec31 = NaiveDate::from_ymd_opt(year, 12, 31)
        .ok_or_else(|| SqrnError::InvalidDate(year.to_string()))?;

    let (y_start, _) = local_day_bounds_utc_ms(jan1, tz);
    let (_, y_end) = local_day_bounds_utc_ms(dec31, tz);
    let ytl = compute_unified_timeline(segments, y_start, y_end, ctx.devices, device_filter);
    let yagg = aggregate_slices(&ytl.slices, ctx);

    let mut grid_days = Vec::with_capacity(366);
    let mut monthly_bars = Vec::with_capacity(12);
    let mut active_days = 0u32;
    let mut cur_streak = 0u32;
    let mut longest_streak = 0u32;

    // Fast path: project already-computed year timeline slices into local days & months.
    let mut day_totals: BTreeMap<NaiveDate, i64> = BTreeMap::new();
    for sl in &ytl.slices {
        let mut cursor = sl.start_utc_ms;
        while cursor < sl.end_utc_ms {
            let dt = chrono::Utc
                .timestamp_millis_opt(cursor)
                .single()
                .unwrap()
                .with_timezone(&tz);
            let d = dt.date_naive();
            let (_, next_mid) = local_day_bounds_utc_ms(d, tz);
            let seg_end = sl.end_utc_ms.min(next_mid);
            if seg_end > cursor {
                *day_totals.entry(d).or_insert(0) += seg_end - cursor;
                cursor = seg_end;
            } else {
                break;
            }
        }
    }

    for month in 1..=12u32 {
        let nd = days_in_month(year, month)?;
        let m_first = NaiveDate::from_ymd_opt(year, month, 1).unwrap();
        let m_last = NaiveDate::from_ymd_opt(year, month, nd).unwrap();
        let (ms, _) = local_day_bounds_utc_ms(m_first, tz);
        let (_, me) = local_day_bounds_utc_ms(m_last, tz);
        let mtl = compute_unified_timeline(segments, ms, me, ctx.devices, device_filter);
        let magg = aggregate_slices(&mtl.slices, ctx);
        monthly_bars.push(YearMonthBar {
            month,
            unique_active_ms: mtl.unique_active_ms,
            category_slices: magg.cat_slices,
        });

        for dom in 1..=nd {
            let d = NaiveDate::from_ymd_opt(year, month, dom).unwrap();
            let ms_day = *day_totals.get(&d).unwrap_or(&0);
            if ms_day > 0 {
                active_days += 1;
                cur_streak += 1;
                longest_streak = longest_streak.max(cur_streak);
            } else {
                cur_streak = 0;
            }
            grid_days.push(YearGridDay {
                date: d.format("%Y-%m-%d").to_string(),
                unique_active_ms: ms_day,
                heat_level: heat_level_for_ms(ms_day),
            });
        }
    }

    let daily_avg_ms = if active_days > 0 {
        ytl.unique_active_ms / active_days as i64
    } else {
        0
    };

    Ok(YearStats {
        year,
        iana_tz: iana_tz.to_string(),
        grid_days,
        monthly_bars,
        total_unique_active_ms: ytl.unique_active_ms,
        daily_avg_ms,
        active_days,
        longest_streak_days: longest_streak,
        category_totals: yagg.cat_slices,
        top_apps: yagg.apps,
    })
}
