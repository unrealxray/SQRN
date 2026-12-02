use std::collections::BTreeMap;
use std::fmt;
use std::ops::{BitAnd, BitAndAssign, BitOr, BitOrAssign};
use std::str::FromStr;

use chrono::Utc;
use serde::{Deserialize, Serialize};
use thiserror::Error;
use uuid::Uuid;

pub type UtcMs = i64;
pub type MonotonicMs = i64;
pub type DeviceId = String;
pub type SegmentId = String;

pub fn new_uuid_v4() -> String {
    Uuid::new_v4().to_string()
}

pub fn new_uuid_v7() -> String {
    Uuid::now_v7().to_string()
}

pub fn new_uuid_v7_at(utc_ms: UtcMs) -> String {
    let clamped = utc_ms.max(0) as u64;
    let secs = clamped / 1000;
    let subsec_nanos = ((clamped % 1000) * 1_000_000) as u32;
    let ts = uuid::Timestamp::from_unix(uuid::NoContext, secs, subsec_nanos);
    Uuid::new_v7(ts).to_string()
}

pub fn now_utc_ms() -> UtcMs {
    Utc::now().timestamp_millis()
}

#[derive(Debug, Error)]
pub enum SqrnError {
    #[error("database error: {0}")]
    Database(#[from] rusqlite::Error),
    #[error("serialization error: {0}")]
    Serialization(#[from] serde_json::Error),
    #[error("invalid regex: {0}")]
    InvalidRegex(#[from] regex::Error),
    #[error("invalid timezone: {0}")]
    InvalidTimezone(String),
    #[error("invalid date: {0}")]
    InvalidDate(String),
    #[error("invalid input: {0}")]
    InvalidInput(String),
    #[error("not found: {0}")]
    NotFound(String),
    #[error("store mutex poisoned")]
    LockPoisoned,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, PartialOrd, Ord, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum Platform {
    Windows,
    Macos,
    Android,
    Ios,
}

impl Platform {
    pub fn as_str(&self) -> &'static str {
        match self {
            Platform::Windows => "windows",
            Platform::Macos => "macos",
            Platform::Android => "android",
            Platform::Ios => "ios",
        }
    }

    pub fn display_name(&self) -> &'static str {
        match self {
            Platform::Windows => "Windows",
            Platform::Macos => "macOS",
            Platform::Android => "Android",
            Platform::Ios => "iOS",
        }
    }
}

impl fmt::Display for Platform {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.write_str(self.as_str())
    }
}

impl FromStr for Platform {
    type Err = SqrnError;

