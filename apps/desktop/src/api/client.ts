import type {
  AppOverride,
  Category,
  ConnectionMode,
  DaemonStatus,
  DayStats,
  Device,
  FocusRule,
  FocusSession,
  GroupBy,
  MonthStats,
  PrivacyRule,
  UiPreferences,
  WeekStats,
  YearStats,
} from "../types/sqrn";

export const API_BASE = "http://127.0.0.1:47820";

export const MODERN_PALETTE_DARK = [
  "#5E8BFF", "#34D399", "#22D3EE", "#F5B041", "#F46A85", "#A78BFA",
  "#FB7D5B", "#D9BE8A", "#56B4E9", "#E9C85B", "#E273D9", "#7E869A",
];

const DEFAULT_CATEGORIES: Category[] = [
  { category_id: "dev", name: "Development", icon_key: "cat_dev", color_dark: "#5E8BFF", color_light: "#3B6EF5", sort_order: 1, is_system: true, version: 1, deleted: false, updated_utc_ms: 0 },
  { category_id: "study", name: "Study", icon_key: "cat_study", color_dark: "#34D399", color_light: "#10A372", sort_order: 2, is_system: true, version: 1, deleted: false, updated_utc_ms: 0 },
  { category_id: "work", name: "Work", icon_key: "cat_work", color_dark: "#22D3EE", color_light: "#0891B2", sort_order: 3, is_system: true, version: 1, deleted: false, updated_utc_ms: 0 },
  { category_id: "comm", name: "Communication", icon_key: "cat_comm", color_dark: "#F5B041", color_light: "#D98218", sort_order: 4, is_system: true, version: 1, deleted: false, updated_utc_ms: 0 },
  { category_id: "social", name: "Social", icon_key: "cat_social", color_dark: "#F46A85", color_light: "#E13B60", sort_order: 5, is_system: true, version: 1, deleted: false, updated_utc_ms: 0 },
  { category_id: "ent", name: "Entertainment", icon_key: "cat_ent", color_dark: "#A78BFA", color_light: "#7C58EB", sort_order: 6, is_system: true, version: 1, deleted: false, updated_utc_ms: 0 },
  { category_id: "games", name: "Games", icon_key: "cat_games", color_dark: "#FB7D5B", color_light: "#EA5838", sort_order: 7, is_system: true, version: 1, deleted: false, updated_utc_ms: 0 },
  { category_id: "read", name: "Reading", icon_key: "cat_read", color_dark: "#D9BE8A", color_light: "#9F7F40", sort_order: 8, is_system: true, version: 1, deleted: false, updated_utc_ms: 0 },
  { category_id: "browse", name: "Browsing", icon_key: "cat_browse", color_dark: "#56B4E9", color_light: "#1D8CC8", sort_order: 9, is_system: true, version: 1, deleted: false, updated_utc_ms: 0 },
  { category_id: "faith", name: "Faith", icon_key: "cat_faith", color_dark: "#E9C85B", color_light: "#B58D14", sort_order: 10, is_system: true, version: 1, deleted: false, updated_utc_ms: 0 },
  { category_id: "create", name: "Creativity", icon_key: "cat_create", color_dark: "#E273D9", color_light: "#C03CB5", sort_order: 11, is_system: true, version: 1, deleted: false, updated_utc_ms: 0 },
  { category_id: "util", name: "Utilities", icon_key: "cat_util", color_dark: "#7E869A", color_light: "#606778", sort_order: 12, is_system: true, version: 1, deleted: false, updated_utc_ms: 0 },
  { category_id: "uncategorized", name: "Uncategorized", icon_key: "cat_none", color_dark: "#4B5060", color_light: "#949BAD", sort_order: 999, is_system: true, version: 1, deleted: false, updated_utc_ms: 0 },
];

const DEMO_DEVICES: Device[] = [
  { device_id: "dev-win", name: "ROG Strix", platform: "windows", os_version: "Windows 11", app_version: "0.1.0", visible_in_stats: true, last_seen_utc: Date.now(), clock_offset_ms: -12, clock_uncert_ms: 48, created_utc: Date.now() - 864e5 * 20, is_this_device: true },
  { device_id: "dev-and", name: "Galaxy S25", platform: "android", os_version: "Android 16", app_version: "0.1.0", visible_in_stats: true, last_seen_utc: Date.now() - 12000, clock_offset_ms: 8, clock_uncert_ms: 62, created_utc: Date.now() - 864e5 * 14, active_widgets: 2 },
  { device_id: "dev-mac", name: "MacBook", platform: "macos", os_version: "macOS 15", app_version: "0.1.0", visible_in_stats: false, last_seen_utc: Date.now() - 240000, clock_offset_ms: 4, clock_uncert_ms: 55, created_utc: Date.now() - 864e5 * 10 },
];

