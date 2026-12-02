use std::collections::{BTreeMap, BTreeSet};
use std::str::FromStr;
use std::sync::Arc;

use axum::{
    extract::{Path, Query, State},
    http::{header, HeaderMap, StatusCode},
    response::IntoResponse,
    routing::{get, patch, post, put},
    Json, Router,
};
use chrono::Local;
use serde::{Deserialize, Serialize};
use tower_http::cors::CorsLayer;

use sqrn_core::{
    new_uuid_v4, now_utc_ms, AppOverride, Category, EnforcementMode, FocusCondition, FocusRule,
    FocusTargetKind, GroupBy, PrivacyAction, PrivacyRule, SqrnError, SqrnStore,
};

pub type SyncTriggerTx =
    tokio::sync::mpsc::Sender<tokio::sync::oneshot::Sender<Result<serde_json::Value, String>>>;

#[derive(Clone)]
pub struct ApiState {
    pub store: Arc<SqrnStore>,
    pub bearer_token: Option<String>,
    pub display_local_token: Option<String>,
    pub bind_url: String,
    pub sync_hub_port: u16,
    pub sync_hub_token: Option<String>,
    pub sync_hub_running: bool,
    pub sync_trigger: Option<SyncTriggerTx>,
}

impl ApiState {
    pub fn new(store: Arc<SqrnStore>, bearer_token: Option<String>, bind_url: String) -> Self {
        Self {
            store,
            display_local_token: bearer_token.clone(),
            bearer_token,
            bind_url,
            sync_hub_port: 47821,
            sync_hub_token: None,
            sync_hub_running: false,
            sync_trigger: None,
        }
    }
}

pub fn build_api_router(state: ApiState) -> Router {
    Router::new()
        .route("/api/v1/status", get(get_status))
        .route("/api/v1/sync/now", post(trigger_sync_now))
        .route("/api/v1/sync/config", put(put_sync_config))
        .route("/api/v1/stats/day", get(get_day_stats))
        .route("/api/v1/stats/week", get(get_week_stats))
        .route("/api/v1/stats/month", get(get_month_stats))
        .route("/api/v1/stats/year", get(get_year_stats))
        .route("/api/v1/timeline", get(get_timeline))
        .route("/api/v1/summary", get(get_summary))
        .route("/api/v1/confidence", get(get_confidence))
        .route("/api/v1/patterns", get(get_patterns))
        .route("/api/v1/devices", get(list_devices))
        .route("/api/v1/devices/{id}", patch(patch_device))
        .route("/api/v1/categories", get(list_categories).post(create_category))
        .route("/api/v1/categories/{id}", put(put_category).delete(delete_category))
        .route("/api/v1/apps/overrides", get(list_app_overrides))
        .route("/api/v1/apps/overrides/{app_id}", put(put_app_override))
        .route("/api/v1/apps/icon/{app_id}", get(get_app_icon))
        .route("/api/v1/preferences", get(get_preferences).put(put_preferences))
        .route("/api/v1/rules/privacy", get(list_privacy_rules).post(create_privacy_rule))
        .route(
            "/api/v1/rules/privacy/{id}",
            patch(patch_privacy_rule).delete(delete_privacy_rule),
        )
        .route("/api/v1/rules/focus", get(list_focus_rules).post(create_focus_rule))
        .route(
            "/api/v1/rules/focus/{id}",
            patch(patch_focus_rule).delete(delete_focus_rule),
        )
        .route("/api/v1/focus/start", post(start_focus))
        .route("/api/v1/focus/stop", post(stop_focus))
        .route("/api/v1/tracking/pause", post(set_tracking_pause))
        .layer(CorsLayer::permissive())
        .with_state(state)
}

pub async fn serve_loopback(
    store: Arc<SqrnStore>,
    addr: std::net::SocketAddr,
    bearer_token: Option<String>,
) -> std::io::Result<()> {
    let url = format!("http://{addr}");
    serve_loopback_with_state(ApiState::new(store, bearer_token, url), addr).await
}

pub async fn serve_loopback_with_state(
    state: ApiState,
    addr: std::net::SocketAddr,
) -> std::io::Result<()> {
    let app = build_api_router(state);
    let listener = tokio::net::TcpListener::bind(addr).await?;
    axum::serve(listener, app).await
}

fn check_auth(state: &ApiState, headers: &HeaderMap) -> Result<(), (StatusCode, String)> {
    let Some(tok) = state.bearer_token.as_deref().filter(|s| !s.is_empty()) else {
        return Ok(());
    };
    let provided = headers
        .get(header::AUTHORIZATION)
        .and_then(|v| v.to_str().ok())
        .and_then(|s| s.strip_prefix("Bearer "));
    if provided == Some(tok) {
        Ok(())
    } else {
        Err((StatusCode::UNAUTHORIZED, "unauthorized".into()))
    }
}

