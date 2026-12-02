import React, { useEffect, useMemo, useState } from "react";
import {
  ArrowDownRight,
  ArrowUpRight,
  Check,
  ChevronDown,
  ChevronLeft,
  ChevronRight,
  ChevronUp,
  Laptop,
  Monitor,
  Smartphone,
} from "lucide-react";
import {
  fetchDayStats,
  fetchMonthStats,
  fetchWeekStats,
  fetchYearStats,
} from "../api/client";
import { AppIcon, CategoryBadge } from "../components/AppIcons";
import { DonutChart } from "../components/charts/DonutChart";
import { MonthCalendar } from "../components/charts/MonthCalendar";
import { WeekBarChart } from "../components/charts/WeekBarChart";
import { YearHeatmap } from "../components/charts/YearHeatmap";
import { fmtDuration, getDict } from "../i18n/translations";
import type {
  ActivityPeriod,
  AppOverride,
  Category,
  ConnectionMode,
  DayStats,
  Device,
  GroupBy,
  Language,
  MonthStats,
  Platform,
  ResolvedTheme,
  WeekBarMode,
  WeekStats,
  YearStats,
} from "../types/sqrn";

interface ActivityPageProps {
  mode: ConnectionMode;
  lang: Language;
  theme: ResolvedTheme;
  devices: Device[];
  categories: Category[];
  overrides: AppOverride[];
  dayGroupBy: GroupBy;
  weekMode: WeekBarMode;
  onChangeDayGroupBy: (g: GroupBy) => void;
  onChangeWeekMode: (m: WeekBarMode) => void;
}

function todayLocalIso(): string {
  const now = new Date();
  const y = now.getFullYear();
  const m = String(now.getMonth() + 1).padStart(2, "0");
  const d = String(now.getDate()).padStart(2, "0");
  return `${y}-${m}-${d}`;
}

function addDaysIso(iso: string, delta: number): string {
  const dt = new Date(`${iso}T00:00:00Z`);
  dt.setUTCDate(dt.getUTCDate() + delta);
  return dt.toISOString().slice(0, 10);
}

function mondayOfIso(iso: string): string {
  const dt = new Date(`${iso}T00:00:00Z`);
  const dow = (dt.getUTCDay() + 6) % 7; // Mon = 0
  dt.setUTCDate(dt.getUTCDate() - dow);
  return dt.toISOString().slice(0, 10);
}

function PlatformIcon({ platform, size = 14 }: { platform: Platform; size?: number }) {
  if (platform === "android" || platform === "ios") return <Smartphone size={size} />;
  if (platform === "macos") return <Laptop size={size} />;
  return <Monitor size={size} />;
}