const DEMO_OVERRIDES: AppOverride[] = [
  { app_id: "jetbrains.intellij", category_id: "dev", custom_color: null, display_name: "IntelliJ IDEA", icon_cache_path: null, is_manual: false, version: 1, updated_utc_ms: 0, platform_hint: "windows" },
  { app_id: "md.obsidian", category_id: "study", custom_color: "#A78BFA", display_name: "Obsidian", icon_cache_path: null, is_manual: true, version: 2, updated_utc_ms: 0, platform_hint: "windows" },
  { app_id: "google.youtube", category_id: "ent", custom_color: "#F45D7B", display_name: "YouTube", icon_cache_path: null, is_manual: true, version: 2, updated_utc_ms: 0, platform_hint: "android" },
  { app_id: "telegram.desktop", category_id: "comm", custom_color: "#38BDF8", display_name: "Telegram", icon_cache_path: null, is_manual: true, version: 2, updated_utc_ms: 0, platform_hint: "android" },
  { app_id: "microsoft.vscode", category_id: "dev", custom_color: null, display_name: "VS Code", icon_cache_path: null, is_manual: false, version: 1, updated_utc_ms: 0, platform_hint: "windows" },
  { app_id: "valve.steam", category_id: "games", custom_color: null, display_name: "Steam", icon_cache_path: null, is_manual: false, version: 1, updated_utc_ms: 0, platform_hint: "windows" },
  { app_id: "anki.desktop", category_id: "study", custom_color: null, display_name: "Anki", icon_cache_path: null, is_manual: false, version: 1, updated_utc_ms: 0, platform_hint: "android" },
  { app_id: "google.chrome", category_id: "browse", custom_color: null, display_name: "Chrome", icon_cache_path: null, is_manual: false, version: 1, updated_utc_ms: 0, platform_hint: "windows" },
  { app_id: "tencent.wechat", category_id: "comm", custom_color: null, display_name: "WeChat", icon_cache_path: null, is_manual: false, version: 1, updated_utc_ms: 0, platform_hint: "android" },
  { app_id: "octa.praytime", category_id: "faith", custom_color: null, display_name: "Praytime", icon_cache_path: null, is_manual: false, version: 1, updated_utc_ms: 0, platform_hint: "android" },
  { app_id: "notion.app", category_id: "uncategorized", custom_color: null, display_name: "Notion", icon_cache_path: null, is_manual: false, version: 1, updated_utc_ms: 0, platform_hint: "windows" },
];

const DEMO_FOCUS_RULES: FocusRule[] = [
  { rule_id: "fr-1", name: "YouTube", enforcement: "soft_nudge", target_kind: "app", target_apps: ["google.youtube"], condition: { type: "daily_limit", max_minutes: 45 }, nudge_delay_sec: 10, snooze_min: 10, enabled: true, version: 1, deleted: false, updated_utc_ms: 0, used_today_min: 45 },
  { rule_id: "fr-2", name: "Steam", enforcement: "hard_block", target_kind: "app", target_apps: ["valve.steam"], condition: { type: "schedule", windows: [{ start_min: 540, end_min: 780, days_of_week: [1, 2, 3, 4, 5] }] }, nudge_delay_sec: 10, snooze_min: 10, enabled: true, version: 1, deleted: false, updated_utc_ms: 0 },
  { rule_id: "fr-3", name: "Social", enforcement: "soft_nudge", target_kind: "category", target_apps: ["social"], condition: { type: "daily_limit", max_minutes: 30 }, nudge_delay_sec: 10, snooze_min: 10, enabled: true, version: 1, deleted: false, updated_utc_ms: 0, used_today_min: 14 },
  { rule_id: "fr-4", name: "Telegram", enforcement: "hard_block", target_kind: "app", target_apps: ["telegram.desktop"], condition: { type: "focus_session_only", profile: null }, nudge_delay_sec: 10, snooze_min: 10, enabled: true, version: 1, deleted: false, updated_utc_ms: 0 },
  { rule_id: "fr-5", name: "Games", enforcement: "hard_block", target_kind: "category", target_apps: ["games"], condition: { type: "schedule", windows: [{ start_min: 1380, end_min: 420, days_of_week: [] }] }, nudge_delay_sec: 10, snooze_min: 10, enabled: false, version: 1, deleted: false, updated_utc_ms: 0 },
];

const DEMO_PRIVACY_RULES: PrivacyRule[] = [
  { rule_id: "pr-1", name: "Personal chats in Telegram", mode: "mask", match_app_glob: "app:telegram*", match_title_rx: null, schedule: null, mask_title_only: false, enabled: true, version: 1, deleted: false, updated_utc_ms: 0, description: "Time counts toward daily total, stored as “Private Session”." },
  { rule_id: "pr-2", name: "Banking, Passwords & Auth", mode: "drop", match_app_glob: "*bank*, *1password*, *keepass*", match_title_rx: null, schedule: null, mask_title_only: false, enabled: true, version: 1, deleted: false, updated_utc_ms: 0, description: "Discarded in RAM immediately — zero disk or sync trace." },
  { rule_id: "pr-3", name: "WeChat window titles", mode: "mask", match_app_glob: "app:wechat*", match_title_rx: null, schedule: null, mask_title_only: true, enabled: true, version: 1, deleted: false, updated_utc_ms: 0, description: "Strips contact names while keeping Communication time accurate." },
  { rule_id: "pr-4", name: "Quiet overnight hours", mode: "drop", match_app_glob: null, match_title_rx: null, schedule: { start_min: 0, end_min: 360, days_of_week: [] }, mask_title_only: false, enabled: false, version: 1, deleted: false, updated_utc_ms: 0, description: "Pauses telemetry completely during 00:00–06:00." },
];