fn map_err(e: SqrnError) -> (StatusCode, String) {
    match e {
        SqrnError::NotFound(m) => (StatusCode::NOT_FOUND, m),
        SqrnError::InvalidInput(m) | SqrnError::InvalidDate(m) | SqrnError::InvalidTimezone(m) => {
            (StatusCode::BAD_REQUEST, m)
        }
        other => (StatusCode::INTERNAL_SERVER_ERROR, other.to_string()),
    }
}

fn parse_device_filter(raw: Option<&str>) -> Option<BTreeSet<String>> {
    let s = raw?.trim();
    if s.is_empty() {
        return None;
    }
    let set: BTreeSet<String> = s
        .split(',')
        .map(|x| x.trim().to_string())
        .filter(|x| !x.is_empty())
        .collect();
    if set.is_empty() {
        None
    } else {
        Some(set)
    }
}

fn default_tz() -> String {
    let off = Local::now().offset().local_minus_utc() / 60;
    match off {
        480 => "Asia/Shanghai".into(),
        300 => "Asia/Ashgabat".into(),
        180 => "Europe/Moscow".into(),
        _ => "UTC".into(),
    }
}

fn is_usable_lan_ipv4(ip: std::net::Ipv4Addr) -> bool {
    let o = ip.octets();
    if ip.is_loopback() || ip.is_unspecified() || ip.is_link_local() || ip.is_multicast() || ip.is_broadcast() {
        return false;
    }
    // Exclude Clash / Mihomo TUN fake-ip range 198.18.0.0/15
    if o[0] == 198 && (o[1] == 18 || o[1] == 19) {
        return false;
    }
    true
}

fn lan_ip_priority(ip: std::net::Ipv4Addr) -> u8 {
    let o = ip.octets();
    // 0: 192.168.x.x Wi-Fi / home LAN (highest priority for same-Wi-Fi pairing)
    if o[0] == 192 && o[1] == 168 {
        return 0;
    }
    // 1: 100.64.0.0/10 Tailscale mesh VPN
    if o[0] == 100 && (o[1] & 0b1100_0000) == 64 {
        return 1;
    }
    // 2: 10.x.x.x campus / office LAN
    if o[0] == 10 {
        return 2;
    }
    // 3: 172.16.0.0/12 (often LAN or WSL/Docker virtual adapters)
    if o[0] == 172 && (16..=31).contains(&o[1]) {
        return 3;
    }
    4
}

pub fn detect_lan_sync_urls(port: u16) -> Vec<String> {
    let mut ips: Vec<std::net::Ipv4Addr> = Vec::new();

    // 1. UDP routing table probes (zero network packets sent, instant)
    for target in ["192.168.1.1:80", "10.0.0.1:80", "100.100.100.100:53", "8.8.8.8:80"] {
        if let Ok(sock) = std::net::UdpSocket::bind("0.0.0.0:0") {
            if sock.connect(target).is_ok() {
                if let Ok(std::net::SocketAddr::V4(v4)) = sock.local_addr() {
                    let ip = *v4.ip();
                    if is_usable_lan_ipv4(ip) && !ips.contains(&ip) {
                        ips.push(ip);
                    }
                }
            }
        }
    }

    // 2. Windows ipconfig scan (hidden console) to catch real Wi-Fi IPs even under Clash/TUN VPN
    #[cfg(windows)]
    {
        use std::os::windows::process::CommandExt;
        const CREATE_NO_WINDOW: u32 = 0x0800_0000;
        if let Ok(out) = std::process::Command::new("ipconfig")
            .creation_flags(CREATE_NO_WINDOW)
            .output()
        {
            let text = String::from_utf8_lossy(&out.stdout);
            for line in text.lines() {
                if !line.to_ascii_lowercase().contains("ipv4") {
                    continue;
                }
                if let Some((_, rhs)) = line.rsplit_once(':') {
                    let cleaned = rhs
                        .trim()
                        .split(|c: char| !c.is_ascii_digit() && c != '.')
                        .next()
                        .unwrap_or("");
                    if let Ok(ip) = cleaned.parse::<std::net::Ipv4Addr>() {
                        if is_usable_lan_ipv4(ip) && !ips.contains(&ip) {
                            ips.push(ip);
                        }
                    }
                }
            }
        }
    }

    ips.sort_by_key(|ip| (lan_ip_priority(*ip), ip.octets()));
    ips.into_iter()
        .map(|ip| format!("http://{ip}:{port}"))
        .collect()
}

#[derive(Debug, Serialize)]
struct StatusResponse {
    online: bool,
    api_version: &'static str,
    tracking_paused: bool,
    sync_connected: bool,
    sync_hub_running: bool,
    sync_hub_urls: Vec<String>,
    sync_hub_token: String,
    sync_latency_ms: Option<i64>,
    last_sync_utc_ms: Option<i64>,
    clock_offset_ms: i64,
    clock_uncert_ms: i64,
    outbox_pending: usize,
    sync_server_url: String,
    local_api_url: String,
    local_api_token: String,
    current_app_id: Option<String>,
    current_app_name: Option<String>,
    active_focus_session: Option<sqrn_core::FocusSession>,
}

