import { fmtDuration, getDict } from "../../i18n/translations";
import type { Language, MonthDayCell, ResolvedTheme } from "../../types/sqrn";

interface MonthCalendarProps {
  days: MonthDayCell[];
  todayIso: string;
  lang: Language;
  theme: ResolvedTheme;
  onSelectDate: (date: string) => void;
}

export function MonthCalendar({
  days,
  todayIso,
  lang,
  theme,
  onSelectDate,
}: MonthCalendarProps) {
  const dict = getDict(lang);
  const isDark = theme === "dark";

  const firstWeekday = days[0]?.weekday ?? 1; // 1 = Mon .. 7 = Sun
  const leadingBlanks = Math.max(0, firstWeekday - 1);
  const totalSlots = leadingBlanks + days.length;
  const trailingBlanks = (7 - (totalSlots % 7)) % 7;

  return (
    <div className="mo-cal">
      <div className="dow">
        {dict.weekdays.map((wd) => (
          <div key={wd} style={{ paddingLeft: 4 }}>
            {wd}
          </div>
        ))}
      </div>

      <div className="mcells">
        {Array.from({ length: leadingBlanks }).map((_, i) => (
          <div key={`pre-${i}`} className="mcell out" aria-hidden="true" />
        ))}

        {days.map((cell) => {
          const heatClass = cell.heat_level > 0 ? `h${Math.min(4, cell.heat_level)}` : "";
          const isToday = cell.date === todayIso;
          const activeStrip = cell.category_strip
            .filter((s) => s.duration_ms > 0)
            .sort((a, b) => b.duration_ms - a.duration_ms)
            .slice(0, 4);

          return (
            <button
              key={cell.date}
              type="button"
              className={`mcell ${heatClass} ${isToday ? "today" : ""}`}
              onClick={() => cell.unique_active_ms > 0 && onSelectDate(cell.date)}
              disabled={cell.unique_active_ms <= 0}
              title={
                cell.unique_active_ms > 0
                  ? `${cell.date} · ${fmtDuration(cell.unique_active_ms, lang)}`
                  : cell.date
              }
            >
              <span className="d num">{cell.day_of_month}</span>
              <span />
              <span className="t num" style={{ color: cell.unique_active_ms > 0 ? "var(--ink)" : "var(--ink-3)" }}>
                {cell.unique_active_ms > 0 ? fmtDuration(cell.unique_active_ms, lang) : "—"}
              </span>
              <span className="split" aria-hidden="true">
                {activeStrip.map((s) => {
                  const col = isDark ? s.color_dark || s.color : s.color_light || s.color;
                  return (
                    <i
                      key={s.id}
                      style={{
                        flexGrow: Math.max(1, Math.round(s.share * 100)),
                        background: col,
                      }}
                    />
                  );
                })}
              </span>
            </button>
          );
        })}

        {Array.from({ length: trailingBlanks }).map((_, i) => (
          <div key={`post-${i}`} className="mcell out" aria-hidden="true" />
        ))}
      </div>

      <div style={{ display: "flex", justifyContent: "flex-end", paddingTop: 4 }}>
        <div className="heatkey">
          <span>{dict.activity.less}</span>
          <i style={{ background: "var(--surface-2)", border: "1px solid var(--line)" }} />
          <i style={{ background: "var(--heat-1)" }} />
          <i style={{ background: "var(--heat-2)" }} />
          <i style={{ background: "var(--heat-3)" }} />
          <i style={{ background: "var(--heat-4)" }} />
          <span>{dict.activity.more}</span>
        </div>
      </div>
    </div>
  );
}
