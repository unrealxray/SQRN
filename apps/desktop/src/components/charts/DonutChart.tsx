import { useMemo, useState } from "react";
import { fmtDuration, getDict } from "../../i18n/translations";
import type { DonutSlice, Language, ResolvedTheme } from "../../types/sqrn";

interface DonutChartProps {
  slices: DonutSlice[];
  totalMs: number;
  lang: Language;
  theme: ResolvedTheme;
}

interface ArcItem {
  slice: DonutSlice;
  startAngle: number;
  endAngle: number;
  midAngle: number;
  color: string;
}

function polarToCartesian(cx: number, cy: number, r: number, angleRad: number) {
  return { x: cx + r * Math.cos(angleRad), y: cy + r * Math.sin(angleRad) };
}

function describeRingArc(
  cx: number,
  cy: number,
  outerR: number,
  innerR: number,
  startAngle: number,
  endAngle: number
): string {
  const sweep = endAngle - startAngle;
  if (sweep >= Math.PI * 1.999) {
    // Full circle fallback split into two semicircles
    const mid = startAngle + Math.PI;
    return [
      describeRingArc(cx, cy, outerR, innerR, startAngle, mid),
      describeRingArc(cx, cy, outerR, innerR, mid, endAngle - 0.0001),
    ].join(" ");
  }
  const p1 = polarToCartesian(cx, cy, outerR, startAngle);
  const p2 = polarToCartesian(cx, cy, outerR, endAngle);
  const p3 = polarToCartesian(cx, cy, innerR, endAngle);
  const p4 = polarToCartesian(cx, cy, innerR, startAngle);
  const largeArc = sweep > Math.PI ? 1 : 0;

  return [
    `M ${p1.x.toFixed(2)} ${p1.y.toFixed(2)}`,
    `A ${outerR} ${outerR} 0 ${largeArc} 1 ${p2.x.toFixed(2)} ${p2.y.toFixed(2)}`,
    `L ${p3.x.toFixed(2)} ${p3.y.toFixed(2)}`,
    `A ${innerR} ${innerR} 0 ${largeArc} 0 ${p4.x.toFixed(2)} ${p4.y.toFixed(2)}`,
    "Z",
  ].join(" ");
}