async fn get_status(
    State(state): State<ApiState>,
    headers: HeaderMap,
) -> Result<Json<StatusResponse>, (StatusCode, String)> {
    check_auth(&state, &headers)?;
    let paused = state
        .store
        .get_sync_state("tracking_paused")
        .map_err(map_err)?
        .is_some_and(|v| v.eq_ignore_ascii_case("true"));
    let last_sync = state
        .store
        .get_sync_state("last_sync_utc")
        .map_err(map_err)?
        .and_then(|v| v.parse::<i64>().ok());
    let last_latency = state
        .store
        .get_sync_state("last_sync_latency_ms")
        .map_err(map_err)?
        .and_then(|v| v.parse::<i64>().ok());
    let sync_hub_urls = if state.sync_hub_running {
        detect_lan_sync_urls(state.sync_hub_port)
    } else {
        Vec::new()
    };
    let saved_sync_url = state
        .store
        .get_preference("sync_server_url")
        .map_err(map_err)?
        .map(|s| s.trim().to_string())
        .filter(|s| !s.is_empty());
    let sync_url = saved_sync_url
        .or_else(|| sync_hub_urls.first().cloned())
        .unwrap_or_else(|| format!("http://127.0.0.1:{}", state.sync_hub_port));
    let devices = state.store.list_devices().map_err(map_err)?;
    let (clock_offset_ms, clock_uncert_ms) = devices
        .first()
        .map(|d| (d.clock_offset_ms, d.clock_uncert_ms))
        .unwrap_or((0, 5000));
    let outbox_pending = state.store.count_outbox().map_err(map_err)?;
    let active_focus_session = state.store.active_focus_session().map_err(map_err)?;

    let local_token = state
        .bearer_token
        .clone()
        .or_else(|| state.display_local_token.clone())
        .unwrap_or_default();

    Ok(Json(StatusResponse {
        online: true,
        api_version: "1.0",
        tracking_paused: paused,
        sync_connected: last_sync.is_some() || state.sync_hub_running,
        sync_hub_running: state.sync_hub_running,
        sync_hub_urls,
        sync_hub_token: state.sync_hub_token.clone().unwrap_or_default(),
        sync_latency_ms: last_latency.or_else(|| last_sync.map(|_| 12)),
        last_sync_utc_ms: last_sync,
        clock_offset_ms,
        clock_uncert_ms,
        outbox_pending,
        sync_server_url: sync_url,
        local_api_url: state.bind_url.clone(),
        local_api_token: local_token,
        current_app_id: None,
        current_app_name: None,
        active_focus_session,
    }))
}

#[derive(Debug, Deserialize)]
struct DayQuery {
    date: Option<String>,
    devices: Option<String>,
    group_by: Option<String>,
    tz: Option<String>,
}

async fn get_day_stats(
    State(state): State<ApiState>,
    headers: HeaderMap,
    Query(q): Query<DayQuery>,
) -> Result<Json<sqrn_core::DayStats>, (StatusCode, String)> {
    check_auth(&state, &headers)?;
    let date = q
        .date
        .unwrap_or_else(|| Local::now().format("%Y-%m-%d").to_string());
    let tz = q.tz.unwrap_or_else(default_tz);
    let group_by = q
        .group_by
        .as_deref()
        .and_then(|s| GroupBy::from_str(s).ok())
        .unwrap_or(GroupBy::Category);
    let filter = parse_device_filter(q.devices.as_deref());
    let stats = state
        .store
        .get_day_stats(&date, &tz, group_by, filter.as_ref())
        .map_err(map_err)?;
    Ok(Json(stats))
}

#[derive(Debug, Deserialize)]
struct WeekQuery {
    week_start: String,
    devices: Option<String>,
    tz: Option<String>,
}

async fn get_week_stats(
    State(state): State<ApiState>,
    headers: HeaderMap,
    Query(q): Query<WeekQuery>,
) -> Result<Json<sqrn_core::WeekStats>, (StatusCode, String)> {
    check_auth(&state, &headers)?;
    let tz = q.tz.unwrap_or_else(default_tz);
    let filter = parse_device_filter(q.devices.as_deref());
    let stats = state
        .store
        .get_week_stats(&q.week_start, &tz, filter.as_ref())
        .map_err(map_err)?;
    Ok(Json(stats))
}

#[derive(Debug, Deserialize)]
struct MonthQuery {
    year: i32,
    month: u32,
    devices: Option<String>,
    tz: Option<String>,
}

async fn get_month_stats(
    State(state): State<ApiState>,
    headers: HeaderMap,
    Query(q): Query<MonthQuery>,
) -> Result<Json<sqrn_core::MonthStats>, (StatusCode, String)> {
    check_auth(&state, &headers)?;
    let tz = q.tz.unwrap_or_else(default_tz);
    let filter = parse_device_filter(q.devices.as_deref());
    let stats = state
        .store
        .get_month_stats(q.year, q.month, &tz, filter.as_ref())
        .map_err(map_err)?;
    Ok(Json(stats))
}

#[derive(Debug, Deserialize)]
struct YearQuery {
    year: i32,
    devices: Option<String>,
    tz: Option<String>,
}

