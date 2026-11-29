pub mod store;

use std::sync::Arc;

use axum::{
    extract::{
        ws::{Message, WebSocket, WebSocketUpgrade},
        Query, State,
    },
    http::{HeaderMap, StatusCode},
    response::IntoResponse,
    routing::{get, post},
    Json, Router,
};
use futures_util::StreamExt;
use serde::{Deserialize, Serialize};
use tokio::sync::broadcast;
use tower_http::cors::CorsLayer;

use sqrn_core::{now_utc_ms, Device, SyncDeltaPayload};
pub use store::{PushBatch, PushResult, SqliteSyncStore, SyncStore};

#[derive(Clone)]
pub struct SyncAppState {
    pub store: Arc<dyn SyncStore>,
    pub auth_token: Option<String>,
    pub wakeup_tx: broadcast::Sender<u64>,
}

impl SyncAppState {
    pub fn new(store: Arc<dyn SyncStore>, auth_token: Option<String>) -> Self {
        let (wakeup_tx, _) = broadcast::channel(128);
        Self {
            store,
            auth_token,
            wakeup_tx,
        }
    }
}

#[derive(Debug, Serialize, Deserialize)]
pub struct HealthResponse {
    pub status: String,
    pub schema_version: u32,
    pub server_utc_ms: i64,
}

#[derive(Debug, Serialize, Deserialize)]
pub struct SntpTimeResponse {
    pub t2_server_recv_ms: i64,
    pub t3_server_send_ms: i64,
}

#[derive(Debug, Deserialize)]
pub struct PullQuery {
    #[serde(default)]
    pub since_cursor: u64,
    pub exclude_device: Option<String>,
    pub limit: Option<usize>,
}

pub fn build_router(state: SyncAppState) -> Router {
    Router::new()
        .route("/v1/health", get(health))
        .route("/v1/time", get(sntp_time))
        .route("/v1/devices/register", post(register_device))
        .route("/v1/sync/push", post(sync_push))
        .route("/v1/sync/pull", get(sync_pull))
        .route("/v1/sync/stream", get(sync_stream))
        .layer(CorsLayer::permissive())
        .with_state(state)
}

fn check_auth(state: &SyncAppState, headers: &HeaderMap) -> Result<(), StatusCode> {
    let Some(expected) = state.auth_token.as_deref().filter(|s| !s.is_empty()) else {
        return Ok(());
    };
    let provided = headers
        .get(axum::http::header::AUTHORIZATION)
        .and_then(|v| v.to_str().ok())
        .and_then(|s| s.strip_prefix("Bearer "));
    if provided == Some(expected) {
        Ok(())
    } else {
        Err(StatusCode::UNAUTHORIZED)
    }
}

async fn health() -> Json<HealthResponse> {
    Json(HealthResponse {
        status: "ok".to_string(),
        schema_version: 2,
        server_utc_ms: now_utc_ms(),
    })
}

async fn sntp_time() -> Json<SntpTimeResponse> {
    let t2 = now_utc_ms();
    let t3 = now_utc_ms();
    Json(SntpTimeResponse {
        t2_server_recv_ms: t2,
        t3_server_send_ms: t3,
    })
}

async fn register_device(
    State(state): State<SyncAppState>,
    headers: HeaderMap,
    Json(device): Json<Device>,
) -> Result<Json<serde_json::Value>, StatusCode> {
    check_auth(&state, &headers)?;
    let cursor = state
        .store
        .register_device(device)
        .await
        .map_err(|_| StatusCode::INTERNAL_SERVER_ERROR)?;
    let _ = state.wakeup_tx.send(cursor);
    Ok(Json(serde_json::json!({ "ok": true, "cursor": cursor })))
}

async fn sync_push(
    State(state): State<SyncAppState>,
    headers: HeaderMap,
    Json(batch): Json<PushBatch>,
) -> Result<Json<PushResult>, StatusCode> {
    check_auth(&state, &headers)?;
    let res = state
        .store
        .apply_push(batch)
        .await
        .map_err(|_| StatusCode::INTERNAL_SERVER_ERROR)?;
    if res.accepted > 0 {
        let _ = state.wakeup_tx.send(res.latest_cursor);
    }
    Ok(Json(res))
}

async fn sync_pull(
    State(state): State<SyncAppState>,
    headers: HeaderMap,
    Query(q): Query<PullQuery>,
) -> Result<Json<SyncDeltaPayload>, StatusCode> {
    check_auth(&state, &headers)?;
    let delta = state
        .store
        .pull_delta(
            q.since_cursor,
            q.exclude_device.as_deref(),
            q.limit.unwrap_or(500),
        )
        .await
        .map_err(|_| StatusCode::INTERNAL_SERVER_ERROR)?;
    Ok(Json(delta))
}

async fn sync_stream(
    State(state): State<SyncAppState>,
    headers: HeaderMap,
    ws: WebSocketUpgrade,
) -> Result<impl IntoResponse, StatusCode> {
    check_auth(&state, &headers)?;
    Ok(ws.on_upgrade(move |socket| handle_ws(socket, state)))
}

async fn handle_ws(mut socket: WebSocket, state: SyncAppState) {
    let mut rx = state.wakeup_tx.subscribe();
    loop {
        tokio::select! {
            Ok(cursor) = rx.recv() => {
                let msg = serde_json::json!({ "type": "delta_available", "cursor": cursor }).to_string();
                if socket.send(Message::Text(msg.into())).await.is_err() {
                    break;
                }
            }
            incoming = socket.next() => {
                match incoming {
                    Some(Ok(Message::Close(_))) | None | Some(Err(_)) => break,
                    _ => {}
                }
            }
        }
    }
}
