/* SQRN mockups v2.1 — official app icons, semantic category icons, obsidian-blended charts.
   Demonstration data only (synthetic), used to review the design. */

(function () {
  const params = new URLSearchParams(location.search);
  if (params.get("theme") === "light") document.documentElement.dataset.theme = "light";
})();

const isLight = () => document.documentElement.dataset.theme === "light";

/* ---------- UI & Semantic Category Icons (24px grid, 1.75 stroke) ---------- */
const ICON_PATHS = {
  monitor: '<rect x="2.5" y="4" width="19" height="12.5" rx="2"/><path d="M8.5 20.5h7M12 16.5v4"/>',
  phone: '<rect x="6.5" y="2.5" width="11" height="19" rx="2.8"/><path d="M10.8 18.2h2.4"/>',
  laptop: '<rect x="4.5" y="5" width="15" height="10.5" rx="1.6"/><path d="M2.5 19h19"/>',
  chevL: '<path d="M14.5 6l-6 6 6 6"/>',
  chevR: '<path d="M9.5 6l6 6-6 6"/>',
  chevD: '<path d="M6 9.5l6 6 6-6"/>',
  check: '<path d="M5 12.5l4.5 4.5L19 7.5"/>',
  stats: '<path d="M5 20v-6.5M12 20V5M19 20v-10"/>',
  focus: '<circle cx="12" cy="12" r="8.5"/><circle cx="12" cy="12" r="3.5"/>',
  settings: '<path d="M4 7h9M18 7h2M4 17h3M12 17h8"/><circle cx="15.5" cy="7" r="2.3"/><circle cx="9.5" cy="17" r="2.3"/>',
  plus: '<path d="M12 5v14M5 12h14"/>',
  search: '<circle cx="11" cy="11" r="6.5"/><path d="M20 20l-4.2-4.2"/>',
  lock: '<rect x="5" y="10.5" width="14" height="10" rx="2.2"/><path d="M8.5 10.5V8a3.5 3.5 0 0 1 7 0v2.5"/>',
  timer: '<circle cx="12" cy="13.5" r="7.5"/><path d="M12 10v3.8l2.4 1.6M9.5 2.5h5"/>',
  shield: '<path d="M12 3l7.5 2.8v5.7c0 4.6-3.2 7.9-7.5 9.5-4.3-1.6-7.5-4.9-7.5-9.5V5.8z"/>',
  sync: '<path d="M4.5 11a7.5 7.5 0 0 1 13.3-4.3L19.5 8.5M19.5 4v4.5H15M19.5 13a7.5 7.5 0 0 1-13.3 4.3L4.5 15.5M4.5 20v-4.5H9"/>',
  sun: '<circle cx="12" cy="12" r="4"/><path d="M12 2.5v2M12 19.5v2M2.5 12h2M19.5 12h2M5.3 5.3l1.4 1.4M17.3 17.3l1.4 1.4M5.3 18.7l1.4-1.4M17.3 6.7l1.4-1.4"/>',
  palette: '<path d="M12 3a9 9 0 1 0 0 18c1.2 0 1.8-.8 1.8-1.7 0-1.2-1-1.6-1-2.6 0-.9.7-1.6 1.7-1.6H17a4 4 0 0 0 4-4C21 6.6 17 3 12 3z"/><circle cx="7.5" cy="11" r="1"/><circle cx="10" cy="7.3" r="1"/><circle cx="14.5" cy="7.3" r="1"/>',
  info: '<circle cx="12" cy="12" r="8.5"/><path d="M12 11v5.5M12 7.8v.2"/>',
  min: '<path d="M2 6h8"/>',
  max: '<rect x="2" y="2" width="8" height="8" rx="1"/>',
  close: '<path d="M2 2l8 8M10 2l-8 8"/>',
  arrowUp: '<path d="M12 19V5M6 11l6-6 6 6"/>',

  /* Semantic Category Icons */
  cat_dev: '<path d="M8.5 7.5L4 12l4.5 4.5M15.5 7.5L20 12l-4.5 4.5M13.5 5.5l-3 13"/>',
  cat_study: '<path d="M2.5 9.5L12 5l9.5 4.5L12 14z"/><path d="M6 11.5v5c0 1.4 2.7 2.5 6 2.5s6-1.1 6-2.5v-5M21.5 9.5V15"/>',
  cat_work: '<rect x="3" y="7.5" width="18" height="12" rx="2.5"/><path d="M8.5 7.5V5.8A1.8 1.8 0 0 1 10.3 4h3.4a1.8 1.8 0 0 1 1.8 1.8v1.7M3 12.5h18"/>',
  cat_comm: '<path d="M20 11.5a7.5 7.5 0 0 1-7.5 7.5c-1.3 0-2.5-.3-3.6-.9L4 19.5l1.3-4.3A7.5 7.5 0 1 1 20 11.5z"/><path d="M9 11.5h.01M12 11.5h.01M15 11.5h.01"/>',
  cat_social: '<circle cx="9" cy="8.5" r="3.2"/><path d="M3.2 19c.6-3 2.9-4.8 5.8-4.8s5.2 1.8 5.8 4.8"/><circle cx="16.8" cy="9.5" r="2.5"/><path d="M16.8 14.5c2 0 3.7 1.3 4.2 3.8"/>',
  cat_ent: '<rect x="3" y="5" width="18" height="14" rx="3"/><path d="M10 9.2l5 2.8-5 2.8z" fill="currentColor" stroke="none"/>',
  cat_games: '<rect x="2.5" y="7.5" width="19" height="10.5" rx="5.2"/><path d="M7.5 11v3.5M5.8 12.8h3.5"/><circle cx="15.5" cy="11.5" r="1" fill="currentColor" stroke="none"/><circle cx="17.8" cy="13.5" r="1" fill="currentColor" stroke="none"/>',
  cat_read: '<path d="M3.5 5.5A2.5 2.5 0 0 1 6 3h13.5v16H6a2.5 2.5 0 0 0-2.5 2.5z"/><path d="M3.5 19A2.5 2.5 0 0 1 6 16.5h13.5"/>',
  cat_browse: '<circle cx="12" cy="12" r="8.5"/><path d="M3.5 12h17M12 3.5a13 13 0 0 1 0 17M12 3.5a13 13 0 0 0 0 17"/>',
  cat_faith: '<path d="M16.8 14.8A6.8 6.8 0 0 1 9.2 5.2a7.5 7.5 0 1 0 9.6 9.6z"/><path d="M17.2 5.8l.6 1.5 1.5.6-1.5.6-.6 1.5-.6-1.5-1.5-.6 1.5-.6z" fill="currentColor" stroke="none"/>',
  cat_create: '<path d="M12 3l2.2 5.8L20 11l-5.8 2.2L12 19l-2.2-5.8L4 11l5.8-2.2z"/>',
  cat_util: '<path d="M14.7 6.3a4 4 0 0 0-5.4 5.4l-5.1 5.1a1.6 1.6 0 0 0 2.3 2.3l5.1-5.1a4 4 0 0 0 5.4-5.4l-2.2 2.2-2.3-2.3z"/>',
  cat_none: '<rect x="4" y="4" width="6.5" height="6.5" rx="1.5"/><rect x="13.5" y="4" width="6.5" height="6.5" rx="1.5"/><rect x="4" y="13.5" width="6.5" height="6.5" rx="1.5"/><rect x="13.5" y="13.5" width="6.5" height="6.5" rx="1.5" stroke-dasharray="2 1.5"/>',
};

