import { useEffect, useMemo, useState } from "react";
import { Activity, Shield, SlidersHorizontal } from "lucide-react";
import {
  bootstrapSqrn,
  saveAppOverrideRemote,
  saveCategoryRemote,
  saveDeviceVisibilityRemote,
  saveFocusRuleRemote,
  savePreferencesRemote,
  savePrivacyRuleRemote,
  setTrackingPausedRemote,
  toggleFocusSessionRemote,
} from "./api/client";
import { SqrnLogo } from "./components/AppIcons";
import { getDict } from "./i18n/translations";
import { ActivityPage } from "./pages/ActivityPage";
import { FocusPage } from "./pages/FocusPage";
import { NudgeOverlay } from "./pages/NudgeOverlay";
import { SettingsPage } from "./pages/SettingsPage";
import { TrayPopover } from "./pages/TrayPopover";
import type {
  AppOverride,
  Category,
  ConnectionMode,
  DaemonStatus,
  Device,
  FocusRule,
  FocusSession,
  MainTab,
  PrivacyRule,
  ResolvedTheme,
  ThemePreference,
  UiPreferences,
} from "./types/sqrn";

function resolveTheme(pref: ThemePreference): ResolvedTheme {
  if (pref === "dark" || pref === "light") return pref;
  if (typeof window !== "undefined" && window.matchMedia?.("(prefers-color-scheme: light)").matches) {
    return "light";
  }
  return "dark";
}

