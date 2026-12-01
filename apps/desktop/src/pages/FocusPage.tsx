import React, { useEffect, useState } from "react";
import { Clock, Lock, Pencil, Play, Plus, ShieldCheck, Square, Trash2, X } from "lucide-react";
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
  onDeleteRule: (ruleId: string) => void;
  onToggleFocusSession: (active: boolean, durationMin?: number) => void;
  onRefreshLive: () => void;
}

const SESSION_PRESETS = [25, 45, 60, 90];

function fmtMinOfDay(min: number): string {
  const m = ((min % 1440) + 1440) % 1440;
  const hh = String(Math.floor(m / 60)).padStart(2, "0");
  const mm = String(m % 60).padStart(2, "0");
  return `${hh}:${mm}`;
}

function describeCondition(cond: FocusCondition, lang: Language, usedMin?: number): string {
  const dict = getDict(lang);
  if (cond.type === "daily_limit") {
    const unit = lang === "ru" ? "м" : "m";
    const base = `${dict.focus.dailyLimit} · ${cond.max_minutes}${unit}`;
    if (usedMin !== undefined) {
      return `${base} · ${usedMin}${unit} / ${cond.max_minutes}${unit}`;
    }
    return base;
  }
  if (cond.type === "schedule") {
    const w = cond.windows[0];
    if (!w) return dict.focus.schedule;
    const daysSuffix =
      w.days_of_week.length === 0 || w.days_of_week.length === 7
        ? dict.focus.everyDay
        : dict.focus.weekdaysOnly;
    return `${dict.focus.schedule} · ${fmtMinOfDay(w.start_min)}–${fmtMinOfDay(w.end_min)} · ${daysSuffix}`;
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
  onDeleteRule,
  onToggleFocusSession,
  onRefreshLive,
}: FocusPageProps) {
  const dict = getDict(lang);
  const isLight = theme === "light";

  const [sessionDurationMin, setSessionDurationMin] = useState<number>(45);
  const [nowMs, setNowMs] = useState(() => Date.now());

  // Sync nowMs immediately whenever activeSession starts/changes so countdown never jumps to 45:01
  useEffect(() => {
    setNowMs(Date.now());
    if (!activeSession?.active) return;
    const id = setInterval(() => setNowMs(Date.now()), 500);
    return () => clearInterval(id);
  }, [activeSession]);

  const remainingText = (() => {
    if (!activeSession?.active || !activeSession.planned_end_utc_ms) return null;
    const effectiveNow = Math.max(nowMs, activeSession.started_utc_ms);
    const totalPlannedSec = Math.max(
      0,
      Math.round((activeSession.planned_end_utc_ms - activeSession.started_utc_ms) / 1000)
    );
    const rawSec = Math.max(0, Math.ceil((activeSession.planned_end_utc_ms - effectiveNow) / 1000));
    const sec = Math.min(totalPlannedSec, rawSec);
    const mm = String(Math.floor(sec / 60)).padStart(2, "0");
    const ss = String(sec % 60).padStart(2, "0");
    return `${mm}:${ss}`;
  })();

  // Add / Edit Rule Modal state
  const [modalOpen, setModalOpen] = useState(false);
  const [editingRule, setEditingRule] = useState<FocusRule | null>(null);
  const [targetKind, setTargetKind] = useState<FocusTargetKind>("app");
  const [selectedTarget, setSelectedTarget] = useState<string>("");
  const [condKind, setCondKind] = useState<"daily_limit" | "schedule" | "focus_session_only">("daily_limit");
  const [limitMinutes, setLimitMinutes] = useState<number>(30);
  const [schedStart, setSchedStart] = useState<string>("09:00");
  const [schedEnd, setSchedEnd] = useState<string>("13:00");
  const [schedDaysMode, setSchedDaysMode] = useState<"everyday" | "weekdays">("everyday");
  const [enforcement, setEnforcement] = useState<EnforcementMode>("soft_nudge");

  const catMap = new Map(categories.map((c) => [c.category_id, c]));
  const ovMap = new Map(overrides.map((o) => [o.app_id, o]));

  const openModal = () => {
    onRefreshLive();
    setEditingRule(null);
    setTargetKind("app");
    setSelectedTarget(overrides[0]?.app_id ?? "");
    setCondKind("daily_limit");
    setLimitMinutes(30);
    setSchedStart("09:00");
    setSchedEnd("13:00");
    setSchedDaysMode("everyday");
    setEnforcement("soft_nudge");
    setModalOpen(true);
  };

  const openEditModal = (rule: FocusRule) => {
    onRefreshLive();
    setEditingRule(rule);
    setTargetKind(rule.target_kind);
    setSelectedTarget(rule.target_apps[0] ?? "");
    setEnforcement(rule.enforcement);
    if (rule.condition.type === "daily_limit") {
      setCondKind("daily_limit");
      setLimitMinutes(rule.condition.max_minutes);
    } else if (rule.condition.type === "schedule") {
      setCondKind("schedule");
      const w = rule.condition.windows[0];
      setSchedStart(w ? fmtMinOfDay(w.start_min) : "09:00");
      setSchedEnd(w ? fmtMinOfDay(w.end_min) : "13:00");
      setSchedDaysMode(
        !w || w.days_of_week.length === 0 || w.days_of_week.length === 7 ? "everyday" : "weekdays"
      );
    } else {
      setCondKind("focus_session_only");
    }
    setModalOpen(true);
  };

  // Auto-select first app if modal opened while overrides just refreshed
  useEffect(() => {
    if (modalOpen && targetKind === "app" && !selectedTarget && overrides.length > 0) {
      setSelectedTarget(overrides[0].app_id);
    }
  }, [modalOpen, targetKind, selectedTarget, overrides]);

  const handleSaveRule = (e: React.FormEvent) => {
    e.preventDefault();
    if (!selectedTarget) return;

    let condition: FocusCondition;
    if (condKind === "daily_limit") {
      condition = { type: "daily_limit", max_minutes: Math.max(1, limitMinutes) };
    } else if (condKind === "schedule") {
      const [sh, sm] = schedStart.split(":").map(Number);
      const [eh, em] = schedEnd.split(":").map(Number);
      condition = {
        type: "schedule",
        windows: [
          {
            start_min: (Number.isFinite(sh) ? sh : 9) * 60 + (Number.isFinite(sm) ? sm : 0),
            end_min: (Number.isFinite(eh) ? eh : 13) * 60 + (Number.isFinite(em) ? em : 0),
            days_of_week: schedDaysMode === "everyday" ? [] : [1, 2, 3, 4, 5],
          },
        ],
      };
    } else {
      condition = { type: "focus_session_only", profile: null };
    }

    const displayName =
      targetKind === "app"
        ? ovMap.get(selectedTarget)?.display_name || selectedTarget
        : catMap.get(selectedTarget)?.name || selectedTarget;

    if (editingRule) {
      onUpdateRule({
        ...editingRule,
        name: displayName,
        enforcement,
        target_kind: targetKind,
        target_apps: [selectedTarget],
        condition,
        updated_utc_ms: Date.now(),
      });
    } else {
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
    }
    setModalOpen(false);
    setEditingRule(null);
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
            <button
              type="button"
              className="btn primary"
              onClick={() => onToggleFocusSession(true, sessionDurationMin)}
            >
              <Play size={14} />
              <span>
                {lang === "ru" ? `Фокус ${sessionDurationMin}м` : `Start ${sessionDurationMin}m Focus`}
              </span>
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

          {rules.length === 0 ? (
            <div style={{ padding: "40px 24px", textAlign: "center", display: "grid", gap: 6, justifyItems: "center" }}>
              <ShieldCheck size={28} style={{ color: "var(--ink-3)", opacity: 0.7 }} />
              <div style={{ fontWeight: 600 }}>{dict.focus.noRulesYet}</div>
              <p className="muted" style={{ margin: 0, maxWidth: 380, fontSize: 13 }}>
                {dict.focus.noRulesHint}
              </p>
            </div>
          ) : (
            <ul className="rules-list">
              {rules.map((rule) => {
                const targetId = rule.target_apps[0] ?? "";
                const cat = rule.target_kind === "category" ? catMap.get(targetId) : undefined;
                const catCol = cat ? (isLight ? cat.color_light : cat.color_dark) : "var(--brand)";
                const resolvedTitle =
                  rule.target_kind === "app"
                    ? ovMap.get(targetId)?.display_name || rule.name
                    : cat?.name || rule.name;
                const reached =
                  rule.condition.type === "daily_limit" &&
                  rule.used_today_min !== undefined &&
                  rule.used_today_min >= rule.condition.max_minutes;

                return (
                  <li key={rule.rule_id} className={`rule-row ${rule.enabled ? "" : "off"}`}>
                    {rule.target_kind === "app" ? (
                      <AppIcon
                        appId={targetId}
                        name={resolvedTitle}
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
                        <span className="rule-name">{resolvedTitle}</span>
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
                        onClick={() =>
                          onUpdateRule({ ...rule, enforcement: "soft_nudge", updated_utc_ms: Date.now() })
                        }
                      >
                        <Clock size={12} />
                        <span>{dict.focus.softNudge}</span>
                      </button>
                      <button
                        type="button"
                        data-mode="hard"
                        aria-pressed={rule.enforcement === "hard_block"}
                        onClick={() =>
                          onUpdateRule({ ...rule, enforcement: "hard_block", updated_utc_ms: Date.now() })
                        }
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
                      aria-label={resolvedTitle}
                      onClick={() =>
                        onUpdateRule({ ...rule, enabled: !rule.enabled, updated_utc_ms: Date.now() })
                      }
                    />

                    <div style={{ display: "inline-flex", alignItems: "center", gap: 2 }}>
                      <button
                        type="button"
                        className="icon-btn"
                        title={dict.focus.editRule}
                        aria-label={dict.focus.editRule}
                        onClick={() => openEditModal(rule)}
                      >
                        <Pencil size={14} />
                      </button>
                      <button
                        type="button"
                        className="icon-btn del"
                        title={dict.focus.deleteRule}
                        aria-label={dict.focus.deleteRule}
                        onClick={() => onDeleteRule(rule.rule_id)}
                      >
                        <Trash2 size={15} />
                      </button>
                    </div>
                  </li>
                );
              })}
            </ul>
          )}

          <div className="panel-foot">
            <ShieldCheck size={16} style={{ color: "var(--ok)", flexShrink: 0 }} />
            <span>{dict.focus.footerNote}</span>
          </div>
        </section>

        {/* Right: Real Focus Session Timer & Mode Guide */}
        <aside style={{ display: "grid", gap: 16 }}>
          <section className="panel" style={{ padding: "18px 20px 20px", display: "grid", gap: 14 }}>
            <div style={{ display: "flex", alignItems: "center", justifyContent: "space-between" }}>
              <h2 style={{ margin: 0, fontSize: 14, fontWeight: 600 }}>{dict.focus.sessionTitle}</h2>
              {activeSession?.active && <span className="tag-ok">{dict.focus.focusActive}</span>}
            </div>

            <div
              style={{
                padding: "20px 16px",
                borderRadius: 12,
                background: "var(--surface-2)",
                border: "1px solid var(--line)",
                display: "grid",
                justifyItems: "center",
                textAlign: "center",
                gap: 12,
              }}
            >
              <div
                className="num"
                style={{
                  fontFamily: "var(--font-display)",
                  fontSize: 42,
                  fontWeight: 650,
                  letterSpacing: "-0.02em",
                  lineHeight: 1,
                }}
              >
                {activeSession?.active && remainingText
                  ? remainingText
                  : `${String(sessionDurationMin).padStart(2, "0")}:00`}
              </div>

              <p className="muted" style={{ margin: 0, fontSize: 12.5 }}>
                {activeSession?.active ? dict.focus.sessionRunning : dict.focus.sessionIdle}
              </p>

              {!activeSession?.active && (
                <div className="mini-seg" role="group">
                  {SESSION_PRESETS.map((m) => (
                    <button
                      key={m}
                      type="button"
                      aria-pressed={sessionDurationMin === m}
                      onClick={() => setSessionDurationMin(m)}
                    >
                      {m}
                      {lang === "ru" ? "м" : "m"}
                    </button>
                  ))}
                </div>
              )}

              {activeSession?.active ? (
                <button
                  type="button"
                  className="btn danger"
                  style={{ width: "100%", justifyContent: "center" }}
                  onClick={() => onToggleFocusSession(false)}
                >
                  <Square size={14} />
                  <span>{dict.focus.stopFocus}</span>
                </button>
              ) : (
                <button
                  type="button"
                  className="btn primary"
                  style={{ width: "100%", justifyContent: "center" }}
                  onClick={() => onToggleFocusSession(true, sessionDurationMin)}
                >
                  <Play size={14} />
                  <span>
                    {lang === "ru" ? `Запустить на ${sessionDurationMin} мин` : `Start ${sessionDurationMin}m Focus`}
                  </span>
                </button>
              )}
            </div>
          </section>

          <section className="panel" style={{ padding: "16px 20px 18px", display: "grid", gap: 12 }}>
            <h2 style={{ margin: 0, fontSize: 14, fontWeight: 600 }}>{dict.focus.howModesWork}</h2>
            <div style={{ display: "grid", gap: 10 }}>
              <div style={{ display: "grid", gap: 3 }}>
                <div style={{ display: "flex", alignItems: "center", gap: 6, fontSize: 13, fontWeight: 600, color: "var(--warn)" }}>
                  <Clock size={14} />
                  <span>{dict.focus.softNudge}</span>
                </div>
                <span className="muted" style={{ fontSize: 12.5 }}>{dict.focus.softDesc}</span>
              </div>
              <div style={{ height: 1, background: "var(--line)" }} />
              <div style={{ display: "grid", gap: 3 }}>
                <div style={{ display: "flex", alignItems: "center", gap: 6, fontSize: 13, fontWeight: 600, color: "var(--danger)" }}>
                  <Lock size={14} />
                  <span>{dict.focus.hardFull}</span>
                </div>
                <span className="muted" style={{ fontSize: 12.5 }}>{dict.focus.hardDesc}</span>
              </div>
            </div>
          </section>
        </aside>
      </div>

      {/* Add Rule Modal */}
      {modalOpen && (
        <div className="modal-back" onClick={() => setModalOpen(false)}>
          <form className="modal" onClick={(e) => e.stopPropagation()} onSubmit={handleSaveRule}>
            <div className="modal-h">
              <div>
                <div style={{ fontWeight: 650, fontSize: 15 }}>
                  {editingRule ? dict.focus.editModalTitle : dict.focus.modalTitle}
                </div>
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
                        setSelectedTarget(overrides[0]?.app_id ?? "");
                      }}
                    >
                      {dict.focus.app}
                    </button>
                    <button
                      type="button"
                      aria-pressed={targetKind === "category"}
                      onClick={() => {
                        setTargetKind("category");
                        setSelectedTarget(
                          categories.find((c) => c.category_id === "social")?.category_id ??
                            categories[0]?.category_id ??
                            "social"
                        );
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
                  <button
                    type="button"
                    aria-pressed={condKind === "daily_limit"}
                    onClick={() => setCondKind("daily_limit")}
                  >
                    {dict.focus.dailyLimit}
                  </button>
                  <button
                    type="button"
                    aria-pressed={condKind === "schedule"}
                    onClick={() => setCondKind("schedule")}
                  >
                    {dict.focus.schedule}
                  </button>
                  <button
                    type="button"
                    aria-pressed={condKind === "focus_session_only"}
                    onClick={() => setCondKind("focus_session_only")}
                  >
                    {dict.focus.focusOnly}
                  </button>
                </div>
                {condKind === "daily_limit" && (
                  <div style={{ display: "flex", alignItems: "center", gap: 8, marginTop: 4 }}>
                    <input
                      type="number"
                      min={1}
                      max={600}
                      step={1}
                      value={limitMinutes}
                      onChange={(e) => setLimitMinutes(Number(e.target.value))}
                      className="search-in num"
                      style={{ maxWidth: 110 }}
                    />
                    <span className="muted" style={{ fontSize: 13 }}>{dict.focus.minPerDay}</span>
                  </div>
                )}
                {condKind === "schedule" && (
                  <div style={{ display: "flex", alignItems: "center", gap: 8, marginTop: 4, flexWrap: "wrap" }}>
                    <input
                      type="time"
                      value={schedStart}
                      onChange={(e) => setSchedStart(e.target.value)}
                      className="select-in num"
                    />
                    <span className="faint">–</span>
                    <input
                      type="time"
                      value={schedEnd}
                      onChange={(e) => setSchedEnd(e.target.value)}
                      className="select-in num"
                    />
                    <div className="mini-seg" style={{ marginLeft: "auto" }}>
                      <button
                        type="button"
                        aria-pressed={schedDaysMode === "everyday"}
                        onClick={() => setSchedDaysMode("everyday")}
                      >
                        {dict.focus.everyDay}
                      </button>
                      <button
                        type="button"
                        aria-pressed={schedDaysMode === "weekdays"}
                        onClick={() => setSchedDaysMode("weekdays")}
                      >
                        {dict.focus.weekdaysOnly}
                      </button>
                    </div>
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
              <button type="submit" className="btn primary" disabled={!selectedTarget}>
                {editingRule ? dict.focus.saveChanges : dict.focus.saveRule}
              </button>
            </div>
          </form>
        </div>
      )}
    </main>
  );
}