function icon(name, cls = "") {
  const vb = ["min", "max", "close"].includes(name) ? "0 0 12 12" : "0 0 24 24";
  return `<svg class="${cls}" viewBox="${vb}" fill="none" stroke="currentColor" stroke-width="1.75" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">${ICON_PATHS[name]}</svg>`;
}

/* Official brand SVG icons for desktop & Android apps (extracted natively at runtime via Win32/Android PackageManager) */
let _uid = 0;
function appIcon(id, size = 34) {
  const u = ++_uid;
  const r = Math.round(size * 0.27);
  const wrap = (svg) => `<span class="brand-ic" style="width:${size}px;height:${size}px;border-radius:${r}px">${svg}</span>`;
  switch (id) {
    case "intellij":
      return wrap(`<svg viewBox="0 0 40 40"><defs>
        <linearGradient id="ij1_${u}" x1="0" y1="0" x2="1" y2="1"><stop offset="0%" stop-color="#FE315D"/><stop offset="55%" stop-color="#FC801D"/><stop offset="100%" stop-color="#087CFA"/></linearGradient>
        <linearGradient id="ij2_${u}" x1="1" y1="0" x2="0" y2="1"><stop offset="0%" stop-color="#087CFA"/><stop offset="100%" stop-color="#FE315D"/></linearGradient>
      </defs>
      <rect width="40" height="40" fill="url(#ij1_${u})"/>
      <polygon points="0,0 40,0 40,22 14,40 0,40" fill="url(#ij2_${u})" opacity=".65"/>
      <rect x="6.5" y="6.5" width="27" height="27" rx="4" fill="#101116"/>
      <path d="M11.5 13h5.5M14.25 13v10.5M11.5 23.5h5.5" stroke="#fff" stroke-width="2.1" stroke-linecap="round"/>
      <path d="M24.8 13v7.5c0 2-1.3 3.2-3.2 3.2-1.3 0-2.3-.5-3-1.4" fill="none" stroke="#fff" stroke-width="2.1" stroke-linecap="round"/>
      <rect x="11.5" y="27.8" width="9.5" height="2" rx="1" fill="#fff"/></svg>`);
    case "obsidian":
      return wrap(`<svg viewBox="0 0 40 40"><defs>
        <linearGradient id="ob1_${u}" x1="0" y1="0" x2="1" y2="1"><stop offset="0%" stop-color="#261D3B"/><stop offset="100%" stop-color="#141021"/></linearGradient>
        <linearGradient id="ob2_${u}" x1="0.2" y1="0" x2="0.8" y2="1"><stop offset="0%" stop-color="#C09BFF"/><stop offset="50%" stop-color="#8B5CF6"/><stop offset="100%" stop-color="#5B34B5"/></linearGradient>
      </defs>
      <rect width="40" height="40" fill="url(#ob1_${u})"/>
      <polygon points="22.5,7 30,15.5 27,32 16,33 10.5,24 14,12.5" fill="url(#ob2_${u})"/>
      <polygon points="22.5,7 14,12.5 18.5,22 30,15.5" fill="#D5BCFF" opacity=".55"/>
      <polygon points="18.5,22 27,32 16,33 10.5,24" fill="#46258F" opacity=".55"/>
      <polygon points="22.5,7 30,15.5 18.5,22" fill="#FFFFFF" opacity=".22"/></svg>`);
    case "youtube":
      return wrap(`<svg viewBox="0 0 40 40"><defs>
        <linearGradient id="yt_${u}" x1="0" y1="0" x2="0" y2="1"><stop offset="0%" stop-color="#FF1E3C"/><stop offset="100%" stop-color="#CC0E26"/></linearGradient>
      </defs>
      <rect width="40" height="40" fill="url(#yt_${u})"/>
      <path d="M16.2 13.6L27.4 20 16.2 26.4z" fill="#FFFFFF"/></svg>`);
    case "telegram":
      return wrap(`<svg viewBox="0 0 40 40"><defs>
        <linearGradient id="tg_${u}" x1="0.5" y1="0" x2="0.5" y2="1"><stop offset="0%" stop-color="#37B5F4"/><stop offset="100%" stop-color="#1F96D4"/></linearGradient>
      </defs>
      <rect width="40" height="40" fill="url(#tg_${u})"/>
      <path d="M29.6 11.8l-3.4 16.6c-.3 1.2-1 1.5-2 .9l-5.4-4-2.6 2.5c-.3.3-.5.5-1.1.5l.4-5.5 10-9c.4-.4-.1-.6-.7-.2l-12.3 7.8-5.3-1.7c-1.1-.4-1.2-1.1.2-1.7l20.8-8c1-.4 1.8.2 1.4 1.8z" fill="#FFFFFF"/></svg>`);
    case "vscode":
      return wrap(`<svg viewBox="0 0 40 40"><defs>
        <linearGradient id="vs_${u}" x1="0" y1="0" x2="1" y2="1"><stop offset="0%" stop-color="#12213B"/><stop offset="100%" stop-color="#0B1324"/></linearGradient>
      </defs>
      <rect width="40" height="40" fill="url(#vs_${u})"/>
      <path d="M26.8 9.2L31 11.2v17.6l-4.2 2-11.2-9.6-4.5 3.4-2.1-1.1v-7l2.1-1.1 4.5 3.4z" fill="#23A9F2"/>
      <path d="M26.8 9.2v21.6l4.2-2V11.2z" fill="#3CC2FF"/>
      <path d="M11.1 15.4l4.5 4.6-4.5 4.6-2.1-1.1v-7z" fill="#1785C8"/>
      <polygon points="18.2,20 26.8,13.6 26.8,26.4" fill="#0E1A30"/></svg>`);
    case "steam":
      return wrap(`<svg viewBox="0 0 40 40"><defs>
        <linearGradient id="st_${u}" x1="0" y1="0" x2="0" y2="1"><stop offset="0%" stop-color="#14294D"/><stop offset="65%" stop-color="#1A3A6C"/><stop offset="100%" stop-color="#20558F"/></linearGradient>
      </defs>
      <rect width="40" height="40" fill="url(#st_${u})"/>
      <circle cx="24.5" cy="15.5" r="5.5" fill="none" stroke="#FFFFFF" stroke-width="2.4"/>
      <circle cx="24.5" cy="15.5" r="2.2" fill="#FFFFFF"/>
      <circle cx="14.5" cy="26.2" r="4" fill="none" stroke="#FFFFFF" stroke-width="2.2"/>
      <circle cx="14.5" cy="26.2" r="1.6" fill="#FFFFFF"/>
      <path d="M18 24l4-4.5M10.5 24.4L4 21.5" stroke="#FFFFFF" stroke-width="3.6" stroke-linecap="round"/></svg>`);
    case "anki":
      return wrap(`<svg viewBox="0 0 40 40"><defs>
        <linearGradient id="ak_${u}" x1="0" y1="0" x2="1" y2="1"><stop offset="0%" stop-color="#253247"/><stop offset="100%" stop-color="#17202E"/></linearGradient>
        <linearGradient id="aks_${u}" x1="0" y1="0" x2="1" y2="1"><stop offset="0%" stop-color="#60D5FF"/><stop offset="100%" stop-color="#258BFF"/></linearGradient>
      </defs>
      <rect width="40" height="40" fill="url(#ak_${u})"/>
      <polygon points="20,8 23.4,15.5 31.6,16.4 25.4,21.9 27.1,30 20,25.8 12.9,30 14.6,21.9 8.4,16.4 16.6,15.5" fill="url(#aks_${u})" stroke="#D8F3FF" stroke-width="1.3" stroke-linejoin="round"/></svg>`);
    case "chrome":
      return wrap(`<svg viewBox="0 0 40 40">
      <rect width="40" height="40" fill="#181B24"/>
      <circle cx="20" cy="20" r="13.5" fill="#34A853"/>
      <path d="M20 6.5A13.5 13.5 0 0 1 32 13.8H20z" fill="#EA4335"/>
      <path d="M8.3 13.3A13.5 13.5 0 0 1 32 13.8L20 20z" fill="#EA4335"/>
      <path d="M32 13.8A13.5 13.5 0 0 1 20 33.5L26 23.2 20 20z" fill="#FBBC05"/>
      <circle cx="20" cy="20" r="6.2" fill="#FFFFFF"/>
      <circle cx="20" cy="20" r="4.6" fill="#4285F4"/></svg>`);
    case "wechat":
      return wrap(`<svg viewBox="0 0 40 40"><defs>
        <linearGradient id="wc_${u}" x1="0" y1="0" x2="0" y2="1"><stop offset="0%" stop-color="#28D06F"/><stop offset="100%" stop-color="#07A850"/></linearGradient>
      </defs>
      <rect width="40" height="40" fill="url(#wc_${u})"/>
      <ellipse cx="16.5" cy="17.8" rx="8.5" ry="6.8" fill="#FFFFFF"/>
      <circle cx="13.8" cy="16.5" r="1.2" fill="#07A850"/><circle cx="19.2" cy="16.5" r="1.2" fill="#07A850"/>
      <ellipse cx="24.2" cy="23.5" rx="7" ry="5.6" fill="#E6FFF0" stroke="#07A850" stroke-width="1"/>
      <circle cx="22" cy="22.8" r="1" fill="#07A850"/><circle cx="26.4" cy="22.8" r="1" fill="#07A850"/></svg>`);
    case "praytime":
      return wrap(`<svg viewBox="0 0 40 40"><defs>
        <linearGradient id="pt_${u}" x1="0" y1="0" x2="1" y2="1"><stop offset="0%" stop-color="#14322B"/><stop offset="100%" stop-color="#0C1F1B"/></linearGradient>
      </defs>
      <rect width="40" height="40" fill="url(#pt_${u})"/>
      <path d="M25.5 24.4A8.5 8.5 0 0 1 16 12.2a9.2 9.2 0 1 0 11.8 11.8c-.7.2-1.5.4-2.3.4z" fill="#E9C85B"/>
      <path d="M26 11.5l1 2.4 2.4 1-2.4 1-1 2.4-1-2.4-2.4-1 2.4-1z" fill="#F7DF88"/></svg>`);
    case "notion":
      return wrap(`<svg viewBox="0 0 40 40">
      <rect width="40" height="40" fill="#F2F2F0"/>
      <rect x="8.5" y="8.5" width="23" height="23" rx="3.5" fill="#FFFFFF" stroke="#18191D" stroke-width="2.2"/>
      <path d="M14.8 25.5V14.5h2.4l6 8.3v-8.3h2.3v11h-2.3l-6.1-8.4v8.4z" fill="#18191D"/></svg>`);
    default:
      return wrap(`<svg viewBox="0 0 40 40"><rect width="40" height="40" fill="#232630"/></svg>`);
  }
}