export function App() {
  const [ready, setReady] = useState(false);
  const [mode, setMode] = useState<ConnectionMode>("demo");
  const [tab, setTab] = useState<MainTab>("activity");
  const [status, setStatus] = useState<DaemonStatus | null>(null);
  const [devices, setDevices] = useState<Device[]>([]);
  const [categories, setCategories] = useState<Category[]>([]);
  const [overrides, setOverrides] = useState<AppOverride[]>([]);
  const [preferences, setPreferences] = useState<UiPreferences>({
    theme: "dark",
    language: "en",
    day_group_by: "category",
    week_mode: "stacked",
    widget_donut_group_by: "category",
    ignore_incognito: true,
    local_api_enabled: true,
    sync_server_url: "http://127.0.0.1:47821",
  });
  const [focusRules, setFocusRules] = useState<FocusRule[]>([]);
  const [privacyRules, setPrivacyRules] = useState<PrivacyRule[]>([]);
  const [activeSession, setActiveSession] = useState<FocusSession | null>(null);
  const [systemTick, setSystemTick] = useState(0);

  const searchParams = useMemo(
    () => new URLSearchParams(typeof window !== "undefined" ? window.location.search : ""),
    []
  );
  const viewMode = searchParams.get("view");

  useEffect(() => {
    bootstrapSqrn().then((data) => {
      setMode(data.mode);
      setStatus(data.status);
      setDevices(data.devices);
      setCategories(data.categories);
      setOverrides(data.overrides);
      setPreferences(data.preferences);
      setFocusRules(data.focusRules);
      setPrivacyRules(data.privacyRules);
      setActiveSession(data.status.active_focus_session);
      setReady(true);
    });
  }, []);

  useEffect(() => {
    const mq = window.matchMedia?.("(prefers-color-scheme: light)");
    if (!mq) return;
    const onChange = () => setSystemTick((n) => n + 1);
    mq.addEventListener("change", onChange);
    return () => mq.removeEventListener("change", onChange);
  }, []);

  const resolvedTheme = useMemo(
    () => resolveTheme(preferences.theme),
    [preferences.theme, systemTick]
  );

  useEffect(() => {
    document.documentElement.dataset.theme = resolvedTheme;
  }, [resolvedTheme]);

  const lang = preferences.language;
  const dict = getDict(lang);

  const handleUpdatePreferences = (patch: Partial<UiPreferences>) => {
    setPreferences((prev) => ({ ...prev, ...patch }));
    void savePreferencesRemote(mode, patch);
  };

  const handleToggleDeviceVisibility = (deviceId: string, visible: boolean) => {
    setDevices((prev) =>
      prev.map((d) => (d.device_id === deviceId ? { ...d, visible_in_stats: visible } : d))
    );
    void saveDeviceVisibilityRemote(mode, deviceId, visible);
  };

  const handleUpdateCategory = (cat: Category) => {
    setCategories((prev) => prev.map((c) => (c.category_id === cat.category_id ? cat : c)));
    void saveCategoryRemote(mode, cat, false);
  };

  const handleAddCategory = (cat: Category) => {
    setCategories((prev) => [...prev, cat]);
    void saveCategoryRemote(mode, cat, true);
  };

  const handleUpdateOverride = (ov: AppOverride) => {
    setOverrides((prev) => {
      const exists = prev.some((x) => x.app_id === ov.app_id);
      return exists ? prev.map((x) => (x.app_id === ov.app_id ? ov : x)) : [...prev, ov];
    });
    void saveAppOverrideRemote(mode, ov);
  };

  const handleUpdateFocusRule = (rule: FocusRule) => {
    setFocusRules((prev) => prev.map((r) => (r.rule_id === rule.rule_id ? rule : r)));
    void saveFocusRuleRemote(mode, rule, false);
  };

  const handleAddFocusRule = (rule: FocusRule) => {
    setFocusRules((prev) => [rule, ...prev]);
    void saveFocusRuleRemote(mode, rule, true);
  };

  const handleUpdatePrivacyRule = (rule: PrivacyRule) => {
    setPrivacyRules((prev) => prev.map((r) => (r.rule_id === rule.rule_id ? rule : r)));
    void savePrivacyRuleRemote(mode, rule, false);
  };

  const handleAddPrivacyRule = (rule: PrivacyRule) => {
    setPrivacyRules((prev) => [rule, ...prev]);
    void savePrivacyRuleRemote(mode, rule, true);
  };

  const handleToggleFocusSession = async (active: boolean) => {
    const sess = await toggleFocusSessionRemote(mode, active, 45);
    setActiveSession(sess);
  };

  const handleToggleTrackingPaused = (paused: boolean) => {
    setStatus((prev) => (prev ? { ...prev, tracking_paused: paused } : prev));
    void setTrackingPausedRemote(mode, paused);
  };

  if (!ready || !status) {
    return (
      <div style={{ minHeight: "100vh", display: "grid", placeItems: "center", background: "var(--bg)", color: "var(--ink-3)" }}>
        <SqrnLogo size={32} />
      </div>
    );
  }

  if (viewMode === "tray") {
    return (
      <TrayPopover
        mode={mode}
        lang={lang}
        theme={resolvedTheme}
        status={status}
        devices={devices}
        categories={categories}
        overrides={overrides}
        activeSession={activeSession}
        onToggleFocusSession={handleToggleFocusSession}
        onToggleTrackingPaused={handleToggleTrackingPaused}
      />
    );
  }

  if (viewMode === "nudge") {
    return (
      <NudgeOverlay
        lang={lang}
        appId={searchParams.get("app") || "google.youtube"}
        appName={searchParams.get("name") || "YouTube"}
        usedMinutes={Number(searchParams.get("used") || "45")}
        ruleId={searchParams.get("rule") || "fr-1"}
      />
    );
  }

  return (
    <div className="app-shell">
      <header className="appbar">
        <div className="brand">
          <SqrnLogo size={22} />
          <span>SQRN</span>
        </div>

        <nav className="nav" aria-label="Main navigation">
          <button
            type="button"
            aria-current={tab === "activity" ? "page" : undefined}
            onClick={() => setTab("activity")}
          >
            <Activity size={15} />
            <span>{dict.nav.activity}</span>
          </button>
          <button
            type="button"
            aria-current={tab === "focus" ? "page" : undefined}
            onClick={() => setTab("focus")}
          >
            <Shield size={15} />
            <span>{dict.nav.focus}</span>
          </button>
          <button
            type="button"
            aria-current={tab === "settings" ? "page" : undefined}
            onClick={() => setTab("settings")}
          >
            <SlidersHorizontal size={15} />
            <span>{dict.nav.settings}</span>
          </button>
        </nav>

        <div className="spacer" />

        <div className="sync-pill">
          {activeSession?.active && (
            <span className="tag-ok" style={{ marginRight: 6 }}>
              {dict.focus.focusActive}
            </span>
          )}
          <i className={`dot ${status.tracking_paused ? "warn" : ""}`} />
          <span>
            {status.tracking_paused
              ? dict.sync.paused
              : mode === "live"
              ? dict.sync.live
              : dict.sync.demo}
          </span>
        </div>
      </header>

      {tab === "activity" && (
        <ActivityPage
          mode={mode}
          lang={lang}
          theme={resolvedTheme}
          devices={devices}
          categories={categories}
          overrides={overrides}
          dayGroupBy={preferences.day_group_by}
          weekMode={preferences.week_mode}
          onChangeDayGroupBy={(g) => handleUpdatePreferences({ day_group_by: g })}
          onChangeWeekMode={(m) => handleUpdatePreferences({ week_mode: m })}
        />
      )}

      {tab === "focus" && (
        <FocusPage
          mode={mode}
          lang={lang}
          theme={resolvedTheme}
          rules={focusRules}
          categories={categories}
          overrides={overrides}
          activeSession={activeSession}
          onUpdateRule={handleUpdateFocusRule}
          onAddRule={handleAddFocusRule}
          onToggleFocusSession={handleToggleFocusSession}
        />
      )}

      {tab === "settings" && (
        <SettingsPage
          mode={mode}
          lang={lang}
          theme={resolvedTheme}
          status={status}
          devices={devices}
          categories={categories}
          overrides={overrides}
          preferences={preferences}
          privacyRules={privacyRules}
          onUpdatePreferences={handleUpdatePreferences}
          onToggleDeviceVisibility={handleToggleDeviceVisibility}
          onUpdateCategory={handleUpdateCategory}
          onAddCategory={handleAddCategory}
          onUpdateOverride={handleUpdateOverride}
          onToggleTrackingPaused={handleToggleTrackingPaused}
          onUpdatePrivacyRule={handleUpdatePrivacyRule}
          onAddPrivacyRule={handleAddPrivacyRule}
        />
      )}
    </div>
  );
}

export default App;