async fn get_year_stats(
    State(state): State<ApiState>,
    headers: HeaderMap,
    Query(q): Query<YearQuery>,
) -> Result<Json<sqrn_core::YearStats>, (StatusCode, String)> {
    check_auth(&state, &headers)?;
    let tz = q.tz.unwrap_or_else(default_tz);
    let filter = parse_device_filter(q.devices.as_deref());
    let stats = state
        .store
        .get_year_stats(q.year, &tz, filter.as_ref())
        .map_err(map_err)?;
    Ok(Json(stats))
}

#[derive(Debug, Deserialize)]
struct RangeQuery {
    from: i64,
    to: i64,
    devices: Option<String>,
    tz: Option<String>,
}

async fn get_timeline(
    State(state): State<ApiState>,
    headers: HeaderMap,
    Query(q): Query<RangeQuery>,
) -> Result<Json<sqrn_core::TimelineResult>, (StatusCode, String)> {
    check_auth(&state, &headers)?;
    let filter = parse_device_filter(q.devices.as_deref());
    let tl = state
        .store
        .get_timeline(q.from, q.to, filter.as_ref())
        .map_err(map_err)?;
    Ok(Json(tl))
}

async fn get_summary(
    State(state): State<ApiState>,
    headers: HeaderMap,
    Query(q): Query<RangeQuery>,
) -> Result<Json<sqrn_core::SummaryReport>, (StatusCode, String)> {
    check_auth(&state, &headers)?;
    let tz = q.tz.unwrap_or_else(default_tz);
    let filter = parse_device_filter(q.devices.as_deref());
    let report = state
        .store
        .get_summary_report(q.from, q.to, &tz, filter.as_ref())
        .map_err(map_err)?;
    Ok(Json(report))
}

async fn get_confidence(
    State(state): State<ApiState>,
    headers: HeaderMap,
    Query(q): Query<RangeQuery>,
) -> Result<Json<sqrn_core::ConfidenceReport>, (StatusCode, String)> {
    check_auth(&state, &headers)?;
    let report = state
        .store
        .get_confidence_report(q.from, q.to)
        .map_err(map_err)?;
    Ok(Json(report))
}

#[derive(Debug, Deserialize)]
struct PatternsQuery {
    days: Option<u32>,
    tz: Option<String>,
}

async fn get_patterns(
    State(state): State<ApiState>,
    headers: HeaderMap,
    Query(q): Query<PatternsQuery>,
) -> Result<Json<sqrn_core::BehaviorPatterns>, (StatusCode, String)> {
    check_auth(&state, &headers)?;
    let tz = q.tz.unwrap_or_else(default_tz);
    let p = state
        .store
        .get_patterns(q.days.unwrap_or(14), &tz)
        .map_err(map_err)?;
    Ok(Json(p))
}

async fn list_devices(
    State(state): State<ApiState>,
    headers: HeaderMap,
) -> Result<Json<Vec<sqrn_core::Device>>, (StatusCode, String)> {
    check_auth(&state, &headers)?;
    Ok(Json(state.store.list_devices().map_err(map_err)?))
}

#[derive(Debug, Deserialize)]
struct PatchDeviceBody {
    visible_in_stats: bool,
}

async fn patch_device(
    State(state): State<ApiState>,
    headers: HeaderMap,
    Path(id): Path<String>,
    Json(body): Json<PatchDeviceBody>,
) -> Result<Json<sqrn_core::Device>, (StatusCode, String)> {
    check_auth(&state, &headers)?;
    let dev = state
        .store
        .set_device_visibility(&id, body.visible_in_stats)
        .map_err(map_err)?;
    Ok(Json(dev))
}

async fn list_categories(
    State(state): State<ApiState>,
    headers: HeaderMap,
) -> Result<Json<Vec<Category>>, (StatusCode, String)> {
    check_auth(&state, &headers)?;
    Ok(Json(state.store.list_categories().map_err(map_err)?))
}

#[derive(Debug, Deserialize)]
struct CategoryBody {
    name: String,
    icon_key: Option<String>,
    color_dark: String,
    color_light: Option<String>,
    sort_order: Option<i32>,
}

async fn create_category(
    State(state): State<ApiState>,
    headers: HeaderMap,
    Json(body): Json<CategoryBody>,
) -> Result<Json<Category>, (StatusCode, String)> {
    check_auth(&state, &headers)?;
    let cat = Category {
        category_id: format!("custom_{}", &new_uuid_v4()[..8]),
        name: body.name,
        icon_key: body.icon_key.unwrap_or_else(|| "cat_none".into()),
        color_dark: body.color_dark.clone(),
        color_light: body.color_light.unwrap_or(body.color_dark),
        sort_order: body.sort_order.unwrap_or(50),
        is_system: false,
        version: 1,
        deleted: false,
        updated_utc_ms: now_utc_ms(),
    };
    state.store.upsert_category(&cat, true).map_err(map_err)?;
    Ok(Json(cat))
}