/* Semantic Category Icon Badge (replaces ugly letter squares like "So" / "G") */
function catBadge(catKey, size = 38) {
  const r = Math.round(size * 0.27);
  return `<span class="cat-badge" style="width:${size}px;height:${size}px;border-radius:${r}px;--cc:${cvar(catKey)}">${icon("cat_" + catKey)}</span>`;
}

/* Brand mark — Halo Interlock vector mark */
function brandMark(size = 22) {
  return `<svg width="${size}" height="${size}" viewBox="0 0 64 64" aria-hidden="true">
    <rect x="18" y="13" width="38" height="13" rx="6.5" fill="var(--ink)"/>
    <rect x="8" y="38" width="38" height="13" rx="6.5" fill="var(--ink)" opacity=".38"/>
    <rect x="20" y="25" width="24" height="14" rx="7" fill="var(--brand)"/>
  </svg>`;
}

/* ---------- Demo data ---------- */
const CATS = {
  dev: { name: "Development", v: "--c-dev", hexD: "#5E8BFF", hexL: "#3B6EF5" },
  study: { name: "Study", v: "--c-study", hexD: "#34D399", hexL: "#10A372" },
  work: { name: "Work", v: "--c-work", hexD: "#22D3EE", hexL: "#0891B2" },
  comm: { name: "Communication", v: "--c-comm", hexD: "#F5B041", hexL: "#D98218" },
  social: { name: "Social", v: "--c-social", hexD: "#F46A85", hexL: "#E13B60" },
  ent: { name: "Entertainment", v: "--c-ent", hexD: "#A78BFA", hexL: "#7C58EB" },
  games: { name: "Games", v: "--c-games", hexD: "#FB7D5B", hexL: "#EA5838" },
  read: { name: "Reading", v: "--c-read", hexD: "#D9BE8A", hexL: "#9F7F40" },
  browse: { name: "Browsing", v: "--c-browse", hexD: "#56B4E9", hexL: "#1D8CC8" },
  faith: { name: "Faith", v: "--c-faith", hexD: "#E9C85B", hexL: "#B58D14" },
  create: { name: "Creativity", v: "--c-create", hexD: "#E273D9", hexL: "#C03CB5" },
  util: { name: "Utilities", v: "--c-util", hexD: "#7E869A", hexL: "#606778" },
  none: { name: "Uncategorized", v: "--c-none", hexD: "#4B5060", hexL: "#949BAD" },
};
const cvar = (k) => `var(${CATS[k].v})`;
const chex = (k) => (isLight() ? CATS[k].hexL : CATS[k].hexD);

