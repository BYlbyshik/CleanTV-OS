use adb_parser::*;

#[test]
fn properties_and_settings_retain_embedded_separators() {
    let props = getprop(
        "[ro.product.model]: [TV [Model]]\r\n[empty]: []\r\nro.vendor.foo=bar=baz\ninvalid",
    );
    assert_eq!(props.value["ro.product.model"], "TV [Model]");
    assert_eq!(props.value["empty"], "");
    assert_eq!(props.value["ro.vendor.foo"], "bar=baz");
    assert_eq!(settings("key=one=two\r\n").value["key"], "one=two");
}

#[test]
fn denials_and_other_failures_do_not_discard_successes() {
    let partial = pm("package:org.known\njava.lang.SecurityException: denied");
    assert_eq!(partial.value.len(), 1);
    assert_eq!(partial.issue, Some(Issue::Denied));
    assert_eq!(wm("vendor extension").issue, Some(Issue::Unrecognized));
    assert_eq!(df("df: not found").issue, Some(Issue::Unavailable));
    assert_eq!(settings("  ").issue, Some(Issue::Empty));
    assert_eq!(cpuinfo("cat: Permission denied").issue, Some(Issue::Denied));
}

#[test]
fn pm_with_paths_user_ids_and_version_codes() {
    let apps=packages("package:/data/app/~~abc==/base.apk=org.example versionCode:234 uid:10007\npackage:org.example\npackage:android\npackage:com.bad;payload\npackage:com.bad.name/extra");
    assert_eq!(
        apps.iter().map(|p| p.name.as_str()).collect::<Vec<_>>(),
        ["android", "org.example"]
    );
    assert_eq!(apps[0].enabled, None);
    assert_eq!(apps[0].system, None);
}

#[test]
fn active_display_mode_not_first_supported_mode() {
    let d=dumpsys("DisplayDeviceInfo{modeId 2, supportedModes [{id=1, width=3840, height=2160, fps=30.0}, {id=2, width=1920, height=1080, fps=59.94}]}\nGLES: Vendor, GPU 500, OpenGL ES 3.2\nname: c2.vendor.avc.decoder video/avc\nname: OMX.vendor.audio.decoder\nname: OMX.vendor.avc.encoder");
    assert_eq!(d.value.refresh_hz, Some(59.94));
    assert_eq!(d.value.gpu.as_deref(), Some("GPU 500"));
    assert_eq!(d.value.codecs, ["c2.vendor.avc.decoder", "video/avc"]);
    assert_eq!(d.value.fields["name"].len(), 3);
    assert_eq!(
        dumpsys("supportedModes [{id=1, fps=24.0}]")
            .value
            .refresh_hz,
        None
    );
    assert_eq!(dumpsys("mRefreshRate=60.0").value.refresh_hz, Some(60.0));
    let screen=wm("Physical size: 3840x2160\r\nOverride size: 1920 x 1080\nPhysical density: 320\nOverride density: 160");
    assert_eq!(screen.value.physical, Some((3840, 2160)));
    assert_eq!(screen.value.override_size, Some((1920, 1080)));
    assert_eq!(screen.value.density, Some(160));
}

#[test]
fn toolbox_and_toybox_process_headers() {
    let old=top("PID PR CPU% S #THR VSS RSS PCY UID Name\n 99 0 7% S 3 312K 8K fg system com.android.systemui");
    assert_eq!(old.value[0].name, "com.android.systemui");
    assert_eq!(old.value[0].cpu_pct, Some(7.0));
    let new=top("\x1b[7m PID USER PR NI VIRT RES SHR S %CPU %MEM TIME+ ARGS\x1b[0m\n 23 shell 20 0 2.1G 1.5M 3K S 0.3 2.4 0:00.01 top -b -n1");
    assert_eq!(new.value[0].rss_kb, Some(1536));
    assert_eq!(new.value[0].name, "top");
    let toybox = top("PID  RES[%CPU]NAME\n 2272 5.2M 12.0 top");
    assert_eq!(toybox.value[0].cpu_pct, Some(12.0));
    assert_eq!(toybox.value[0].name, "top");
    let standard=top("PID USER PR NI VIRT RES SHR S[%CPU] %MEM TIME+ ARGS\n556 system 18 -2 10G 319M 100M S 1.7 12.0 0:11.61 system_server");
    assert_eq!(standard.value[0].name, "system_server");
    assert_eq!(standard.value[0].cpu_pct, Some(1.7));
    let rows = ps("USER PID PPID VSIZE RSS WCHAN PC NAME\nroot 17 1 555 3456 0 0 init");
    assert_eq!(rows.value[0].pid, 17);
    assert_eq!(rows.value[0].cpu_pct, None);
    assert_eq!(rows.value[0].rss_kb, Some(3456));
}

