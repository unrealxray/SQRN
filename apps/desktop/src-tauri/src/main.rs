#![cfg_attr(not(debug_assertions), windows_subsystem = "windows")]

use std::net::SocketAddr;
use std::path::PathBuf;
use std::sync::{Arc, Mutex};

use sqrn_collector_win::{win32, CollectorConfig, CollectorEvent, WindowsCollector};
use sqrn_core::{new_uuid_v4, SqrnStore};
use tauri::{
    image::Image,
    menu::{Menu, MenuItem},
    tray::{MouseButton, MouseButtonState, TrayIconBuilder, TrayIconEvent},
    AppHandle, Manager, State, WebviewUrl, WebviewWindowBuilder, WindowEvent,
};
use tokio::sync::watch;
use tracing::{info, warn};

struct DesktopState {
    store: Arc<SqrnStore>,
    collector: Arc<WindowsCollector>,
    shutdown_tx: watch::Sender<bool>,
    pending_nudge_hwnd: Mutex<Option<isize>>,
}

fn default_data_dir() -> PathBuf {
    if let Ok(local) = std::env::var("LOCALAPPDATA") {
        PathBuf::from(local).join("SQRN")
    } else {
        PathBuf::from(".")
    }
}

fn resolve_db_path() -> PathBuf {
    if let Ok(explicit) = std::env::var("SQRN_DB_PATH") {
        PathBuf::from(explicit)
    } else {
        default_data_dir().join("sqrn.db")
    }
}

fn url_encode_simple(raw: &str) -> String {
    let mut out = String::with_capacity(raw.len());
    for b in raw.bytes() {
        match b {
            b'A'..=b'Z' | b'a'..=b'z' | b'0'..=b'9' | b'-' | b'_' | b'.' | b'~' => {
                out.push(b as char);
            }
            _ => out.push_str(&format!("%{:02X}", b)),
        }
    }
    out
}

fn show_main_window(app: &AppHandle) {
    if let Some(tray_win) = app.get_webview_window("tray") {
        let _ = tray_win.hide();
    }
    if let Some(win) = app.get_webview_window("main") {
        let _ = win.show();
        let _ = win.unminimize();
        let _ = win.set_focus();
    }
}

fn toggle_tray_popover(app: &AppHandle) {
    if let Some(win) = app.get_webview_window("tray") {
        if win.is_visible().unwrap_or(false) {
            let _ = win.hide();
        } else {
            let _ = win.show();
            let _ = win.set_focus();
        }
        return;
    }

    if let Ok(win) = WebviewWindowBuilder::new(
        app,
        "tray",
        WebviewUrl::App("index.html?view=tray".into()),
    )
    .title("SQRN Tray")
    .inner_size(356.0, 430.0)
    .resizable(false)
    .decorations(false)
    .always_on_top(true)
    .skip_taskbar(true)
    .center()
    .build()
    {
        let _ = win.set_focus();
    }
}

fn open_nudge_window(
    app: &AppHandle,
    app_id: &str,
    app_name: &str,
    rule_id: &str,
    used_today_min: u32,
) {
    if let Some(existing) = app.get_webview_window("nudge") {
        let _ = existing.show();
        let _ = existing.unminimize();
        let _ = existing.set_always_on_top(true);
        return;
    }

    let query = format!(
        "index.html?view=nudge&app={}&name={}&rule={}&used={}",
        url_encode_simple(app_id),
        url_encode_simple(app_name),
        url_encode_simple(rule_id),
        used_today_min
    );

    // Use focused(false) + always_on_top(true) without set_focus() so tao never triggers
    // its Windows SendInput(VK_LMENU) foreground-stealing hack (which can pop menus / Start).
    let _ = WebviewWindowBuilder::new(app, "nudge", WebviewUrl::App(query.into()))
        .title("SQRN Soft Nudge")
        .inner_size(450.0, 390.0)
        .resizable(false)
        .decorations(false)
        .focused(false)
        .always_on_top(true)
        .skip_taskbar(true)
        .center()
        .build();
}

#[tauri::command]
fn open_main_window(app: AppHandle) {
    show_main_window(&app);
}

#[tauri::command]
fn quit_app(app: AppHandle, state: State<'_, DesktopState>) {
    let _ = state.shutdown_tx.send(true);
    let _ = state.collector.flush_shutdown();
    app.exit(0);
}

#[tauri::command]
fn grant_snooze(
    app: AppHandle,
    state: State<'_, DesktopState>,
    rule_id: String,
    minutes: u32,
) {
    state
        .collector
        .grant_soft_nudge_snooze(&rule_id, minutes.max(1));
    if let Some(win) = app.get_webview_window("nudge") {
        let _ = win.close();
    }
}

#[tauri::command]
fn close_nudge_target(app: AppHandle, state: State<'_, DesktopState>, _app_id: String) {
    if let Ok(mut guard) = state.pending_nudge_hwnd.lock() {
        if let Some(hwnd) = guard.take() {
            let _ = win32::enforce_hard_block_window(hwnd);
        }
    }
    state.collector.clear_nudge_cooldowns();
    if let Some(win) = app.get_webview_window("nudge") {
        let _ = win.close();
    }
}

