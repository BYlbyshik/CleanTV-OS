//! Collect a typed, local device profile with read-only shell operations.
//! Only 'getprop' is mandatory. Never promote a reported boot state to flash authorisation.

mod export;
use adb_parser::{self as parse, Package, Process, Thermometer};
pub use export::export;
use serde::{Deserialize, Serialize};
use std::collections::BTreeSet;

#[derive(Debug, Default, Clone, Serialize, Deserialize)]
pub struct Profile {
    pub manufacturer: Option<String>,
    pub model: Option<String>,
    pub revision: Option<String>,
    pub codename: Option<String>,
    pub abi: Option<String>,
    pub gpu: Option<String>,
    pub android: Option<String>,
    pub kernel: Option<String>,
    pub build: Option<String>,
    pub fingerprint: Option<String>,
    pub bootloader: Option<String>,
    pub selinux: Option<String>,
    pub verified_boot: Option<String>,
    pub home: Option<String>,
    pub cores: Option<u32>,
    pub api: Option<u32>,
    pub width: Option<u32>,
    pub height: Option<u32>,
    pub refresh_hz: Option<f64>,
    pub root: Option<bool>,
    pub cpu_mhz: Vec<u32>,
    pub ram_total_mb: Option<u64>,
    pub ram_available_mb: Option<u64>,
    pub storage_total_mb: Option<u64>,
    pub storage_free_mb: Option<u64>,
    pub packages: Vec<Package>,
    pub processes: Vec<Process>,
    pub temperatures: Vec<Thermometer>,
    pub partitions: Vec<String>,
    pub codecs: Vec<String>,
    pub networks: Vec<String>,
    pub capabilities: Vec<String>,
    pub warnings: Vec<String>,
}

fn present(v: &str) -> bool {
    !matches!(
        v.trim().to_ascii_lowercase().as_str(),
        "" | "unknown" | "null" | "n/a"
    )
}

fn from_properties(raw: &str) -> Result<Profile, String> {
    let props = parse::getprop(raw).value;
    if !props.keys().any(|key| key.starts_with("ro.")) {
        return Err("Не удалось распознать системные свойства Android".into());
    }
    let prop = |keys: &[&str]| {
        keys.iter()
            .find_map(|k| props.get(*k).filter(|v| present(v)).cloned())
    };
    let bootloader = match (
        prop(&["ro.boot.flash.locked"]).as_deref(),
        prop(&["ro.boot.vbmeta.device_state"]).as_deref(),
    ) {
        (Some("1"), Some("unlocked")) | (Some("0"), Some("locked")) => Some("conflict".to_string()),
        (Some("1"), _) | (_, Some("locked")) => Some("locked".to_string()),
        (Some("0"), _) | (_, Some("unlocked")) => Some("unlocked".to_string()),
        _ => None,
    };
    let mut profile = Profile {
        manufacturer: prop(&[
            "ro.product.manufacturer",
            "ro.product.vendor.manufacturer",
            "ro.product.brand",
        ]),
        model: prop(&[
            "ro.product.model",
            "ro.product.vendor.model",
            "ro.product.system.model",
        ]),
        revision: prop(&[
            "ro.boot.hardware.revision",
            "ro.boot.hwrev",
            "ro.boot.revision",
            "ro.revision",
        ]),
        codename: prop(&["ro.product.device", "ro.product.vendor.device"]),
        abi: prop(&["ro.product.cpu.abilist", "ro.product.cpu.abi"]),
        android: prop(&[
            "ro.build.version.release",
            "ro.system.build.version.release",
        ]),
        api: prop(&["ro.build.version.sdk"]).and_then(|v| v.parse().ok()),
        build: prop(&[
            "ro.build.display.id",
            "ro.build.id",
            "ro.build.version.incremental",
        ]),
        fingerprint: prop(&["ro.build.fingerprint", "ro.system.build.fingerprint"]),
        verified_boot: prop(&["ro.boot.verifiedbootstate"]),
        bootloader,
        ..Profile::default()
    };
    if prop(&["ro.build.ab_update"]).as_deref() == Some("true") {
        profile
            .capabilities
            .push("Обновления A/B (по свойствам системы)".into());
    }
    if prop(&["ro.boot.dynamic_partitions"]).as_deref() == Some("true") {
        profile.capabilities.push("Динамические разделы".into());
    }
    if profile.revision.is_none() {
        profile
            .warnings
            .push("Аппаратная ревизия не определена".into())
    }
    if profile.bootloader.is_none() || profile.bootloader.as_deref() == Some("conflict") {
        profile
            .warnings
            .push("Состояние блокировки загрузчика не подтверждено".into())
    }
    Ok(profile)
}