const DEVICES = [
  { id: "w", name: "ROG Strix", icon: "monitor", on: true },
  { id: "a", name: "Galaxy S25", icon: "phone", on: true },
  { id: "m", name: "MacBook", icon: "laptop", on: false },
];

const APPS_TODAY = [
  { id: "intellij", name: "IntelliJ IDEA", cat: "dev", dev: ["w"], m: 125 },
  { id: "obsidian", name: "Obsidian", cat: "study", dev: ["w", "a"], m: 72 },
  { id: "youtube", name: "YouTube", cat: "ent", dev: ["a", "w"], m: 66 },
  { id: "telegram", name: "Telegram", cat: "comm", dev: ["a", "w"], m: 41 },
  { id: "vscode", name: "VS Code", cat: "dev", dev: ["w"], m: 38 },
  { id: "steam", name: "Steam", cat: "games", dev: ["w"], m: 30 },
  { id: "anki", name: "Anki", cat: "study", dev: ["a"], m: 24 },
  { id: "chrome", name: "Chrome", cat: "browse", dev: ["w"], m: 22 },
  { id: "wechat", name: "WeChat", cat: "comm", dev: ["a"], m: 18 },
  { id: "praytime", name: "Praytime", cat: "faith", dev: ["a"], m: 12 },
];
const UNIQUE_TODAY = 402;

