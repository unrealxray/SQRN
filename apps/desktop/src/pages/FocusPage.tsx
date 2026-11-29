import React, { useEffect, useState } from "react";
import { Clock, Lock, Play, Plus, ShieldCheck, Square, X } from "lucide-react";
import { AppIcon, CategoryBadge } from "../components/AppIcons";
import { getDict } from "../i18n/translations";
import type {
  AppOverride,
  Category,
  ConnectionMode,
  EnforcementMode,
  FocusCondition,
  FocusRule,
  FocusSession,
  FocusTargetKind,
  Language,
  ResolvedTheme,
} from "../types/sqrn";

interface FocusPageProps {
  mode: ConnectionMode;
  lang: Language;
  theme: ResolvedTheme;
  rules: FocusRule[];
  categories: Category[];
  overrides: AppOverride[];
  activeSession: FocusSession | null;
  onUpdateRule: (rule: FocusRule) => void;
  onAddRule: (rule: FocusRule) => void;
  onToggleFocusSession: (active: boolean) => void;
}

function fmtMinOfDay(min: number): string {
  const m = ((min % 1440) + 1440) % 1440;
  const hh = String(Math.floor(m / 60)).padStart(2, "0");
  const mm = String(m % 60).padStart(2, "0");
  return `${hh}:${mm}`;
}

function describeCondition(cond: FocusCondition, lang: Language, usedMin?: number): string {
  const dict = getDict(lang);
  if (cond.type === "daily_limit") {
    const base = `${dict.focus.dailyLimit} · ${cond.max_minutes}${lang === "ru" ? "м" : "m"}`;
    if (usedMin !== undefined) {
      const unit = lang === "ru" ? "м" : "m";
      return `${base} · ${usedMin}${unit} / ${cond.max_minutes}${unit}`;
    }
    return base;
  }
  if (cond.type === "schedule") {
    const w = cond.windows[0];
    if (!w) return dict.focus.schedule;
    return `${dict.focus.schedule} · ${fmtMinOfDay(w.start_min)}–${fmtMinOfDay(w.end_min)}`;
  }
  return dict.focus.focusOnly;
}

