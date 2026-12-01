import { useEffect, useState } from "react";
import { AppIcon } from "../components/AppIcons";
import { getDict } from "../i18n/translations";
import type { Language } from "../types/sqrn";

interface NudgeOverlayProps {
  lang: Language;
  appId: string;
  appName: string;
  usedMinutes: number;
  ruleId: string;
  delaySeconds?: number;
}

async function tryTauriInvoke(cmd: string, args?: Record<string, unknown>) {
  try {
    const mod = await import("@tauri-apps/api/core");
    await mod.invoke(cmd, args);
  } catch {
    // Browser preview fallback
  }
}

export function NudgeOverlay({
  lang,
  appId,
  appName,
  usedMinutes,
  ruleId,
  delaySeconds = 10,
}: NudgeOverlayProps) {
  const dict = getDict(lang);
  const [remaining, setRemaining] = useState(delaySeconds);
  const [doneAction, setDoneAction] = useState<"closed" | "snoozed" | null>(null);

  useEffect(() => {
    if (remaining <= 0) return;
    const t = setTimeout(() => setRemaining((r) => Math.max(0, r - 1)), 1000);
    return () => clearTimeout(t);
  }, [remaining]);

  const radius = 34;
  const circumference = 2 * Math.PI * radius;
  const progress = delaySeconds > 0 ? remaining / delaySeconds : 0;
  const dashOffset = circumference * (1 - progress);

  const title =
    lang === "ru"
      ? `Пауза перед открытием ${appName}`
      : `Pause before opening ${appName}`;
  const body =
    usedMinutes > 0
      ? lang === "ru"
        ? `Сегодня вы уже провели ${usedMinutes} мин в ${appName} на всех устройствах.`
        : `You already spent ${usedMinutes}m on ${appName} today across your devices.`
      : lang === "ru"
      ? `Сработало правило фокуса для ${appName}. Сделайте 10-секундную паузу перед продолжением.`
      : `A focus rule matched ${appName}. Take a 10-second mindful pause before continuing.`;

  return (
    <div
      style={{
        minHeight: "100vh",
        background: "var(--scrim-bg)",
        display: "grid",
        placeItems: "center",
        padding: 24,
      }}
    >
      <div
        className="panel"
        style={{
          width: "min(400px, 100%)",
          padding: "28px 26px",
          display: "grid",
          justifyItems: "center",
          textAlign: "center",
          gap: 14,
          boxShadow: "var(--shadow-pop)",
        }}
      >
        <div style={{ position: "relative", width: 80, height: 80, display: "grid", placeItems: "center" }}>
          <svg width="80" height="80" viewBox="0 0 80 80" style={{ position: "absolute", inset: 0, transform: "rotate(-90deg)" }}>
            <circle cx="40" cy="40" r={radius} fill="none" stroke="var(--surface-3)" strokeWidth="4" />
            <circle
              cx="40"
              cy="40"
              r={radius}
              fill="none"
              stroke="var(--warn)"
              strokeWidth="4"
              strokeLinecap="round"
              strokeDasharray={circumference}
              strokeDashoffset={dashOffset}
              style={{ transition: "stroke-dashoffset 0.9s linear" }}
            />
          </svg>
          <AppIcon appId={appId} name={appName} size={42} useNative={true} />
        </div>

        <span className="tag-soft">{dict.focus.softBadge}</span>

        <h1 style={{ fontSize: 18, margin: 0 }}>{title}</h1>
        <p className="muted" style={{ margin: 0, fontSize: 13, maxWidth: 310 }}>
          {body}
        </p>

        {doneAction ? (
          <span className="tag-ok">
            {doneAction === "snoozed" ? dict.focus.snoozedToast : dict.focus.closeApp}
          </span>
        ) : (
          <div style={{ display: "flex", gap: 10, marginTop: 6 }}>
            <button
              type="button"
              className="btn primary"
              onClick={async () => {
                setDoneAction("closed");
                await tryTauriInvoke("close_nudge_target", { appId });
              }}
            >
              {lang === "ru" ? `Закрыть ${appName}` : `Close ${appName}`}
            </button>
            <button
              type="button"
              className="btn"
              disabled={remaining > 0}
              onClick={async () => {
                setDoneAction("snoozed");
                await tryTauriInvoke("grant_snooze", { ruleId, minutes: 10 });
              }}
            >
              {remaining > 0 ? `${dict.focus.allow10m} (${remaining}s)` : dict.focus.allow10m}
            </button>
          </div>
        )}
      </div>
    </div>
  );
}