function fmt(min) {
  min = Math.round(min);
  const h = Math.floor(min / 60), m = min % 60;
  if (!h) return `${m}m`;
  return m ? `${h}h ${String(m).padStart(2, "0")}m` : `${h}h`;
}

function rng(seed) {
  return function () {
    seed |= 0; seed = (seed + 0x6d2b79f5) | 0;
    let t = Math.imul(seed ^ (seed >>> 15), 1 | seed);
    t = (t + Math.imul(t ^ (t >>> 7), 61 | t)) ^ t;
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
  };
}

function catTotals(apps) {
  const t = {};
  apps.forEach((a) => (t[a.cat] = (t[a.cat] || 0) + a.m));
  return Object.entries(t).map(([k, m]) => ({ k, m })).sort((a, b) => b.m - a.m);
}

/* Week 23–29 Nov 2026 */
const WEEK = (() => {
  const totals = [490, 380, 245, 470, 335, 545, 402];
  const days = ["Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"];
  const base = { dev: 0.34, study: 0.2, ent: 0.15, comm: 0.13, games: 0.08, browse: 0.06, faith: 0.04 };
  const r = rng(48);
  return totals.map((t, i) => {
    const w = {};
    let s = 0;
    for (const [k, p] of Object.entries(base)) {
      let f = p * (0.65 + r() * 0.7);
      if (i === 5 && (k === "ent" || k === "games")) f *= 2.1;
      if (i === 5 && k === "dev") f *= 0.45;
      w[k] = f; s += f;
    }
    const parts = Object.entries(w).map(([k, f]) => ({ k, m: (f / s) * t }));
    return { day: days[i], date: 23 + i, total: t, parts, today: i === 6 };
  });
})();