export function FocusPage({
  mode,
  lang,
  theme,
  rules,
  categories,
  overrides,
  activeSession,
  onUpdateRule,
  onAddRule,
  onToggleFocusSession,
}: FocusPageProps) {
  const dict = getDict(lang);
  const isLight = theme === "light";

  // Live focus session countdown
  const [nowMs, setNowMs] = useState(() => Date.now());
  useEffect(() => {
    if (!activeSession?.active) return;
    const id = setInterval(() => setNowMs(Date.now()), 1000);
    return () => clearInterval(id);
  }, [activeSession]);

  const remainingText = (() => {
    if (!activeSession?.active || !activeSession.planned_end_utc_ms) return null;
    const sec = Math.max(0, Math.floor((activeSession.planned_end_utc_ms - nowMs) / 1000));
    const mm = String(Math.floor(sec / 60)).padStart(2, "0");
    const ss = String(sec % 60).padStart(2, "0");
    return `${mm}:${ss}`;
  })();

  // Interactive Soft Nudge preview countdown
  const [previewCountdown, setPreviewCountdown] = useState<number | null>(null);
  const [previewSnoozed, setPreviewSnoozed] = useState(false);

  useEffect(() => {
    if (previewCountdown === null || previewCountdown <= 0) return;
    const t = setTimeout(() => setPreviewCountdown((c) => (c !== null ? c - 1 : null)), 1000);
    return () => clearTimeout(t);
  }, [previewCountdown]);

  // Add Rule Modal state
  const [modalOpen, setModalOpen] = useState(false);
  const [targetKind, setTargetKind] = useState<FocusTargetKind>("app");
  const [selectedTarget, setSelectedTarget] = useState<string>("google.youtube");
  const [condKind, setCondKind] = useState<"daily_limit" | "schedule" | "focus_session_only">("daily_limit");
  const [limitMinutes, setLimitMinutes] = useState<number>(30);
  const [schedStart, setSchedStart] = useState<string>("09:00");
  const [schedEnd, setSchedEnd] = useState<string>("13:00");
  const [enforcement, setEnforcement] = useState<EnforcementMode>("soft_nudge");

  const catMap = new Map(categories.map((c) => [c.category_id, c]));

  const openModal = () => {
    setTargetKind("app");
    setSelectedTarget(overrides[0]?.app_id ?? "google.youtube");
    setCondKind("daily_limit");
    setLimitMinutes(30);
    setEnforcement("soft_nudge");
    setModalOpen(true);
  };

  const handleSaveRule = (e: React.FormEvent) => {
    e.preventDefault();
    let condition: FocusCondition;
    if (condKind === "daily_limit") {
      condition = { type: "daily_limit", max_minutes: Math.max(5, limitMinutes) };
    } else if (condKind === "schedule") {
      const [sh, sm] = schedStart.split(":").map(Number);
      const [eh, em] = schedEnd.split(":").map(Number);
      condition = {
        type: "schedule",
        windows: [{ start_min: (sh || 9) * 60 + (sm || 0), end_min: (eh || 13) * 60 + (em || 0), days_of_week: [1, 2, 3, 4, 5] }],
      };
    } else {
      condition = { type: "focus_session_only", profile: null };
    }

    const displayName =
      targetKind === "app"
        ? overrides.find((o) => o.app_id === selectedTarget)?.display_name ?? selectedTarget
        : catMap.get(selectedTarget)?.name ?? selectedTarget;

    const newRule: FocusRule = {
      rule_id: `fr-${Date.now()}`,
      name: displayName,
      enforcement,
      target_kind: targetKind,
      target_apps: [selectedTarget],
      condition,
      nudge_delay_sec: 10,
      snooze_min: 10,
      enabled: true,
      version: 1,
      deleted: false,
      updated_utc_ms: Date.now(),
      used_today_min: condKind === "daily_limit" ? 0 : undefined,
    };
    onAddRule(newRule);
    setModalOpen(false);
  };

  const activeCount = rules.filter((r) => r.enabled).length;

  return (
    <main className="page">
      {/* Header */}
      <div className="page-head">
        <div className="page-head-l">
          <h1>{dict.focus.title}</h1>
          <span className="page-head-sub">{dict.focus.subtitle}</span>
        </div>
        <div className="page-head-r">
          {activeSession?.active ? (
            <button type="button" className="btn danger" onClick={() => onToggleFocusSession(false)}>
              <Square size={14} />
              <span>{dict.focus.stopFocus}</span>
              {remainingText && <span className="num">· {remainingText}</span>}
            </button>
          ) : (
            <button type="button" className="btn primary" onClick={() => onToggleFocusSession(true)}>
              <Play size={14} />
              <span>{dict.focus.startFocus}</span>
            </button>
          )}
          <button type="button" className="btn" onClick={openModal}>
            <Plus size={15} />
            <span>{dict.focus.addRule}</span>
          </button>
        </div>
      </div>

      {/* Main grid */}
      <div className="focus-grid">
        {/* Left: Active Rules */}
        <section className="panel rules-panel">
          <div className="panel-h">
            <h2>{dict.focus.activeRules}</h2>
            <span className="aside num">
              {activeCount} / {rules.length} {dict.focus.rulesCount}
            </span>
          </div>

          <ul className="rules-list">
            {rules.map((rule) => {
              const targetId = rule.target_apps[0] ?? "";
              const cat = rule.target_kind === "category" ? catMap.get(targetId) : undefined;
              const catCol = cat ? (isLight ? cat.color_light : cat.color_dark) : "var(--brand)";
              const reached =
                rule.condition.type === "daily_limit" &&
                rule.used_today_min !== undefined &&
                rule.used_today_min >= rule.condition.max_minutes;

              return (
                <li key={rule.rule_id} className={`rule-row ${rule.enabled ? "" : "off"}`}>
                  {rule.target_kind === "app" ? (
                    <AppIcon
                      appId={targetId}
                      name={rule.name}
                      size={38}
                      useNative={mode === "live"}
                    />
                  ) : (
                    <CategoryBadge
                      iconKey={cat?.icon_key ?? "cat_none"}
                      color={catCol}
                      size={38}
                    />
                  )}

                  <div className="rule-info">
                    <div className="rule-top">
                      <span className="rule-name">{rule.name}</span>
                      <span className="rule-badge">
                        {rule.target_kind === "app" ? dict.focus.app : dict.focus.category}
                      </span>
                    </div>
                    <div className="rule-meta num">
                      <span style={reached && rule.enabled ? { color: "var(--warn)" } : undefined}>
                        {describeCondition(rule.condition, lang, rule.used_today_min)}
                      </span>
                    </div>
                  </div>

                  {/* Strictly 2 User-Space Enforcement Modes */}
                  <div className="mode-pill" role="group" aria-label={dict.focus.enforcement}>
                    <button
                      type="button"
                      data-mode="soft"
                      aria-pressed={rule.enforcement === "soft_nudge"}
                      onClick={() => onUpdateRule({ ...rule, enforcement: "soft_nudge", updated_utc_ms: Date.now() })}
                    >
                      <Clock size={12} />
                      <span>{dict.focus.softNudge}</span>
                    </button>
                    <button
                      type="button"
                      data-mode="hard"
                      aria-pressed={rule.enforcement === "hard_block"}
                      onClick={() => onUpdateRule({ ...rule, enforcement: "hard_block", updated_utc_ms: Date.now() })}
                    >
                      <Lock size={12} />
                      <span>{dict.focus.hardBlock}</span>
                    </button>
                  </div>

                  <button
                    type="button"
                    role="switch"
                    className="switch"
                    aria-checked={rule.enabled}
                    aria-label={rule.name}
                    onClick={() => onUpdateRule({ ...rule, enabled: !rule.enabled, updated_utc_ms: Date.now() })}
                  />
                </li>
              );
            })}
          </ul>

          <div className="panel-foot">
            <ShieldCheck size={16} style={{ color: "var(--ok)", flexShrink: 0 }} />
            <span>{dict.focus.footerNote}</span>
          </div>
        </section>

        {/* Right: Live Mode Previews */}
        <div className="previews">
          <section className="panel pv">
            <div className="pv-h">
              <h2>{dict.focus.softNudge}</h2>
              <span className="tag-soft">{dict.focus.softBadge}</span>
            </div>
            <div className="scrim">
              <AppIcon appId="google.youtube" name="YouTube" size={40} useNative={false} />
              <h3>{dict.focus.softPreviewTitle}</h3>
              <p>{dict.focus.softPreviewBody}</p>
              {previewSnoozed ? (
                <span className="tag-ok">{dict.focus.snoozedToast}</span>
              ) : (
                <div className="scrim-btns">
                  <button
                    type="button"
                    className="btn primary"
                    onClick={() => {
                      setPreviewCountdown(null);
                      setPreviewSnoozed(false);
                    }}
                  >
                    {dict.focus.closeApp}
                  </button>
                  {previewCountdown === null ? (
                    <button
                      type="button"
                      className="btn"
                      onClick={() => {
                        setPreviewSnoozed(false);
                        setPreviewCountdown(10);
                      }}
                    >
                      {dict.focus.testCountdown}
                    </button>
                  ) : (
                    <button
                      type="button"
                      className="btn"
                      disabled={previewCountdown > 0}
                      onClick={() => {
                        setPreviewCountdown(null);
                        setPreviewSnoozed(true);
                      }}
                    >
                      {previewCountdown > 0 ? `${dict.focus.allow10m} (${previewCountdown}s)` : dict.focus.allow10m}
                    </button>
                  )}
                </div>
              )}
            </div>
          </section>

          <section className="panel pv">
            <div className="pv-h">
              <h2>{dict.focus.hardFull}</h2>
              <span className="tag-hard">{dict.focus.hardBadge}</span>
            </div>
            <div className="scrim">
              <AppIcon appId="valve.steam" name="Steam" size={40} useNative={false} />
              <h3>{dict.focus.hardPreviewTitle}</h3>
              <p>{dict.focus.hardPreviewBody}</p>
              <div className="scrim-btns">
                <button type="button" className="btn primary" disabled>
                  {dict.focus.backToWork}
                </button>
              </div>
              <span className="faint" style={{ fontSize: 11.5 }}>
                {dict.focus.hardPreviewNote}
              </span>
            </div>
          </section>
        </div>
      </div>

      {/* Add Rule Modal */}
      {modalOpen && (
        <div className="modal-back" onClick={() => setModalOpen(false)}>
          <form
            className="modal"
            onClick={(e) => e.stopPropagation()}
            onSubmit={handleSaveRule}
          >
            <div className="modal-h">
              <div>
                <div style={{ fontWeight: 650, fontSize: 15 }}>{dict.focus.modalTitle}</div>
                <div className="faint" style={{ fontSize: 12 }}>{dict.focus.modalSub}</div>
              </div>
              <button type="button" className="icon-btn" onClick={() => setModalOpen(false)} aria-label="Close">
                <X size={16} />
              </button>
            </div>

            <div className="modal-b">
              <div style={{ display: "grid", gap: 6 }}>
                <label style={{ fontSize: 12.5, fontWeight: 600 }}>{dict.focus.target}</label>
                <div style={{ display: "flex", gap: 8 }}>
                  <div className="mini-seg">
                    <button
                      type="button"
                      aria-pressed={targetKind === "app"}
                      onClick={() => {
                        setTargetKind("app");
                        setSelectedTarget(overrides[0]?.app_id ?? "google.youtube");
                      }}
                    >
                      {dict.focus.app}
                    </button>
                    <button
                      type="button"
                      aria-pressed={targetKind === "category"}
                      onClick={() => {
                        setTargetKind("category");
                        setSelectedTarget(categories.find((c) => c.category_id === "social")?.category_id ?? categories[0]?.category_id ?? "social");
                      }}
                    >
                      {dict.focus.category}
                    </button>
                  </div>
                  <select
                    className="select-in"
                    style={{ flex: 1 }}
                    value={selectedTarget}
                    onChange={(e) => setSelectedTarget(e.target.value)}
                  >
                    {targetKind === "app"
                      ? overrides.map((ov) => (
                          <option key={ov.app_id} value={ov.app_id}>
                            {ov.display_name || ov.app_id}
                          </option>
                        ))
                      : categories
                          .filter((c) => !c.deleted)
                          .map((cat) => (
                            <option key={cat.category_id} value={cat.category_id}>
                              {cat.name}
                            </option>
                          ))}
                  </select>
                </div>
              </div>

              <div style={{ display: "grid", gap: 6 }}>
                <label style={{ fontSize: 12.5, fontWeight: 600 }}>{dict.focus.condition}</label>
                <div className="seg" style={{ width: "fit-content" }}>
                  <button type="button" aria-pressed={condKind === "daily_limit"} onClick={() => setCondKind("daily_limit")}>
                    {dict.focus.dailyLimit}
                  </button>
                  <button type="button" aria-pressed={condKind === "schedule"} onClick={() => setCondKind("schedule")}>
                    {dict.focus.schedule}
                  </button>
                  <button type="button" aria-pressed={condKind === "focus_session_only"} onClick={() => setCondKind("focus_session_only")}>
                    {dict.focus.focusOnly}
                  </button>
                </div>
                {condKind === "daily_limit" && (
                  <div style={{ display: "flex", alignItems: "center", gap: 8, marginTop: 4 }}>
                    <input
                      type="number"
                      min={5}
                      max={600}
                      step={5}
                      value={limitMinutes}
                      onChange={(e) => setLimitMinutes(Number(e.target.value))}
                      className="search-in num"
                      style={{ maxWidth: 110 }}
                    />
                    <span className="muted" style={{ fontSize: 13 }}>{dict.focus.minPerDay}</span>
                  </div>
                )}
                {condKind === "schedule" && (
                  <div style={{ display: "flex", alignItems: "center", gap: 8, marginTop: 4 }}>
                    <input type="time" value={schedStart} onChange={(e) => setSchedStart(e.target.value)} className="select-in num" />
                    <span className="faint">–</span>
                    <input type="time" value={schedEnd} onChange={(e) => setSchedEnd(e.target.value)} className="select-in num" />
                  </div>
                )}
              </div>

              <div style={{ display: "grid", gap: 8 }}>
                <label style={{ fontSize: 12.5, fontWeight: 600 }}>{dict.focus.enforcement}</label>
                <div style={{ display: "grid", gridTemplateColumns: "1fr 1fr", gap: 10 }}>
                  <button
                    type="button"
                    className="tcard"
                    aria-pressed={enforcement === "soft_nudge"}
                    onClick={() => setEnforcement("soft_nudge")}
                  >
                    <div style={{ display: "flex", alignItems: "center", gap: 6, fontWeight: 600, color: "var(--warn)" }}>
                      <Clock size={14} /> {dict.focus.softNudge}
                    </div>
                    <span className="muted" style={{ fontSize: 12 }}>{dict.focus.softDesc}</span>
                  </button>
                  <button
                    type="button"
                    className="tcard"
                    aria-pressed={enforcement === "hard_block"}
                    onClick={() => setEnforcement("hard_block")}
                  >
                    <div style={{ display: "flex", alignItems: "center", gap: 6, fontWeight: 600, color: "var(--danger)" }}>
                      <Lock size={14} /> {dict.focus.hardBlock}
                    </div>
                    <span className="muted" style={{ fontSize: 12 }}>{dict.focus.hardDesc}</span>
                  </button>
                </div>
              </div>
            </div>

            <div className="modal-f">
              <button type="button" className="btn ghost" onClick={() => setModalOpen(false)}>
                {dict.focus.cancel}
              </button>
              <button type="submit" className="btn primary">
                {dict.focus.saveRule}
              </button>
            </div>
          </form>
        </div>
      )}
    </main>
  );
}