async fn put_category(
    State(state): State<ApiState>,
    headers: HeaderMap,
    Path(id): Path<String>,
    Json(body): Json<CategoryBody>,
) -> Result<Json<Category>, (StatusCode, String)> {
    check_auth(&state, &headers)?;
    let existing = state
        .store
        .list_categories()
        .map_err(map_err)?
        .into_iter()
        .find(|c| c.category_id == id);
    let cat = Category {
        category_id: id,
        name: body.name,
        icon_key: body
            .icon_key
            .or_else(|| existing.as_ref().map(|e| e.icon_key.clone()))
            .unwrap_or_else(|| "cat_none".into()),
        color_dark: body.color_dark.clone(),
        color_light: body
            .color_light
            .or_else(|| existing.as_ref().map(|e| e.color_light.clone()))
            .unwrap_or(body.color_dark),
        sort_order: body
            .sort_order
            .or_else(|| existing.as_ref().map(|e| e.sort_order))
            .unwrap_or(50),
        is_system: existing.as_ref().is_some_and(|e| e.is_system),
        version: existing.map(|e| e.version + 1).unwrap_or(1),
        deleted: false,
        updated_utc_ms: now_utc_ms(),
    };
    state.store.upsert_category(&cat, true).map_err(map_err)?;
    Ok(Json(cat))
}

async fn delete_category(
    State(state): State<ApiState>,
    headers: HeaderMap,
    Path(id): Path<String>,
) -> Result<StatusCode, (StatusCode, String)> {
    check_auth(&state, &headers)?;
    let mut cat = state
        .store
        .list_categories()
        .map_err(map_err)?
        .into_iter()
        .find(|c| c.category_id == id)
        .ok_or_else(|| (StatusCode::NOT_FOUND, "category not found".into()))?;
    if cat.is_system {
        return Err((StatusCode::BAD_REQUEST, "cannot delete system category".into()));
    }
    cat.deleted = true;
    cat.version += 1;
    cat.updated_utc_ms = now_utc_ms();
    state.store.upsert_category(&cat, true).map_err(map_err)?;
    Ok(StatusCode::NO_CONTENT)
}

async fn list_app_overrides(
    State(state): State<ApiState>,
    headers: HeaderMap,
) -> Result<Json<Vec<AppOverride>>, (StatusCode, String)> {
    check_auth(&state, &headers)?;
    Ok(Json(state.store.list_app_overrides().map_err(map_err)?))
}

#[derive(Debug, Deserialize)]
struct AppOverrideBody {
    category_id: String,
    custom_color: Option<String>,
    display_name: Option<String>,
}

async fn put_app_override(
    State(state): State<ApiState>,
    headers: HeaderMap,
    Path(app_id): Path<String>,
    Json(body): Json<AppOverrideBody>,
) -> Result<Json<AppOverride>, (StatusCode, String)> {
    check_auth(&state, &headers)?;
    let existing = state.store.get_app_override(&app_id).map_err(map_err)?;
    let ov = AppOverride {
        app_id,
        category_id: body.category_id,
        custom_color: body.custom_color,
        display_name: body
            .display_name
            .or_else(|| existing.as_ref().and_then(|e| e.display_name.clone())),
        icon_cache_path: existing.as_ref().and_then(|e| e.icon_cache_path.clone()),
        is_manual: true,
        version: existing.map(|e| e.version + 1).unwrap_or(1),
        updated_utc_ms: now_utc_ms(),
    };
    state.store.upsert_app_override(&ov, true).map_err(map_err)?;
    Ok(Json(ov))
}

async fn get_app_icon(
    State(state): State<ApiState>,
    Path(app_id): Path<String>,
) -> impl IntoResponse {
    if let Ok(Some(ov)) = state.store.get_app_override(&app_id) {
        if let Some(path) = ov.icon_cache_path {
            if let Ok(bytes) = std::fs::read(&path) {
                return ([(header::CONTENT_TYPE, "image/png")], bytes).into_response();
            }
        }
    }
    StatusCode::NOT_FOUND.into_response()
}

async fn get_preferences(
    State(state): State<ApiState>,
    headers: HeaderMap,
) -> Result<Json<BTreeMap<String, String>>, (StatusCode, String)> {
    check_auth(&state, &headers)?;
    let map: BTreeMap<String, String> = state
        .store
        .list_preferences()
        .map_err(map_err)?
        .into_iter()
        .map(|p| (p.key, p.value))
        .collect();
    Ok(Json(map))
}

async fn put_preferences(
    State(state): State<ApiState>,
    headers: HeaderMap,
    Json(updates): Json<BTreeMap<String, serde_json::Value>>,
) -> Result<Json<BTreeMap<String, String>>, (StatusCode, String)> {
    check_auth(&state, &headers)?;
    for (k, v) in updates {
        let s = match v {
            serde_json::Value::String(s) => s,
            other => other.to_string(),
        };
        state.store.set_preference(&k, &s, true).map_err(map_err)?;
    }
    get_preferences(State(state), headers).await
}

async fn list_privacy_rules(
    State(state): State<ApiState>,
    headers: HeaderMap,
) -> Result<Json<Vec<PrivacyRule>>, (StatusCode, String)> {
    check_auth(&state, &headers)?;
    Ok(Json(state.store.list_privacy_rules(false).map_err(map_err)?))
}