fn package_list(
    all: &str,
    system: &str,
    third: &str,
    enabled: &str,
    disabled: &str,
) -> Vec<Package> {
    let names = |s| {
        parse::packages(s)
            .into_iter()
            .map(|p| p.name)
            .collect::<BTreeSet<_>>()
    };
    let (system, third, enabled, disabled) =
        (names(system), names(third), names(enabled), names(disabled));
    let state = |yes, no| match (yes, no) {
        (true, false) => Some(true),
        (false, true) => Some(false),
        _ => None,
    };
    let mut result = names(all);
    for list in [&system, &third, &enabled, &disabled] {
        result.extend(list.iter().cloned())
    }
    result
        .into_iter()
        .map(|name| Package {
            system: state(system.contains(&name), third.contains(&name)),
            enabled: state(enabled.contains(&name), disabled.contains(&name)),
            name,
        })
        .collect()
}

fn hardware_command() -> String {
    let thermal = performance_monitor::THERMAL;
    format!(
        r#"
echo ::cleantv::kernel
uname -r
echo ::cleantv::uid
id -u
echo ::cleantv::selinux
getenforce
echo ::cleantv::cpu
cat /proc/cpuinfo
echo ::cleantv::mhz
for p in /sys/devices/system/cpu/cpu[0-9]*/cpufreq; do
    if [ -r "$p/cpuinfo_max_freq" ]; then cat "$p/cpuinfo_max_freq"
    elif [ -r "$p/scaling_max_freq" ]; then cat "$p/scaling_max_freq"
    fi
done
echo ::cleantv::thermal
{thermal}
echo ::cleantv::memory
cat /proc/meminfo
echo ::cleantv::disk
df -k 2>/dev/null || df
echo ::cleantv::partitions
ls -1 /dev/block/by-name/ 2>/dev/null || ls -1 /dev/block/bootdevice/by-name/
echo ::cleantv::screen
wm size
echo ::cleantv::network
ip addr
echo ::cleantv::processes
ps -A -o PID,RSS,NAME 2>/dev/null || ps
echo ::cleantv::end"#
    )
}

fn hardware(p: &mut Profile, raw: &str) {
    let parts = parse::sections(raw);
    let read = |k: &str| parts.get(k).map(|v| v.trim()).unwrap_or_default();
    p.root = read("uid").parse::<u32>().ok().map(|uid| uid == 0);
    p.kernel = present(read("kernel")).then(|| read("kernel").into());
    p.selinux = matches!(read("selinux"), "Enforcing" | "Permissive" | "Disabled")
        .then(|| read("selinux").into());
    let cpu = parse::cpuinfo(read("cpu")).value;
    p.cores = cpu.cores;
    p.cpu_mhz = read("mhz")
        .lines()
        .filter_map(|s| s.trim().parse::<u32>().ok())
        .filter(|f| *f >= 1000)
        .map(|f| f / 1000)
        .collect();
    if p.cpu_mhz.is_empty() && !cpu.mhz.is_empty() {
        p.cpu_mhz = cpu.mhz;
        p.warnings
            .push("Частоты CPU из /proc/cpuinfo могут быть текущими".into());
    }
    let memory = parse::meminfo(read("memory")).value;
    p.ram_total_mb = memory.total_kb.map(|x| x / 1024);
    p.ram_available_mb = memory.available_kb.map(|x| x / 1024);
    let filesystems = parse::df(read("disk")).value;
    if let Some(data) = filesystems.iter().find(|f| f.mount == "/data") {
        p.storage_total_mb = Some(data.total_kb / 1024);
        p.storage_free_mb = Some(data.available_kb / 1024);
    }
    let mut parts: BTreeSet<_> = read("partitions")
        .split_whitespace()
        .filter(|s| {
            s.bytes()
                .all(|b| b.is_ascii_alphanumeric() || b"_.-".contains(&b))
        })
        .map(String::from)
        .collect();
    if parts.contains("recovery") {
        p.capabilities
            .push("Обнаружен раздел recovery, способ восстановления не проверен".into());
    }
    parts.extend(filesystems.iter().map(|f| f.mount.clone()));
    p.partitions = parts.into_iter().collect();
    let screen = parse::wm(read("screen")).value;
    if let Some((w, h)) = screen.override_size.or(screen.physical) {
        p.width = Some(w);
        p.height = Some(h);
    }
    p.temperatures = parse::temperatures(read("thermal"));
    p.processes = parse::ps(read("processes")).value;
    p.networks = parse::ip(read("network"))
        .value
        .into_iter()
        .filter(|n| n.name != "lo")
        .map(|n| {
            format!(
                "{} {} {}",
                n.name,
                n.state.unwrap_or_default(),
                n.addresses.join(", ")
            )
            .trim()
            .into()
        })
        .collect();
}