function seededRng(seed: number) {
  let s = seed | 0;
  return () => {
    s = (s + 0x6d2b79f5) | 0;
    let t = Math.imul(s ^ (s >>> 15), 1 | s);
    t = (t + Math.imul(t ^ (t >>> 7), 61 | t)) ^ t;
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
  };
}

async function apiJson<T>(path: string, init?: RequestInit): Promise<T | null> {
  try {
    const ctrl = new AbortController();
    const timer = setTimeout(() => ctrl.abort(), 1400);
    const res = await fetch(`${API_BASE}${path}`, {
      ...init,
      headers: { "Content-Type": "application/json", ...(init?.headers ?? {}) },
      signal: ctrl.signal,
    });
    clearTimeout(timer);
    if (!res.ok) return null;
    if (res.status === 204) return null;
    return (await res.json()) as T;
  } catch {
    return null;
  }
}

export interface BootstrapPayload {
  mode: ConnectionMode;
  status: DaemonStatus;
  devices: Device[];
  categories: Category[];
  overrides: AppOverride[];
  preferences: UiPreferences;
  focusRules: FocusRule[];
  privacyRules: PrivacyRule[];
}

export async function bootstrapSqrn(): Promise<BootstrapPayload> {
  let status: DaemonStatus | null = null;
  for (let attempt = 0; attempt < 4; attempt++) {
    status = await apiJson<DaemonStatus>("/api/v1/status");
    if (status) break;
    await new Promise((r) => setTimeout(r, 250));
  }
  if (status) {
    const [devices, categories, overrides, prefsMap, focusRules, privacyRules] = await Promise.all([
      apiJson<Device[]>("/api/v1/devices"),
      apiJson<Category[]>("/api/v1/categories"),
      apiJson<AppOverride[]>("/api/v1/apps/overrides"),
      apiJson<Record<string, string>>("/api/v1/preferences"),
      apiJson<FocusRule[]>("/api/v1/rules/focus"),
      apiJson<PrivacyRule[]>("/api/v1/rules/privacy"),
    ]);
    const p = prefsMap ?? {};
    return {
      mode: "live",
      status,
      devices: devices?.length ? devices : DEMO_DEVICES,
      categories: categories?.length ? categories : DEFAULT_CATEGORIES,
      overrides: overrides ?? [],
      preferences: {
        theme: (p.theme as UiPreferences["theme"]) || "dark",
        language: (p.language as UiPreferences["language"]) || "en",
        day_group_by: (p.day_group_by as GroupBy) || "category",
        week_mode: (p.week_mode as UiPreferences["week_mode"]) || "stacked",
        widget_donut_group_by: (p.widget_donut_group_by as GroupBy) || "category",
        ignore_incognito: p.ignore_incognito !== "false",
        local_api_enabled: p.local_api_enabled !== "false",
        sync_server_url: p.sync_server_url || "http://127.0.0.1:47821",
      },
      focusRules: focusRules ?? [],
      privacyRules: privacyRules ?? [],
    };
  }

  return {
    mode: "demo",
    status: {
      online: false,
      api_version: "1.0",
      tracking_paused: false,
      sync_connected: true,
      sync_hub_running: true,
      sync_hub_urls: ["http://192.168.1.42:47821"],
      sync_hub_token: "sqrn_sync_demo_token_42",
      sync_latency_ms: 14,
      last_sync_utc_ms: Date.now(),
      clock_offset_ms: -12,
      clock_uncert_ms: 48,
      outbox_pending: 0,
      sync_server_url: "http://192.168.1.42:47821",
      local_api_url: API_BASE,
      local_api_token: "sqrn_api_9f2a8c4e1b7d",
      current_app_id: "jetbrains.intellij",
      current_app_name: "IntelliJ IDEA",
      active_focus_session: null,
    },
    devices: DEMO_DEVICES,
    categories: DEFAULT_CATEGORIES,
    overrides: DEMO_OVERRIDES,
    preferences: {
      theme: "dark",
      language: "en",
      day_group_by: "category",
      week_mode: "stacked",
      widget_donut_group_by: "category",
      ignore_incognito: true,
      local_api_enabled: true,
      sync_server_url: "https://sync.sqrn.local",
    },
    focusRules: DEMO_FOCUS_RULES,
    privacyRules: DEMO_PRIVACY_RULES,
  };
}

export interface SyncNowResult {
  ok: boolean;
  pushed_count?: number;
  pulled_segments?: number;
  latency_ms?: number;
  error?: string;
}

