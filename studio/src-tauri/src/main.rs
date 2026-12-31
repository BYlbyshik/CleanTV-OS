#![cfg_attr(not(debug_assertions), windows_subsystem = "windows")]
use serde_json::{json, Value};
use std::sync::Mutex;
use tauri::{Emitter, Manager};

#[tauri::command]
async fn execute(window: tauri::WebviewWindow, request: Value) -> Result<Value, String> {
    if window.label() != "main" {
        return Err("Window not permitted".into());
    }
    tauri::async_runtime::spawn_blocking(move || {
        let op = request["op"].as_str().ok_or("Missing operation")?;
        if op == "choose" {
            let picker = rfd::FileDialog::new();
            let result = match request["kind"].as_str() {
                Some("apk") => picker.add_filter("Android APK", &["apk"]).pick_file(),
                Some("image") => picker
                    .add_filter("Firmware", &["img", "ota", "bin", "zip", "raw"])
                    .pick_file(),
                Some("adb" | "file") => picker.pick_file(),
                Some("folder") => picker.pick_folder(),
                _ => return Err("Unknown file type".to_owned()),
            };
            return Ok(json!(result));
        }
        if op == "interactive" {
            return Err("Use CLI for interactive shell".into());
        }
        let state = window.state::<Mutex<Option<cleantv::App>>>();
        let mut state = state.lock().map_err(|_| "Service unavailable")?;
        if state.is_none() {
            *state = Some(cleantv::App::local().map_err(|e| format!("{e:#}"))?)
        }
        state
            .as_mut()
            .unwrap()
            .execute(&request, &|text| {
                let _ = window.emit("progress", json!({"op":op,"message":text}));
            })
            .map_err(|e| format!("{e:#}"))
    })
    .await
    .map_err(|e| e.to_string())?
}
fn main() {
    tauri::Builder::default()
        .manage(Mutex::new(None::<cleantv::App>))
        .invoke_handler(tauri::generate_handler![execute])
        .run(tauri::generate_context!())
        .expect("CleanTV Studio");
}
