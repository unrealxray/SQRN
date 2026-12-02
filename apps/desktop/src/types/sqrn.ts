export type Platform = "windows" | "macos" | "android" | "ios";

export type ThemePreference = "dark" | "light" | "system";
export type ResolvedTheme = "dark" | "light";
export type Language = "en" | "ru";
export type GroupBy = "category" | "app";
export type WeekBarMode = "stacked" | "total";
export type ActivityPeriod = "day" | "week" | "month" | "year";
export type MainTab = "activity" | "focus" | "settings";
export type SettingsTab = "appearance" | "categories" | "privacy" | "sync";

export interface Device {
  device_id: string;
  name: string;
  platform: Platform;
  os_version: string;
  app_version: string;
  visible_in_stats: boolean;
  last_seen_utc: number;
  clock_offset_ms: number;
  clock_uncert_ms: number;
  created_utc: number;
  is_this_device?: boolean;
  active_widgets?: number;
}

export interface Category {
  category_id: string;
  name: string;
  icon_key: string;
  color_dark: string;
  color_light: string;
  sort_order: number;
  is_system: boolean;
  version: number;
  deleted: boolean;
  updated_utc_ms: number;
}

export interface AppOverride {
  app_id: string;
  category_id: string;
  custom_color: string | null;
  display_name: string | null;
  icon_cache_path: string | null;
  is_manual: boolean;
  version: number;
  updated_utc_ms: number;
  platform_hint?: Platform;
}

export interface UiPreferences {
  theme: ThemePreference;
  language: Language;
  day_group_by: GroupBy;
  week_mode: WeekBarMode;
  widget_donut_group_by: GroupBy;
  ignore_incognito: boolean;
  local_api_enabled: boolean;
  sync_server_url: string;
}

export type PrivacyAction = "drop" | "mask";

export interface DailyScheduleWindow {
  start_min: number;
  end_min: number;
  days_of_week: number[];
}

export interface PrivacyRule {
  rule_id: string;
  name: string;
  mode: PrivacyAction;
  match_app_glob: string | null;
  match_title_rx: string | null;
  schedule: DailyScheduleWindow | null;
  mask_title_only: boolean;
  enabled: boolean;
  version: number;
  deleted: boolean;
  updated_utc_ms: number;
  description?: string;
}

export type EnforcementMode = "soft_nudge" | "hard_block";
export type FocusTargetKind = "app" | "category";

export type FocusCondition =
  | { type: "daily_limit"; max_minutes: number }
  | { type: "schedule"; windows: DailyScheduleWindow[] }
  | { type: "focus_session_only"; profile?: string | null };

export interface FocusRule {
  rule_id: string;
  name: string;
  enforcement: EnforcementMode;
  target_kind: FocusTargetKind;
  target_apps: string[];
  condition: FocusCondition;
  nudge_delay_sec: number;
  snooze_min: number;
  enabled: boolean;
  version: number;
  deleted: boolean;
  updated_utc_ms: number;
  used_today_min?: number;
}

export interface FocusSession {
  session_id: string;
  profile: string;
  started_utc_ms: number;
  planned_end_utc_ms: number | null;
  ended_utc_ms: number | null;
  active: boolean;
}

export interface DonutSlice {
  id: string;
  label: string;
  color: string;
  color_dark: string;
  color_light: string;
  icon_key: string | null;
  duration_ms: number;
  share: number;
}

export interface AppUsageRow {
  app_id: string;
  app_name: string;
  category_id: string;
  category_name: string;
  color: string;
  color_dark: string;
  color_light: string;
  custom_color: string | null;
  icon_cache_path: string | null;
  duration_ms: number;
  share: number;
  device_ids: string[];
  platforms: Platform[];
}

export interface DayStats {
  date: string;
  iana_tz: string;
  group_by: GroupBy;
  unique_active_ms: number;
  device_time_ms: Record<string, number>;
  overlap_ms: number;
  avg_14d_ms: number | null;
  delta_vs_14d_ms: number | null;
  delta_vs_14d_pct: number | null;
  donut_slices: DonutSlice[];
  apps: AppUsageRow[];
  confidence_score: number;
}

export interface DayBarBucket {
  date: string;
  weekday: number;
  unique_active_ms: number;
  overlap_ms: number;
  category_slices: DonutSlice[];
}

export interface WeekStats {
  week_start: string;
  week_end: string;
  iana_tz: string;
  days: DayBarBucket[];
  total_unique_active_ms: number;
  daily_avg_ms: number;
  prev_week_total_ms: number | null;
  delta_vs_prev_week_ms: number | null;
  delta_vs_prev_week_pct: number | null;
  device_time_ms: Record<string, number>;
  overlap_ms: number;
  category_totals: DonutSlice[];
  top_apps: AppUsageRow[];
}

export interface MonthDayCell {
  date: string;
  day_of_month: number;
  weekday: number;
  unique_active_ms: number;
  heat_level: number;
  category_strip: DonutSlice[];
}

export interface MonthStats {
  year: number;
  month: number;
  iana_tz: string;
  days: MonthDayCell[];
  total_unique_active_ms: number;
  daily_avg_ms: number;
  active_days: number;
  heaviest_day: MonthDayCell | null;
  lightest_active_day: MonthDayCell | null;
  prev_month_delta_ms?: number | null;
  category_totals: DonutSlice[];
  top_apps: AppUsageRow[];
}

export interface YearGridDay {
  date: string;
  unique_active_ms: number;
  heat_level: number;
}

export interface YearMonthBar {
  month: number;
  unique_active_ms: number;
  category_slices: DonutSlice[];
}

export interface YearStats {
  year: number;
  iana_tz: string;
  grid_days: YearGridDay[];
  monthly_bars: YearMonthBar[];
  total_unique_active_ms: number;
  daily_avg_ms: number;
  active_days: number;
  longest_streak_days: number;
  days_under_4h?: number;
  category_totals: DonutSlice[];
  top_apps: AppUsageRow[];
}

export interface DaemonStatus {
  online: boolean;
  api_version: string;
  tracking_paused: boolean;
  sync_connected: boolean;
  sync_hub_running?: boolean;
  sync_hub_urls?: string[];
  sync_hub_token?: string;
  sync_latency_ms: number | null;
  last_sync_utc_ms: number | null;
  clock_offset_ms: number;
  clock_uncert_ms: number;
  outbox_pending: number;
  sync_server_url: string;
  local_api_url: string;
  local_api_token: string;
  current_app_id: string | null;
  current_app_name: string | null;
  active_focus_session: FocusSession | null;
}

export type ConnectionMode = "live" | "demo";
