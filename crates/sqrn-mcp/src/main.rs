use std::collections::BTreeSet;
use std::io::{self, BufRead, Write};
use std::str::FromStr;

use chrono::{Datelike, Local};
use serde_json::{json, Value};

use sqrn_core::{GroupBy, SqrnStore};

fn resolve_db_path(args: &[String]) -> String {
    let mut i = 1;
    while i < args.len() {
        if args[i] == "--db" && i + 1 < args.len() {
            let val = &args[i + 1];
            if val != "auto" {
                return val.clone();
            }
        }
        i += 1;
    }
    if let Ok(env_p) = std::env::var("SQRN_DB_PATH") {
        if !env_p.is_empty() {
            return env_p;
        }
    }
    if let Ok(local) = std::env::var("LOCALAPPDATA") {
        format!("{local}\\SQRN\\sqrn.db")
    } else {
        "sqrn.db".to_string()
    }
}

fn tool_definitions() -> Value {
    json!({
        "tools": [
            {
                "name": "sqrn_get_stats",
                "description": "Get privacy-filtered screen time statistics for day, week, month, or year.",
                "inputSchema": {
                    "type": "object",
                    "properties": {
                        "period": { "type": "string", "enum": ["day", "week", "month", "year"] },
                        "date": { "type": "string", "description": "YYYY-MM-DD (or YYYY for year, YYYY-MM for month)" },
                        "devices": { "type": "array", "items": { "type": "string" } },
                        "group_by": { "type": "string", "enum": ["category", "app"] },
                        "tz": { "type": "string", "description": "IANA timezone, e.g. Asia/Shanghai" }
                    },
                    "required": ["period"]
                }
            },
            {
                "name": "sqrn_get_summary",
                "description": "Get Device Time vs Unique Active Time, overlap, top apps, context switches and confidence for a UTC ms range.",
                "inputSchema": {
                    "type": "object",
                    "properties": {
                        "from_utc_ms": { "type": "integer" },
                        "to_utc_ms": { "type": "integer" },
                        "tz": { "type": "string" }
                    },
                    "required": ["from_utc_ms", "to_utc_ms"]
                }
            },
            {
                "name": "sqrn_get_patterns",
                "description": "Analyze peak focus hours, deep-work blocks and habitual app transitions.",
                "inputSchema": {
                    "type": "object",
                    "properties": {
                        "days": { "type": "integer", "default": 14 },
                        "tz": { "type": "string" }
                    }
                }
            },
            {
                "name": "sqrn_get_confidence_report",
                "description": "Return Data Confidence score and flagged low-confidence anomalies for a UTC ms range.",
                "inputSchema": {
                    "type": "object",
                    "properties": {
                        "from_utc_ms": { "type": "integer" },
                        "to_utc_ms": { "type": "integer" }
                    },
                    "required": ["from_utc_ms", "to_utc_ms"]
                }
            },
            {
                "name": "sqrn_list_devices",
                "description": "List all registered devices, visibility flags, sync status and clock offsets.",
                "inputSchema": { "type": "object", "properties": {} }
            },
            {
                "name": "sqrn_manage_focus",
                "description": "Check, start or stop a local Focus Session.",
                "inputSchema": {
                    "type": "object",
                    "properties": {
                        "action": { "type": "string", "enum": ["status", "start", "stop"] },
                        "duration_min": { "type": "integer" },
                        "profile": { "type": "string" }
                    },
                    "required": ["action"]
                }
            }
        ]
    })
}