/* ---------- Shell ---------- */
function shell(active) {
  const bar = document.querySelector(".appbar");
  const link = (id, label, ic) =>
    `<a href="#" ${active === id ? 'aria-current="page"' : ""}>${icon(ic)}<span>${label}</span></a>`;
  bar.innerHTML = `
    <div class="brand">${brandMark()}<span>SQRN</span></div>
    <nav class="nav" aria-label="Main">
      ${link("activity", "Activity", "stats")}
      ${link("focus", "Focus", "focus")}
      ${link("settings", "Settings", "settings")}
    </nav>
    <div class="spacer"></div>
    <div class="sync"><span class="dot"></span>Synced · just now</div>
    <div class="winctl"><span>${icon("min")}</span><span>${icon("max")}</span><span>${icon("close")}</span></div>`;
  bar.querySelectorAll(".nav svg").forEach((s) => { s.style.width = "16px"; s.style.height = "16px"; });
}

function toolbar(period, label) {
  const p = (id, l) => `<button aria-pressed="${period === id}">${l}</button>`;
  const chips = DEVICES.map(
    (d) => `<button class="chip" aria-pressed="${d.on}"><span class="tick">${icon("check")}</span>${icon(d.icon)}${d.name}</button>`
  ).join("");
  return `
  <div class="toolbar">
    <div class="seg" role="group" aria-label="Period">${p("day", "Day")}${p("week", "Week")}${p("month", "Month")}${p("year", "Year")}</div>
    <div class="stepper">
      <button class="icon-btn" aria-label="Previous">${icon("chevL")}</button>
      <div class="label">${label}</div>
      <button class="icon-btn" aria-label="Next" disabled>${icon("chevR")}</button>
    </div>
    <div class="devices" role="group" aria-label="Devices in statistics">${chips}</div>
  </div>`;
}