export async function triggerSyncNow(mode: ConnectionMode): Promise<SyncNowResult> {
  if (mode !== "live") {
    return { ok: true, pushed_count: 0, pulled_segments: 0, latency_ms: 12 };
  }
  const res = await apiJson<SyncNowResult>("/api/v1/sync/now", {
    method: "POST",
    body: "{}",
  });
  return res ?? { ok: false, error: "Local API unreachable" };
}

export async function fetchDayStats(
  mode: ConnectionMode,
  date: string,
  deviceIds: string[],
  groupBy: GroupBy,
  categories: Category[],
  overrides: AppOverride[],
  isLightTheme: boolean
): Promise<DayStats> {
  if (mode === "live") {
    const q = new URLSearchParams({ date, group_by: groupBy });
    if (deviceIds.length) q.set("devices", deviceIds.join(","));
    const live = await apiJson<DayStats>(`/api/v1/stats/day?${q.toString()}`);
    if (live) return live;
  }
  return buildDemoDayStats(date, deviceIds, groupBy, categories, overrides, isLightTheme);
}

export async function fetchWeekStats(
  mode: ConnectionMode,
  weekStart: string,
  deviceIds: string[],
  categories: Category[],
  isLightTheme: boolean
): Promise<WeekStats> {
  if (mode === "live") {
    const q = new URLSearchParams({ week_start: weekStart });
    if (deviceIds.length) q.set("devices", deviceIds.join(","));
    const live = await apiJson<WeekStats>(`/api/v1/stats/week?${q.toString()}`);
    if (live) return live;
  }
  return buildDemoWeekStats(weekStart, deviceIds, categories, isLightTheme);
}

export async function fetchMonthStats(
  mode: ConnectionMode,
  year: number,
  month: number,
  deviceIds: string[],
  categories: Category[],
  isLightTheme: boolean
): Promise<MonthStats> {
  if (mode === "live") {
    const q = new URLSearchParams({ year: String(year), month: String(month) });
    if (deviceIds.length) q.set("devices", deviceIds.join(","));
    const live = await apiJson<MonthStats>(`/api/v1/stats/month?${q.toString()}`);
    if (live) return live;
  }
  return buildDemoMonthStats(year, month, deviceIds, categories, isLightTheme);
}

export async function fetchYearStats(
  mode: ConnectionMode,
  year: number,
  deviceIds: string[],
  categories: Category[],
  isLightTheme: boolean
): Promise<YearStats> {
  if (mode === "live") {
    const q = new URLSearchParams({ year: String(year) });
    if (deviceIds.length) q.set("devices", deviceIds.join(","));
    const live = await apiJson<YearStats>(`/api/v1/stats/year?${q.toString()}`);
    if (live) return live;
  }
  return buildDemoYearStats(year, deviceIds, categories, isLightTheme);
}

export async function savePreferencesRemote(mode: ConnectionMode, patch: Partial<UiPreferences>) {
  if (mode === "live") {
    await apiJson("/api/v1/preferences", { method: "PUT", body: JSON.stringify(patch) });
  }
}

export async function saveDeviceVisibilityRemote(mode: ConnectionMode, id: string, visible: boolean) {
  if (mode === "live") {
    await apiJson(`/api/v1/devices/${encodeURIComponent(id)}`, {
      method: "PATCH",
      body: JSON.stringify({ visible_in_stats: visible }),
    });
  }
}

export async function saveCategoryRemote(
  mode: ConnectionMode,
  cat: Category,
  isNew = false
): Promise<Category> {
  if (mode === "live") {
    const saved = await apiJson<Category>(
      isNew ? "/api/v1/categories" : `/api/v1/categories/${encodeURIComponent(cat.category_id)}`,
      {
        method: isNew ? "POST" : "PUT",
        body: JSON.stringify({
          name: cat.name,
          icon_key: cat.icon_key,
          color_dark: cat.color_dark,
          color_light: cat.color_light,
          sort_order: cat.sort_order,
        }),
      }
    );
    if (saved) return saved;
  }
  return cat;
}

export async function deleteCategoryRemote(mode: ConnectionMode, categoryId: string): Promise<void> {
  if (mode === "live") {
    await apiJson(`/api/v1/categories/${encodeURIComponent(categoryId)}`, { method: "DELETE" });
  }
}

export async function saveAppOverrideRemote(mode: ConnectionMode, ov: AppOverride) {
  if (mode === "live") {
    await apiJson(`/api/v1/apps/overrides/${encodeURIComponent(ov.app_id)}`, {
      method: "PUT",
      body: JSON.stringify({
        category_id: ov.category_id,
        custom_color: ov.custom_color,
        display_name: ov.display_name,
      }),
    });
  }
}

export async function saveFocusRuleRemote(
  mode: ConnectionMode,
  rule: FocusRule,
  isNew = false
): Promise<FocusRule> {
  if (mode === "live") {
    const saved = await apiJson<FocusRule>(
      isNew ? "/api/v1/rules/focus" : `/api/v1/rules/focus/${encodeURIComponent(rule.rule_id)}`,
      {
        method: isNew ? "POST" : "PATCH",
        body: JSON.stringify(rule),
      }
    );
    if (saved) return saved;
  }
  return rule;
}