fn handle_tool_call(store: &SqrnStore, name: &str, args: &Value) -> anyhow::Result<Value> {
    let default_tz = || -> String {
        match Local::now().offset().local_minus_utc() / 60 {
            480 => "Asia/Shanghai".into(),
            300 => "Asia/Ashgabat".into(),
            180 => "Europe/Moscow".into(),
            _ => "UTC".into(),
        }
    };
    let tz = args
        .get("tz")
        .and_then(|v| v.as_str())
        .map(String::from)
        .unwrap_or_else(default_tz);

    match name {
        "sqrn_get_stats" => {
            let period = args
                .get("period")
                .and_then(|v| v.as_str())
                .unwrap_or("day");
            let devices: Option<BTreeSet<String>> = args.get("devices").and_then(|v| {
                v.as_array().map(|arr| {
                    arr.iter()
                        .filter_map(|x| x.as_str().map(String::from))
                        .collect()
                })
            });
            let today = Local::now().date_naive();
            match period {
                "day" => {
                    let date = args
                        .get("date")
                        .and_then(|v| v.as_str())
                        .map(String::from)
                        .unwrap_or_else(|| today.format("%Y-%m-%d").to_string());
                    let gb = args
                        .get("group_by")
                        .and_then(|v| v.as_str())
                        .and_then(|s| GroupBy::from_str(s).ok())
                        .unwrap_or(GroupBy::Category);
                    Ok(serde_json::to_value(store.get_day_stats(
                        &date,
                        &tz,
                        gb,
                        devices.as_ref(),
                    )?)?)
                }
                "week" => {
                    let ws = args
                        .get("date")
                        .and_then(|v| v.as_str())
                        .map(String::from)
                        .unwrap_or_else(|| {
                            let wd = today.weekday().num_days_from_monday() as u64;
                            today
                                .checked_sub_days(chrono::Days::new(wd))
                                .unwrap_or(today)
                                .format("%Y-%m-%d")
                                .to_string()
                        });
                    Ok(serde_json::to_value(store.get_week_stats(
                        &ws,
                        &tz,
                        devices.as_ref(),
                    )?)?)
                }
                "month" => {
                    let (y, m) = if let Some(d) = args.get("date").and_then(|v| v.as_str()) {
                        let parts: Vec<&str> = d.split('-').collect();
                        (
                            parts.first().and_then(|x| x.parse().ok()).unwrap_or(today.year()),
                            parts.get(1).and_then(|x| x.parse().ok()).unwrap_or(today.month()),
                        )
                    } else {
                        (today.year(), today.month())
                    };
                    Ok(serde_json::to_value(store.get_month_stats(
                        y,
                        m,
                        &tz,
                        devices.as_ref(),
                    )?)?)
                }
                "year" => {
                    let y = args
                        .get("date")
                        .and_then(|v| v.as_str())
                        .and_then(|s| s.split('-').next())
                        .and_then(|x| x.parse().ok())
                        .unwrap_or(today.year());
                    Ok(serde_json::to_value(store.get_year_stats(
                        y,
                        &tz,
                        devices.as_ref(),
                    )?)?)
                }
                other => anyhow::bail!("unsupported period: {other}"),
            }
        }
        "sqrn_get_summary" => {
            let from = args
                .get("from_utc_ms")
                .and_then(|v| v.as_i64())
                .ok_or_else(|| anyhow::anyhow!("missing from_utc_ms"))?;
            let to = args
                .get("to_utc_ms")
                .and_then(|v| v.as_i64())
                .ok_or_else(|| anyhow::anyhow!("missing to_utc_ms"))?;
            Ok(serde_json::to_value(
                store.get_summary_report(from, to, &tz, None)?,
            )?)
        }
        "sqrn_get_patterns" => {
            let days = args.get("days").and_then(|v| v.as_u64()).unwrap_or(14) as u32;
            Ok(serde_json::to_value(store.get_patterns(days, &tz)?)?)
        }
        "sqrn_get_confidence_report" => {
            let from = args
                .get("from_utc_ms")
                .and_then(|v| v.as_i64())
                .ok_or_else(|| anyhow::anyhow!("missing from_utc_ms"))?;
            let to = args
                .get("to_utc_ms")
                .and_then(|v| v.as_i64())
                .ok_or_else(|| anyhow::anyhow!("missing to_utc_ms"))?;
            Ok(serde_json::to_value(
                store.get_confidence_report(from, to)?,
            )?)
        }
        "sqrn_list_devices" => Ok(serde_json::to_value(store.list_devices()?)?),
        "sqrn_manage_focus" => {
            let action = args
                .get("action")
                .and_then(|v| v.as_str())
                .unwrap_or("status");
            match action {
                "status" => Ok(serde_json::to_value(store.active_focus_session()?)?),
                "start" => {
                    let profile = args
                        .get("profile")
                        .and_then(|v| v.as_str())
                        .unwrap_or("deep_work");
                    let dur = args
                        .get("duration_min")
                        .and_then(|v| v.as_u64())
                        .map(|d| d as u32);
                    Ok(serde_json::to_value(
                        store.start_focus_session(profile, dur)?,
                    )?)
                }
                "stop" => Ok(serde_json::to_value(store.stop_focus_session()?)?),
                other => anyhow::bail!("unknown action: {other}"),
            }
        }
        other => anyhow::bail!("unknown tool: {other}"),
    }
}

