import { useMemo, useState } from "react";
import { fmtDuration, getDict } from "../../i18n/translations";
import type { DayBarBucket, Language, ResolvedTheme, WeekBarMode } from "../../types/sqrn";

interface WeekBarChartProps {
  days: DayBarBucket[];
  dailyAvgMs: number;
  mode: WeekBarMode;
  lang: Language;
  theme: ResolvedTheme;
  onSelectDate?: (date: string) => void;
}

export function WeekBarChart({
  days,
  dailyAvgMs,
  mode,
  lang,
  theme,
  onSelectDate,
}: WeekBarChartProps) {
  const [hoveredIdx, setHoveredIdx] = useState<number | null>(null);
  const dict = getDict(lang);
  const isDark = theme === "dark";

  // Dedicated right gutter (68px) guarantees "avg" label never overlaps Sun bar
  const W = 740;
  const H = 372;
  const padL = 44;
  const padR = 68;
  const padT = 24;
  const padB = 42;
  const plotW = W - padL - padR;
  const plotH = H - padT - padB;

  const { maxHours, ticks } = useMemo(() => {
    const peakMs = Math.max(dailyAvgMs, ...days.map((d) => d.unique_active_ms), 4 * 3_600_000);
    const rawHours = peakMs / 3_600_000;
    const step = rawHours > 12 ? 4 : 2;
    const ceiling = Math.max(step * 2, Math.ceil((rawHours + 0.6) / step) * step);
    const list: number[] = [];
    for (let h = 0; h <= ceiling; h += step) list.push(h);
    return { maxHours: ceiling, ticks: list };
  }, [days, dailyAvgMs]);

  const yForMs = (ms: number) => {
    const frac = Math.min(1, Math.max(0, ms / (maxHours * 3_600_000)));
    return padT + plotH * (1 - frac);
  };

  const slotW = plotW / Math.max(1, days.length);
  const barW = Math.min(44, Math.max(24, slotW * 0.48));
  const avgY = yForMs(dailyAvgMs);

  const hoveredDay = hoveredIdx !== null ? days[hoveredIdx] ?? null : null;
  const tipLeftPct =
    hoveredIdx !== null
      ? Math.min(68, Math.max(6, ((padL + hoveredIdx * slotW + slotW / 2) / W) * 100 - 12))
      : 0;

  return (
    <div style={{ position: "relative", padding: "12px 18px 16px" }}>
      <svg
        viewBox={`0 0 ${W} ${H}`}
        width="100%"
        style={{ display: "block", height: "auto" }}
        role="img"
        aria-label={dict.activity.dailyScreenTime}
      >
        <defs>
          <linearGradient id="wk-total-grad" x1="0" y1="0" x2="0" y2="1">
            <stop offset="0%" stopColor="var(--brand)" stopOpacity={isDark ? 0.92 : 0.95} />
            <stop offset="100%" stopColor="var(--brand)" stopOpacity={isDark ? 0.38 : 0.72} />
          </linearGradient>
        </defs>

        {/* Horizontal gridlines & Y ticks */}
        {ticks.map((h) => {
          const y = yForMs(h * 3_600_000);
          return (
            <g key={h}>
              <line x1={padL} y1={y} x2={W - padR} y2={y} className="grid-line" strokeDasharray={h === 0 ? undefined : "2 4"} />
              <text x={padL - 10} y={y + 4} textAnchor="end" className="axis num">
                {h}{lang === "ru" ? "ч" : "h"}
              </text>
            </g>
          );
        })}

        {/* Daily average line + right-gutter pill */}
        {dailyAvgMs > 0 && (
          <g>
            <line
              x1={padL}
              y1={avgY}
              x2={W - padR + 8}
              y2={avgY}
              stroke="var(--ink-3)"
              strokeWidth="1.2"
              strokeDasharray="4 4"
            />
            <text x={W - padR + 12} y={avgY - 2} className="axis" fontWeight="600" fill="var(--ink-2)">
              {dict.activity.avgShort}
            </text>
            <text x={W - padR + 12} y={avgY + 12} className="axis num">
              {fmtDuration(dailyAvgMs, lang)}
            </text>
          </g>
        )}

        {/* Day columns */}
        {days.map((day, idx) => {
          const cx = padL + idx * slotW + slotW / 2;
          const x = cx - barW / 2;
          const baseBottom = padT + plotH;
          const isHovered = hoveredIdx === idx;
          const isDimmed = hoveredIdx !== null && !isHovered;
          const weekdayLabel = dict.weekdays[(day.weekday - 1) % 7] ?? day.date.slice(8);
          const dayNum = Number(day.date.slice(8));

          const activeSlices = day.category_slices
            .filter((s) => s.duration_ms > 0)
            .sort((a, b) => b.duration_ms - a.duration_ms);

          // Build stacked translucent rounded capsules with 3px vertical gap
          const totalH = Math.max(0, baseBottom - yForMs(day.unique_active_ms));
          const gapPx = 3;
          const visibleSlices = activeSlices.filter((s) => {
            const h = (s.duration_ms / Math.max(1, day.unique_active_ms)) * totalH;
            return h >= 4;
          });
          const totalGap = Math.max(0, (visibleSlices.length - 1) * gapPx);
          const usableH = Math.max(0, totalH - totalGap);
          let cursorY = baseBottom;

          const segments = visibleSlices.map((slice) => {
            const sumVis = visibleSlices.reduce((acc, s) => acc + s.duration_ms, 0);
            const segH = Math.max(4, (slice.duration_ms / Math.max(1, sumVis)) * usableH);
            const segY = cursorY - segH;
            cursorY = segY - gapPx;
            const col = isDark ? slice.color_dark || slice.color : slice.color_light || slice.color;
            return { slice, y: segY, h: segH, col };
          });

          return (
            <g
              key={day.date}
              style={{
                cursor: day.unique_active_ms > 0 ? "pointer" : "default",
                opacity: isDimmed ? 0.36 : 1,
                transition: "opacity 150ms ease",
              }}
              onMouseEnter={() => setHoveredIdx(idx)}
              onMouseLeave={() => setHoveredIdx(null)}
              onClick={() => day.unique_active_ms > 0 && onSelectDate?.(day.date)}
            >
              {/* Invisible full-column hover target */}
              <rect x={cx - slotW / 2} y={padT} width={slotW} height={plotH + padB} fill="transparent" />

              {mode === "total" ? (
                totalH > 1 && (
                  <rect
                    x={x}
                    y={baseBottom - totalH}
                    width={barW}
                    height={totalH}
                    rx={8}
                    fill="url(#wk-total-grad)"
                    stroke={isDark ? "var(--brand)" : "none"}
                    strokeOpacity={0.7}
                    strokeWidth={1}
                  />
                )
              ) : (
                segments.map((seg) => (
                  <rect
                    key={seg.slice.id}
                    x={x}
                    y={seg.y}
                    width={barW}
                    height={seg.h}
                    rx={Math.min(7, seg.h / 2)}
                    fill={seg.col}
                    fillOpacity={isDark ? 0.78 : 0.92}
                    stroke={isDark ? seg.col : "none"}
                    strokeOpacity={0.95}
                    strokeWidth={isDark ? 1 : 0}
                  />
                ))
              )}

              {/* Top value readout on hover */}
              {isHovered && day.unique_active_ms > 0 && (
                <text
                  x={cx}
                  y={Math.max(14, baseBottom - totalH - 8)}
                  textAnchor="middle"
                  fill="var(--ink)"
                  fontSize="12"
                  fontWeight="650"
                  className="num"
                >
                  {fmtDuration(day.unique_active_ms, lang)}
                </text>
              )}

              {/* X-axis label */}
              <text
                x={cx}
                y={baseBottom + 18}
                textAnchor="middle"
                fill={isHovered ? "var(--ink)" : "var(--ink-2)"}
                fontSize="12.5"
                fontWeight={isHovered ? "650" : "500"}
              >
                {weekdayLabel}
              </text>
              <text
                x={cx}
                y={baseBottom + 33}
                textAnchor="middle"
                className="axis num"
              >
                {dayNum}
              </text>
            </g>
          );
        })}
      </svg>

      {/* Floating hover breakdown tooltip */}
      {hoveredDay && hoveredDay.unique_active_ms > 0 && (
        <div
          className="wk-tip"
          style={{
            top: 14,
            left: `${tipLeftPct}%`,
          }}
        >
          <h3>
            <span>{dict.weekdays[(hoveredDay.weekday - 1) % 7]} · {hoveredDay.date.slice(5)}</span>
            <span className="num">{fmtDuration(hoveredDay.unique_active_ms, lang)}</span>
          </h3>
          <ul>
            {hoveredDay.category_slices
              .filter((s) => s.duration_ms > 0)
              .sort((a, b) => b.duration_ms - a.duration_ms)
              .slice(0, 5)
              .map((s) => {
                const col = isDark ? s.color_dark || s.color : s.color_light || s.color;
                return (
                  <li key={s.id}>
                    <i className="sw" style={{ background: col }} />
                    <span>{s.label}</span>
                    <b>{fmtDuration(s.duration_ms, lang)}</b>
                  </li>
                );
              })}
          </ul>
        </div>
      )}
    </div>
  );
}