export function DonutChart({ slices, totalMs, lang, theme }: DonutChartProps) {
  const [hoveredId, setHoveredId] = useState<string | null>(null);
  const dict = getDict(lang);
  const isDark = theme === "dark";

  const cx = 270;
  const cy = 192;
  const outerR = 132;
  const innerR = 76;

  const { arcs, labels } = useMemo(() => {
    const valid = slices.filter((s) => s.duration_ms > 0);
    const sum = valid.reduce((acc, s) => acc + s.duration_ms, 0);
    if (!valid.length || sum <= 0) {
      return { arcs: [] as ArcItem[], labels: [] as Array<{ arc: ArcItem; side: "left" | "right"; y: number; xEdge: number; xElbow: number; yElbow: number }> };
    }

    const gapAngle = valid.length > 1 ? 0.022 : 0;
    let cursor = -Math.PI / 2;
    const builtArcs: ArcItem[] = valid.map((slice) => {
      const frac = slice.duration_ms / sum;
      const span = Math.max(0.015, frac * Math.PI * 2);
      const startAngle = cursor + gapAngle / 2;
      const endAngle = Math.max(startAngle + 0.008, cursor + span - gapAngle / 2);
      const midAngle = (startAngle + endAngle) / 2;
      cursor += span;
      return {
        slice,
        startAngle,
        endAngle,
        midAngle,
        color: isDark ? slice.color_dark || slice.color : slice.color_light || slice.color,
      };
    });

    // Place leader labels only for slices >= 3.5% (max 7 labels) and resolve vertical collisions
    const rawLabels = builtArcs
      .filter((a) => a.slice.share >= 0.035)
      .slice(0, 7)
      .map((arc) => {
        const elbow = polarToCartesian(cx, cy, outerR + 18, arc.midAngle);
        const side: "left" | "right" = Math.cos(arc.midAngle) >= 0 ? "right" : "left";
        return {
          arc,
          side,
          y: elbow.y,
          xEdge: side === "right" ? cx + outerR + 34 : cx - outerR - 34,
          xElbow: elbow.x,
          yElbow: elbow.y,
        };
      });

    const minSpacing = 32;
    for (const side of ["left", "right"] as const) {
      const group = rawLabels.filter((l) => l.side === side).sort((a, b) => a.y - b.y);
      for (let i = 1; i < group.length; i++) {
        if (group[i].y - group[i - 1].y < minSpacing) {
          group[i].y = group[i - 1].y + minSpacing;
        }
      }
      // Clamp bottom and nudge up if needed
      const maxY = 356;
      for (let i = group.length - 1; i >= 0; i--) {
        if (group[i].y > maxY) {
          group[i].y = maxY;
        }
        if (i > 0 && group[i].y - group[i - 1].y < minSpacing) {
          group[i - 1].y = Math.max(26, group[i].y - minSpacing);
        }
      }
    }

    return { arcs: builtArcs, labels: rawLabels };
  }, [slices, isDark]);

  const activeArc = hoveredId ? arcs.find((a) => a.slice.id === hoveredId) ?? null : null;

  if (!arcs.length) {
    return (
      <div className="donut-wrap" style={{ minHeight: 340 }}>
        <svg viewBox="0 0 540 384" width="100%" style={{ maxWidth: 540, height: "auto" }}>
          <circle cx={cx} cy={cy} r={(outerR + innerR) / 2} fill="none" stroke="var(--surface-3)" strokeWidth={outerR - innerR} />
          <text x={cx} y={cy - 4} textAnchor="middle" fill="var(--ink-2)" fontSize="22" fontWeight="650">
            0m
          </text>
          <text x={cx} y={cy + 20} textAnchor="middle" fill="var(--ink-3)" fontSize="12.5">
            {dict.activity.noData}
          </text>
        </svg>
      </div>
    );
  }

  return (
    <div className="donut-wrap">
      <svg
        viewBox="0 0 540 384"
        width="100%"
        style={{ maxWidth: 540, height: "auto", overflow: "visible" }}
        role="img"
        aria-label={dict.activity.screenTime}
      >
        <defs>
          {arcs.map((a, idx) => (
            <linearGradient key={a.slice.id} id={`donut-grad-${idx}`} x1="0%" y1="0%" x2="100%" y2="100%">
              <stop offset="0%" stopColor={a.color} stopOpacity={isDark ? 0.96 : 1} />
              <stop offset="100%" stopColor={a.color} stopOpacity={isDark ? 0.62 : 0.88} />
            </linearGradient>
          ))}
        </defs>

        {/* Subtle obsidian track behind donut */}
        <circle
          cx={cx}
          cy={cy}
          r={(outerR + innerR) / 2}
          fill="none"
          stroke="var(--surface-2)"
          strokeWidth={outerR - innerR}
        />

        {/* Slices */}
        {arcs.map((a, idx) => {
          const isHovered = hoveredId === a.slice.id;
          const isDimmed = hoveredId !== null && !isHovered;
          const d = describeRingArc(
            cx,
            cy,
            isHovered ? outerR + 4 : outerR,
            innerR,
            a.startAngle,
            a.endAngle
          );
          return (
            <path
              key={a.slice.id}
              d={d}
              fill={`url(#donut-grad-${idx})`}
              stroke={isDark ? a.color : "var(--surface)"}
              strokeOpacity={isDark ? 0.55 : 0.9}
              strokeWidth={isDark ? 1 : 1.2}
              style={{
                cursor: "pointer",
                opacity: isDimmed ? 0.34 : 1,
                transition: "opacity 160ms ease",
              }}
              onMouseEnter={() => setHoveredId(a.slice.id)}
              onMouseLeave={() => setHoveredId(null)}
            />
          );
        })}

        {/* Leader lines & labels */}
        {labels.map(({ arc, side, y, xEdge, xElbow, yElbow }) => {
          const anchor = polarToCartesian(cx, cy, outerR + 3, arc.midAngle);
          const isHovered = hoveredId === arc.slice.id;
          const isDimmed = hoveredId !== null && !isHovered;
          const pct = `${Math.round(arc.slice.share * 100)}%`;
          const textX = side === "right" ? xEdge + 7 : xEdge - 7;
          const textAnchor = side === "right" ? "start" : "end";
          return (
            <g
              key={arc.slice.id}
              style={{
                cursor: "pointer",
                opacity: isDimmed ? 0.35 : 1,
                transition: "opacity 160ms ease",
              }}
              onMouseEnter={() => setHoveredId(arc.slice.id)}
              onMouseLeave={() => setHoveredId(null)}
            >
              <polyline
                points={`${anchor.x.toFixed(1)},${anchor.y.toFixed(1)} ${xElbow.toFixed(1)},${yElbow.toFixed(1)} ${xEdge.toFixed(1)},${y.toFixed(1)}`}
                fill="none"
                stroke={arc.color}
                strokeOpacity={isHovered ? 0.95 : 0.55}
                strokeWidth={isHovered ? 1.5 : 1.15}
              />
              <circle cx={anchor.x} cy={anchor.y} r={2.3} fill={arc.color} />
              <text
                x={textX}
                y={y - 2}
                textAnchor={textAnchor}
                fill="var(--ink)"
                fontSize="12.5"
                fontWeight="600"
              >
                {arc.slice.label.length > 14 ? `${arc.slice.label.slice(0, 13)}…` : arc.slice.label}
              </text>
              <text
                x={textX}
                y={y + 13}
                textAnchor={textAnchor}
                fill="var(--ink-3)"
                fontSize="11.5"
                className="num"
              >
                {pct} · {fmtDuration(arc.slice.duration_ms, lang)}
              </text>
            </g>
          );
        })}

        {/* Center readout */}
        <g style={{ pointerEvents: "none" }}>
          <text
            x={cx}
            y={cy - 4}
            textAnchor="middle"
            fill="var(--ink)"
            fontSize="28"
            fontWeight="650"
            style={{ fontFamily: "var(--font-display)", letterSpacing: "-0.02em" }}
            className="num"
          >
            {activeArc
              ? fmtDuration(activeArc.slice.duration_ms, lang)
              : fmtDuration(totalMs, lang)}
          </text>
          <text
            x={cx}
            y={cy + 18}
            textAnchor="middle"
            fill={activeArc ? activeArc.color : "var(--ink-3)"}
            fontSize="12.5"
            fontWeight={activeArc ? "600" : "500"}
          >
            {activeArc
              ? `${activeArc.slice.label} · ${Math.round(activeArc.slice.share * 100)}%`
              : dict.activity.screenTimeToday}
          </text>
        </g>
      </svg>
    </div>
  );
}