export async function deleteFocusRuleRemote(mode: ConnectionMode, ruleId: string): Promise<void> {
  if (mode === "live") {
    await apiJson(`/api/v1/rules/focus/${encodeURIComponent(ruleId)}`, { method: "DELETE" });
  }
}

export async function savePrivacyRuleRemote(
  mode: ConnectionMode,
  rule: PrivacyRule,
  isNew = false
): Promise<PrivacyRule> {
  if (mode === "live") {
    const saved = await apiJson<PrivacyRule>(
      isNew ? "/api/v1/rules/privacy" : `/api/v1/rules/privacy/${encodeURIComponent(rule.rule_id)}`,
      {
        method: isNew ? "POST" : "PATCH",
        body: JSON.stringify(rule),
      }
    );
    if (saved) return saved;
  }
  return rule;
}

export async function deletePrivacyRuleRemote(mode: ConnectionMode, ruleId: string): Promise<void> {
  if (mode === "live") {
    await apiJson(`/api/v1/rules/privacy/${encodeURIComponent(ruleId)}`, { method: "DELETE" });
  }
}

export async function refreshLiveEntities(mode: ConnectionMode): Promise<{
  status: DaemonStatus | null;
  devices: Device[] | null;
  overrides: AppOverride[] | null;
  focusRules: FocusRule[] | null;
  privacyRules: PrivacyRule[] | null;
} | null> {
  if (mode !== "live") return null;
  const [status, devices, overrides, focusRules, privacyRules] = await Promise.all([
    apiJson<DaemonStatus>("/api/v1/status"),
    apiJson<Device[]>("/api/v1/devices"),
    apiJson<AppOverride[]>("/api/v1/apps/overrides"),
    apiJson<FocusRule[]>("/api/v1/rules/focus"),
    apiJson<PrivacyRule[]>("/api/v1/rules/privacy"),
  ]);
  return { status, devices, overrides, focusRules, privacyRules };
}

export async function toggleFocusSessionRemote(
  mode: ConnectionMode,
  active: boolean,
  durationMin = 45
): Promise<FocusSession | null> {
  if (mode === "live") {
    if (active) {
      return apiJson<FocusSession>("/api/v1/focus/start", {
        method: "POST",
        body: JSON.stringify({ profile: "deep_work", duration_min: durationMin }),
      });
    }
    await apiJson("/api/v1/focus/stop", { method: "POST" });
    return null;
  }
  if (!active) return null;
  const now = Date.now();
  return {
    session_id: `sess-${now}`,
    profile: "deep_work",
    started_utc_ms: now,
    planned_end_utc_ms: now + durationMin * 60_000,
    ended_utc_ms: null,
    active: true,
  };
}

export async function setTrackingPausedRemote(mode: ConnectionMode, paused: boolean) {
  if (mode === "live") {
    await apiJson("/api/v1/tracking/pause", {
      method: "POST",
      body: JSON.stringify({ paused }),
    });
  }
}

/* ---------- Realistic Synthetic Demo Generators (used strictly when API is offline) ---------- */

const DEMO_APP_MINUTES: Array<{
  app_id: string;
  name: string;
  defaultCat: string;
  devs: string[];
  plats: ("windows" | "android" | "macos")[];
  min: number;
}> = [
  { app_id: "jetbrains.intellij", name: "IntelliJ IDEA", defaultCat: "dev", devs: ["dev-win"], plats: ["windows"], min: 125 },
  { app_id: "md.obsidian", name: "Obsidian", defaultCat: "study", devs: ["dev-win", "dev-and"], plats: ["windows", "android"], min: 72 },
  { app_id: "google.youtube", name: "YouTube", defaultCat: "ent", devs: ["dev-and", "dev-win"], plats: ["android", "windows"], min: 66 },
  { app_id: "telegram.desktop", name: "Telegram", defaultCat: "comm", devs: ["dev-and", "dev-win"], plats: ["android", "windows"], min: 41 },
  { app_id: "microsoft.vscode", name: "VS Code", defaultCat: "dev", devs: ["dev-win", "dev-mac"], plats: ["windows", "macos"], min: 38 },
  { app_id: "valve.steam", name: "Steam", defaultCat: "games", devs: ["dev-win"], plats: ["windows"], min: 30 },
  { app_id: "anki.desktop", name: "Anki", defaultCat: "study", devs: ["dev-and"], plats: ["android"], min: 24 },
  { app_id: "google.chrome", name: "Chrome", defaultCat: "browse", devs: ["dev-win", "dev-mac"], plats: ["windows", "macos"], min: 22 },
  { app_id: "tencent.wechat", name: "WeChat", defaultCat: "comm", devs: ["dev-and"], plats: ["android"], min: 18 },
  { app_id: "octa.praytime", name: "Praytime", defaultCat: "faith", devs: ["dev-and"], plats: ["android"], min: 12 },
];