#[derive(Debug, Deserialize)]
struct PrivacyRuleBody {
    name: String,
    mode: PrivacyAction,
    match_app_glob: Option<String>,
    match_title_rx: Option<String>,
    schedule: Option<sqrn_core::DailyScheduleWindow>,
    #[serde(default)]
    mask_title_only: bool,
    #[serde(default = "default_true")]
    enabled: bool,
}

fn default_true() -> bool {
    true
}

async fn create_privacy_rule(
    State(state): State<ApiState>,
    headers: HeaderMap,
    Json(body): Json<PrivacyRuleBody>,
) -> Result<Json<PrivacyRule>, (StatusCode, String)> {
    check_auth(&state, &headers)?;
    let rule = PrivacyRule {
        rule_id: new_uuid_v4(),
        name: body.name,
        mode: body.mode,
        match_app_glob: body.match_app_glob,
        match_title_rx: body.match_title_rx,
        schedule: body.schedule,
        mask_title_only: body.mask_title_only,
        enabled: body.enabled,
        version: 1,
        deleted: false,
        updated_utc_ms: now_utc_ms(),
    };
    state.store.upsert_privacy_rule(&rule, true).map_err(map_err)?;
    Ok(Json(rule))
}

#[derive(Debug, Deserialize)]
struct PatchPrivacyBody {
    mode: Option<PrivacyAction>,
    enabled: Option<bool>,
    name: Option<String>,
}

async fn patch_privacy_rule(
    State(state): State<ApiState>,
    headers: HeaderMap,
    Path(id): Path<String>,
    Json(body): Json<PatchPrivacyBody>,
) -> Result<Json<PrivacyRule>, (StatusCode, String)> {
    check_auth(&state, &headers)?;
    let mut rule = state
        .store
        .list_privacy_rules(false)
        .map_err(map_err)?
        .into_iter()
        .find(|r| r.rule_id == id)
        .ok_or_else(|| (StatusCode::NOT_FOUND, "privacy rule not found".into()))?;
    if let Some(m) = body.mode {
        rule.mode = m;
    }
    if let Some(e) = body.enabled {
        rule.enabled = e;
    }
    if let Some(n) = body.name {
        rule.name = n;
    }
    rule.version += 1;
    rule.updated_utc_ms = now_utc_ms();
    state.store.upsert_privacy_rule(&rule, true).map_err(map_err)?;
    Ok(Json(rule))
}

async fn delete_privacy_rule(
    State(state): State<ApiState>,
    headers: HeaderMap,
    Path(id): Path<String>,
) -> Result<StatusCode, (StatusCode, String)> {
    check_auth(&state, &headers)?;
    let mut rule = state
        .store
        .list_privacy_rules(false)
        .map_err(map_err)?
        .into_iter()
        .find(|r| r.rule_id == id)
        .ok_or_else(|| (StatusCode::NOT_FOUND, "privacy rule not found".into()))?;
    rule.deleted = true;
    rule.version += 1;
    rule.updated_utc_ms = now_utc_ms();
    state.store.upsert_privacy_rule(&rule, true).map_err(map_err)?;
    Ok(StatusCode::NO_CONTENT)
}

#[derive(Debug, Serialize)]
struct FocusRuleWithUsage {
    #[serde(flatten)]
    rule: FocusRule,
    used_today_min: Option<u32>,
}

async fn list_focus_rules(
    State(state): State<ApiState>,
    headers: HeaderMap,
) -> Result<Json<Vec<FocusRuleWithUsage>>, (StatusCode, String)> {
    check_auth(&state, &headers)?;
    let rules = state.store.list_focus_rules(false).map_err(map_err)?;
    let today = Local::now().format("%Y-%m-%d").to_string();
    let tz = default_tz();
    let stats = state
        .store
        .get_day_stats(&today, &tz, GroupBy::Category, None)
        .ok();

    let enriched = rules
        .into_iter()
        .map(|rule| {
            let used_today_min = match (&rule.condition, &stats) {
                (FocusCondition::DailyLimit { .. }, Some(st)) => {
                    let target = rule.target_apps.first().map(|s| s.as_str()).unwrap_or("");
                    let ms = match rule.target_kind {
                        FocusTargetKind::App => st
                            .apps
                            .iter()
                            .find(|a| a.app_id.eq_ignore_ascii_case(target))
                            .map(|a| a.duration_ms)
                            .unwrap_or(0),
                        FocusTargetKind::Category => st
                            .donut_slices
                            .iter()
                            .find(|s| s.id.eq_ignore_ascii_case(target))
                            .map(|s| s.duration_ms)
                            .unwrap_or(0),
                    };
                    Some((ms / 60_000).max(0) as u32)
                }
                _ => None,
            };
            FocusRuleWithUsage {
                rule,
                used_today_min,
            }
        })
        .collect();
    Ok(Json(enriched))
}