pub fn inspect(mut shell: impl FnMut(&str) -> Result<String, String>) -> Result<Profile, String> {
    let mut p = from_properties(&shell("getprop")?)?;
    let read = |shell: &mut dyn FnMut(&str) -> Result<String, String>, cmd: &str| {
        shell(cmd).unwrap_or_default()
    };
    hardware(&mut p, &read(&mut shell, &hardware_command()));
    p.packages = package_list(
        &read(&mut shell, "pm list packages --user 0"),
        &read(&mut shell, "pm list packages -s --user 0"),
        &read(&mut shell, "pm list packages -3 --user 0"),
        &read(&mut shell, "pm list packages -e --user 0"),
        &read(&mut shell, "pm list packages -d --user 0"),
    );
    if p.packages.is_empty() {
        p.packages = parse::packages(&read(&mut shell, "pm list packages"));
    }
    let home=read(&mut shell,"cmd package resolve-activity --brief --user 0 -a android.intent.action.MAIN -c android.intent.category.HOME");
    p.home = home
        .lines()
        .map(str::trim)
        .find(|s| {
            s.split_once('/').is_some_and(|(pkg, class)| {
                parse::valid_package(pkg)
                    && !class.is_empty()
                    && !class.contains("ResolverActivity")
            })
        })
        .map(String::from);
    p.refresh_hz = parse::dumpsys(&read(&mut shell, "dumpsys display"))
        .value
        .refresh_hz;
    p.gpu = parse::dumpsys(&read(
        &mut shell,
        "dumpsys SurfaceFlinger | grep -m 1 'GLES:'",
    ))
    .value
    .gpu;
    let codec_info = read(&mut shell, "dumpsys media.codec");
    p.codecs = parse::dumpsys(&codec_info).value.codecs;
    if p.codecs.is_empty() {
        let declarations = read(
            &mut shell,
            r#"for f in /vendor/etc/media_codecs*.xml /odm/etc/media_codecs*.xml /system/etc/media_codecs*.xml; do
    if [ -r "$f" ]; then sed -n '/<Decoders>/,/<\/Decoders>/p' "$f" | grep 'video/'; fi
done
true"#,
        );
        p.codecs = parse::dumpsys(&declarations).value.codecs;
        if !p.codecs.is_empty() {
            p.warnings.push(
                "Видеокодеки из деклараций XML, аппаратное декодирование не проверено".into(),
            );
        }
    }
    for (missing, what) in [
        (p.root.is_none(), "UID процесса ADB"),
        (p.ram_total_mb.is_none(), "ОЗУ"),
        (p.storage_total_mb.is_none(), "Накопитель /data"),
        (p.packages.is_empty(), "Список пакетов"),
        (p.networks.is_empty(), "Интерфейсы сети"),
        (p.processes.is_empty(), "Процессы"),
        (p.temperatures.is_empty(), "Термодатчики"),
        (p.codecs.is_empty(), "Видеокодеки"),
        (p.gpu.is_none(), "GPU"),
        (p.refresh_hz.is_none(), "Частота экрана"),
        (p.home.is_none(), "Домашний экран"),
        (p.width.is_none(), "Разрешение экрана"),
    ] {
        if missing {
            p.warnings.push(format!("{what} — нет данных"));
        }
    }
    if p.packages
        .iter()
        .any(|pkg| pkg.system.is_none() || pkg.enabled.is_none())
    {
        p.warnings
            .push("Не для всех пакетов установлен тип или статус".into());
    }
    Ok(p)
}