pub fn handle_jsonrpc(store: &SqrnStore, req: &Value) -> Option<Value> {
    let id = req.get("id").cloned();
    let method = req.get("method").and_then(|v| v.as_str()).unwrap_or("");

    // Notifications (no id) require no response
    let req_id = id?;

    let resp = match method {
        "initialize" => json!({
            "jsonrpc": "2.0",
            "id": req_id,
            "result": {
                "protocolVersion": "2024-11-05",
                "capabilities": { "tools": {} },
                "serverInfo": { "name": "sqrn-mcp", "version": env!("CARGO_PKG_VERSION") }
            }
        }),
        "tools/list" => json!({
            "jsonrpc": "2.0",
            "id": req_id,
            "result": tool_definitions()
        }),
        "tools/call" => {
            let params = req.get("params").cloned().unwrap_or(Value::Null);
            let name = params.get("name").and_then(|v| v.as_str()).unwrap_or("");
            let args = params.get("arguments").cloned().unwrap_or(json!({}));
            match handle_tool_call(store, name, &args) {
                Ok(data) => json!({
                    "jsonrpc": "2.0",
                    "id": req_id,
                    "result": {
                        "content": [{ "type": "text", "text": serde_json::to_string_pretty(&data).unwrap_or_default() }],
                        "isError": false
                    }
                }),
                Err(e) => json!({
                    "jsonrpc": "2.0",
                    "id": req_id,
                    "result": {
                        "content": [{ "type": "text", "text": e.to_string() }],
                        "isError": true
                    }
                }),
            }
        }
        _ => json!({
            "jsonrpc": "2.0",
            "id": req_id,
            "error": { "code": -32601, "message": format!("Method not found: {method}") }
        }),
    };
    Some(resp)
}

fn main() -> anyhow::Result<()> {
    let args: Vec<String> = std::env::args().collect();
    let db_path = resolve_db_path(&args);
    let store = SqrnStore::open(&db_path)?;

    let stdin = io::stdin();
    let mut stdout = io::stdout();

    for line in stdin.lock().lines() {
        let line = line?;
        let trimmed = line.trim();
        if trimmed.is_empty() {
            continue;
        }
        if let Ok(req) = serde_json::from_str::<Value>(trimmed) {
            if let Some(resp) = handle_jsonrpc(&store, &req) {
                writeln!(stdout, "{}", serde_json::to_string(&resp)?)?;
                stdout.flush()?;
            }
        }
    }
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn mcp_stdio_initialize_list_and_focus_call() {
        let store = SqrnStore::open_in_memory().unwrap();

        let init = handle_jsonrpc(&store, &json!({"jsonrpc":"2.0","id":1,"method":"initialize","params":{}})).unwrap();
        assert_eq!(init["result"]["serverInfo"]["name"], "sqrn-mcp");

        let list = handle_jsonrpc(&store, &json!({"jsonrpc":"2.0","id":2,"method":"tools/list"})).unwrap();
        assert_eq!(list["result"]["tools"].as_array().unwrap().len(), 6);

        let start = handle_jsonrpc(&store, &json!({
            "jsonrpc":"2.0",
            "id":3,
            "method":"tools/call",
            "params":{"name":"sqrn_manage_focus","arguments":{"action":"start","duration_min":45,"profile":"study"}}
        }))
        .unwrap();
        assert_eq!(start["result"]["isError"], false);
        assert!(start["result"]["content"][0]["text"].as_str().unwrap().contains("\"active\": true"));
    }
}
