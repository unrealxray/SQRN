import { useEffect, useState } from "react";
import { ArrowUpRight, Pause, Play, Power, Square } from "lucide-react";
import { fetchDayStats } from "../api/client";
import { AppIcon, SqrnLogo } from "../components/AppIcons";
import { fmtDuration, getDict } from "../i18n/translations";
import type {
  AppOverride,
  Category,
  ConnectionMode,
  DaemonStatus,
  DayStats,
  Device,
  FocusSession,
  Language,
  ResolvedTheme,
} from "../types/sqrn";

interface TrayPopoverProps {
  mode: ConnectionMode;
  lang: Language;
  theme: ResolvedTheme;
  status: DaemonStatus;
  devices: Device[];
  categories: Category[];
  overrides: AppOverride[];
  activeSession: FocusSession | null;
  onToggleFocusSession: (active: boolean) => void;
  onToggleTrackingPaused: (paused: boolean) => void;
}

async function tryTauriInvoke(cmd: string, args?: Record<string, unknown>) {
  try {
    const mod = await import("@tauri-apps/api/core");
    await mod.invoke(cmd, args);
  } catch {
    // Running in browser preview without Tauri runtime
  }
}

export function TrayPopover({
  mode,
  lang,
  theme,
  status,
  devices,
  categories,
  overrides,
  activeSession,
  onToggleFocusSession,
  onToggleTrackingPaused,
}: TrayPopoverProps) {
  const dict = getDict(lang);
  const isLight = theme === "light";
  const [dayStats, setDayStats] = useState<DayStats | null>(null);

  useEffect(() => {
    const load = () => {
      const now = new Date();
      const todayIso = `${now.getFullYear()}-${String(now.getMonth() + 1).padStart(2, "0")}-${String(now.getDate()).padStart(2, "0")}`;
      const visibleIds = devices.filter((d) => d.visible_in_stats).map((d) => d.device_id);
      fetchDayStats(mode, todayIso, visibleIds, "category", categories, overrides, isLight).then(setDayStats);
    };
    load();
    if (mode !== "live") return;
    const id = setInterval(load, 5_000);
    window.addEventListener("focus", load);
    return () => {
      clearInterval(id);
      window.removeEventListener("focus", load);
    };
  }, [mode, devices, categories, overrides, isLight]);

  const top3 = dayStats?.apps.slice(0, 3) ?? [];
  const slices = dayStats?.donut_slices.slice(0, 5) ?? [];

  return (
    <div
      style={{
        minHeight: "100vh",
        background: "var(--surface)",
        color: "var(--ink)",
        padding: 16,
        display: "grid",
        gridTemplateRows: "auto auto 1fr auto",
        gap: 14,
      }}
    >
      {/* Header */}
      <div style={{ display: "flex", alignItems: "center", justifyContent: "space-between" }}>
        <div className="brand">
          <SqrnLogo size={20} />
          <span>SQRN</span>
          <i className={`dot ${status.tracking_paused ? "warn" : ""}`} />
        </div>
        <button
          type="button"
          className="btn ghost"
          style={{ height: 28, padding: "0 8px", fontSize: 12.5 }}
          onClick={() => tryTauriInvoke("open_main_window")}
        >
          <span>{dict.tray.openApp}</span>
          <ArrowUpRight size={14} />
        </button>
      </div>

      {/* Today total + category bar */}
      <div
        style={{
          padding: "12px 14px",
          borderRadius: 12,
          background: "var(--surface-2)",
          border: "1px solid var(--line)",
          display: "grid",
          gap: 8,
        }}
      >
        <div style={{ display: "flex", justifyContent: "space-between", alignItems: "baseline" }}>
          <span style={{ fontFamily: "var(--font-display)", fontSize: 26, fontWeight: 650 }} className="num">
            {dayStats ? fmtDuration(dayStats.unique_active_ms, lang) : "—"}
          </span>
          {dayStats && dayStats.overlap_ms > 0 && (
            <span className="faint num" style={{ fontSize: 12 }}>
              {fmtDuration(dayStats.overlap_ms, lang)} {dict.tray.overlap}
            </span>
          )}
        </div>

        <div style={{ display: "flex", height: 6, borderRadius: 99, overflow: "hidden", gap: 2 }}>
          {slices.map((s) => {
            const col = isLight ? s.color_light || s.color : s.color_dark || s.color;
            return (
              <span
                key={s.id}
                style={{ flexGrow: Math.max(1, Math.round(s.share * 100)), background: col, borderRadius: 99 }}
              />
            );
          })}
        </div>
      </div>

      {/* Top 3 apps */}
      <ul style={{ listStyle: "none", margin: 0, padding: 0, display: "grid", gap: 6, alignContent: "start" }}>
        {top3.map((app) => (
          <li
            key={app.app_id}
            style={{
              display: "grid",
              gridTemplateColumns: "28px 1fr auto",
              alignItems: "center",
              gap: 10,
              padding: "6px 8px",
              borderRadius: 9,
              background: "color-mix(in srgb, var(--surface-2) 65%, transparent)",
            }}
          >
            <AppIcon appId={app.app_id} name={app.app_name} size={28} useNative={mode === "live"} />
            <div style={{ minWidth: 0 }}>
              <div style={{ fontWeight: 550, fontSize: 13, whiteSpace: "nowrap", overflow: "hidden", textOverflow: "ellipsis" }}>
                {app.app_name}
              </div>
              <div className="faint" style={{ fontSize: 11.5 }}>{app.category_name}</div>
            </div>
            <span className="num" style={{ fontWeight: 600, fontSize: 13 }}>
              {fmtDuration(app.duration_ms, lang)}
            </span>
          </li>
        ))}
      </ul>

      {/* Footer actions */}
      <div style={{ display: "grid", gap: 8, paddingTop: 6, borderTop: "1px solid var(--line)" }}>
        <div style={{ display: "grid", gridTemplateColumns: "1fr auto", gap: 8 }}>
          {activeSession?.active ? (
            <button type="button" className="btn danger" style={{ justifyContent: "center" }} onClick={() => onToggleFocusSession(false)}>
              <Square size={14} />
              <span>{dict.focus.stopFocus}</span>
            </button>
          ) : (
            <button type="button" className="btn primary" style={{ justifyContent: "center" }} onClick={() => onToggleFocusSession(true)}>
              <Play size={14} />
              <span>{dict.focus.startFocus}</span>
            </button>
          )}
          <button
            type="button"
            className="btn"
            title={dict.tray.pauseTracking}
            onClick={() => onToggleTrackingPaused(!status.tracking_paused)}
          >
            <Pause size={14} />
          </button>
        </div>

        <div style={{ display: "flex", justifyContent: "space-between", alignItems: "center" }}>
          <span className="faint" style={{ fontSize: 11.5 }}>
            {status.tracking_paused ? dict.sync.paused : mode === "live" ? dict.sync.live : dict.sync.demo}
          </span>
          <button
            type="button"
            className="btn ghost"
            style={{ height: 26, padding: "0 8px", fontSize: 12 }}
            onClick={() => tryTauriInvoke("quit_app")}
          >
            <Power size={12} />
            <span>{dict.tray.quit}</span>
          </button>
        </div>
      </div>
    </div>
  );
}