function catColor(cat: Category | undefined, isLight: boolean) {
  if (!cat) return "#4B5060";
  return isLight ? cat.color_light : cat.color_dark;
}

function buildDemoDayStats(
  date: string,
  deviceIds: string[],
  groupBy: GroupBy,
  categories: Category[],
  overrides: AppOverride[],
  isLight: boolean
): DayStats {
  const catMap = new Map(categories.map((c) => [c.category_id, c]));
  const ovMap = new Map(overrides.map((o) => [o.app_id, o]));
  const seed = date.split("-").reduce((a, b) => a * 31 + Number(b), 7);
  const r = seededRng(seed);
  const scale = date === "2026-11-29" ? 1 : 0.72 + r() * 0.52;

  const activeDevs = deviceIds.length ? new Set(deviceIds) : new Set(["dev-win", "dev-and"]);
  const filtered = DEMO_APP_MINUTES.filter((a) => a.devs.some((d) => activeDevs.has(d))).map((a) => {
    const devRatio = a.devs.filter((d) => activeDevs.has(d)).length / a.devs.length;
    const durMs = Math.round(a.min * scale * devRatio) * 60_000;
    const ov = ovMap.get(a.app_id);
    const catId = ov?.category_id ?? a.defaultCat;
    const cat = catMap.get(catId) ?? catMap.get("uncategorized");
    const color = ov?.custom_color ?? catColor(cat, isLight);
    return {
      app_id: a.app_id,
      app_name: ov?.display_name ?? a.name,
      category_id: catId,
      category_name: cat?.name ?? "Uncategorized",
      color,
      color_dark: ov?.custom_color ?? cat?.color_dark ?? "#4B5060",
      color_light: ov?.custom_color ?? cat?.color_light ?? "#949BAD",
      custom_color: ov?.custom_color ?? null,
      icon_cache_path: null,
      duration_ms: durMs,
      share: 0,
      device_ids: a.devs.filter((d) => activeDevs.has(d)),
      platforms: a.plats.slice(0, a.devs.filter((d) => activeDevs.has(d)).length),
    };
  });

  const totalAppMs = filtered.reduce((s, a) => s + a.duration_ms, 0);
  filtered.forEach((a) => (a.share = totalAppMs > 0 ? a.duration_ms / totalAppMs : 0));
  filtered.sort((a, b) => b.duration_ms - a.duration_ms);

  const overlapMs = activeDevs.size >= 2 ? Math.round(totalAppMs * 0.103) : 0;
  const uniqueMs = Math.max(0, totalAppMs - overlapMs);

  const catTotals = new Map<string, number>();
  filtered.forEach((a) => catTotals.set(a.category_id, (catTotals.get(a.category_id) ?? 0) + a.duration_ms));
  const catSlices = Array.from(catTotals.entries())
    .map(([cid, dur]) => {
      const cat = catMap.get(cid);
      return {
        id: cid,
        label: cat?.name ?? cid,
        color: catColor(cat, isLight),
        color_dark: cat?.color_dark ?? "#4B5060",
        color_light: cat?.color_light ?? "#949BAD",
        icon_key: cat?.icon_key ?? "cat_none",
        duration_ms: dur,
        share: totalAppMs > 0 ? dur / totalAppMs : 0,
      };
    })
    .sort((a, b) => b.duration_ms - a.duration_ms);

  const appSlices = filtered.slice(0, 7).map((a) => ({
    id: a.app_id,
    label: a.app_name,
    color: a.color,
    color_dark: a.color_dark,
    color_light: a.color_light,
    icon_key: null,
    duration_ms: a.duration_ms,
    share: a.share,
  }));

  const devTime: Record<string, number> = {};
  if (activeDevs.has("dev-win")) devTime["dev-win"] = Math.round(totalAppMs * 0.64);
  if (activeDevs.has("dev-and")) devTime["dev-and"] = Math.round(totalAppMs * 0.36);
  if (activeDevs.has("dev-mac")) devTime["dev-mac"] = Math.round(totalAppMs * 0.14);

  const avg14 = 364 * 60_000;
  return {
    date,
    iana_tz: "Asia/Shanghai",
    group_by: groupBy,
    unique_active_ms: uniqueMs,
    device_time_ms: devTime,
    overlap_ms: overlapMs,
    avg_14d_ms: avg14,
    delta_vs_14d_ms: uniqueMs - avg14,
    delta_vs_14d_pct: Math.round(((uniqueMs - avg14) / avg14) * 1000) / 10,
    donut_slices: groupBy === "category" ? catSlices : appSlices,
    apps: filtered,
    confidence_score: 0.96,
  };
}

