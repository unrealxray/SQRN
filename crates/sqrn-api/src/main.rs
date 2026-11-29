use std::net::SocketAddr;
use std::sync::Arc;

use sqrn_api::{build_api_router, ApiState};
use sqrn_core::SqrnStore;
use tracing::info;

#[tokio::main]
async fn main() -> anyhow::Result<()> {
    tracing_subscriber::fmt()
        .with_env_filter(
            tracing_subscriber::EnvFilter::try_from_default_env()
                .unwrap_or_else(|_| "sqrn_api=info".into()),
        )
        .init();

    let db_path = std::env::var("SQRN_DB_PATH").unwrap_or_else(|_| default_db_path());
    let addr: SocketAddr = std::env::var("SQRN_API_ADDR")
        .unwrap_or_else(|_| "127.0.0.1:47820".to_string())
        .parse()?;
    let token = std::env::var("SQRN_API_TOKEN").ok();

    let store = Arc::new(SqrnStore::open(&db_path)?);
    let url = format!("http://{addr}");
    let app = build_api_router(ApiState::new(store, token, url.clone()));

    info!("SQRN Local Personal API listening on {url} (db: {db_path})");
    let listener = tokio::net::TcpListener::bind(addr).await?;
    axum::serve(listener, app).await?;
    Ok(())
}

fn default_db_path() -> String {
    if let Ok(local) = std::env::var("LOCALAPPDATA") {
        format!("{local}\\SQRN\\sqrn.db")
    } else {
        "sqrn.db".to_string()
    }
}