fn main() {
    tracing_subscriber::fmt()
        .with_env_filter(
            tracing_subscriber::EnvFilter::try_from_default_env()
                .unwrap_or_else(|_| "sqrn_desktop=info,sqrn_collector_win=info,sqrn_api=info".into()),
        )
        .init();

    let data_dir = default_data_dir();
    let _ = std::fs::create_dir_all(&data_dir);
    let db_path = resolve_db_path();
    if let Some(parent) = db_path.parent() {
        let _ = std::fs::create_dir_all(parent);
    }

    let store = Arc::new(SqrnStore::open(&db_path).expect("failed to open SQRN SQLite database"));

    let device_id = store
        .get_sync_state("local_device_id")
        .ok()
        .flatten()
        .unwrap_or_else(|| {
            let id = new_uuid_v4();
            let _ = store.set_sync_state("local_device_id", &id);
            id
        });

    let mut collector_cfg = CollectorConfig::default_for_local_pc(data_dir.join("icons"));
    collector_cfg.device_id = device_id;

    let collector =
        Arc::new(WindowsCollector::new(store.clone(), collector_cfg).expect("collector init failed"));
    let (shutdown_tx, shutdown_rx) = watch::channel(false);

    let desktop_state = DesktopState {
        store: store.clone(),
        collector: collector.clone(),
        shutdown_tx: shutdown_tx.clone(),
        pending_nudge_hwnd: Mutex::new(None),
    };

    tauri::Builder::default()
        .manage(desktop_state)
        .invoke_handler(tauri::generate_handler![
            open_main_window,
            quit_app,
            grant_snooze,
            close_nudge_target
        ])
        .setup(move |app| {
            // 1. Embedded loopback Personal REST API (127.0.0.1:47820)
            let api_store = store.clone();
            tauri::async_runtime::spawn(async move {
                let addr: SocketAddr = "127.0.0.1:47820".parse().unwrap();
                info!("SQRN embedded Personal API listening on http://{addr}");
                if let Err(e) = sqrn_api::serve_loopback(api_store, addr, None).await {
                    warn!("Embedded local API not bound ({e}) — continuing with external API or demo");
                }
            });

            // 2. Windows 11 Foreground/AFK/Blocking Collector
            let coll_task = collector.clone();
            tauri::async_runtime::spawn(async move {
                coll_task.run_loop(shutdown_rx).await;
            });

            // 3. Soft Nudge event watcher -> opens always-on-top Nudge window
            let mut events_rx = collector.subscribe();
            let nudge_app = app.handle().clone();
            tauri::async_runtime::spawn(async move {
                while let Ok(evt) = events_rx.recv().await {
                    if let CollectorEvent::SoftNudgeTriggered {
                        rule_id,
                        app_id,
                        app_name,
                        used_today_min,
                        hwnd_raw,
                        ..
                    } = evt
                    {
                        if let Some(st) = nudge_app.try_state::<DesktopState>() {
                            if let Ok(mut guard) = st.pending_nudge_hwnd.lock() {
                                *guard = Some(hwnd_raw);
                            }
                        }
                        open_nudge_window(&nudge_app, &app_id, &app_name, &rule_id, used_today_min);
                    }
                }
            });

            // 4. Native Windows 11 System Tray icon & menu
            let open_item = MenuItem::with_id(app, "open", "Open SQRN", true, None::<&str>)?;
            let focus_item =
                MenuItem::with_id(app, "focus", "Start 45m Focus", true, None::<&str>)?;
            let pause_item =
                MenuItem::with_id(app, "pause", "Toggle Pause Tracking", true, None::<&str>)?;
            let quit_item = MenuItem::with_id(app, "quit", "Quit SQRN", true, None::<&str>)?;
            let menu = Menu::with_items(app, &[&open_item, &focus_item, &pause_item, &quit_item])?;

            let tray_icon = Image::from_bytes(include_bytes!("../icons/tray.png"))?;

            TrayIconBuilder::with_id("sqrn-tray")
                .icon(tray_icon)
                .tooltip("SQRN — Screen Quality & Routine Navigator")
                .menu(&menu)
                .show_menu_on_left_click(false)
                .on_menu_event(|app, event| match event.id.as_ref() {
                    "open" => show_main_window(app),
                    "focus" => {
                        if let Some(st) = app.try_state::<DesktopState>() {
                            let _ = st.store.start_focus_session("deep_work", Some(45));
                        }
                    }
                    "pause" => {
                        if let Some(st) = app.try_state::<DesktopState>() {
                            let currently_paused = st
                                .store
                                .get_sync_state("tracking_paused")
                                .ok()
                                .flatten()
                                .is_some_and(|v| v.eq_ignore_ascii_case("true"));
                            let _ = st.store.set_sync_state(
                                "tracking_paused",
                                if currently_paused { "false" } else { "true" },
                            );
                        }
                    }
                    "quit" => {
                        if let Some(st) = app.try_state::<DesktopState>() {
                            let _ = st.shutdown_tx.send(true);
                            let _ = st.collector.flush_shutdown();
                        }
                        app.exit(0);
                    }
                    _ => {}
                })
                .on_tray_icon_event(|tray, event| {
                    if let TrayIconEvent::Click {
                        button: MouseButton::Left,
                        button_state: MouseButtonState::Up,
                        ..
                    } = event
                    {
                        toggle_tray_popover(tray.app_handle());
                    }
                })
                .build(app)?;

            Ok(())
        })
        .on_window_event(|window, event| {
            if window.label() == "main" {
                if let WindowEvent::CloseRequested { api, .. } = event {
                    api.prevent_close();
                    let _ = window.hide();
                }
            }
        })
        .run(tauri::generate_context!())
        .expect("error while running SQRN desktop application");
}