#[test]
fn filesystems_with_android_and_posix_headers() {
    let old = df(
        "Filesystem Size Used Free Blksize\n/data 4.5G 3.0G 1.5G 4096\n/system 512M 42M 470M 4096",
    );
    assert_eq!(old.value[0].source, None);
    assert_eq!(old.value[0].total_kb, 4608 * 1024);
    assert_eq!(old.value[1].available_kb, 470 * 1024);
    let posix=df("Filesystem 1K-blocks Used Available Use% Mounted on\n/dev/block/dm-3 10000 5000 4000 55% /data\n/dev/block/very-long-name\n    5120 4096 1024 80% /system");
    assert_eq!(posix.value[0].mount, "/data");
    assert_eq!(
        posix.value[1].source.as_deref(),
        Some("/dev/block/very-long-name")
    );
    assert_eq!(posix.value[1].available_kb, 1024);
    assert!(df("/dev/block/abc 100 0 200 0% /data").value.is_empty());
}

#[test]
fn cpu_and_memory_variants() {
    let cpu=cpuinfo("processor: 0\nprocessor: 1\nprocessor: 0\nHardware: Vendor SoC\ncpu MHz: 1399.7\nSerial: secret");
    assert_eq!(cpu.value.cores, Some(2));
    assert_eq!(cpu.value.hardware.as_deref(), Some("Vendor SoC"));
    assert_eq!(cpu.value.mhz, vec![1400]);
    let old = meminfo("MemTotal: 1048576 kB\nMemFree: 131072 kB\nCached: 4096 kB");
    assert_eq!(old.value.cached_kb, Some(4096));
    assert_eq!(old.value.available_kb, None);
    let toybox = free_with_units(
        "total used free shared buffers\nMem: 524288 102400 421888 0 0",
        1,
    );
    assert_eq!(toybox.value.total_kb, Some(512));
    assert_eq!(toybox.value.free_kb, Some(412));
    let linux = free("total used free shared buff/cache available\nMem: 1024 512 128 0 384 400");
    assert_eq!(linux.value.available_kb, Some(400));
    assert_eq!(linux.value.cached_kb, Some(384));
}

#[test]
fn malformed_or_reset_counters_cannot_generate_a_measurement() {
    assert!(stat("cpu 10 5").is_none());
    assert!(stat("cpu 18446744073709551615 0 0 10").is_none());
    let first = stat("cpu 100 50 20 30").unwrap();
    assert!(first.usage_since(first).is_none());
    assert!(stat("cpu 50 0 10 20").unwrap().usage_since(first).is_none());
    assert_eq!(
        temperatures("cpu 53500\nunknown NaN\ncpu N/A\nvery hot 999999\n").len(),
        1
    );
}

#[test]
fn ip_supports_single_line_and_multiline_forms() {
    let data=ip("1: lo: <LOOPBACK> state UNKNOWN\n  inet 127.0.0.1/8 scope host lo\n2: wlan0: <UP> state UP group default\n  inet 192.0.2.3/24 brd 192.0.2.255\n  inet6 fe80::1/64 scope link\n3: eth0@if4    inet 192.0.2.7/23");
    let wlan = data.value.iter().find(|i| i.name == "wlan0").unwrap();
    assert_eq!(wlan.state.as_deref(), Some("UP"));
    assert_eq!(wlan.addresses, ["192.0.2.3/24", "fe80::1/64"]);
    assert!(data.value.iter().any(|i| i.name == "eth0"));
}

#[test]
fn logs_preserve_messages_and_ignore_section_lines() {
    let log=logcat("--------- beginning of main\n05-08 10:11:12.123  321  444 W ActivityManager: check: one\nI/WindowManager( 222): hello\n12-30 11:22:33.004  system  3  4 D App: ok");
    assert_eq!(log.value.len(), 3);
    assert_eq!(log.value[0].pid, Some(321));
    assert_eq!(log.value[0].message, "check: one");
    assert_eq!(log.value[1].tid, None);
    assert_eq!(log.value[2].tag, "App");
}