#[derive(Debug, Deserialize)]
struct FocusRuleBody {
    name: String,
    enforcement: EnforcementMode,
    target_kind: FocusTargetKind,
    target_apps: Vec<String>,
    condition: FocusCondition,
    #[serde(default = "default_ten")]
    nudge_delay_sec: u32,
    #[serde(default = "default_ten")]
    snooze_min: u32,
    #[serde(default = "default_true")]
    enabled: bool,
}

fn default_ten() -> u32 {
    10
}

async fn create_focus_rule(
    State(state): State<ApiState>,
    headers: HeaderMap,
    Json(body): Json<FocusRuleBody>,
) -> Result<Json<FocusRule>, (StatusCode, String)> {
    check_auth(&state, &headers)?;
    let rule = FocusRule {
        rule_id: new_uuid_v4(),
        name: body.name,
        enforcement: body.enforcement,
        target_kind: body.target_kind,
        target_apps: body.target_apps,
        condition: body.condition,
        nudge_delay_sec: body.nudge_delay_sec,
        snooze_min: body.snooze_min,
        enabled: body.enabled,
        version: 1,
        deleted: false,
        updated_utc_ms: now_utc_ms(),
    };
    state.store.upsert_focus_rule(&rule, true).map_err(map_err)?;
    Ok(Json(rule))
}

#[derive(Debug, Deserialize)]
struct PatchFocusBody {
    enforcement: Option<EnforcementMode>,
    enabled: Option<bool>,
    name: Option<String>,
    target_kind: Option<FocusTargetKind>,
    target_apps: Option<Vec<String>>,
    condition: Option<FocusCondition>,
    nudge_delay_sec: Option<u32>,
    snooze_min: Option<u32>,
}

async fn patch_focus_rule(
    State(state): State<ApiState>,
    headers: HeaderMap,
    Path(id): Path<String>,
    Json(body): Json<PatchFocusBody>,
) -> Result<Json<FocusRule>, (StatusCode, String)> {
    check_auth(&state, &headers)?;
    let mut rule = state
        .store
        .list_focus_rules(false)
        .map_err(map_err)?
        .into_iter()
        .find(|r| r.rule_id == id)
        .ok_or_else(|| (StatusCode::NOT_FOUND, "focus rule not found".into()))?;
    if let Some(e) = body.enforcement {
        rule.enforcement = e;
    }
    if let Some(en) = body.enabled {
        rule.enabled = en;
    }
    if let Some(n) = body.name {
        rule.name = n;
    }
    if let Some(tk) = body.target_kind {
        rule.target_kind = tk;
    }
    if let Some(ta) = body.target_apps {
        rule.target_apps = ta;
    }
    if let Some(cond) = body.condition {
        rule.condition = cond;
    }
    if let Some(d) = body.nudge_delay_sec {
        rule.nudge_delay_sec = d;
    }
    if let Some(s) = body.snooze_min {
        rule.snooze_min = s;
    }
    rule.version += 1;
    rule.updated_utc_ms = now_utc_ms();
    state.store.upsert_focus_rule(&rule, true).map_err(map_err)?;
    Ok(Json(rule))
}

async fn delete_focus_rule(
    State(state): State<ApiState>,
    headers: HeaderMap,
    Path(id): Path<String>,
) -> Result<StatusCode, (StatusCode, String)> {
    check_auth(&state, &headers)?;
    let mut rule = state
        .store
        .list_focus_rules(false)
        .map_err(map_err)?
        .into_iter()
        .find(|r| r.rule_id == id)
        .ok_or_else(|| (StatusCode::NOT_FOUND, "focus rule not found".into()))?;
    rule.deleted = true;
    rule.version += 1;
    rule.updated_utc_ms = now_utc_ms();
    state.store.upsert_focus_rule(&rule, true).map_err(map_err)?;
    Ok(StatusCode::NO_CONTENT)
}

#[derive(Debug, Deserialize)]
struct StartFocusBody {
    #[serde(default = "default_profile")]
    profile: String,
    duration_min: Option<u32>,
}

fn default_profile() -> String {
    "deep_work".into()
}

async fn start_focus(
    State(state): State<ApiState>,
    headers: HeaderMap,
    Json(body): Json<StartFocusBody>,
) -> Result<Json<sqrn_core::FocusSession>, (StatusCode, String)> {
    check_auth(&state, &headers)?;
    let sess = state
        .store
        .start_focus_session(&body.profile, body.duration_min)
        .map_err(map_err)?;
    Ok(Json(sess))
}

async fn stop_focus(
    State(state): State<ApiState>,
    headers: HeaderMap,
) -> Result<Json<serde_json::Value>, (StatusCode, String)> {
    check_auth(&state, &headers)?;
    let stopped = state.store.stop_focus_session().map_err(map_err)?;
    Ok(Json(serde_json::json!({ "stopped": stopped })))
}

#[derive(Debug, Deserialize)]
struct PauseBody {
    paused: bool,
}

