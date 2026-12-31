//! Opt-in smoke test for a local Android test target. Read-only and never auto-selected.
use adb_engine::Adb;
use std::env;

#[test]
#[ignore = "Requires an explicitly selected, authorised Android device or emulator"]
fn read_live_android() {
    let adb = Adb::new(env::var_os("CLEANTV_ADB").expect("absolute CLEANTV_ADB path"));
    let target = adb
        .device(&env::var("CLEANTV_SERIAL").expect("explicit CLEANTV_SERIAL"))
        .unwrap();
    let shell = |cmd: &str| target.read(cmd);
    let p = device_inspector::inspect(shell).unwrap();
    eprintln!("API {:?} · {:?}×{:?} @ {:?} · GPU {} · {} codecs · {} packages · {} processes · {} network interfaces · {:?}",
        p.api,p.width,p.height,p.refresh_hz,p.gpu.is_some(),p.codecs.len(),p.packages.len(),p.processes.len(),p.networks.len(),p.warnings);
    assert!(p.api.is_some() && p.model.is_some());
    assert!(p.ram_total_mb.is_some() && p.storage_total_mb.is_some());
    assert!(p
        .packages
        .iter()
        .any(|a| a.name == "android" && a.system == Some(true)));
    assert!(!p.processes.is_empty());
    let json = device_inspector::export(&p, "json").unwrap();
    let _: device_inspector::Profile = serde_json::from_str(&json).unwrap();
    let sample = performance_monitor::sample(shell).unwrap();
    eprintln!(
        "Sample · CPU available {} · RAM available {} · storage available {} · {} processes · {:?}",
        sample.cpu_pct.is_some(),
        sample.ram_available_mb.is_some(),
        sample.storage_free_mb.is_some(),
        sample.processes.len(),
        sample.warnings
    );
    assert!(sample.ram_total_mb.is_some());
    assert!(sample
        .processes
        .iter()
        .any(|p| p.name == "init" && p.rss_kb.is_some()));
    let name = env::var("CLEANTV_TEST_PACKAGE").unwrap_or_else(|_| "android".into());
    let a = package_analyzer::analyze(shell, &name).unwrap();
    eprintln!("Package · version available {} · type {} · enabled {:?} · {} permissions · {} dependencies · {:?}",
        a.version.is_some(),a.category,a.enabled,a.permissions.len(),a.dependencies.len(),a.warnings);
    assert!(a.version.is_some() && a.enabled.is_some());
}