    fn from_str(s: &str) -> Result<Self, Self::Err> {
        match s.trim().to_ascii_lowercase().as_str() {
            "windows" | "win" | "win32" => Ok(Platform::Windows),
            "macos" | "darwin" | "mac" => Ok(Platform::Macos),
            "android" => Ok(Platform::Android),
            "ios" => Ok(Platform::Ios),
            other => Err(SqrnError::InvalidInput(format!("unknown platform: {other}"))),
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct Device {
    pub device_id: DeviceId,
    pub name: String,
    pub platform: Platform,
    pub os_version: String,
    pub app_version: String,
    #[serde(default = "default_true")]
    pub visible_in_stats: bool,
    pub last_seen_utc: UtcMs,
    #[serde(default)]
    pub clock_offset_ms: i64,
    #[serde(default = "default_clock_uncert_ms")]
    pub clock_uncert_ms: i64,
    pub created_utc: UtcMs,
}

fn default_true() -> bool {
    true
}

fn default_clock_uncert_ms() -> i64 {
    5000
}

fn default_version() -> i64 {
    1
}

fn default_nudge_delay_sec() -> u32 {
    10
}

fn default_snooze_min() -> u32 {
    10
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct Category {
    pub category_id: String,
    pub name: String,
    pub icon_key: String,
    pub color_dark: String,
    pub color_light: String,
    #[serde(default)]
    pub sort_order: i32,
    #[serde(default)]
    pub is_system: bool,
    #[serde(default = "default_version")]
    pub version: i64,
    #[serde(default)]
    pub deleted: bool,
    pub updated_utc_ms: UtcMs,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct AppOverride {
    pub app_id: String,
    pub category_id: String,
    #[serde(default)]
    pub custom_color: Option<String>,
    #[serde(default)]
    pub display_name: Option<String>,
    #[serde(default)]
    pub icon_cache_path: Option<String>,
    #[serde(default)]
    pub is_manual: bool,
    #[serde(default = "default_version")]
    pub version: i64,
    pub updated_utc_ms: UtcMs,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct UiPreference {
    pub key: String,
    pub value: String,
    #[serde(default = "default_version")]
    pub version: i64,
    pub updated_utc_ms: UtcMs,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum ActivityState {
    Active,
    PassiveMedia,
    Afk,
}

impl ActivityState {
    pub fn as_str(&self) -> &'static str {
        match self {
            ActivityState::Active => "active",
            ActivityState::PassiveMedia => "passive_media",
            ActivityState::Afk => "afk",
        }
    }
}

impl fmt::Display for ActivityState {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.write_str(self.as_str())
    }
}

impl FromStr for ActivityState {
    type Err = SqrnError;

    fn from_str(s: &str) -> Result<Self, Self::Err> {
        match s.trim().to_ascii_lowercase().as_str() {
            "active" => Ok(ActivityState::Active),
            "passive_media" => Ok(ActivityState::PassiveMedia),
            "afk" => Ok(ActivityState::Afk),
            other => Err(SqrnError::InvalidInput(format!(
                "unknown activity_state: {other}"
            ))),
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, PartialOrd, Ord, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum PrivacyMode {
    Visible,
    Masked,
}

impl PrivacyMode {
    pub fn as_str(&self) -> &'static str {
        match self {
            PrivacyMode::Visible => "visible",
            PrivacyMode::Masked => "masked",
        }
    }
}

impl fmt::Display for PrivacyMode {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.write_str(self.as_str())
    }
}

impl FromStr for PrivacyMode {
    type Err = SqrnError;

    fn from_str(s: &str) -> Result<Self, Self::Err> {
        match s.trim().to_ascii_lowercase().as_str() {
            "visible" => Ok(PrivacyMode::Visible),
            "masked" => Ok(PrivacyMode::Masked),
            other => Err(SqrnError::InvalidInput(format!(
                "unknown privacy_mode: {other}"
            ))),
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum SourceKind {
    Win32Hook,
    AndroidUsageEvents,
    MacosWorkspace,
    IosCoarse,
}

impl SourceKind {
    pub fn as_str(&self) -> &'static str {
        match self {
            SourceKind::Win32Hook => "win32_hook",
            SourceKind::AndroidUsageEvents => "android_usage_events",
            SourceKind::MacosWorkspace => "macos_workspace",
            SourceKind::IosCoarse => "ios_coarse",
        }
    }
}

impl fmt::Display for SourceKind {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.write_str(self.as_str())
    }
}

impl FromStr for SourceKind {
    type Err = SqrnError;

    fn from_str(s: &str) -> Result<Self, Self::Err> {
        match s.trim().to_ascii_lowercase().as_str() {
            "win32_hook" => Ok(SourceKind::Win32Hook),
            "android_usage_events" => Ok(SourceKind::AndroidUsageEvents),
            "macos_workspace" => Ok(SourceKind::MacosWorkspace),
            "ios_coarse" => Ok(SourceKind::IosCoarse),
            other => Err(SqrnError::InvalidInput(format!(
                "unknown source_kind: {other}"
            ))),
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Default, Serialize, Deserialize)]
#[serde(transparent)]
pub struct ConfidenceFlags(pub u32);

impl ConfidenceFlags {
    pub const NONE: Self = Self(0);
    pub const DIRECT_INPUT: Self = Self(1 << 0);
    pub const OS_USAGE_EVENTS: Self = Self(1 << 1);
    pub const PASSIVE_MEDIA: Self = Self(1 << 2);
    pub const CLOCK_VERIFIED: Self = Self(1 << 3);
    pub const CLOCK_UNVERIFIED: Self = Self(1 << 4);
    pub const GAP_RECOVERED: Self = Self(1 << 5);
    pub const COARSE_IOS: Self = Self(1 << 6);
    pub const PRIVACY_MASKED: Self = Self(1 << 7);
    pub const RETRO_TRIMMED: Self = Self(1 << 8);
    pub const PASSIVE_MEDIA_LONG: Self = Self(1 << 9);

    const ALL_MASK: u32 = (1 << 10) - 1;

    pub const fn bits(self) -> u32 {
        self.0
    }

    pub const fn from_bits_truncate(bits: u32) -> Self {
        Self(bits & Self::ALL_MASK)
    }

    pub const fn is_empty(self) -> bool {
        self.0 == 0
    }

    pub const fn contains(self, other: Self) -> bool {
        (self.0 & other.0) == other.0
    }

    pub fn insert(&mut self, other: Self) {
        self.0 |= other.0;
    }

    pub fn remove(&mut self, other: Self) {
        self.0 &= !other.0;
    }

    pub const fn union(self, other: Self) -> Self {
        Self(self.0 | other.0)
    }

    pub fn names(self) -> Vec<&'static str> {
        let mut out = Vec::new();
        if self.contains(Self::DIRECT_INPUT) {
            out.push("DIRECT_INPUT");
        }
        if self.contains(Self::OS_USAGE_EVENTS) {
            out.push("OS_USAGE_EVENTS");
        }
        if self.contains(Self::PASSIVE_MEDIA) {
            out.push("PASSIVE_MEDIA");
        }
        if self.contains(Self::PASSIVE_MEDIA_LONG) {
            out.push("PASSIVE_MEDIA_LONG");
        }
        if self.contains(Self::CLOCK_VERIFIED) {
            out.push("CLOCK_VERIFIED");
        }
        if self.contains(Self::CLOCK_UNVERIFIED) {
            out.push("CLOCK_UNVERIFIED");
        }
        if self.contains(Self::GAP_RECOVERED) {
            out.push("GAP_RECOVERED");
        }
        if self.contains(Self::COARSE_IOS) {
            out.push("COARSE_IOS");
        }
        if self.contains(Self::PRIVACY_MASKED) {
            out.push("PRIVACY_MASKED");
        }
        if self.contains(Self::RETRO_TRIMMED) {
            out.push("RETRO_TRIMMED");
        }
        out
    }
}

impl BitOr for ConfidenceFlags {
    type Output = Self;

    fn bitor(self, rhs: Self) -> Self::Output {
        Self(self.0 | rhs.0)
    }
}

impl BitOrAssign for ConfidenceFlags {
    fn bitor_assign(&mut self, rhs: Self) {
        self.0 |= rhs.0;
    }
}

impl BitAnd for ConfidenceFlags {
    type Output = Self;

    fn bitand(self, rhs: Self) -> Self::Output {
        Self(self.0 & rhs.0)
    }
}

impl BitAndAssign for ConfidenceFlags {
    fn bitand_assign(&mut self, rhs: Self) {
        self.0 &= rhs.0;
    }
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct ActivitySegment {
    pub segment_id: SegmentId,
    pub device_id: DeviceId,
    pub seq_no: i64,
    pub boot_id: String,
    pub raw_start_utc_ms: UtcMs,
    pub raw_end_utc_ms: UtcMs,
    pub start_utc_ms: UtcMs,
    pub end_utc_ms: UtcMs,
    pub duration_ms: i64,
    pub iana_tz: String,
    pub tz_offset_min: i32,
    pub activity_state: ActivityState,
    pub app_id: String,
    pub app_name: String,
    #[serde(default)]
    pub window_title: Option<String>,
    pub category: String,
    pub privacy_mode: PrivacyMode,
    #[serde(default = "default_confidence_score")]
    pub confidence_score: f64,
    #[serde(default)]
    pub confidence_flags: ConfidenceFlags,
    pub source_kind: SourceKind,
    #[serde(default)]
    pub is_mirror_hint: bool,
    pub updated_utc_ms: UtcMs,
}

fn default_confidence_score() -> f64 {
    1.0
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum SliceKind {
    Solo,
    Multitasking,
    MirrorDuplicate,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct SliceEntry {
    pub segment_id: SegmentId,
    pub device_id: DeviceId,
    #[serde(default)]
    pub device_name: Option<String>,
    #[serde(default)]
    pub platform: Option<Platform>,
    pub app_id: String,
    pub app_name: String,
    #[serde(default)]
    pub window_title: Option<String>,
    pub category: String,
    pub privacy_mode: PrivacyMode,
    pub activity_state: ActivityState,
    pub confidence_score: f64,
    pub confidence_flags: ConfidenceFlags,
    pub is_mirror_hint: bool,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct UnifiedSlice {
    pub start_utc_ms: UtcMs,
    pub end_utc_ms: UtcMs,
    pub duration_ms: i64,
    pub kind: SliceKind,
    pub entries: Vec<SliceEntry>,
    pub confidence_score: f64,
    pub confidence_flags: ConfidenceFlags,
    pub label: String,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct TimelineResult {
    pub slices: Vec<UnifiedSlice>,
    pub unique_active_ms: i64,
    pub device_time_ms: BTreeMap<DeviceId, i64>,
    pub overlap_ms: i64,
    pub mirror_dedup_ms: i64,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum PrivacyAction {
    Drop,
    Mask,
}

impl PrivacyAction {
    pub fn as_str(&self) -> &'static str {
        match self {
            PrivacyAction::Drop => "drop",
            PrivacyAction::Mask => "mask",
        }
    }
}

impl FromStr for PrivacyAction {
    type Err = SqrnError;

    fn from_str(s: &str) -> Result<Self, Self::Err> {
        match s.trim().to_ascii_lowercase().as_str() {
            "drop" => Ok(PrivacyAction::Drop),
            "mask" => Ok(PrivacyAction::Mask),
            other => Err(SqrnError::InvalidInput(format!(
                "unknown privacy mode: {other}"
            ))),
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct DailyScheduleWindow {
    pub start_min: u16,
    pub end_min: u16,
    #[serde(default)]
    pub days_of_week: Vec<u8>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct PrivacyRule {
    pub rule_id: String,
    pub name: String,
    pub mode: PrivacyAction,
    #[serde(default)]
    pub match_app_glob: Option<String>,
    #[serde(default)]
    pub match_title_rx: Option<String>,
    #[serde(default)]
    pub schedule: Option<DailyScheduleWindow>,
    #[serde(default)]
    pub mask_title_only: bool,
    #[serde(default = "default_true")]
    pub enabled: bool,
    #[serde(default = "default_version")]
    pub version: i64,
    #[serde(default)]
    pub deleted: bool,
    pub updated_utc_ms: UtcMs,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum EnforcementMode {
    SoftNudge,
    HardBlock,
}

impl EnforcementMode {
    pub fn as_str(&self) -> &'static str {
        match self {
            EnforcementMode::SoftNudge => "soft_nudge",
            EnforcementMode::HardBlock => "hard_block",
        }
    }
}

impl FromStr for EnforcementMode {
    type Err = SqrnError;

    fn from_str(s: &str) -> Result<Self, Self::Err> {
        match s.trim().to_ascii_lowercase().as_str() {
            "soft_nudge" => Ok(EnforcementMode::SoftNudge),
            "hard_block" => Ok(EnforcementMode::HardBlock),
            other => Err(SqrnError::InvalidInput(format!(
                "unsupported enforcement mode (only soft_nudge or hard_block allowed): {other}"
            ))),
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum FocusTargetKind {
    App,
    Category,
}

impl FocusTargetKind {
    pub fn as_str(&self) -> &'static str {
        match self {
            FocusTargetKind::App => "app",
            FocusTargetKind::Category => "category",
        }
    }
}

impl FromStr for FocusTargetKind {
    type Err = SqrnError;

    fn from_str(s: &str) -> Result<Self, Self::Err> {
        match s.trim().to_ascii_lowercase().as_str() {
            "app" => Ok(FocusTargetKind::App),
            "category" => Ok(FocusTargetKind::Category),
            other => Err(SqrnError::InvalidInput(format!(
                "unknown focus target_kind: {other}"
            ))),
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(tag = "type", rename_all = "snake_case")]
pub enum FocusCondition {
    DailyLimit {
        max_minutes: u32,
    },
    Schedule {
        windows: Vec<DailyScheduleWindow>,
    },
    FocusSessionOnly {
        #[serde(default)]
        profile: Option<String>,
    },
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct FocusRule {
    pub rule_id: String,
    pub name: String,
    pub enforcement: EnforcementMode,
    pub target_kind: FocusTargetKind,
    pub target_apps: Vec<String>,
    pub condition: FocusCondition,
    #[serde(default = "default_nudge_delay_sec")]
    pub nudge_delay_sec: u32,
    #[serde(default = "default_snooze_min")]
    pub snooze_min: u32,
    #[serde(default = "default_true")]
    pub enabled: bool,
    #[serde(default = "default_version")]
    pub version: i64,
    #[serde(default)]
    pub deleted: bool,
    pub updated_utc_ms: UtcMs,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct FocusSession {
    pub session_id: String,
    pub profile: String,
    pub started_utc_ms: UtcMs,
    #[serde(default)]
    pub planned_end_utc_ms: Option<UtcMs>,
    #[serde(default)]
    pub ended_utc_ms: Option<UtcMs>,
    pub active: bool,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum OutboxEntityType {
    Segment,
    PrivacyRule,
    FocusRule,
    Device,
    Category,
    AppOverride,
    UiPreference,
}

impl OutboxEntityType {
    pub fn as_str(&self) -> &'static str {
        match self {
            OutboxEntityType::Segment => "segment",
            OutboxEntityType::PrivacyRule => "privacy_rule",
            OutboxEntityType::FocusRule => "focus_rule",
            OutboxEntityType::Device => "device",
            OutboxEntityType::Category => "category",
            OutboxEntityType::AppOverride => "app_override",
            OutboxEntityType::UiPreference => "ui_preference",
        }
    }
}

impl FromStr for OutboxEntityType {
    type Err = SqrnError;

    fn from_str(s: &str) -> Result<Self, Self::Err> {
        match s.trim().to_ascii_lowercase().as_str() {
            "segment" => Ok(OutboxEntityType::Segment),
            "privacy_rule" => Ok(OutboxEntityType::PrivacyRule),
            "focus_rule" => Ok(OutboxEntityType::FocusRule),
            "device" => Ok(OutboxEntityType::Device),
            "category" => Ok(OutboxEntityType::Category),
            "app_override" => Ok(OutboxEntityType::AppOverride),
            "ui_preference" => Ok(OutboxEntityType::UiPreference),
            other => Err(SqrnError::InvalidInput(format!(
                "unknown outbox entity_type: {other}"
            ))),
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct OutboxEntry {
    pub outbox_id: i64,
    pub entity_type: OutboxEntityType,
    pub entity_id: String,
    pub payload_json: String,
    pub created_utc_ms: UtcMs,
    pub attempts: i32,
    pub next_retry_utc: UtcMs,
}

#[derive(Debug, Clone, PartialEq, Default, Serialize, Deserialize)]
pub struct SyncDeltaPayload {
    pub cursor: u64,
    #[serde(default)]
    pub devices: Vec<Device>,
    #[serde(default)]
    pub segments: Vec<ActivitySegment>,
    #[serde(default)]
    pub categories: Vec<Category>,
    #[serde(default)]
    pub app_overrides: Vec<AppOverride>,
    #[serde(default)]
    pub ui_preferences: Vec<UiPreference>,
    #[serde(default)]
    pub privacy_rules: Vec<PrivacyRule>,
    #[serde(default)]
    pub focus_rules: Vec<FocusRule>,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Default, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum GroupBy {
    #[default]
    Category,
    App,
}

impl FromStr for GroupBy {
    type Err = SqrnError;

    fn from_str(s: &str) -> Result<Self, Self::Err> {
        match s.trim().to_ascii_lowercase().as_str() {
            "category" | "categories" => Ok(GroupBy::Category),
            "app" | "apps" => Ok(GroupBy::App),
            other => Err(SqrnError::InvalidInput(format!("unknown group_by: {other}"))),
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Default, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum ThemeMode {
    #[default]
    Dark,
    Light,
}

impl FromStr for ThemeMode {
    type Err = SqrnError;

    fn from_str(s: &str) -> Result<Self, Self::Err> {
        match s.trim().to_ascii_lowercase().as_str() {
            "dark" => Ok(ThemeMode::Dark),
            "light" => Ok(ThemeMode::Light),
            other => Err(SqrnError::InvalidInput(format!("unknown theme: {other}"))),
        }
    }
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct DonutSlice {
    pub id: String,
    pub label: String,
    pub color: String,
    pub color_dark: String,
    pub color_light: String,
    #[serde(default)]
    pub icon_key: Option<String>,
    pub duration_ms: i64,
    pub share: f64,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct AppUsageRow {
    pub app_id: String,
    pub app_name: String,
    pub category_id: String,
    pub category_name: String,
    pub color: String,
    pub color_dark: String,
    pub color_light: String,
    #[serde(default)]
    pub custom_color: Option<String>,
    #[serde(default)]
    pub icon_cache_path: Option<String>,
    pub duration_ms: i64,
    pub share: f64,
    pub device_ids: Vec<DeviceId>,
    pub platforms: Vec<Platform>,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct DayStats {
    pub date: String,
    pub iana_tz: String,
    pub group_by: GroupBy,
    pub unique_active_ms: i64,
    pub device_time_ms: BTreeMap<DeviceId, i64>,
    pub overlap_ms: i64,
    #[serde(default)]
    pub avg_14d_ms: Option<i64>,
    #[serde(default)]
    pub delta_vs_14d_ms: Option<i64>,
    #[serde(default)]
    pub delta_vs_14d_pct: Option<f64>,
    pub donut_slices: Vec<DonutSlice>,
    pub apps: Vec<AppUsageRow>,
    pub confidence_score: f64,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct DayBarBucket {
    pub date: String,
    pub weekday: u8,
    pub unique_active_ms: i64,
    pub overlap_ms: i64,
    pub category_slices: Vec<DonutSlice>,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct WeekStats {
    pub week_start: String,
    pub week_end: String,
    pub iana_tz: String,
    pub days: Vec<DayBarBucket>,
    pub total_unique_active_ms: i64,
    pub daily_avg_ms: i64,
    #[serde(default)]
    pub prev_week_total_ms: Option<i64>,
    #[serde(default)]
    pub delta_vs_prev_week_ms: Option<i64>,
    #[serde(default)]
    pub delta_vs_prev_week_pct: Option<f64>,
    pub device_time_ms: BTreeMap<DeviceId, i64>,
    pub overlap_ms: i64,
    pub category_totals: Vec<DonutSlice>,
    pub top_apps: Vec<AppUsageRow>,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct MonthDayCell {
    pub date: String,
    pub day_of_month: u32,
    pub weekday: u8,
    pub unique_active_ms: i64,
    pub heat_level: u8,
    pub category_strip: Vec<DonutSlice>,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct MonthStats {
    pub year: i32,
    pub month: u32,
    pub iana_tz: String,
    pub days: Vec<MonthDayCell>,
    pub total_unique_active_ms: i64,
    pub daily_avg_ms: i64,
    pub active_days: u32,
    #[serde(default)]
    pub heaviest_day: Option<MonthDayCell>,
    #[serde(default)]
    pub lightest_active_day: Option<MonthDayCell>,
    pub category_totals: Vec<DonutSlice>,
    pub top_apps: Vec<AppUsageRow>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct YearGridDay {
    pub date: String,
    pub unique_active_ms: i64,
    pub heat_level: u8,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct YearMonthBar {
    pub month: u32,
    pub unique_active_ms: i64,
    pub category_slices: Vec<DonutSlice>,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct YearStats {
    pub year: i32,
    pub iana_tz: String,
    pub grid_days: Vec<YearGridDay>,
    pub monthly_bars: Vec<YearMonthBar>,
    pub total_unique_active_ms: i64,
    pub daily_avg_ms: i64,
    pub active_days: u32,
    pub longest_streak_days: u32,
    pub category_totals: Vec<DonutSlice>,
    pub top_apps: Vec<AppUsageRow>,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct SummaryReport {
    pub from_utc_ms: UtcMs,
    pub to_utc_ms: UtcMs,
    pub iana_tz: String,
    pub unique_active_ms: i64,
    pub total_device_time_ms: i64,
    pub device_time_ms: BTreeMap<DeviceId, i64>,
    pub overlap_ms: i64,
    pub top_apps: Vec<AppUsageRow>,
    pub category_totals: Vec<DonutSlice>,
    pub context_switches_per_hour: f64,
    pub deep_work_blocks: usize,
    pub confidence_score: f64,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct ConfidenceAnomaly {
    #[serde(default)]
    pub segment_id: Option<SegmentId>,
    #[serde(default)]
    pub device_id: Option<DeviceId>,
    pub start_utc_ms: UtcMs,
    pub end_utc_ms: UtcMs,
    pub score: f64,
    pub flags: ConfidenceFlags,
    pub reasons: Vec<String>,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct ConfidenceReport {
    pub from_utc_ms: UtcMs,
    pub to_utc_ms: UtcMs,
    pub overall_score: f64,
    pub total_segments: usize,
    pub low_confidence_segments: usize,
    pub flag_counts: BTreeMap<String, usize>,
    pub anomalies: Vec<ConfidenceAnomaly>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct DeepWorkBlock {
    pub start_utc_ms: UtcMs,
    pub end_utc_ms: UtcMs,
    pub duration_ms: i64,
    pub primary_category: String,
    pub primary_app_id: String,
    pub primary_app_name: String,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct HourlyFocusBucket {
    pub hour: u8,
    pub active_ms: i64,
    pub deep_work_ms: i64,
    pub focus_score: f64,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct AppTransition {
    pub from_app_id: String,
    pub from_app_name: String,
    pub to_app_id: String,
    pub to_app_name: String,
    pub count: u32,
    pub avg_gap_ms: i64,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct BehaviorPatterns {
    pub days_analyzed: u32,
    pub total_active_ms: i64,
    pub total_context_switches: u32,
    pub context_switches_per_hour: f64,
    pub deep_work_blocks: Vec<DeepWorkBlock>,
    pub total_deep_work_ms: i64,
    pub peak_focus_hours: Vec<u8>,
    pub hourly_profile: Vec<HourlyFocusBucket>,
    pub habitual_transitions: Vec<AppTransition>,
}
