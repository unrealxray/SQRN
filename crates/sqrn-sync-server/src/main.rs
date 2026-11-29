use std::net::SocketAddr;
use std::sync::Arc;

use sqrn_sync_server::{build_router, SqliteSyncStore, SyncAppState};
use tracing::info;

#[tokio::main]
async fn main() -> anyhow::Result<()> {
    tracing_subscriber::fmt()
        .with_env_filter(
            tracing_subscriber::EnvFilter::try_from_default_env()
                .unwrap_or_else(|_| "sqrn_sync_server=info".into()),
        )
        .init();

    let db_path =
        std::env::var("SQRN_SYNC_DB").unwrap_or_else(|_| "sqrn_sync_server.db".to_string());
    let addr: SocketAddr = std::env::var("SQRN_SYNC_ADDR")
        .unwrap_or_else(|_| "127.0.0.1:47821".to_string())
        .parse()?;
    let token = std::env::var("SQRN_SYNC_TOKEN").ok();

    let store = Arc::new(SqliteSyncStore::open(&db_path)?);
    let app = build_router(SyncAppState::new(store, token));
    info!("SQRN Sync Server listening on http://{addr}");
    let listener = tokio::net::TcpListener::bind(addr).await?;
    axum::serve(listener, app).await?;
    Ok(())
}