function appRow(a, max) {
  const devs = a.dev.map((d) => icon(DEVICES.find((x) => x.id === d).icon)).join("");
  return `<li>
    ${appIcon(a.id, 34)}
    <div class="app-main">
      <div class="app-top">
        <span class="app-name">${a.name}</span>
        <span class="app-dev">${devs}</span>
        <span class="app-cat"><i style="background:${cvar(a.cat)}"></i>${CATS[a.cat].name}</span>
      </div>
      <div class="bar"><i style="width:${(a.m / max) * 100}%;--bc:${cvar(a.cat)}"></i></div>
    </div>
    <div class="app-time">${fmt(a.m)}</div>
  </li>`;
}

/* ---------- Modern Obsidian-Integrated SVG Gradients ---------- */
function chartGradDefs(prefix = "g") {
  const light = isLight();
  let defs = "<defs>";
  for (const k of Object.keys(CATS)) {
    const c = chex(k);
    if (light) {
      defs += `<linearGradient id="${prefix}_${k}" x1="0" y1="0" x2="0" y2="1">
        <stop offset="0%" stop-color="${c}" stop-opacity="0.96"/>
        <stop offset="100%" stop-color="${c}" stop-opacity="0.80"/>
      </linearGradient>`;
    } else {
      /* Translucent smoked-jewel fill: luminous top edge melting softly into obsidian base */
      defs += `<linearGradient id="${prefix}_${k}" x1="0" y1="0" x2="0" y2="1">
        <stop offset="0%" stop-color="${c}" stop-opacity="0.88"/>
        <stop offset="100%" stop-color="${c}" stop-opacity="0.54"/>
      </linearGradient>`;
    }
  }
  defs += "</defs>";
  return defs;
}

/* Draw sleek stacked rounded capsules with dark breathing gaps & top micro-catchlight (zero boxy black strokes!) */
function drawStackedCapsules(x, bw, parts, yFn, order, opts = {}) {
  const { gap = 2.5, rx = 4.5, prefix = "g", opacity = 1, active = false } = opts;
  const light = isLight();
  let out = `<g opacity="${opacity}">`;
  let acc = 0;
  const visible = order
    .map((k) => parts.find((p) => p.k === k))
    .filter((p) => p && p.m > 0);

  visible.forEach((p, idx) => {
    const rawY1 = yFn(acc + p.m);
    const rawY0 = yFn(acc);
    acc += p.m;
    const halfGap = gap / 2;
    const topY = rawY1 + (idx === visible.length - 1 ? 0 : halfGap);
    const botY = rawY0 - (idx === 0 ? 0 : halfGap);
    const h = Math.max(2.5, botY - topY);
    const rad = Math.min(rx, h / 2, bw / 2);
    const c = chex(p.k);
    out += `<rect x="${x}" y="${topY.toFixed(1)}" width="${bw}" height="${h.toFixed(1)}" rx="${rad.toFixed(1)}" fill="url(#${prefix}_${p.k})"/>`;
    if (!light && h >= 5) {
      /* Delicate luminous edge rim so bars glow subtly inside dark obsidian */
      out += `<rect x="${x + 0.5}" y="${(topY + 0.5).toFixed(1)}" width="${bw - 1}" height="${(h - 1).toFixed(1)}" rx="${Math.max(1, rad - 0.5).toFixed(1)}" fill="none" stroke="${c}" stroke-opacity="${active ? 0.58 : 0.34}" stroke-width="1"/>`;
    }
  });
  out += `</g>`;
  return out;
}

