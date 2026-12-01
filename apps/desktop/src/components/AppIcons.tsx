import React, { useState } from "react";
import { API_BASE } from "../api/client";

export function SqrnLogo({ size = 22 }: { size?: number }) {
  return (
    <img
      src="/sqrn-icon.png"
      alt="SQRN"
      width={size}
      height={size}
      style={{ borderRadius: Math.round(size * 0.24), display: "block", flexShrink: 0 }}
    />
  );
}

const CAT_PATHS: Record<string, React.ReactNode> = {
  cat_dev: <path d="M8.5 7.5L4 12l4.5 4.5M15.5 7.5L20 12l-4.5 4.5M13.5 5.5l-3 13" />,
  cat_study: (
    <>
      <path d="M2.5 9.5L12 5l9.5 4.5L12 14z" />
      <path d="M6 11.5v5c0 1.4 2.7 2.5 6 2.5s6-1.1 6-2.5v-5M21.5 9.5V15" />
    </>
  ),
  cat_work: (
    <>
      <rect x="3" y="7.5" width="18" height="12" rx="2.5" />
      <path d="M8.5 7.5V5.8A1.8 1.8 0 0 1 10.3 4h3.4a1.8 1.8 0 0 1 1.8 1.8v1.7M3 12.5h18" />
    </>
  ),
  cat_comm: (
    <>
      <path d="M20 11.5a7.5 7.5 0 0 1-7.5 7.5c-1.3 0-2.5-.3-3.6-.9L4 19.5l1.3-4.3A7.5 7.5 0 1 1 20 11.5z" />
      <path d="M9 11.5h.01M12 11.5h.01M15 11.5h.01" />
    </>
  ),
  cat_social: (
    <>
      <circle cx="9" cy="8.5" r="3.2" />
      <path d="M3.2 19c.6-3 2.9-4.8 5.8-4.8s5.2 1.8 5.8 4.8" />
      <circle cx="16.8" cy="9.5" r="2.5" />
      <path d="M16.8 14.5c2 0 3.7 1.3 4.2 3.8" />
    </>
  ),
  cat_ent: (
    <>
      <rect x="3" y="5" width="18" height="14" rx="3" />
      <path d="M10 9.2l5 2.8-5 2.8z" fill="currentColor" stroke="none" />
    </>
  ),
  cat_games: (
    <>
      <rect x="2.5" y="7.5" width="19" height="10.5" rx="5.2" />
      <path d="M7.5 11v3.5M5.8 12.8h3.5" />
      <circle cx="15.5" cy="11.5" r="1" fill="currentColor" stroke="none" />
      <circle cx="17.8" cy="13.5" r="1" fill="currentColor" stroke="none" />
    </>
  ),
  cat_read: (
    <>
      <path d="M3.5 5.5A2.5 2.5 0 0 1 6 3h13.5v16H6a2.5 2.5 0 0 0-2.5 2.5z" />
      <path d="M3.5 19A2.5 2.5 0 0 1 6 16.5h13.5" />
    </>
  ),
  cat_browse: (
    <>
      <circle cx="12" cy="12" r="8.5" />
      <path d="M3.5 12h17M12 3.5a13 13 0 0 1 0 17M12 3.5a13 13 0 0 0 0 17" />
    </>
  ),
  cat_faith: (
    <>
      <path d="M16.8 14.8A6.8 6.8 0 0 1 9.2 5.2a7.5 7.5 0 1 0 9.6 9.6z" />
      <path d="M17.2 5.8l.6 1.5 1.5.6-1.5.6-.6 1.5-.6-1.5-1.5-.6 1.5-.6z" fill="currentColor" stroke="none" />
    </>
  ),
  cat_create: <path d="M12 3l2.2 5.8L20 11l-5.8 2.2L12 19l-2.2-5.8L4 11l5.8-2.2z" />,
  cat_util: (
    <path d="M14.7 6.3a4 4 0 0 0-5.4 5.4l-5.1 5.1a1.6 1.6 0 0 0 2.3 2.3l5.1-5.1a4 4 0 0 0 5.4-5.4l-2.2 2.2-2.3-2.3z" />
  ),
  cat_none: (
    <>
      <rect x="4" y="4" width="6.5" height="6.5" rx="1.5" />
      <rect x="13.5" y="4" width="6.5" height="6.5" rx="1.5" />
      <rect x="4" y="13.5" width="6.5" height="6.5" rx="1.5" />
      <rect x="13.5" y="13.5" width="6.5" height="6.5" rx="1.5" strokeDasharray="2 1.5" />
    </>
  ),
  cat_music: (
    <>
      <path d="M9 18V5l11-2v13" />
      <circle cx="6.5" cy="18" r="2.5" />
      <circle cx="17.5" cy="16" r="2.5" />
    </>
  ),
  cat_fitness: (
    <>
      <path d="M6.5 6.5v11M17.5 6.5v11M3.5 9v6M20.5 9v6M6.5 12h11" />
    </>
  ),
  cat_finance: (
    <>
      <rect x="3" y="6" width="18" height="12" rx="2.5" />
      <circle cx="12" cy="12" r="2.5" />
      <path d="M6.5 12h.01M17.5 12h.01" />
    </>
  ),
  cat_shop: (
    <>
      <path d="M6 8h12l-1 11.5a1.5 1.5 0 0 1-1.5 1.5h-7A1.5 1.5 0 0 1 7 19.5z" />
      <path d="M9 8V6a3 3 0 0 1 6 0v2" />
    </>
  ),
  cat_media: (
    <>
      <rect x="3" y="5.5" width="18" height="13" rx="2.5" />
      <circle cx="8.5" cy="10" r="1.5" />
      <path d="M21 15l-4.5-4.5L9 18" />
    </>
  ),
  cat_plan: (
    <>
      <rect x="3.5" y="5" width="17" height="15.5" rx="2.5" />
      <path d="M8 3v4M16 3v4M3.5 10h17M8.5 14.5l2 2 5-4.5" />
    </>
  ),
  cat_health: (
    <path d="M12 20s-7-4.4-7-10.2A4.3 4.3 0 0 1 12 6.6a4.3 4.3 0 0 1 7 3.2C19 15.6 12 20 12 20z" />
  ),
  cat_break: (
    <>
      <path d="M4 10h12v4.5a4.5 4.5 0 0 1-4.5 4.5h-3A4.5 4.5 0 0 1 4 14.5z" />
      <path d="M16 11h1.8a2.2 2.2 0 0 1 0 4.4H16M7.5 6.5c0-1 .8-1.5.8-2.5M11.5 6.5c0-1 .8-1.5.8-2.5" />
    </>
  ),
  cat_rocket: (
    <>
      <path d="M14.5 4.5c3.5-.5 5.5 1.5 5 5-1.2 3.2-3.5 5.5-6.5 7l-4.5-4.5c1.5-3 3.8-5.3 6-7.5z" />
      <circle cx="15" cy="9" r="1.3" />
      <path d="M8.5 12l-3.5.5-1 3 3.5-1M13 16.5l-.5 3.5-3 1 1-3.5" />
    </>
  ),
  cat_terminal: (
    <>
      <rect x="3" y="4.5" width="18" height="15" rx="2.5" />
      <path d="M7.5 10l3 2.5-3 2.5M12.5 15h4" />
    </>
  ),
  cat_notes: (
    <>
      <path d="M6 3.5h9l4 4v13a1.5 1.5 0 0 1-1.5 1.5h-11A1.5 1.5 0 0 1 5 20.5v-15.5A1.5 1.5 0 0 1 6 3.5z" />
      <path d="M15 3.5v4h4M8.5 11.5h7M8.5 15.5h5" />
    </>
  ),
  cat_flame: (
    <path d="M12.5 3c.5 3.5-2.5 5-2.5 8 0 1.4 1 2.4 2.2 2.4 1.5 0 2.5-1.2 2.5-3 2 1.4 3.3 3.7 3.3 6a6 6 0 1 1-12 0c0-3.8 2.8-6.4 4.5-9.2.6-1 1.4-2.5 2-4.2z" />
  ),
  cat_folder: (
    <path d="M3.5 6.5A2 2 0 0 1 5.5 4.5h4l2 2.5h7a2 2 0 0 1 2 2v8.5a2 2 0 0 1-2 2h-13a2 2 0 0 1-2-2z" />
  ),
  cat_shield: (
    <path d="M12 3.5l7 3v5.2c0 4.5-3 7.6-7 8.8-4-1.2-7-4.3-7-8.8V6.5z" />
  ),
  cat_target: (
    <>
      <circle cx="12" cy="12" r="8.5" />
      <circle cx="12" cy="12" r="4.5" />
      <circle cx="12" cy="12" r="1.3" fill="currentColor" stroke="none" />
    </>
  ),
};