export function ActivityPage({
  mode,
  lang,
  theme,
  devices,
  categories,
  overrides,
  dayGroupBy,
  weekMode,
  onChangeDayGroupBy,
  onChangeWeekMode,
}: ActivityPageProps) {
  const dict = getDict(lang);
  const isLight = theme === "light";
  const todayIso = useMemo(() => todayLocalIso(), []);

  const [period, setPeriod] = useState<ActivityPeriod>("day");
  const [selectedDate, setSelectedDate] = useState<string>(todayIso);
  const [appsExpanded, setAppsExpanded] = useState<boolean>(false);
  const [expandedCatIds, setExpandedCatIds] = useState<string[]>([]);
  const [selectedDevices, setSelectedDevices] = useState<string[]>(() =>
    devices.filter((d) => d.visible_in_stats).map((d) => d.device_id)
  );

  const catMap = useMemo(() => new Map(categories.map((c) => [c.category_id, c])), [categories]);

  const toggleCatExpand = (catId: string) => {
    setExpandedCatIds((prev) =>
      prev.includes(catId) ? prev.filter((x) => x !== catId) : [...prev, catId]
    );
  };

  // Sync device filter when Settings changes visible_in_stats
  useEffect(() => {
    const visibleIds = devices.filter((d) => d.visible_in_stats).map((d) => d.device_id);
    setSelectedDevices((prev) => {
      const valid = prev.filter((id) => devices.some((d) => d.device_id === id));
      return valid.length ? valid : visibleIds;
    });
  }, [devices]);

  const [dayStats, setDayStats] = useState<DayStats | null>(null);
  const [weekStats, setWeekStats] = useState<WeekStats | null>(null);
  const [monthStats, setMonthStats] = useState<MonthStats | null>(null);
  const [yearStats, setYearStats] = useState<YearStats | null>(null);
  const [refreshTick, setRefreshTick] = useState(0);

  // Real-time auto-refresh every 5s while visible + instant refresh on window focus
  useEffect(() => {
    if (mode !== "live") return;
    const bump = () => {
      if (document.visibilityState === "visible") {
        setRefreshTick((t) => t + 1);
      }
    };
    const id = setInterval(bump, 5_000);
    window.addEventListener("focus", bump);
    document.addEventListener("visibilitychange", bump);
    return () => {
      clearInterval(id);
      window.removeEventListener("focus", bump);
      document.removeEventListener("visibilitychange", bump);
    };
  }, [mode]);

  const selectedYear = Number(selectedDate.slice(0, 4));
  const selectedMonth = Number(selectedDate.slice(5, 7));
  const weekStart = useMemo(() => mondayOfIso(selectedDate), [selectedDate]);

  useEffect(() => {
    let cancelled = false;
    if (period === "day") {
      fetchDayStats(mode, selectedDate, selectedDevices, dayGroupBy, categories, overrides, isLight).then((res) => {
        if (!cancelled) setDayStats(res);
      });
    } else if (period === "week") {
      fetchWeekStats(mode, weekStart, selectedDevices, categories, isLight).then((res) => {
        if (!cancelled) setWeekStats(res);
      });
    } else if (period === "month") {
      fetchMonthStats(mode, selectedYear, selectedMonth, selectedDevices, categories, isLight).then((res) => {
        if (!cancelled) setMonthStats(res);
      });
    } else {
      fetchYearStats(mode, selectedYear, selectedDevices, categories, isLight).then((res) => {
        if (!cancelled) setYearStats(res);
      });
    }
    return () => {
      cancelled = true;
    };
  }, [mode, period, selectedDate, weekStart, selectedYear, selectedMonth, selectedDevices, dayGroupBy, categories, overrides, isLight, refreshTick]);

  const toggleDevice = (id: string) => {
    setSelectedDevices((prev) =>
      prev.includes(id) ? prev.filter((x) => x !== id) : [...prev, id]
    );
  };

  const stepPeriod = (dir: -1 | 1) => {
    if (period === "day") {
      setSelectedDate((d) => addDaysIso(d, dir));
    } else if (period === "week") {
      setSelectedDate((d) => addDaysIso(d, dir * 7));
    } else if (period === "month") {
      const dt = new Date(Date.UTC(selectedYear, selectedMonth - 1 + dir, 1));
      setSelectedDate(dt.toISOString().slice(0, 10));
    } else {
      const dt = new Date(Date.UTC(selectedYear + dir, 0, 1));
      setSelectedDate(dt.toISOString().slice(0, 10));
    }
  };

  const periodLabel = useMemo(() => {
    if (period === "day") {
      const mIdx = selectedMonth - 1;
      const dom = Number(selectedDate.slice(8, 10));
      const base = `${dom} ${dict.months[mIdx]}`;
      return selectedDate === todayIso ? `${dict.activity.today} · ${base}` : `${base} ${selectedYear}`;
    }
    if (period === "week") {
      const endIso = addDaysIso(weekStart, 6);
      const sM = dict.months[Number(weekStart.slice(5, 7)) - 1];
      const eM = dict.months[Number(endIso.slice(5, 7)) - 1];
      return `${Number(weekStart.slice(8))} ${sM} – ${Number(endIso.slice(8))} ${eM}`;
    }
    if (period === "month") {
      return `${dict.monthsFull[selectedMonth - 1]} ${selectedYear}`;
    }
    return String(selectedYear);
  }, [period, selectedDate, selectedMonth, selectedYear, weekStart, todayIso, dict]);

  const totalDeviceTimeMs = useMemo(() => {
    if (!dayStats) return 0;
    return Object.values(dayStats.device_time_ms).reduce((a, b) => a + b, 0);
  }, [dayStats]);

  const dayCategoryGroups = useMemo(() => {
    if (!dayStats) return [];
    const grouped = new Map<
      string,
      {
        categoryId: string;
        name: string;
        iconKey: string;
        color: string;
        durationMs: number;
        apps: typeof dayStats.apps;
      }
    >();

    for (const app of dayStats.apps) {
      const cat = catMap.get(app.category_id);
      const color = isLight
        ? cat?.color_light || app.color_light || app.color
        : cat?.color_dark || app.color_dark || app.color;
      const existing = grouped.get(app.category_id);
      if (existing) {
        existing.durationMs += app.duration_ms;
        existing.apps.push(app);
      } else {
        grouped.set(app.category_id, {
          categoryId: app.category_id,
          name: cat?.name || app.category_name,
          iconKey: cat?.icon_key || "cat_none",
          color,
          durationMs: app.duration_ms,
          apps: [app],
        });
      }
    }

    if (dayGroupBy === "category") {
      for (const slice of dayStats.donut_slices) {
        if (!grouped.has(slice.id) && slice.duration_ms > 0) {
          const cat = catMap.get(slice.id);
          grouped.set(slice.id, {
            categoryId: slice.id,
            name: cat?.name || slice.label,
            iconKey: cat?.icon_key || slice.icon_key || "cat_none",
            color: isLight
              ? cat?.color_light || slice.color_light || slice.color
              : cat?.color_dark || slice.color_dark || slice.color,
            durationMs: slice.duration_ms,
            apps: [],
          });
        }
      }
    }

    const totalMs = Math.max(
      1,
      Array.from(grouped.values()).reduce((sum, g) => sum + g.durationMs, 0)
    );

    return Array.from(grouped.values())
      .map((g) => ({
        ...g,
        share: g.durationMs / totalMs,
        apps: [...g.apps].sort((a, b) => b.duration_ms - a.duration_ms),
      }))
      .sort((a, b) => b.durationMs - a.durationMs);
  }, [dayStats, catMap, isLight, dayGroupBy]);

  const peakWeekDay = useMemo(() => {
    if (!weekStats?.days.length) return null;
    return weekStats.days.reduce((best, d) => (d.unique_active_ms > best.unique_active_ms ? d : best), weekStats.days[0]);
  }, [weekStats]);

  const lightWeekDay = useMemo(() => {
    if (!weekStats?.days.length) return null;
    const active = weekStats.days.filter((d) => d.unique_active_ms > 0);
    if (!active.length) return null;
    return active.reduce((best, d) => (d.unique_active_ms < best.unique_active_ms ? d : best), active[0]);
  }, [weekStats]);

  return (
    <main className="page">
      {/* Unified Activity Toolbar */}
      <div className="toolbar">
        <div className="seg" role="group" aria-label="Period">
          {(["day", "week", "month", "year"] as ActivityPeriod[]).map((p) => (
            <button
              key={p}
              type="button"
              aria-pressed={period === p}
              onClick={() => setPeriod(p)}
            >
              {dict.periods[p]}
            </button>
          ))}
        </div>

        <div className="stepper">
          <button type="button" className="icon-btn" onClick={() => stepPeriod(-1)} aria-label="Previous">
            <ChevronLeft size={16} />
          </button>
          <span className="label num">{periodLabel}</span>
          <button
            type="button"
            className="icon-btn"
            onClick={() => stepPeriod(1)}
            disabled={period === "day" && selectedDate >= todayIso}
            aria-label="Next"
          >
            <ChevronRight size={16} />
          </button>
        </div>

        <div className="devices" role="group" aria-label="Devices">
          {devices.map((dev) => {
            const active = selectedDevices.includes(dev.device_id);
            return (
              <button
                key={dev.device_id}
                type="button"
                className="chip"
                aria-pressed={active}
                onClick={() => toggleDevice(dev.device_id)}
              >
                <span className="tick" aria-hidden="true">
                  {active && <Check size={10} strokeWidth={3} />}
                </span>
                <PlatformIcon platform={dev.platform} size={14} />
                <span>{dev.name}</span>
              </button>
            );
          })}
        </div>
      </div>

      {/* DAY VIEW */}
      {period === "day" && dayStats && (
        <div className="day-grid">
          <section className="panel day-left">
            <div className="panel-h">
              <h2>{dict.activity.screenTime}</h2>
              <div className="mini-seg" role="group">
                <button
                  type="button"
                  aria-pressed={dayGroupBy === "category"}
                  onClick={() => onChangeDayGroupBy("category")}
                >
                  {dict.activity.categories}
                </button>
                <button
                  type="button"
                  aria-pressed={dayGroupBy === "app"}
                  onClick={() => onChangeDayGroupBy("app")}
                >
                  {dict.activity.apps}
                </button>
              </div>
            </div>

            <DonutChart
              slices={dayStats.donut_slices}
              totalMs={dayStats.unique_active_ms}
              lang={lang}
              theme={theme}
            />

            <div className="facts">
              <div className="fact">
                <b>{fmtDuration(totalDeviceTimeMs || dayStats.unique_active_ms, lang)}</b>
                <span>{dict.activity.deviceTimeAll}</span>
              </div>
              <div className="fact">
                <b>{fmtDuration(dayStats.overlap_ms, lang)}</b>
                <span>{dict.activity.overlapLabel}</span>
              </div>
              {dayStats.delta_vs_14d_ms !== null && (
                <div className="fact">
                  <b className={dayStats.delta_vs_14d_ms > 0 ? "up" : "down"}>
                    {dayStats.delta_vs_14d_ms > 0 ? <ArrowUpRight size={15} /> : <ArrowDownRight size={15} />}
                    {dayStats.delta_vs_14d_ms > 0 ? "+" : "−"}
                    {fmtDuration(Math.abs(dayStats.delta_vs_14d_ms), lang)}
                  </b>
                  <span>
                    {dayStats.delta_vs_14d_ms > 0 ? dict.activity.aboveAvg : dict.activity.belowAvg}
                  </span>
                </div>
              )}
            </div>
          </section>

          <section className="panel">
            {dayGroupBy === "category" ? (
              <>
                <div className="panel-h" style={{ paddingBottom: 6 }}>
                  <h2>{dict.activity.categories}</h2>
                  <div style={{ display: "flex", alignItems: "center", gap: 8 }}>
                    <span className="aside num">
                      {dayCategoryGroups.length} {dict.activity.categoriesCount}
                    </span>
                    {dayCategoryGroups.length > 8 && (
                      <button
                        type="button"
                        className="btn ghost"
                        style={{ height: 26, padding: "0 8px", fontSize: 12 }}
                        onClick={() => setAppsExpanded((v) => !v)}
                      >
                        <span>
                          {appsExpanded
                            ? dict.activity.showLess
                            : `${dict.activity.showAllApps} (${dayCategoryGroups.length})`}
                        </span>
                        {appsExpanded ? <ChevronUp size={14} /> : <ChevronDown size={14} />}
                      </button>
                    )}
                  </div>
                </div>
                {dayCategoryGroups.length === 0 ? (
                  <p className="faint" style={{ padding: "24px 22px" }}>
                    {dict.activity.noData}
                  </p>
                ) : (
                  <>
                    <ul className="apps cat-groups">
                      {(appsExpanded ? dayCategoryGroups : dayCategoryGroups.slice(0, 8)).map((grp) => {
                        const maxMs = Math.max(1, dayCategoryGroups[0]?.durationMs ?? 1);
                        const barPct = Math.max(4, Math.round((grp.durationMs / maxMs) * 100));
                        const sharePct = Math.round(grp.share * 100);
                        const isOpen = expandedCatIds.includes(grp.categoryId);
                        const canExpand = grp.apps.length > 0;
                        return (
                          <li key={grp.categoryId} className={`cat-group-li ${isOpen ? "open" : ""}`}>
                            <button
                              type="button"
                              className="cat-row-btn"
                              onClick={() => canExpand && toggleCatExpand(grp.categoryId)}
                              aria-expanded={isOpen}
                            >
                              <CategoryBadge iconKey={grp.iconKey} color={grp.color} size={34} />
                              <div className="app-main">
                                <div className="app-top">
                                  <span className="app-name">{grp.name}</span>
                                  <span className="cat-meta-pill num">
                                    {grp.apps.length} {dict.activity.appsCount} · {sharePct}%
                                  </span>
                                  {canExpand && (
                                    <span className="cat-chev" aria-hidden="true">
                                      {isOpen ? <ChevronUp size={14} /> : <ChevronDown size={14} />}
                                    </span>
                                  )}
                                </div>
                                <div className="bar">
                                  <i
                                    style={{ width: `${barPct}%`, "--bc": grp.color } as React.CSSProperties}
                                  />
                                </div>
                              </div>
                              <span className="app-time">{fmtDuration(grp.durationMs, lang)}</span>
                            </button>

                            {isOpen && grp.apps.length > 0 && (
                              <ul className="cat-subapps">
                                {grp.apps.map((app) => {
                                  const appMax = Math.max(1, grp.apps[0]?.duration_ms ?? 1);
                                  const appBarPct = Math.max(5, Math.round((app.duration_ms / appMax) * 100));
                                  const appColor = isLight
                                    ? app.color_light || app.color
                                    : app.color_dark || app.color;
                                  return (
                                    <li key={app.app_id} className="cat-subapp-row">
                                      <AppIcon
                                        appId={app.app_id}
                                        name={app.app_name}
                                        size={24}
                                        useNative={mode === "live"}
                                      />
                                      <div className="app-main">
                                        <div className="app-top">
                                          <span className="app-name" style={{ fontSize: 13 }}>
                                            {app.app_name}
                                          </span>
                                          <span className="app-dev" aria-hidden="true">
                                            {app.platforms.map((pl, idx) => (
                                              <PlatformIcon key={`${pl}-${idx}`} platform={pl} size={11} />
                                            ))}
                                          </span>
                                        </div>
                                        <div className="bar" style={{ height: 4 }}>
                                          <i
                                            style={{ width: `${appBarPct}%`, "--bc": appColor } as React.CSSProperties}
                                          />
                                        </div>
                                      </div>
                                      <span className="app-time" style={{ fontSize: 12.5 }}>
                                        {fmtDuration(app.duration_ms, lang)}
                                      </span>
                                    </li>
                                  );
                                })}
                              </ul>
                            )}
                          </li>
                        );
                      })}
                    </ul>
                    {dayCategoryGroups.length > 8 && (
                      <div style={{ padding: "0 18px 14px", display: "flex", justifyContent: "center" }}>
                        <button
                          type="button"
                          className="btn ghost"
                          style={{ height: 30, fontSize: 12.5, width: "100%", justifyContent: "center" }}
                          onClick={() => setAppsExpanded((v) => !v)}
                        >
                          {appsExpanded ? (
                            <>
                              <ChevronUp size={14} />
                              <span>{dict.activity.showLess}</span>
                            </>
                          ) : (
                            <>
                              <ChevronDown size={14} />
                              <span>
                                {dict.activity.showAllApps} {dayCategoryGroups.length} {dict.activity.categoriesCount}
                              </span>
                            </>
                          )}
                        </button>
                      </div>
                    )}
                  </>
                )}
              </>
            ) : (
              <>
                <div className="panel-h" style={{ paddingBottom: 6 }}>
                  <h2>{dict.activity.apps}</h2>
                  <div style={{ display: "flex", alignItems: "center", gap: 8 }}>
                    <span className="aside num">
                      {dayStats.apps.length} {dict.activity.appsCount}
                    </span>
                    {dayStats.apps.length > 8 && (
                      <button
                        type="button"
                        className="btn ghost"
                        style={{ height: 26, padding: "0 8px", fontSize: 12 }}
                        onClick={() => setAppsExpanded((v) => !v)}
                      >
                        <span>
                          {appsExpanded
                            ? dict.activity.showLess
                            : `${dict.activity.showAllApps} (${dayStats.apps.length})`}
                        </span>
                        {appsExpanded ? <ChevronUp size={14} /> : <ChevronDown size={14} />}
                      </button>
                    )}
                  </div>
                </div>
                {dayStats.apps.length === 0 ? (
                  <p className="faint" style={{ padding: "24px 22px" }}>
                    {dict.activity.noData}
                  </p>
                ) : (
                  <>
                    <ul className="apps">
                      {(appsExpanded ? dayStats.apps : dayStats.apps.slice(0, 8)).map((app) => {
                        const maxMs = Math.max(1, dayStats.apps[0]?.duration_ms ?? 1);
                        const pct = Math.max(4, Math.round((app.duration_ms / maxMs) * 100));
                        const barColor = isLight ? app.color_light || app.color : app.color_dark || app.color;
                        return (
                          <li key={app.app_id}>
                            <AppIcon
                              appId={app.app_id}
                              name={app.app_name}
                              size={34}
                              useNative={mode === "live"}
                            />
                            <div className="app-main">
                              <div className="app-top">
                                <span className="app-name">{app.app_name}</span>
                                <span className="app-dev" aria-hidden="true">
                                  {app.platforms.map((pl, idx) => (
                                    <PlatformIcon key={`${pl}-${idx}`} platform={pl} size={12} />
                                  ))}
                                </span>
                                <span className="app-cat">
                                  <i style={{ background: barColor }} />
                                  {app.category_name}
                                </span>
                              </div>
                              <div className="bar">
                                <i style={{ width: `${pct}%`, "--bc": barColor } as React.CSSProperties} />
                              </div>
                            </div>
                            <span className="app-time">{fmtDuration(app.duration_ms, lang)}</span>
                          </li>
                        );
                      })}
                    </ul>
                    {dayStats.apps.length > 8 && (
                      <div style={{ padding: "0 18px 14px", display: "flex", justifyContent: "center" }}>
                        <button
                          type="button"
                          className="btn ghost"
                          style={{ height: 30, fontSize: 12.5, width: "100%", justifyContent: "center" }}
                          onClick={() => setAppsExpanded((v) => !v)}
                        >
                          {appsExpanded ? (
                            <>
                              <ChevronUp size={14} />
                              <span>{dict.activity.showLess}</span>
                            </>
                          ) : (
                            <>
                              <ChevronDown size={14} />
                              <span>
                                {dict.activity.showAllApps} {dayStats.apps.length} {dict.activity.appsCount}
                              </span>
                            </>
                          )}
                        </button>
                      </div>
                    )}
                  </>
                )}
              </>
            )}
          </section>
        </div>
      )}

      {/* WEEK VIEW */}
      {period === "week" && weekStats && (
        <div className="wk-grid">
          <section className="panel wk-chart">
            <div className="panel-h">
              <h2>{dict.activity.dailyScreenTime}</h2>
              <div className="mini-seg" role="group">
                <button
                  type="button"
                  aria-pressed={weekMode === "stacked"}
                  onClick={() => onChangeWeekMode("stacked")}
                >
                  {dict.activity.byCategory}
                </button>
                <button
                  type="button"
                  aria-pressed={weekMode === "total"}
                  onClick={() => onChangeWeekMode("total")}
                >
                  {dict.activity.totalOnly}
                </button>
              </div>
            </div>
            <WeekBarChart
              days={weekStats.days}
              dailyAvgMs={weekStats.daily_avg_ms}
              mode={weekMode}
              lang={lang}
              theme={theme}
              onSelectDate={(d) => {
                setSelectedDate(d);
                setPeriod("day");
              }}
            />
          </section>

          <aside className="panel side-summary">
            <div className="side-total">
              <div className="big num">{fmtDuration(weekStats.total_unique_active_ms, lang)}</div>
              <div className="sub">
                <span className="num">
                  {fmtDuration(weekStats.daily_avg_ms, lang)} {dict.activity.perDay}
                </span>
                {weekStats.delta_vs_prev_week_pct !== null && (
                  <span
                    className="num"
                    style={{
                      color: weekStats.delta_vs_prev_week_pct <= 0 ? "var(--ok)" : "var(--warn)",
                    }}
                  >
                    {weekStats.delta_vs_prev_week_pct > 0 ? "+" : ""}
                    {weekStats.delta_vs_prev_week_pct}% {dict.activity.vsLastWeek}
                  </span>
                )}
              </div>
            </div>

            <div className="side-extremes">
              <div>
                <span>{dict.activity.peakDay}</span>
                <b>
                  {peakWeekDay
                    ? `${dict.weekdays[(peakWeekDay.weekday - 1) % 7]} · ${fmtDuration(peakWeekDay.unique_active_ms, lang)}`
                    : "—"}
                </b>
              </div>
              <div>
                <span>{dict.activity.lightestDay}</span>
                <b>
                  {lightWeekDay
                    ? `${dict.weekdays[(lightWeekDay.weekday - 1) % 7]} · ${fmtDuration(lightWeekDay.unique_active_ms, lang)}`
                    : "—"}
                </b>
              </div>
            </div>

            <h3>{dict.activity.categories}</h3>
            <ul className="legend">
              {weekStats.category_totals.slice(0, 7).map((cat) => {
                const col = isLight ? cat.color_light || cat.color : cat.color_dark || cat.color;
                return (
                  <li key={cat.id}>
                    <i className="sw" style={{ background: col }} />
                    <span>{cat.label}</span>
                    <span className="pct num">{Math.round(cat.share * 100)}%</span>
                    <span className="t">{fmtDuration(cat.duration_ms, lang)}</span>
                  </li>
                );
              })}
            </ul>
          </aside>
        </div>
      )}

      {/* MONTH VIEW */}
      {period === "month" && monthStats && (
        <div className="wk-grid">
          <section className="panel">
            <MonthCalendar
              days={monthStats.days}
              todayIso={todayIso}
              lang={lang}
              theme={theme}
              onSelectDate={(d) => {
                setSelectedDate(d);
                setPeriod("day");
              }}
            />
          </section>

          <aside className="panel side-summary">
            <div className="side-total">
              <div className="big num">{fmtDuration(monthStats.total_unique_active_ms, lang)}</div>
              <div className="sub">
                <span className="num">
                  {fmtDuration(monthStats.daily_avg_ms, lang)} {dict.activity.perDay}
                </span>
                <span className="faint num">{monthStats.active_days} d</span>
              </div>
            </div>

            <div className="side-extremes">
              <div>
                <span>{dict.activity.heaviestDay}</span>
                <b>
                  {monthStats.heaviest_day
                    ? `${monthStats.heaviest_day.day_of_month} ${dict.months[monthStats.month - 1]} · ${fmtDuration(monthStats.heaviest_day.unique_active_ms, lang)}`
                    : "—"}
                </b>
              </div>
              <div>
                <span>{dict.activity.lightestDay}</span>
                <b>
                  {monthStats.lightest_active_day
                    ? `${monthStats.lightest_active_day.day_of_month} ${dict.months[monthStats.month - 1]} · ${fmtDuration(monthStats.lightest_active_day.unique_active_ms, lang)}`
                    : "—"}
                </b>
              </div>
            </div>

            <h3>{dict.activity.categories}</h3>
            <ul className="legend">
              {monthStats.category_totals.slice(0, 7).map((cat) => {
                const col = isLight ? cat.color_light || cat.color : cat.color_dark || cat.color;
                return (
                  <li key={cat.id}>
                    <i className="sw" style={{ background: col }} />
                    <span>{cat.label}</span>
                    <span className="pct num">{Math.round(cat.share * 100)}%</span>
                    <span className="t">{fmtDuration(cat.duration_ms, lang)}</span>
                  </li>
                );
              })}
            </ul>
          </aside>
        </div>
      )}

      {/* YEAR VIEW */}
      {period === "year" && yearStats && (
        <YearHeatmap
          stats={yearStats}
          lang={lang}
          theme={theme}
          onSelectDate={(d) => {
            setSelectedDate(d);
            setPeriod("day");
          }}
          onSelectMonth={(y, m) => {
            setSelectedDate(`${y}-${String(m).padStart(2, "0")}-01`);
            setPeriod("month");
          }}
        />
      )}
    </main>
  );
}