/* ---------- Modern Donut with Obsidian-Integrated Depth & Leader Labels ---------- */
function donut(data, opts) {
  const { w, h, r, inner, center, sub, labels = true, gap = 3 } = opts;
  const cx = w / 2, cy = h / 2;
  const total = data.reduce((s, d) => s + d.m, 0);
  const light = isLight();
  const u = ++_uid;
  let defs = "<defs>";
  data.forEach((d, idx) => {
    const col = d.hex || d.color;
    defs += `<linearGradient id="dg_${u}_${idx}" x1="0" y1="0" x2="1" y2="1">
      <stop offset="0%" stop-color="${col}" stop-opacity="${light ? 0.96 : 0.92}"/>
      <stop offset="100%" stop-color="${col}" stop-opacity="${light ? 0.80 : 0.64}"/>
    </linearGradient>`;
  });
  defs += "</defs>";

  let a0 = -Math.PI / 2;
  const segs = [];
  const arcs = data.map((d, idx) => {
    const a1 = a0 + (d.m / total) * Math.PI * 2;
    const mid = (a0 + a1) / 2;
    segs.push({ ...d, mid, pct: (d.m / total) * 100 });
    const path = arcPath(cx, cy, r, inner, a0, a1);
    a0 = a1;
    return `<path d="${path}" fill="url(#dg_${u}_${idx})" stroke="var(--surface)" stroke-width="${gap}" stroke-linejoin="round"/>`;
  });

  // Subtle recessed inner ring halo integrating the hole into obsidian surface
  const innerHalo = `<circle cx="${cx}" cy="${cy}" r="${inner - 1}" fill="none" stroke="${light ? "rgba(15,20,35,0.06)" : "rgba(255,255,255,0.06)"}" stroke-width="1"/>`;

  let lab = "";
  if (labels) {
    const sides = { L: [], R: [] };
    segs.forEach((s) => {
      const x = Math.cos(s.mid), y = Math.sin(s.mid);
      const side = x >= 0 ? "R" : "L";
      sides[side].push({ ...s, x, y, ly: cy + y * (r + 26) });
    });
    for (const side of ["L", "R"]) {
      const arr = sides[side].sort((a, b) => a.ly - b.ly);
      const minGap = 38;
      for (let i = 1; i < arr.length; i++) if (arr[i].ly - arr[i - 1].ly < minGap) arr[i].ly = arr[i - 1].ly + minGap;
      const overflow = arr.length ? arr[arr.length - 1].ly - (h - 22) : 0;
      if (overflow > 0) arr.forEach((s) => (s.ly -= overflow));
      arr.forEach((s) => {
        const px = cx + s.x * (r + 5), py = cy + s.y * (r + 5);
        const ex = cx + s.x * (r + 22);
        const ey = s.ly;
        const dir = side === "R" ? 1 : -1;
        const tx = (side === "R" ? Math.max(ex, cx + r * 0.55) : Math.min(ex, cx - r * 0.55)) + dir * 18;
        const anchor = side === "R" ? "start" : "end";
        lab += `<polyline points="${px},${py} ${ex},${ey} ${tx - dir * 4},${ey}" fill="none" stroke="${s.color}" stroke-width="1.2" opacity=".72"/>
          <circle cx="${px}" cy="${py}" r="2.2" fill="${s.color}" opacity=".9"/>
          <text x="${tx}" y="${ey - 3}" text-anchor="${anchor}" font-size="12.5" font-weight="600" fill="${s.color}">${s.label}</text>
          <text x="${tx}" y="${ey + 13}" text-anchor="${anchor}" font-size="12" fill="var(--ink-2)" class="num">${s.pct.toFixed(1)}% · ${fmt(s.m)}</text>`;
      });
    }
  }
  return `<svg width="${w}" height="${h}" viewBox="0 0 ${w} ${h}" role="img" aria-label="Screen time by category">
    ${defs}${arcs.join("")}${innerHalo}${lab}
    <text x="${cx}" y="${cy + 2}" text-anchor="middle" font-family="var(--font-display)" font-size="${opts.centerSize || 30}" font-weight="650" fill="var(--ink)" letter-spacing="-0.5">${center}</text>
    <text x="${cx}" y="${cy + 24}" text-anchor="middle" font-size="12.5" fill="var(--ink-2)">${sub}</text>
  </svg>`;
}

function arcPath(cx, cy, R, r, a0, a1) {
  const large = a1 - a0 > Math.PI ? 1 : 0;
  const p = (rad, a) => `${cx + rad * Math.cos(a)},${cy + rad * Math.sin(a)}`;
  return `M${p(R, a0)} A${R},${R} 0 ${large} 1 ${p(R, a1)} L${p(r, a1)} A${r},${r} 0 ${large} 0 ${p(r, a0)} Z`;
}