export const CATEGORY_ICON_KEYS = Object.keys(CAT_PATHS);

export function CategoryBadge({
  iconKey,
  color,
  size = 34,
}: {
  iconKey: string;
  color: string;
  size?: number;
}) {
  const radius = Math.round(size * 0.27);
  return (
    <span
      className="cat-badge"
      style={
        {
          width: size,
          height: size,
          borderRadius: radius,
          "--cc": color,
        } as React.CSSProperties
      }
    >
      <svg
        viewBox="0 0 24 24"
        fill="none"
        stroke="currentColor"
        strokeWidth="1.75"
        strokeLinecap="round"
        strokeLinejoin="round"
        aria-hidden="true"
      >
        {CAT_PATHS[iconKey] ?? CAT_PATHS.cat_none}
      </svg>
    </span>
  );
}

function BrandSvg({ appId, name }: { appId: string; name: string }) {
  const k = `${appId} ${name}`.toLowerCase();
  if (k.includes("intellij") || k.includes("idea")) {
    return (
      <svg viewBox="0 0 40 40">
        <defs>
          <linearGradient id="ij1" x1="0" y1="0" x2="1" y2="1">
            <stop offset="0%" stopColor="#FE315D" />
            <stop offset="55%" stopColor="#FC801D" />
            <stop offset="100%" stopColor="#087CFA" />
          </linearGradient>
        </defs>
        <rect width="40" height="40" fill="url(#ij1)" />
        <rect x="6.5" y="6.5" width="27" height="27" rx="4" fill="#101116" />
        <path d="M11.5 13h5.5M14.25 13v10.5M11.5 23.5h5.5" stroke="#fff" strokeWidth="2.1" strokeLinecap="round" />
        <path d="M24.8 13v7.5c0 2-1.3 3.2-3.2 3.2-1.3 0-2.3-.5-3-1.4" fill="none" stroke="#fff" strokeWidth="2.1" strokeLinecap="round" />
        <rect x="11.5" y="27.8" width="9.5" height="2" rx="1" fill="#fff" />
      </svg>
    );
  }
  if (k.includes("obsidian")) {
    return (
      <svg viewBox="0 0 40 40">
        <rect width="40" height="40" fill="#1C152E" />
        <polygon points="22.5,7 30,15.5 27,32 16,33 10.5,24 14,12.5" fill="#8B5CF6" />
        <polygon points="22.5,7 14,12.5 18.5,22 30,15.5" fill="#D5BCFF" opacity=".55" />
        <polygon points="18.5,22 27,32 16,33 10.5,24" fill="#46258F" opacity=".55" />
      </svg>
    );
  }
  if (k.includes("youtube")) {
    return (
      <svg viewBox="0 0 40 40">
        <rect width="40" height="40" fill="#E31937" />
        <path d="M16.2 13.6L27.4 20 16.2 26.4z" fill="#FFFFFF" />
      </svg>
    );
  }
  if (k.includes("telegram")) {
    return (
      <svg viewBox="0 0 40 40">
        <rect width="40" height="40" fill="#29A9EB" />
        <path d="M29.6 11.8l-3.4 16.6c-.3 1.2-1 1.5-2 .9l-5.4-4-2.6 2.5c-.3.3-.5.5-1.1.5l.4-5.5 10-9c.4-.4-.1-.6-.7-.2l-12.3 7.8-5.3-1.7c-1.1-.4-1.2-1.1.2-1.7l20.8-8c1-.4 1.8.2 1.4 1.8z" fill="#FFFFFF" />
      </svg>
    );
  }
  if (k.includes("vscode") || k.includes("vs code")) {
    return (
      <svg viewBox="0 0 40 40">
        <rect width="40" height="40" fill="#0F1C32" />
        <path d="M26.8 9.2L31 11.2v17.6l-4.2 2-11.2-9.6-4.5 3.4-2.1-1.1v-7l2.1-1.1 4.5 3.4z" fill="#23A9F2" />
        <path d="M26.8 9.2v21.6l4.2-2V11.2z" fill="#3CC2FF" />
        <polygon points="18.2,20 26.8,13.6 26.8,26.4" fill="#0F1C32" />
      </svg>
    );
  }
  if (k.includes("steam")) {
    return (
      <svg viewBox="0 0 40 40">
        <rect width="40" height="40" fill="#183663" />
        <circle cx="24.5" cy="15.5" r="5.5" fill="none" stroke="#fff" strokeWidth="2.4" />
        <circle cx="24.5" cy="15.5" r="2.2" fill="#fff" />
        <circle cx="14.5" cy="26.2" r="4" fill="none" stroke="#fff" strokeWidth="2.2" />
        <circle cx="14.5" cy="26.2" r="1.6" fill="#fff" />
        <path d="M18 24l4-4.5M10.5 24.4L4 21.5" stroke="#fff" strokeWidth="3.5" strokeLinecap="round" />
      </svg>
    );
  }
  if (k.includes("anki")) {
    return (
      <svg viewBox="0 0 40 40">
        <rect width="40" height="40" fill="#1D283A" />
        <polygon points="20,8 23.4,15.5 31.6,16.4 25.4,21.9 27.1,30 20,25.8 12.9,30 14.6,21.9 8.4,16.4 16.6,15.5" fill="#38BDF8" stroke="#D8F3FF" strokeWidth="1.2" strokeLinejoin="round" />
      </svg>
    );
  }
  if (k.includes("chrome")) {
    return (
      <svg viewBox="0 0 40 40">
        <rect width="40" height="40" fill="#181B24" />
        <circle cx="20" cy="20" r="13.5" fill="#34A853" />
        <path d="M8.3 13.3A13.5 13.5 0 0 1 32 13.8L20 20z" fill="#EA4335" />
        <path d="M32 13.8A13.5 13.5 0 0 1 20 33.5L26 23.2 20 20z" fill="#FBBC05" />
        <circle cx="20" cy="20" r="6.2" fill="#FFFFFF" />
        <circle cx="20" cy="20" r="4.6" fill="#4285F4" />
      </svg>
    );
  }
  if (k.includes("wechat")) {
    return (
      <svg viewBox="0 0 40 40">
        <rect width="40" height="40" fill="#15B95B" />
        <ellipse cx="16.5" cy="17.8" rx="8.5" ry="6.8" fill="#FFFFFF" />
        <circle cx="13.8" cy="16.5" r="1.2" fill="#07A850" />
        <circle cx="19.2" cy="16.5" r="1.2" fill="#07A850" />
        <ellipse cx="24.2" cy="23.5" rx="7" ry="5.6" fill="#E6FFF0" stroke="#07A850" strokeWidth="1" />
        <circle cx="22" cy="22.8" r="1" fill="#07A850" />
        <circle cx="26.4" cy="22.8" r="1" fill="#07A850" />
      </svg>
    );
  }
  if (k.includes("praytime")) {
    return (
      <svg viewBox="0 0 40 40">
        <rect width="40" height="40" fill="#112923" />
        <path d="M25.5 24.4A8.5 8.5 0 0 1 16 12.2a9.2 9.2 0 1 0 11.8 11.8c-.7.2-1.5.4-2.3.4z" fill="#E9C85B" />
        <path d="M26 11.5l1 2.4 2.4 1-2.4 1-1 2.4-1-2.4-2.4-1 2.4-1z" fill="#F7DF88" />
      </svg>
    );
  }
  if (k.includes("notion")) {
    return (
      <svg viewBox="0 0 40 40">
        <rect width="40" height="40" fill="#F2F2F0" />
        <rect x="8.5" y="8.5" width="23" height="23" rx="3.5" fill="#FFFFFF" stroke="#18191D" strokeWidth="2.2" />
        <path d="M14.8 25.5V14.5h2.4l6 8.3v-8.3h2.3v11h-2.3l-6.1-8.4v8.4z" fill="#18191D" />
      </svg>
    );
  }
  const initials = name.trim().slice(0, 2).toUpperCase() || "AP";
  return (
    <svg viewBox="0 0 40 40">
      <rect width="40" height="40" fill="#232630" />
      <text x="20" y="25" textAnchor="middle" fill="#F1F2F6" fontSize="14" fontWeight="700" fontFamily="system-ui">
        {initials}
      </text>
    </svg>
  );
}

export function AppIcon({
  appId,
  name,
  size = 34,
  useNative = false,
}: {
  appId: string;
  name: string;
  size?: number;
  useNative?: boolean;
}) {
  const [nativeFailed, setNativeFailed] = useState(false);
  const radius = Math.round(size * 0.27);
  if (useNative && !nativeFailed) {
    return (
      <span className="brand-ic" style={{ width: size, height: size, borderRadius: radius }}>
        <img
          src={`${API_BASE}/api/v1/apps/icon/${encodeURIComponent(appId)}`}
          alt={name}
          width={size}
          height={size}
          style={{ width: "100%", height: "100%", objectFit: "cover", display: "block" }}
          onError={() => setNativeFailed(true)}
        />
      </span>
    );
  }
  return (
    <span className="brand-ic" style={{ width: size, height: size, borderRadius: radius }}>
      <BrandSvg appId={appId} name={name} />
    </span>
  );
}