async fn set_tracking_pause(
    State(state): State<ApiState>,
    headers: HeaderMap,
    Json(body): Json<PauseBody>,
) -> Result<Json<serde_json::Value>, (StatusCode, String)> {
    check_auth(&state, &headers)?;
    state
        .store
        .set_sync_state("tracking_paused", if body.paused { "true" } else { "false" })
        .map_err(map_err)?;
    Ok(Json(serde_json::json!({ "tracking_paused": body.paused })))
}

async fn trigger_sync_now(
    State(state): State<ApiState>,
    headers: HeaderMap,
) -> Result<Json<serde_json::Value>, (StatusCode, String)> {
    check_auth(&state, &headers)?;
    let Some(tx) = state.sync_trigger.as_ref() else {
        return Ok(Json(serde_json::json!({
            "ok": false,
            "error": "sync loop not active"
        })));
    };
    let (reply_tx, reply_rx) = tokio::sync::oneshot::channel();
    if tx.send(reply_tx).await.is_err() {
        return Ok(Json(serde_json::json!({
            "ok": false,
            "error": "sync channel closed"
        })));
    }
    match tokio::time::timeout(std::time::Duration::from_secs(12), reply_rx).await {
        Ok(Ok(Ok(report))) => Ok(Json(report)),
        Ok(Ok(Err(err))) => Ok(Json(serde_json::json!({ "ok": false, "error": err }))),
        _ => Ok(Json(serde_json::json!({ "ok": false, "error": "sync timed out" }))),
    }
}

#[derive(Debug, Deserialize)]
struct SyncConfigBody {
    sync_server_url: Option<String>,
    sync_token: Option<String>,
}

async fn put_sync_config(
    State(state): State<ApiState>,
    headers: HeaderMap,
    Json(body): Json<SyncConfigBody>,
) -> Result<Json<serde_json::Value>, (StatusCode, String)> {
    check_auth(&state, &headers)?;
    if let Some(url) = body.sync_server_url {
        let trimmed = url.trim().to_string();
        state
            .store
            .set_preference("sync_server_url", &trimmed, false)
            .map_err(map_err)?;
    }
    if let Some(tok) = body.sync_token {
        state
            .store
            .set_sync_state("sync_remote_token", tok.trim())
            .map_err(map_err)?;
    }
    Ok(Json(serde_json::json!({ "ok": true })))
}

#[cfg(test)]
mod tests {
    use super::*;
    use axum::body::Body;
    use axum::http::Request;
    use tower::ServiceExt;

    #[tokio::test]
    async fn api_endpoints_in_process_roundtrip() {
        let store = Arc::new(SqrnStore::open_in_memory().unwrap());
        let app = build_api_router(ApiState::new(
            store,
            None,
            "http://127.0.0.1:47820".into(),
        ));

        // 1. Status
        let resp = app
            .clone()
            .oneshot(Request::builder().uri("/api/v1/status").body(Body::empty()).unwrap())
            .await
            .unwrap();
        assert_eq!(resp.status(), StatusCode::OK);

        // 2. Categories seeded (13 including uncategorized)
        let resp = app
            .clone()
            .oneshot(Request::builder().uri("/api/v1/categories").body(Body::empty()).unwrap())
            .await
            .unwrap();
        assert_eq!(resp.status(), StatusCode::OK);
        let bytes = axum::body::to_bytes(resp.into_body(), 1024 * 1024).await.unwrap();
        let cats: Vec<Category> = serde_json::from_slice(&bytes).unwrap();
        assert_eq!(cats.len(), 13);

        // 3. Create Focus rule (Soft Nudge -> patch to Hard Block)
        let create_body = serde_json::json!({
            "name": "YouTube Limit",
            "enforcement": "soft_nudge",
            "target_kind": "app",
            "target_apps": ["*youtube*"],
            "condition": { "type": "daily_limit", "max_minutes": 45 }
        });
        let resp = app
            .clone()
            .oneshot(
                Request::builder()
                    .method("POST")
                    .uri("/api/v1/rules/focus")
                    .header("content-type", "application/json")
                    .body(Body::from(create_body.to_string()))
                    .unwrap(),
            )
            .await
            .unwrap();
        assert_eq!(resp.status(), StatusCode::OK);
        let bytes = axum::body::to_bytes(resp.into_body(), 1024 * 1024).await.unwrap();
        let created: FocusRule = serde_json::from_slice(&bytes).unwrap();
        assert_eq!(created.enforcement, EnforcementMode::SoftNudge);

        // 4. Patch to Hard Block
        let patch_body = serde_json::json!({ "enforcement": "hard_block" });
        let resp = app
            .clone()
            .oneshot(
                Request::builder()
                    .method("PATCH")
                    .uri(format!("/api/v1/rules/focus/{}", created.rule_id))
                    .header("content-type", "application/json")
                    .body(Body::from(patch_body.to_string()))
                    .unwrap(),
            )
            .await
            .unwrap();
        assert_eq!(resp.status(), StatusCode::OK);
        let bytes = axum::body::to_bytes(resp.into_body(), 1024 * 1024).await.unwrap();
        let patched: FocusRule = serde_json::from_slice(&bytes).unwrap();
        assert_eq!(patched.enforcement, EnforcementMode::HardBlock);
    }
}
