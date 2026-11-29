import { useMemo, useState } from "react";
import { fmtDuration, getDict } from "../../i18n/translations";
import type { Language, ResolvedTheme, YearGridDay, YearStats } from "../../types/sqrn";

interface YearHeatmapProps {
  stats: YearStats;
  lang: Language;
  theme: ResolvedTheme;
  onSelectDate: (date: string) => void;
  onSelectMonth: (year: number, month: number) => void;
}

const HEAT_FILLS = [
  "var(--grid-l0)",
  "var(--grid-l1)",
  "var(--grid-l2)",
  "var(--grid-l3)",
  "var(--grid-l4)",
];

export function YearHeatmap({
  stats,
  lang,
  theme,
  onSelectDate,
  onSelectMonth,
}: YearHeatmapProps) {
  const [hoveredDay, setHoveredDay] = useState<{ day: YearGridDay; x: number; y: number } | null>(null);
  const [hoveredMonth, setHoveredMonth] = useState<number | null>(null);
  const dict = getDict(lang);
  const isDark = theme === "dark";

  // Build GitHub 53x7 contribution grid
  const { cells, monthTicks, gridWidth } = useMemo(() => {
    const cellSize = 13;
    const gap = 3.5;
    const step = cellSize + gap;
    const leftOffset = 34;
    const topOffset = 22;

    if (!stats.grid_days.length) {
      return { cells: [] as Array<{ day: YearGridDay; x: number; y: number }>, monthTicks: [] as Array<{ label: string; x: number }>, gridWidth: 920 };
    }

    const firstDate = new Date(`${stats.grid_days[0].date}T00:00:00Z`);
    const firstRow = (firstDate.getUTCDay() + 6) % 7; // Mon = 0 .. Sun = 6

    const builtCells: Array<{ day: YearGridDay; x: number; y: number }> = [];
    const seenMonths = new Set<number>();
    const ticks: Array<{ label: string; x: number }> = [];

    stats.grid_days.forEach((day, idx) => {
      const slot = firstRow + idx;
      const col = Math.floor(slot / 7);
      const row = slot % 7;
      const x = leftOffset + col * step;
      const y = topOffset + row * step;
      builtCells.push({ day, x, y });

      const monthIdx = Number(day.date.slice(5, 7)) - 1;
      if (!seenMonths.has(monthIdx)) {
        seenMonths.add(monthIdx);
        ticks.push({ label: dict.months[monthIdx] ?? "", x });
      }
    });

    const totalCols = Math.ceil((firstRow + stats.grid_days.length) / 7);
    return {
      cells: builtCells,
      monthTicks: ticks,
      gridWidth: leftOffset + totalCols * step + 12,
    };
  }, [stats.grid_days, dict.months]);

  // 12-month stacked bars geometry
  const barW = 28;
  const mChartW = 680;
  const mChartH = 248;
  const mPadL = 44;
  const mPadR = 14;
  const mPadT = 20;
  const mPadB = 34;
  const mPlotW = mChartW - mPadL - mPadR;
  const mPlotH = mChartH - mPadT - mPadB;

  const { maxMonthHours, monthYTicks, heaviestMonth } = useMemo(() => {
    const peakMs = Math.max(...stats.monthly_bars.map((m) => m.unique_active_ms), 40 * 3_600_000);
    const rawH = peakMs / 3_600_000;
    const step = rawH > 200 ? 60 : rawH > 100 ? 50 : 25;
    const ceiling = Math.max(step * 2, Math.ceil((rawH + 10) / step) * step);
    const ticks: number[] = [];
    for (let h = 0; h <= ceiling; h += step) ticks.push(h);

    let peak = stats.monthly_bars[0] ?? null;
    for (const mb of stats.monthly_bars) {
      if (!peak || mb.unique_active_ms > peak.unique_active_ms) peak = mb;
    }
    return { maxMonthHours: ceiling, monthYTicks: ticks, heaviestMonth: peak };
  }, [stats.monthly_bars]);

  const topApp = stats.top_apps[0];

  return (
    <div className="yr-wrap">
      {/* GitHub Contribution Grid Panel */}
      <section className="panel">
        <div className="panel-h" style={{ paddingBottom: 10 }}>
          <h2>
            {dict.activity.everyDayOf} {stats.year}
          </h2>
          <div className="heatkey">
            <span>{dict.activity.less}</span>
            {HEAT_FILLS.map((bg, i) => (
              <i key={i} style={{ background: bg }} />
            ))}
            <span>{dict.activity.more}</span>
          </div>
        </div>

        <div className="yr-grid-panel">
          <svg
            viewBox={`0 0 ${gridWidth} 146`}
            width="100%"
            style={{ minWidth: 740, display: "block", height: "auto" }}
            role="img"
            aria-label={`${dict.activity.everyDayOf} ${stats.year}`}
          >
            {/* Month labels */}
            {monthTicks.map((mt) => (
              <text key={`${mt.label}-${mt.x}`} x={mt.x} y={13} className="axis">
                {mt.label}
              </text>
            ))}

            {/* Weekday labels (Mon, Wed, Fri) */}
            {[0, 2, 4].map((row) => (
              <text key={row} x={0} y={22 + row * 16.5 + 10} className="axis">
                {dict.weekdays[row]}
              </text>
            ))}

            {/* Day squares */}
            {cells.map(({ day, x, y }) => {
              const lvl = Math.min(4, Math.max(0, day.heat_level));
              const isHot = hoveredDay?.day.date === day.date;
              return (
                <rect
                  key={day.date}
                  x={x}
                  y={y}
                  width={13}
                  height={13}
                  rx={3}
                  fill={HEAT_FILLS[lvl]}
                  stroke={isHot ? "var(--ink)" : "none"}
                  strokeWidth={isHot ? 1.5 : 0}
                  style={{ cursor: day.unique_active_ms > 0 ? "pointer" : "default" }}
                  onMouseEnter={() => setHoveredDay({ day, x, y })}
                  onMouseLeave={() => setHoveredDay(null)}
                  onClick={() => day.unique_active_ms > 0 && onSelectDate(day.date)}
                />
              );
            })}
          </svg>

          {/* Dynamic hover badge for Year Grid */}
          {hoveredDay && (
            <div
              style={{
                position: "absolute",
                top: 8,
                right: 22,
                padding: "5px 11px",
                borderRadius: 8,
                background: "var(--surface-3)",
                border: "1px solid var(--line-strong)",
                fontSize: 12.5,
                display: "flex",
                gap: 8,
                alignItems: "center",
                pointerEvents: "none",
              }}
            >
              <span className="muted num">{hoveredDay.day.date}</span>
              <b className="num">
                {hoveredDay.day.unique_active_ms > 0
                  ? fmtDuration(hoveredDay.day.unique_active_ms, lang)
                  : "0m"}
              </b>
            </div>
          )}
        </div>
      </section>

      {/* Lower row: 12-month stacked capsules + Annual Summary */}
      <div className="yr-low">
        <section className="panel">
          <div className="panel-h">
            <h2>{dict.activity.byMonth}</h2>
            <span className="aside">{dict.activity.stackedByCategory}</span>
          </div>
          <div style={{ padding: "8px 18px 14px" }}>
            <svg viewBox={`0 0 ${mChartW} ${mChartH}`} width="100%" style={{ display: "block", height: "auto" }}>
              {monthYTicks.map((h) => {
                const y = mPadT + mPlotH * (1 - h / maxMonthHours);
                return (
                  <g key={h}>
                    <line x1={mPadL} y1={y} x2={mChartW - mPadR} y2={y} className="grid-line" strokeDasharray={h === 0 ? undefined : "2 4"} />
                    <text x={mPadL - 8} y={y + 4} textAnchor="end" className="axis num">
                      {h}{lang === "ru" ? "ч" : "h"}
                    </text>
                  </g>
                );
              })}

              {stats.monthly_bars.map((mb, idx) => {
                const slot = mPlotW / 12;
                const cx = mPadL + idx * slot + slot / 2;
                const x = cx - barW / 2;
                const baseBottom = mPadT + mPlotH;
                const totalH = Math.min(mPlotH, (mb.unique_active_ms / (maxMonthHours * 3_600_000)) * mPlotH);
                const isHov = hoveredMonth === mb.month;
                const isDim = hoveredMonth !== null && !isHov;

                const slices = mb.category_slices
                  .filter((s) => s.duration_ms > 0)
                  .sort((a, b) => b.duration_ms - a.duration_ms)
                  .slice(0, 6);
                const gapPx = 2.5;
                const vis = slices.filter((s) => (s.duration_ms / Math.max(1, mb.unique_active_ms)) * totalH >= 3.5);
                const sumVis = vis.reduce((a, s) => a + s.duration_ms, 0);
                const usableH = Math.max(0, totalH - Math.max(0, (vis.length - 1) * gapPx));
                let curY = baseBottom;

                return (
                  <g
                    key={mb.month}
                    style={{
                      cursor: mb.unique_active_ms > 0 ? "pointer" : "default",
                      opacity: isDim ? 0.36 : 1,
                      transition: "opacity 150ms ease",
                    }}
                    onMouseEnter={() => setHoveredMonth(mb.month)}
                    onMouseLeave={() => setHoveredMonth(null)}
                    onClick={() => mb.unique_active_ms > 0 && onSelectMonth(stats.year, mb.month)}
                  >
                    <rect x={cx - slot / 2} y={mPadT} width={slot} height={mPlotH + mPadB} fill="transparent" />
                    {vis.map((s) => {
                      const sh = Math.max(3.5, (s.duration_ms / Math.max(1, sumVis)) * usableH);
                      const sy = curY - sh;
                      curY = sy - gapPx;
                      const col = isDark ? s.color_dark || s.color : s.color_light || s.color;
                      return (
                        <rect
                          key={s.id}
                          x={x}
                          y={sy}
                          width={barW}
                          height={sh}
                          rx={Math.min(5, sh / 2)}
                          fill={col}
                          fillOpacity={isDark ? 0.78 : 0.92}
                          stroke={isDark ? col : "none"}
                          strokeOpacity={0.9}
                          strokeWidth={isDark ? 0.9 : 0}
                        />
                      );
                    })}
                    {isHov && mb.unique_active_ms > 0 && (
                      <text x={cx} y={Math.max(13, baseBottom - totalH - 6)} textAnchor="middle" fill="var(--ink)" fontSize="11.5" fontWeight="650" className="num">
                        {Math.round(mb.unique_active_ms / 3_600_000)}{lang === "ru" ? "ч" : "h"}
                      </text>
                    )}
                    <text
                      x={cx}
                      y={baseBottom + 18}
                      textAnchor="middle"
                      fill={isHov ? "var(--ink)" : "var(--ink-3)"}
                      fontSize="11.5"
                      fontWeight={isHov ? "650" : "500"}
                    >
                      {dict.months[mb.month - 1]}
                    </text>
                  </g>
                );
              })}
            </svg>
          </div>
        </section>

        <section className="panel">
          <div className="panel-h">
            <h2>{stats.year}</h2>
            <span className="aside">{stats.active_days} d</span>
          </div>
          <div className="yr-nums">
            <div className="lead">
              <span>{dict.activity.totalIn} {stats.year}</span>
              <b>{Math.round(stats.total_unique_active_ms / 3_600_000).toLocaleString()} {lang === "ru" ? "ч" : "h"}</b>
            </div>
            <div>
              <span>{dict.activity.dailyAverage}</span>
              <b>{fmtDuration(stats.daily_avg_ms, lang)}</b>
            </div>
            <div>
              <span>{dict.activity.heaviestMonth}</span>
              <b>
                {heaviestMonth && heaviestMonth.unique_active_ms > 0
                  ? `${dict.months[heaviestMonth.month - 1]} · ${Math.round(heaviestMonth.unique_active_ms / 3_600_000)}${lang === "ru" ? "ч" : "h"}`
                  : "—"}
              </b>
            </div>
            <div>
              <span>{dict.activity.mostUsedApp}</span>
              <b>{topApp ? topApp.app_name : "IntelliJ IDEA"}</b>
            </div>
            <div>
              <span>{dict.activity.daysUnder4h}</span>
              <b>{stats.days_under_4h ?? 0}</b>
            </div>
          </div>
        </section>
      </div>
    </div>
  );
}
