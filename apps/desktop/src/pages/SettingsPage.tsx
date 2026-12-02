import React, { useEffect, useMemo, useState } from "react";
import QRCode from "qrcode";
import {
  Check,
  Copy,
  Eye,
  EyeOff,
  Laptop,
  Monitor,
  Palette,
  Plus,
  QrCode,
  RefreshCw,
  Shield,
  Sliders,
  Smartphone,
  Terminal,
  Trash2,
  X,
} from "lucide-react";
import { MODERN_PALETTE_DARK, triggerSyncNow } from "../api/client";
import { AppIcon, CATEGORY_ICON_KEYS, CategoryBadge } from "../components/AppIcons";
import { getDict } from "../i18n/translations";
import type {
  AppOverride,
  Category,
  ConnectionMode,
  DaemonStatus,
  Device,
  Language,
  Platform,
  PrivacyAction,
  PrivacyRule,
  ResolvedTheme,
  SettingsTab,
  ThemePreference,
  UiPreferences,
} from "../types/sqrn";

interface SettingsPageProps {
  mode: ConnectionMode;
  lang: Language;
  theme: ResolvedTheme;
  status: DaemonStatus;
  devices: Device[];
  categories: Category[];
  overrides: AppOverride[];
  preferences: UiPreferences;
  privacyRules: PrivacyRule[];
  onUpdatePreferences: (patch: Partial<UiPreferences>) => void;
  onToggleDeviceVisibility: (deviceId: string, visible: boolean) => void;
  onUpdateCategory: (cat: Category) => void;
  onAddCategory: (cat: Category) => Promise<Category>;
  onDeleteCategory: (categoryId: string) => void;
  onUpdateOverride: (ov: AppOverride) => void;
  onToggleTrackingPaused: (paused: boolean) => void;
  onUpdatePrivacyRule: (rule: PrivacyRule) => void;
  onAddPrivacyRule: (rule: PrivacyRule) => void;
  onDeletePrivacyRule: (ruleId: string) => void;
  onRefreshLive: () => void;
}

function PlatformIcon({ platform, size = 16 }: { platform: Platform; size?: number }) {
  if (platform === "android" || platform === "ios") return <Smartphone size={size} />;
  if (platform === "macos") return <Laptop size={size} />;
  return <Monitor size={size} />;
}

const MCP_SNIPPET = `{
  "mcpServers": {
    "sqrn": {
      "command": "sqrn-mcp",
      "args": ["--db", "%LOCALAPPDATA%\\\\SQRN\\\\sqrn.db"]
    }
  }
}`;

const MCP_TOOLS = [
  "get_daily_summary",
  "get_weekly_stats",
  "get_monthly_stats",
  "get_year_heatmap",
  "get_behaviour_profile",
  "get_focus_rules",
];