function buildDemoWeekStats(
  weekStart: string,
  deviceIds: string[],
  categories: Category[],
  isLight: boolean
): WeekStats {
  const catMap = new Map(categories.map((c) => [c.category_id, c]));
  const baseTotals = [490, 380, 245, 470, 335, 545, 402];
  const devScale = deviceIds.length === 1 ? 0.65 : deviceIds.length === 0 ? 0 : 1;
  const order = ["dev", "study", "ent", "comm", "games", "browse", "faith"];
  const baseShare: Record<string, number> = { dev: 0.34, study: 0.2, ent: 0.15, comm: 0.13, games: 0.08, browse: 0.06, faith: 0.04 };
  const r = seededRng(weekStart.split("-").reduce((a, b) => a * 17 + Number(b), 48));
  const startDt = new Date(`${weekStart}T00:00:00Z`);

  const catTotals = new Map<string, number>();
  let totalUnique = 0;
  const days = baseTotals.map((mins, idx) => {
    const dt = new Date(startDt.getTime() + idx * 86_400_000);
    const totalMs = Math.round(mins * devScale) * 60_000;
    totalUnique += totalMs;
    const weights: Record<string, number> = {};
    let wSum = 0;
    for (const k of order) {
      let f = baseShare[k] * (0.65 + r() * 0.7);
      if (idx === 5 && (k === "ent" || k === "games")) f *= 2.1;
      if (idx === 5 && k === "dev") f *= 0.45;
      weights[k] = f;
      wSum += f;
    }
    const category_slices = order.map((k) => {
      const dur = Math.round((weights[k] / wSum) * totalMs);
      catTotals.set(k, (catTotals.get(k) ?? 0) + dur);
      const cat = catMap.get(k);
      return {
        id: k,
        label: cat?.name ?? k,
        color: catColor(cat, isLight),
        color_dark: cat?.color_dark ?? "#4B5060",
        color_light: cat?.color_light ?? "#949BAD",
        icon_key: cat?.icon_key ?? "cat_none",
        duration_ms: dur,
        share: totalMs > 0 ? dur / totalMs : 0,
      };
    });
    return {
      date: dt.toISOString().slice(0, 10),
      weekday: idx + 1,
      unique_active_ms: totalMs,
      overlap_ms: Math.round(totalMs * 0.1),
      category_slices,
    };
  });

  const endDt = new Date(startDt.getTime() + 6 * 86_400_000);
  const category_totals = Array.from(catTotals.entries())
    .map(([k, dur]) => {
      const cat = catMap.get(k);
      return {
        id: k,
        label: cat?.name ?? k,
        color: catColor(cat, isLight),
        color_dark: cat?.color_dark ?? "#4B5060",
        color_light: cat?.color_light ?? "#949BAD",
        icon_key: cat?.icon_key ?? "cat_none",
        duration_ms: dur,
        share: totalUnique > 0 ? dur / totalUnique : 0,
      };
    })
    .sort((a, b) => b.duration_ms - a.duration_ms);

  return {
    week_start: weekStart,
    week_end: endDt.toISOString().slice(0, 10),
    iana_tz: "Asia/Shanghai",
    days,
    total_unique_active_ms: totalUnique,
    daily_avg_ms: Math.round(totalUnique / 7),
    prev_week_total_ms: totalUnique + 190 * 60_000,
    delta_vs_prev_week_ms: -190 * 60_000,
    delta_vs_prev_week_pct: -6.2,
    device_time_ms: {},
    overlap_ms: Math.round(totalUnique * 0.1),
    category_totals,
    top_apps: [],
  };
}

function buildDemoMonthStats(
  year: number,
  month: number,
  deviceIds: string[],
  categories: Category[],
  isLight: boolean
): MonthStats {
  const catMap = new Map(categories.map((c) => [c.category_id, c]));
  const nDays = new Date(Date.UTC(year, month, 0)).getUTCDate();
  const order = ["dev", "study", "ent", "comm", "games", "browse", "faith"];
  const baseW: Record<string, number> = { dev: 0.34, study: 0.2, ent: 0.16, comm: 0.13, games: 0.08, browse: 0.06, faith: 0.03 };
  const r = seededRng(year * 100 + month);
  const devScale = deviceIds.length === 1 ? 0.65 : deviceIds.length === 0 ? 0 : 1;

  const days = [];
  const catTotals = new Map<string, number>();
  let totalUnique = 0;
  let activeDays = 0;
  let heaviest = null;
  let lightest = null;

  for (let d = 1; d <= nDays; d++) {
    const dt = new Date(Date.UTC(year, month - 1, d));
    const wd = ((dt.getUTCDay() + 6) % 7) + 1;
    const isFuture = year === 2026 && month === 11 && d > 29;
    const totalMs = isFuture ? 0 : Math.round((170 + r() * 380) * devScale) * 60_000;
    const heat = totalMs <= 0 ? 0 : totalMs < 240 * 60_000 ? 1 : totalMs < 360 * 60_000 ? 2 : totalMs < 480 * 60_000 ? 3 : 4;
    const w = order.map((k) => baseW[k] * (0.65 + r() * 0.7));
    const sw = w.reduce((a, b) => a + b, 0);
    const strip = order.map((k, i) => {
      const dur = Math.round((w[i] / sw) * totalMs);
      catTotals.set(k, (catTotals.get(k) ?? 0) + dur);
      const cat = catMap.get(k);
      return {
        id: k,
        label: cat?.name ?? k,
        color: catColor(cat, isLight),
        color_dark: cat?.color_dark ?? "#4B5060",
        color_light: cat?.color_light ?? "#949BAD",
        icon_key: cat?.icon_key ?? "cat_none",
        duration_ms: dur,
        share: totalMs > 0 ? dur / totalMs : 0,
      };
    });
    const cell = {
      date: dt.toISOString().slice(0, 10),
      day_of_month: d,
      weekday: wd,
      unique_active_ms: totalMs,
      heat_level: heat,
      category_strip: strip,
    };
    if (totalMs > 0) {
      totalUnique += totalMs;
      activeDays++;
      if (!heaviest || totalMs > heaviest.unique_active_ms) heaviest = cell;
      if (!lightest || totalMs < lightest.unique_active_ms) lightest = cell;
    }
    days.push(cell);
  }

  const category_totals = Array.from(catTotals.entries())
    .map(([k, dur]) => {
      const cat = catMap.get(k);
      return {
        id: k,
        label: cat?.name ?? k,
        color: catColor(cat, isLight),
        color_dark: cat?.color_dark ?? "#4B5060",
        color_light: cat?.color_light ?? "#949BAD",
        icon_key: cat?.icon_key ?? "cat_none",
        duration_ms: dur,
        share: totalUnique > 0 ? dur / totalUnique : 0,
      };
    })
    .sort((a, b) => b.duration_ms - a.duration_ms);

  return {
    year,
    month,
    iana_tz: "Asia/Shanghai",
    days,
    total_unique_active_ms: totalUnique,
    daily_avg_ms: activeDays > 0 ? Math.round(totalUnique / activeDays) : 0,
    active_days: activeDays,
    heaviest_day: heaviest,
    lightest_active_day: lightest,
    prev_month_delta_ms: 400 * 60_000,
    category_totals,
    top_apps: [],
  };
}

function buildDemoYearStats(
  year: number,
  deviceIds: string[],
  categories: Category[],
  isLight: boolean
): YearStats {
  const catMap = new Map(categories.map((c) => [c.category_id, c]));
  const r = seededRng(year);
  const devScale = deviceIds.length === 1 ? 0.65 : deviceIds.length === 0 ? 0 : 1;
  const order = ["dev", "study", "ent", "comm", "games", "browse", "faith"];
  const share: Record<string, number> = { dev: 0.33, study: 0.2, ent: 0.16, comm: 0.13, games: 0.08, browse: 0.06, faith: 0.04 };

  const grid_days = [];
  const monthSums = Array(12).fill(0);
  let totalMs = 0;
  let activeDays = 0;
  let under4h = 0;

  const isLeap = (year % 4 === 0 && year % 100 !== 0) || year % 400 === 0;
  const totalDays = isLeap ? 366 : 365;
  const start = Date.UTC(year, 0, 1);

  for (let i = 0; i < totalDays; i++) {
    const dt = new Date(start + i * 86_400_000);
    const mIdx = dt.getUTCMonth();
    const dom = dt.getUTCDate();
    const isFuture = year === 2026 && (mIdx > 10 || (mIdx === 10 && dom > 29));
    let mins = 0;
    if (!isFuture) {
      const wd = (dt.getUTCDay() + 6) % 7;
      mins = 150 + r() * 330 + (wd >= 5 ? 70 : 0) + (mIdx >= 8 ? 40 : 0);
      if (r() < 0.04) mins = 40 + r() * 60;
      mins = Math.round(mins * devScale);
    }
    const ms = mins * 60_000;
    const heat = ms <= 0 ? 0 : mins < 200 ? 1 : mins < 320 ? 2 : mins < 440 ? 3 : 4;
    if (ms > 0) {
      totalMs += ms;
      activeDays++;
      monthSums[mIdx] += ms;
      if (mins < 240) under4h++;
    }
    grid_days.push({ date: dt.toISOString().slice(0, 10), unique_active_ms: ms, heat_level: heat });
  }

  const monthly_bars = monthSums.map((ms, idx) => ({
    month: idx + 1,
    unique_active_ms: ms,
    category_slices: order.map((k) => {
      const cat = catMap.get(k);
      return {
        id: k,
        label: cat?.name ?? k,
        color: catColor(cat, isLight),
        color_dark: cat?.color_dark ?? "#4B5060",
        color_light: cat?.color_light ?? "#949BAD",
        icon_key: cat?.icon_key ?? "cat_none",
        duration_ms: Math.round(ms * share[k]),
        share: share[k],
      };
    }),
  }));

  return {
    year,
    iana_tz: "Asia/Shanghai",
    grid_days,
    monthly_bars,
    total_unique_active_ms: totalMs,
    daily_avg_ms: activeDays > 0 ? Math.round(totalMs / activeDays) : 0,
    active_days: activeDays,
    longest_streak_days: 42,
    days_under_4h: under4h,
    category_totals: [],
    top_apps: [],
  };
}