export function SettingsPage({
  mode,
  lang,
  theme,
  status,
  devices,
  categories,
  overrides,
  preferences,
  privacyRules,
  onUpdatePreferences,
  onToggleDeviceVisibility,
  onUpdateCategory,
  onAddCategory,
  onDeleteCategory,
  onUpdateOverride,
  onToggleTrackingPaused,
  onUpdatePrivacyRule,
  onAddPrivacyRule,
  onDeletePrivacyRule,
  onRefreshLive,
}: SettingsPageProps) {
  const dict = getDict(lang);
  const isLight = theme === "light";

  const [subTab, setSubTab] = useState<SettingsTab>("appearance");

  // Categories & Colors state
  const [selectedCatId, setSelectedCatId] = useState<string>(categories[0]?.category_id ?? "dev");
  const [addingCat, setAddingCat] = useState(false);
  const [newCatName, setNewCatName] = useState("");
  const [appSearch, setAppSearch] = useState("");
  const [appFilter, setAppFilter] = useState<"all" | "uncategorized">("all");

  // Privacy Zone Modal state
  const [pzModalOpen, setPzModalOpen] = useState(false);
  const [pzName, setPzName] = useState("");
  const [pzGlob, setPzGlob] = useState("");
  const [pzMode, setPzMode] = useState<PrivacyAction>("mask");

  // Sync & Copy feedback
  const [copiedKey, setCopiedKey] = useState<string | null>(null);
  const [syncing, setSyncing] = useState(false);
  const [syncFeedback, setSyncFeedback] = useState<string | null>(null);
  const [showSyncToken, setShowSyncToken] = useState(false);
  const [selectedHubUrl, setSelectedHubUrl] = useState<string>("");
  const [qrDataUrl, setQrDataUrl] = useState<string>("");

  const hubUrls = useMemo(() => {
    const detected = status.sync_hub_urls?.filter(Boolean) ?? [];
    if (detected.length > 0) return detected;
    return status.sync_server_url ? [status.sync_server_url] : [];
  }, [status.sync_hub_urls, status.sync_server_url]);

  const activeHubUrl = useMemo(() => {
    if (selectedHubUrl && hubUrls.includes(selectedHubUrl)) return selectedHubUrl;
    return hubUrls[0] ?? status.sync_server_url;
  }, [selectedHubUrl, hubUrls, status.sync_server_url]);

  const activeSyncToken = status.sync_hub_token || "";

  const pairingUri = useMemo(() => {
    if (!activeHubUrl) return "";
    const params = new URLSearchParams({ url: activeHubUrl });
    if (activeSyncToken) params.set("token", activeSyncToken);
    return `sqrn://sync?${params.toString()}`;
  }, [activeHubUrl, activeSyncToken]);

  useEffect(() => {
    let cancelled = false;
    if (!pairingUri) {
      setQrDataUrl("");
      return;
    }
    QRCode.toDataURL(pairingUri, {
      width: 220,
      margin: 2,
      errorCorrectionLevel: "M",
      color: { dark: "#0C0D11", light: "#FFFFFF" },
    })
      .then((url) => {
        if (!cancelled) setQrDataUrl(url);
      })
      .catch(() => {
        if (!cancelled) setQrDataUrl("");
      });
    return () => {
      cancelled = true;
    };
  }, [pairingUri]);

  const selectedCat = useMemo(
    () => categories.find((c) => c.category_id === selectedCatId) ?? categories[0],
    [categories, selectedCatId]
  );

  const catMap = useMemo(() => new Map(categories.map((c) => [c.category_id, c])), [categories]);

  const filteredOverrides = useMemo(() => {
    const q = appSearch.trim().toLowerCase();
    return overrides.filter((ov) => {
      if (appFilter === "uncategorized" && ov.category_id !== "uncategorized") return false;
      if (!q) return true;
      return (ov.display_name ?? ov.app_id).toLowerCase().includes(q) || ov.app_id.toLowerCase().includes(q);
    });
  }, [overrides, appSearch, appFilter]);

  const handleCopy = async (key: string, text: string) => {
    const value = (text ?? "").trim();
    if (!value) return;
    let ok = false;
    try {
      if (navigator.clipboard?.writeText) {
        await navigator.clipboard.writeText(value);
        ok = true;
      }
    } catch {
      ok = false;
    }
    if (!ok) {
      try {
        const ta = document.createElement("textarea");
        ta.value = value;
        ta.setAttribute("readonly", "");
        ta.style.position = "fixed";
        ta.style.opacity = "0";
        ta.style.pointerEvents = "none";
        document.body.appendChild(ta);
        ta.focus();
        ta.select();
        ok = document.execCommand("copy");
        document.body.removeChild(ta);
      } catch {
        ok = false;
      }
    }
    if (ok) {
      setCopiedKey(key);
      setTimeout(() => setCopiedKey((prev) => (prev === key ? null : prev)), 1800);
    }
  };

  const handleSyncNow = async () => {
    setSyncing(true);
    setSyncFeedback(null);
    const res = await triggerSyncNow(mode);
    setSyncing(false);
    if (res.ok) {
      setSyncFeedback(
        `${dict.settings.syncDone}${res.latency_ms ? ` · ${res.latency_ms}ms` : ""}`
      );
      onRefreshLive();
      setTimeout(() => setSyncFeedback(null), 2600);
    } else {
      setSyncFeedback(res.error || "Sync failed");
    }
  };

  const handleCreateCategory = async (e: React.FormEvent) => {
    e.preventDefault();
    const trimmed = newCatName.trim();
    if (!trimmed) return;
    const slug = trimmed.toLowerCase().replace(/[^a-z0-9]+/g, "_").replace(/^_|_$/g, "") || `cat_${Date.now()}`;
    const color = MODERN_PALETTE_DARK[categories.length % MODERN_PALETTE_DARK.length];
    const iconKey = CATEGORY_ICON_KEYS[(categories.length + 13) % CATEGORY_ICON_KEYS.length] ?? "cat_create";
    const created: Category = {
      category_id: `${slug}_${Date.now().toString().slice(-3)}`,
      name: trimmed,
      icon_key: iconKey,
      color_dark: color,
      color_light: color,
      sort_order: categories.length + 1,
      is_system: false,
      version: 1,
      deleted: false,
      updated_utc_ms: Date.now(),
    };
    const saved = await onAddCategory(created);
    setSelectedCatId(saved.category_id);
    setNewCatName("");
    setAddingCat(false);
  };

  const handleCreatePrivacyRule = (e: React.FormEvent) => {
    e.preventDefault();
    if (!pzName.trim()) return;
    onAddPrivacyRule({
      rule_id: `pr-${Date.now()}`,
      name: pzName.trim(),
      mode: pzMode,
      match_app_glob: pzGlob.trim() || "*",
      match_title_rx: null,
      schedule: null,
      mask_title_only: false,
      enabled: true,
      version: 1,
      deleted: false,
      updated_utc_ms: Date.now(),
      description:
        pzMode === "drop"
          ? "Discarded in RAM before disk or sync."
          : "Time counts toward daily total, stored as “Private Session”.",
    });
    setPzName("");
    setPzGlob("");
    setPzModalOpen(false);
  };

  const currentCatHex = selectedCat
    ? isLight
      ? selectedCat.color_light
      : selectedCat.color_dark
    : "#5E8BFF";

  const updateSelectedCatColor = (hex: string) => {
    if (!selectedCat || !/^#[0-9a-fA-F]{6}$/.test(hex)) return;
    onUpdateCategory({
      ...selectedCat,
      color_dark: isLight ? selectedCat.color_dark : hex,
      color_light: isLight ? hex : selectedCat.color_light,
      updated_utc_ms: Date.now(),
    });
  };

  return (
    <main className="page">
      <div className="page-head">
        <div className="page-head-l">
          <h1>{dict.settings.title}</h1>
          <span className="page-head-sub">{dict.settings.subtitle}</span>
        </div>
      </div>

      <div className="settings-grid">
        {/* Left sub-navigation */}
        <nav className="panel snav" aria-label={dict.settings.title}>
          <button
            type="button"
            aria-current={subTab === "appearance" ? "page" : undefined}
            onClick={() => setSubTab("appearance")}
          >
            <Sliders size={16} />
            <span>{dict.settings.tabs.appearance}</span>
          </button>
          <button
            type="button"
            aria-current={subTab === "categories" ? "page" : undefined}
            onClick={() => {
              setSubTab("categories");
              onRefreshLive();
            }}
          >
            <Palette size={16} />
            <span>{dict.settings.tabs.categories}</span>
          </button>
          <button
            type="button"
            aria-current={subTab === "privacy" ? "page" : undefined}
            onClick={() => setSubTab("privacy")}
          >
            <Shield size={16} />
            <span>{dict.settings.tabs.privacy}</span>
          </button>
          <button
            type="button"
            aria-current={subTab === "sync" ? "page" : undefined}
            onClick={() => setSubTab("sync")}
          >
            <Terminal size={16} />
            <span>{dict.settings.tabs.sync}</span>
          </button>
        </nav>

        {/* SUB-TAB 1: Appearance & Devices */}
        {subTab === "appearance" && (
          <div className="panel scontent">
            <section className="ssec">
              <div className="ssec-h">
                <h2>{dict.settings.appearanceLang}</h2>
                <div className="seg" role="group" aria-label="Language">
                  <button
                    type="button"
                    aria-pressed={preferences.language === "en"}
                    onClick={() => onUpdatePreferences({ language: "en" })}
                  >
                    English
                  </button>
                  <button
                    type="button"
                    aria-pressed={preferences.language === "ru"}
                    onClick={() => onUpdatePreferences({ language: "ru" })}
                  >
                    Русский
                  </button>
                </div>
              </div>

              <div className="themes">
                {(
                  [
                    { key: "dark", label: dict.settings.dark, cls: "dark" },
                    { key: "light", label: dict.settings.light, cls: "light" },
                    { key: "system", label: dict.settings.system, cls: "sys" },
                  ] as Array<{ key: ThemePreference; label: string; cls: string }>
                ).map((item) => (
                  <button
                    key={item.key}
                    type="button"
                    className="tcard"
                    aria-pressed={preferences.theme === item.key}
                    onClick={() => onUpdatePreferences({ theme: item.key })}
                  >
                    <div className={`tmini ${item.cls}`}>
                      <span />
                      <span />
                    </div>
                    <div className="tlabel">
                      <span>{item.label}</span>
                      {preferences.theme === item.key && <Check size={14} style={{ color: "var(--brand)" }} />}
                    </div>
                  </button>
                ))}
              </div>
            </section>

            <section className="ssec">
              <div>
                <h2>{dict.settings.devicesTitle}</h2>
                <p className="desc">{dict.settings.devicesDesc}</p>
              </div>
              <div className="dlist">
                {devices.map((dev) => (
                  <div key={dev.device_id} className="drow">
                    <div className="drow-ic">
                      <PlatformIcon platform={dev.platform} />
                    </div>
                    <div>
                      <div style={{ display: "flex", alignItems: "center", gap: 8, fontWeight: 600 }}>
                        <span>{dev.name}</span>
                        {dev.is_this_device && <span className="rule-badge">{dict.settings.thisPc}</span>}
                      </div>
                      <div className="faint" style={{ fontSize: 12 }}>
                        {dev.os_version} · v{dev.app_version}
                      </div>
                    </div>
                    <span className="muted" style={{ fontSize: 12.5 }}>
                      {dev.visible_in_stats ? dict.settings.shown : dict.settings.hidden}
                    </span>
                    <button
                      type="button"
                      role="switch"
                      className="switch"
                      aria-checked={dev.visible_in_stats}
                      aria-label={dev.name}
                      onClick={() => onToggleDeviceVisibility(dev.device_id, !dev.visible_in_stats)}
                    />
                  </div>
                ))}
              </div>
            </section>

            <section className="ssec">
              <div>
                <h2>{dict.settings.donutTitle}</h2>
                <p className="desc">{dict.settings.donutDesc}</p>
              </div>
              <div className="drow" style={{ gridTemplateColumns: "1fr auto" }}>
                <div>
                  <div style={{ fontWeight: 600 }}>{dict.settings.chartGrouping}</div>
                  <div className="faint" style={{ fontSize: 12.5 }}>{dict.settings.chartGroupingDesc}</div>
                </div>
                <div className="seg">
                  <button
                    type="button"
                    aria-pressed={preferences.widget_donut_group_by === "category"}
                    onClick={() =>
                      onUpdatePreferences({ widget_donut_group_by: "category", day_group_by: "category" })
                    }
                  >
                    {dict.settings.byCategories}
                  </button>
                  <button
                    type="button"
                    aria-pressed={preferences.widget_donut_group_by === "app"}
                    onClick={() =>
                      onUpdatePreferences({ widget_donut_group_by: "app", day_group_by: "app" })
                    }
                  >
                    {dict.settings.byApps}
                  </button>
                </div>
              </div>

              <div className="drow" style={{ gridTemplateColumns: "1fr auto" }}>
                <div>
                  <div style={{ fontWeight: 600 }}>{dict.settings.customPalette}</div>
                  <div className="faint" style={{ fontSize: 12.5 }}>{dict.settings.customPaletteDesc}</div>
                </div>
                <button type="button" className="btn" onClick={() => setSubTab("categories")}>
                  <Palette size={14} />
                  <span>{dict.settings.editColors}</span>
                </button>
              </div>

              <p className="faint" style={{ margin: 0, fontSize: 12 }}>
                {dict.settings.widgetNote}
              </p>
            </section>
          </div>
        )}

        {/* SUB-TAB 2: Categories & Colors */}
        {subTab === "categories" && (
          <div className="cat-work">
            <section className="panel cpanel">
              <div className="panel-h" style={{ paddingBottom: 10 }}>
                <h2>{dict.activity.categories}</h2>
                <button type="button" className="btn ghost" style={{ height: 28, padding: "0 8px", fontSize: 12 }} onClick={() => setAddingCat((v) => !v)}>
                  <Plus size={14} />
                  <span>{dict.settings.newCategory}</span>
                </button>
              </div>

              {addingCat && (
                <form onSubmit={handleCreateCategory} style={{ display: "flex", gap: 6, padding: "0 14px 8px" }}>
                  <input
                    className="search-in"
                    style={{ height: 30 }}
                    placeholder={dict.settings.catNamePlaceholder}
                    value={newCatName}
                    onChange={(e) => setNewCatName(e.target.value)}
                    autoFocus
                  />
                  <button type="submit" className="btn primary" style={{ height: 30, padding: "0 12px", fontSize: 12.5 }}>
                    {dict.settings.add}
                  </button>
                </form>
              )}

              <ul className="clist">
                {categories
                  .filter((c) => !c.deleted)
                  .map((cat) => {
                    const col = isLight ? cat.color_light : cat.color_dark;
                    const count = overrides.filter((o) => o.category_id === cat.category_id).length;
                    return (
                      <li
                        key={cat.category_id}
                        className={selectedCat?.category_id === cat.category_id ? "sel" : ""}
                        onClick={() => setSelectedCatId(cat.category_id)}
                      >
                        <CategoryBadge iconKey={cat.icon_key} color={col} size={24} />
                        <span style={{ fontWeight: 550, fontSize: 13.5 }}>{cat.name}</span>
                        <span className="faint num" style={{ fontSize: 12 }}>{count}</span>
                      </li>
                    );
                  })}
              </ul>

              {selectedCat && (
                <div className="cpick">
                  <div style={{ display: "flex", justifyContent: "space-between", alignItems: "center", gap: 8 }}>
                    <span style={{ fontSize: 12.5, fontWeight: 600, display: "flex", alignItems: "center", gap: 6 }}>
                      {selectedCat.name}
                      {!selectedCat.is_system && (
                        <button
                          type="button"
                          className="icon-btn del"
                          style={{ width: 24, height: 24 }}
                          title={dict.focus.deleteRule}
                          onClick={() => {
                            onDeleteCategory(selectedCat.category_id);
                            setSelectedCatId(categories[0]?.category_id ?? "dev");
                          }}
                        >
                          <Trash2 size={13} />
                        </button>
                      )}
                    </span>
                    <div className="hex-input">
                      <input
                        type="color"
                        value={currentCatHex}
                        onChange={(e) => updateSelectedCatColor(e.target.value)}
                        aria-label="Category color"
                      />
                      <input
                        type="text"
                        value={currentCatHex}
                        onChange={(e) => updateSelectedCatColor(e.target.value)}
                        maxLength={7}
                      />
                    </div>
                  </div>
                  <div className="icon-grid" role="group" aria-label="Category icons">
                    {CATEGORY_ICON_KEYS.map((ik) => (
                      <button
                        key={ik}
                        type="button"
                        className={selectedCat.icon_key === ik ? "active" : ""}
                        title={ik.replace("cat_", "")}
                        onClick={() =>
                          onUpdateCategory({
                            ...selectedCat,
                            icon_key: ik,
                            updated_utc_ms: Date.now(),
                          })
                        }
                      >
                        <CategoryBadge iconKey={ik} color={currentCatHex} size={22} />
                      </button>
                    ))}
                  </div>
                  <div className="swatches">
                    {MODERN_PALETTE_DARK.map((hex) => (
                      <button
                        key={hex}
                        type="button"
                        className={currentCatHex.toLowerCase() === hex.toLowerCase() ? "active" : ""}
                        style={{ background: hex }}
                        onClick={() => updateSelectedCatColor(hex)}
                        aria-label={hex}
                      />
                    ))}
                  </div>
                </div>
              )}
            </section>

            <section className="panel">
              <div className="panel-h" style={{ paddingBottom: 12 }}>
                <div>
                  <h2>{dict.settings.appAssignments}</h2>
                  <div className="aside">{dict.settings.appAssignmentsHint}</div>
                </div>
              </div>

              <div style={{ display: "flex", gap: 10, padding: "0 18px 12px" }}>
                <input
                  type="text"
                  className="search-in"
                  placeholder={dict.settings.filterApps}
                  value={appSearch}
                  onChange={(e) => setAppSearch(e.target.value)}
                />
                <div className="mini-seg">
                  <button type="button" aria-pressed={appFilter === "all"} onClick={() => setAppFilter("all")}>
                    {dict.settings.all}
                  </button>
                  <button type="button" aria-pressed={appFilter === "uncategorized"} onClick={() => setAppFilter("uncategorized")}>
                    {dict.settings.uncategorized}
                  </button>
                </div>
              </div>

              <ul className="arows">
                {filteredOverrides.map((ov) => {
                  const cat = catMap.get(ov.category_id);
                  const effectiveHex =
                    ov.custom_color ?? (cat ? (isLight ? cat.color_light : cat.color_dark) : "#5E8BFF");
                  return (
                    <li key={ov.app_id} className="arow">
                      <AppIcon
                        appId={ov.app_id}
                        name={ov.display_name ?? ov.app_id}
                        size={32}
                        useNative={mode === "live"}
                      />
                      <div style={{ minWidth: 0 }}>
                        <div style={{ fontWeight: 600, fontSize: 13.5, whiteSpace: "nowrap", overflow: "hidden", textOverflow: "ellipsis" }}>
                          {ov.display_name || ov.app_id}
                        </div>
                        <div className="faint" style={{ fontSize: 11.5 }}>{ov.app_id}</div>
                      </div>

                      <select
                        className="select-in"
                        value={ov.category_id}
                        onChange={(e) =>
                          onUpdateOverride({
                            ...ov,
                            category_id: e.target.value,
                            is_manual: true,
                            updated_utc_ms: Date.now(),
                          })
                        }
                      >
                        {categories
                          .filter((c) => !c.deleted)
                          .map((c) => (
                            <option key={c.category_id} value={c.category_id}>
                              {c.name}
                            </option>
                          ))}
                      </select>

                      <div style={{ display: "flex", alignItems: "center", justifyContent: "flex-end", gap: 6 }}>
                        <label
                          style={{
                            display: "inline-flex",
                            alignItems: "center",
                            gap: 6,
                            fontSize: 12,
                            color: ov.custom_color ? "var(--ink)" : "var(--ink-3)",
                            cursor: "pointer",
                          }}
                        >
                          <input
                            type="color"
                            value={effectiveHex}
                            onChange={(e) =>
                              onUpdateOverride({
                                ...ov,
                                custom_color: e.target.value,
                                is_manual: true,
                                updated_utc_ms: Date.now(),
                              })
                            }
                            style={{ width: 20, height: 20, border: 0, background: "transparent", padding: 0, cursor: "pointer" }}
                          />
                          <span>{ov.custom_color ? dict.settings.customColor : dict.settings.fromCategory}</span>
                        </label>
                        {ov.custom_color && (
                          <button
                            type="button"
                            className="icon-btn"
                            style={{ width: 22, height: 22 }}
                            title={dict.settings.resetToCat}
                            onClick={() =>
                              onUpdateOverride({
                                ...ov,
                                custom_color: null,
                                updated_utc_ms: Date.now(),
                              })
                            }
                          >
                            <X size={12} />
                          </button>
                        )}
                      </div>
                    </li>
                  );
                })}
              </ul>
            </section>
          </div>
        )}

        {/* SUB-TAB 3: Privacy Zones */}
        {subTab === "privacy" && (
          <div className="panel scontent">
            <section className="ssec">
              <div className="ssec-h">
                <div>
                  <h2>{dict.settings.privacyTitle}</h2>
                  <p className="desc">{dict.settings.privacySub}</p>
                </div>
                <button type="button" className="btn" onClick={() => setPzModalOpen(true)}>
                  <Plus size={14} />
                  <span>{dict.settings.addZone}</span>
                </button>
              </div>

              <div className="dlist">
                <div className="drow" style={{ gridTemplateColumns: "36px 1fr auto" }}>
                  <div className="drow-ic">
                    <EyeOff size={16} />
                  </div>
                  <div>
                    <div style={{ fontWeight: 600 }}>{dict.settings.pauseAll}</div>
                    <div className="faint" style={{ fontSize: 12 }}>{dict.settings.pauseAllDesc}</div>
                  </div>
                  <button
                    type="button"
                    role="switch"
                    className="switch"
                    aria-checked={status.tracking_paused}
                    onClick={() => onToggleTrackingPaused(!status.tracking_paused)}
                  />
                </div>

                <div className="drow" style={{ gridTemplateColumns: "36px 1fr auto" }}>
                  <div className="drow-ic">
                    <Shield size={16} />
                  </div>
                  <div>
                    <div style={{ fontWeight: 600 }}>{dict.settings.ignoreIncog}</div>
                    <div className="faint" style={{ fontSize: 12 }}>{dict.settings.ignoreIncogDesc}</div>
                  </div>
                  <button
                    type="button"
                    role="switch"
                    className="switch"
                    aria-checked={preferences.ignore_incognito}
                    onClick={() => onUpdatePreferences({ ignore_incognito: !preferences.ignore_incognito })}
                  />
                </div>
              </div>
            </section>

            <section className="ssec">
              <ul className="rules-list" style={{ padding: 0 }}>
                {privacyRules.map((pr) => (
                  <li key={pr.rule_id} className={`rule-row ${pr.enabled ? "" : "off"}`} style={{ gridTemplateColumns: "1fr auto auto auto" }}>
                    <div className="rule-info">
                      <div className="rule-top">
                        <span className="rule-name">{pr.name}</span>
                        {pr.match_app_glob && <span className="rule-badge num">{pr.match_app_glob}</span>}
                      </div>
                      {pr.description && <div className="rule-meta">{pr.description}</div>}
                    </div>

                    <div className="mode-pill">
                      <button
                        type="button"
                        data-mode="mask"
                        aria-pressed={pr.mode === "mask"}
                        onClick={() => onUpdatePrivacyRule({ ...pr, mode: "mask", updated_utc_ms: Date.now() })}
                      >
                        MASK
                      </button>
                      <button
                        type="button"
                        data-mode="drop"
                        aria-pressed={pr.mode === "drop"}
                        onClick={() => onUpdatePrivacyRule({ ...pr, mode: "drop", updated_utc_ms: Date.now() })}
                      >
                        <Trash2 size={11} /> DROP
                      </button>
                    </div>

                    <button
                      type="button"
                      role="switch"
                      className="switch"
                      aria-checked={pr.enabled}
                      onClick={() => onUpdatePrivacyRule({ ...pr, enabled: !pr.enabled, updated_utc_ms: Date.now() })}
                    />

                    <button
                      type="button"
                      className="icon-btn del"
                      title={dict.focus.deleteRule}
                      aria-label={dict.focus.deleteRule}
                      onClick={() => onDeletePrivacyRule(pr.rule_id)}
                    >
                      <Trash2 size={15} />
                    </button>
                  </li>
                ))}
              </ul>
              <p className="faint" style={{ margin: 0, fontSize: 12 }}>
                {dict.settings.privacyFoot}
              </p>
            </section>
          </div>
        )}

        {/* SUB-TAB 4: Sync & Local API */}
        {subTab === "sync" && (
          <div className="panel scontent">
            <section className="ssec">
              <div className="ssec-h">
                <h2>
                  {dict.settings.deltaSync}
                  <span className={status.sync_connected || status.sync_hub_running ? "tag-ok" : "rule-badge"}>
                    {(status.sync_connected || status.sync_hub_running) && <i className="dot" />}
                    {status.sync_hub_running
                      ? dict.settings.hubActive
                      : status.sync_connected
                      ? dict.settings.connected
                      : dict.settings.offline}
                  </span>
                </h2>
                <div style={{ display: "flex", alignItems: "center", gap: 10 }}>
                  {syncFeedback && (
                    <span className="faint num" style={{ fontSize: 12 }}>
                      {syncFeedback}
                    </span>
                  )}
                  <button
                    type="button"
                    className="btn"
                    disabled={syncing}
                    onClick={handleSyncNow}
                  >
                    <RefreshCw size={14} className={syncing ? "spin" : ""} />
                    <span>{dict.settings.syncNow}</span>
                  </button>
                </div>
              </div>

              {/* QR Pairing Card for Android */}
              <div className="qr-pair-card">
                <div className="qr-box">
                  {qrDataUrl ? (
                    <img src={qrDataUrl} alt="SQRN Sync QR" width={156} height={156} />
                  ) : (
                    <div className="qr-placeholder">
                      <QrCode size={42} />
                    </div>
                  )}
                </div>
                <div className="qr-info">
                  <div style={{ display: "flex", alignItems: "center", gap: 8 }}>
                    <QrCode size={15} />
                    <strong style={{ fontSize: 14 }}>{dict.settings.pairPhoneTitle}</strong>
                  </div>
                  <p className="desc" style={{ lineHeight: 1.45 }}>
                    {dict.settings.pairPhoneDesc}
                  </p>

                  {hubUrls.length > 1 && (
                    <div className="ip-chips" role="group" aria-label="Network interfaces">
                      {hubUrls.map((u) => {
                        const isTs = u.includes("://100.");
                        const label = isTs
                          ? `Tailscale · ${u.replace(/^https?:\/\//, "")}`
                          : `Wi-Fi / LAN · ${u.replace(/^https?:\/\//, "")}`;
                        return (
                          <button
                            key={u}
                            type="button"
                            className="ip-chip"
                            aria-pressed={activeHubUrl === u}
                            onClick={() => setSelectedHubUrl(u)}
                          >
                            {label}
                          </button>
                        );
                      })}
                    </div>
                  )}

                  <div className="pair-row">
                    <div style={{ minWidth: 0 }}>
                      <span className="pair-lbl">{dict.settings.syncServer}</span>
                      <div className="pair-val num">{activeHubUrl}</div>
                    </div>
                    <button
                      type="button"
                      className="btn"
                      style={{ height: 30, padding: "0 11px", fontSize: 12.5 }}
                      onClick={() => handleCopy("sync_url", activeHubUrl)}
                    >
                      {copiedKey === "sync_url" ? <Check size={13} /> : <Copy size={13} />}
                      <span>{copiedKey === "sync_url" ? dict.settings.copied : dict.settings.copyUrl}</span>
                    </button>
                  </div>

                  {activeSyncToken && (
                    <div className="pair-row">
                      <div style={{ minWidth: 0 }}>
                        <span className="pair-lbl">{dict.settings.syncToken}</span>
                        <div className="pair-val num">
                          {showSyncToken
                            ? activeSyncToken
                            : `${activeSyncToken.slice(0, 12)}••••••••••••`}
                        </div>
                      </div>
                      <div style={{ display: "flex", alignItems: "center", gap: 6 }}>
                        <button
                          type="button"
                          className="icon-btn"
                          style={{ width: 30, height: 30 }}
                          onClick={() => setShowSyncToken((v) => !v)}
                          aria-label="Toggle token visibility"
                        >
                          {showSyncToken ? <EyeOff size={14} /> : <Eye size={14} />}
                        </button>
                        <button
                          type="button"
                          className="btn"
                          style={{ height: 30, padding: "0 11px", fontSize: 12.5 }}
                          onClick={() => handleCopy("sync_token", activeSyncToken)}
                        >
                          {copiedKey === "sync_token" ? <Check size={13} /> : <Copy size={13} />}
                          <span>
                            {copiedKey === "sync_token" ? dict.settings.copied : dict.settings.copyToken}
                          </span>
                        </button>
                      </div>
                    </div>
                  )}

                  <p className="faint" style={{ margin: 0, fontSize: 11.5 }}>
                    {dict.settings.firewallHint}
                  </p>
                </div>
              </div>

              <div className="kvgrid">
                <div className="kv">
                  <span>{dict.settings.syncServer}</span>
                  <b className="num">{activeHubUrl}</b>
                </div>
                <div className="kv">
                  <span>{dict.settings.clockSkew}</span>
                  <b className="num">
                    {status.clock_offset_ms}ms ±{status.clock_uncert_ms}ms · {dict.settings.verified}
                  </b>
                </div>
                <div className="kv">
                  <span>{dict.settings.outboxQueue}</span>
                  <b className="num">
                    {status.outbox_pending === 0
                      ? dict.settings.upToDate
                      : `${status.outbox_pending} ${dict.settings.pending}`}
                  </b>
                </div>
              </div>
            </section>

            <section className="ssec">
              <div className="ssec-h">
                <h2>
                  {dict.settings.personalApi}
                  <span className="rule-badge">{dict.settings.offlineReady}</span>
                </h2>
              </div>
              <div className="drow" style={{ gridTemplateColumns: "1fr auto" }}>
                <div>
                  <div style={{ fontWeight: 600 }} className="num">
                    {status.local_api_url}
                  </div>
                  <div className="faint" style={{ fontSize: 12.5 }}>{dict.settings.loopbackDesc}</div>
                </div>
                <button
                  type="button"
                  className="btn"
                  disabled={!status.local_api_token}
                  onClick={() => handleCopy("token", status.local_api_token)}
                >
                  {copiedKey === "token" ? <Check size={14} /> : <Copy size={14} />}
                  <span>{copiedKey === "token" ? dict.settings.copied : dict.settings.copyToken}</span>
                </button>
              </div>
            </section>

            <section className="ssec">
              <div className="ssec-h">
                <h2>
                  {dict.settings.mcpTitle}
                  <span className="tag-ok">{dict.settings.mcpReady}</span>
                </h2>
                <button type="button" className="btn" onClick={() => handleCopy("mcp", MCP_SNIPPET)}>
                  {copiedKey === "mcp" ? <Check size={14} /> : <Copy size={14} />}
                  <span>{copiedKey === "mcp" ? dict.settings.copied : dict.settings.copyMcp}</span>
                </button>
              </div>
              <pre className="code-card" style={{ margin: 0 }}>{MCP_SNIPPET}</pre>
              <div style={{ display: "flex", flexWrap: "wrap", gap: 6, alignItems: "center" }}>
                <span className="faint" style={{ fontSize: 12, marginRight: 4 }}>{dict.settings.mcpTools}:</span>
                {MCP_TOOLS.map((tool) => (
                  <span key={tool} className="rule-badge num" style={{ fontFamily: "var(--font-mono)" }}>
                    {tool}
                  </span>
                ))}
              </div>
            </section>
          </div>
        )}
      </div>

      {/* Add Privacy Zone Modal */}
      {pzModalOpen && (
        <div className="modal-back" onClick={() => setPzModalOpen(false)}>
          <form className="modal" onClick={(e) => e.stopPropagation()} onSubmit={handleCreatePrivacyRule}>
            <div className="modal-h">
              <div style={{ fontWeight: 650, fontSize: 15 }}>{dict.settings.addZone}</div>
              <button type="button" className="icon-btn" onClick={() => setPzModalOpen(false)}>
                <X size={16} />
              </button>
            </div>
            <div className="modal-b">
              <div style={{ display: "grid", gap: 6 }}>
                <label style={{ fontSize: 12.5, fontWeight: 600 }}>Name</label>
                <input
                  className="search-in"
                  value={pzName}
                  onChange={(e) => setPzName(e.target.value)}
                  placeholder="e.g. Password Manager"
                  required
                  autoFocus
                />
              </div>
              <div style={{ display: "grid", gap: 6 }}>
                <label style={{ fontSize: 12.5, fontWeight: 600 }}>App / title pattern</label>
                <input
                  className="search-in"
                  value={pzGlob}
                  onChange={(e) => setPzGlob(e.target.value)}
                  placeholder="e.g. *1password*, *keepass*"
                />
              </div>
              <div style={{ display: "grid", gap: 6 }}>
                <label style={{ fontSize: 12.5, fontWeight: 600 }}>Action</label>
                <div className="mode-pill" style={{ width: "fit-content" }}>
                  <button type="button" data-mode="mask" aria-pressed={pzMode === "mask"} onClick={() => setPzMode("mask")}>
                    MASK
                  </button>
                  <button type="button" data-mode="drop" aria-pressed={pzMode === "drop"} onClick={() => setPzMode("drop")}>
                    DROP
                  </button>
                </div>
              </div>
            </div>
            <div className="modal-f">
              <button type="button" className="btn ghost" onClick={() => setPzModalOpen(false)}>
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
