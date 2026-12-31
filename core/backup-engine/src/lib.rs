//! Device-bound, append-only snapshots. Only allow-listed settings are replayable.
mod files;
use adb_engine::{valid_package, Target};
use anyhow::{bail, ensure, Context, Result};
pub use files::Artifact;
use serde::{Deserialize, Serialize};
use sha2::{Digest, Sha256};
use std::{
    collections::{BTreeMap, BTreeSet},
    fs::{self, OpenOptions},
    io::Write,
    path::{Path, PathBuf},
    time::{SystemTime, UNIX_EPOCH},
};
pub const SCALES: [&str; 3] = [
    "window_animation_scale",
    "transition_animation_scale",
    "animator_duration_scale",
];
pub const HOME: &str = "org.cleantv.launcher";
pub type Values = BTreeMap<String, String>;
#[derive(Serialize, Deserialize, Clone, Debug, PartialEq)]
pub struct Change {
    pub key: String,
    pub from: String,
    pub to: String,
    pub description: String,
}
#[derive(Serialize, Deserialize, Clone, Debug)]
pub struct Snapshot {
    pub id: String,
    pub device: String,
    pub created: u64,
    pub model: String,
    pub settings: Values,
    pub home: Option<String>,
    pub packages: BTreeSet<String>,
    pub disabled: BTreeSet<String>,
    pub changes: Vec<Change>,
    pub apks: BTreeMap<String, Vec<String>>,
    #[serde(default)]
    pub media: BTreeMap<String, Artifact>,
    #[serde(default)]
    pub partitions: BTreeMap<String, Artifact>,
    pub warnings: Vec<String>,
}
pub fn now() -> u64 {
    SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .unwrap_or_default()
        .as_secs()
}
pub fn id() -> String {
    format!(
        "{}-{}",
        SystemTime::now()
            .duration_since(UNIX_EPOCH)
            .unwrap_or_default()
            .as_nanos(),
        std::process::id()
    )
}
pub fn valid_id(s: &str) -> bool {
    (8..=40).contains(&s.len()) && s.bytes().all(|b| b.is_ascii_digit() || b == b'-')
}
pub fn hash(s: &str) -> String {
    format!("{:x}", Sha256::digest(s.as_bytes()))
}
pub fn identity(tv: &Target) -> Result<String> {
    let serial = tv.shell("getprop ro.serialno").unwrap_or_default();
    let android_id = tv
        .shell("settings get secure android_id")
        .unwrap_or_default();
    let build = tv.shell("getprop ro.build.fingerprint")?;
    let good = |s: &str| {
        !matches!(s, "" | "null" | "unknown")
            && s.len() >= 6
            && s.bytes()
                .all(|b| b.is_ascii_alphanumeric() || b == b'-' || b == b'_')
    };
    ensure!(
        !build.is_empty() && (good(&serial) || good(&android_id)),
        "Недостаточно данных для привязки копии к устройству"
    );
    Ok(hash(&format!(
        "{serial}\n{android_id}\n{build}\n{}",
        tv.serial
    )))
}
pub fn packages(tv: &Target, flag: &str) -> Result<BTreeSet<String>> {
    ensure!(
        matches!(flag, "" | "-s" | "-3" | "-d" | "-e"),
        "Неизвестный фильтр"
    );
    let raw = tv.shell(&format!("pm list packages {flag} --user 0"))?;
    let set: BTreeSet<_> = raw
        .lines()
        .filter_map(|s| s.trim().strip_prefix("package:"))
        .filter(|s| valid_package(s))
        .map(str::to_owned)
        .collect();
    ensure!(
        (raw.is_empty() && !flag.is_empty()) || !set.is_empty(),
        "Нет списка пакетов Android для владельца"
    );
    Ok(set)
}
pub fn read_settings(tv: &Target) -> Result<Values> {
    let mut settings = Values::new();
    for key in SCALES {
        let value = tv.shell(&format!("settings get global {key}"))?;
        validate(key, &value)?;
        settings.insert(key.into(), value);
    }
    Ok(settings)
}
pub fn validate(key: &str, value: &str) -> Result<()> {
    ensure!(
        SCALES.contains(&key),
        "Параметр не входит в список восстановления"
    );
    ensure!(
        value == "null"
            || (value.len() <= 16
                && value.bytes().all(|b| b.is_ascii_digit() || b == b'.')
                && value
                    .parse::<f32>()
                    .is_ok_and(|v| (0.0..=10.0).contains(&v))),
        "Недопустимое значение {key}"
    );
    Ok(())
}
pub fn set(tv: &Target, key: &str, value: &str) -> Result<()> {
    validate(key, value)?;
    let cmd = if value == "null" {
        format!("settings delete global {key}")
    } else {
        format!("settings put global {key} {value}")
    };
    tv.shell(&cmd)?;
    ensure!(
        tv.shell(&format!("settings get global {key}"))? == value,
        "Android не подтвердил изменение {key}"
    );
    Ok(())
}
pub fn home(tv: &Target) -> Option<String> {
    tv.shell("cmd package resolve-activity --brief --user 0 -a android.intent.action.MAIN -c android.intent.category.HOME").ok()?.lines().last().filter(|s|s.contains('/')).map(str::to_owned)
}
pub fn save(path: &Path, obj: &impl Serialize) -> Result<()> {
    let bytes = serde_json::to_vec_pretty(obj)?;
    let mut file = OpenOptions::new().create_new(true).write(true).open(path)?;
    file.write_all(&bytes)?;
    file.sync_all()?;
    Ok(())
}
pub fn capture(
    tv: &Target,
    base: &Path,
    changes: Vec<Change>,
    apks: bool,
    progress: &dyn Fn(&str),
) -> Result<Snapshot> {
    capture_with(
        tv,
        base,
        changes,
        Options {
            apks,
            media: false,
            partitions: false,
        },
        progress,
    )
}

/// Explicit opt-in backup. Automatic workflows never access media or raw partitions.
pub fn capture_extended(
    tv: &Target,
    base: &Path,
    apks: bool,
    media: bool,
    partitions: bool,
    progress: &dyn Fn(&str),
) -> Result<Snapshot> {
    capture_with(
        tv,
        base,
        vec![],
        Options {
            apks,
            media,
            partitions,
        },
        progress,
    )
}

struct Options {
    apks: bool,
    media: bool,
    partitions: bool,
}

fn capture_with(
    tv: &Target,
    base: &Path,
    changes: Vec<Change>,
    options: Options,
    progress: &dyn Fn(&str),
) -> Result<Snapshot> {
    let device = identity(tv)?;
    let mut snapshot = Snapshot {
        id: id(),
        device,
        created: now(),
        model: tv.shell("getprop ro.product.model")?,
        settings: read_settings(tv)?,
        home: home(tv),
        packages: packages(tv, "")?,
        disabled: packages(tv, "-d")?,
        changes,
        apks: Default::default(),
        media: Default::default(),
        partitions: Default::default(),
        warnings: Vec::new(),
    };
    let dir = base.join(&snapshot.id);
    fs::create_dir_all(base)?;
    // Never merge into a pre-existing, possibly redirected snapshot directory.
    #[cfg(unix)]
    {
        use std::os::unix::fs::DirBuilderExt;
        fs::DirBuilder::new().mode(0o700).create(&dir)?;
    }
    #[cfg(not(unix))]
    fs::create_dir(&dir)?;
    if snapshot.home.is_none() {
        snapshot
            .warnings
            .push("Не удалось определить домашний экран".into());
    }
    // Keep only non-secret display, timing and accessibility settings. Never dump accounts, tokens or Wi-Fi keys.
    for ns in ["global", "system", "secure"] {
        match tv.shell(&format!("settings list {ns}")) {
            Ok(data) => {
                for (key, value) in data.lines().filter_map(|l| l.split_once('=')) {
                    if matches!(
                        key,
                        "screen_brightness"
                            | "screen_brightness_mode"
                            | "screen_off_timeout"
                            | "font_scale"
                            | "show_touches"
                            | "accessibility_display_inversion_enabled"
                            | "hdmi_control_enabled"
                            | "stay_on_while_plugged_in"
                            | "sound_effects_enabled"
                            | "time_12_24"
                            | "auto_time"
                            | "auto_time_zone"
                            | "user_rotation"
                    ) {
                        snapshot
                            .settings
                            .insert(format!("{ns}.{key}"), value.into());
                    }
                }
            }
            Err(_) => snapshot.warnings.push(format!("Недоступны параметры {ns}")),
        }
    }
    if options.apks {
        let names = packages(tv, "-3").unwrap_or_else(|_| {
            snapshot
                .warnings
                .push("Недоступен список пользовательских APK".into());
            BTreeSet::new()
        });
        for name in names {
            progress(&format!("Копирование APK · {name}"));
            match copy_apks(tv, &name, &dir) {
                Ok(parts) => {
                    snapshot.apks.insert(name, parts);
                }
                Err(e) => snapshot.warnings.push(format!("{name}: {e}")),
            }
        }
    }
    if options.media {
        files::media(tv, &dir, &mut snapshot, progress);
    }
    if options.partitions {
        files::partitions(tv, &dir, &mut snapshot, progress);
    }
    ensure!(identity(tv)? == snapshot.device, "Устройство изменилось");
    save(&dir.join("snapshot.json"), &snapshot)?;
    Ok(snapshot)
}
fn copy_apks(tv: &Target, name: &str, dir: &Path) -> Result<Vec<String>> {
    ensure!(valid_package(name), "Имя пакета");
    let list = tv.shell(&format!("pm path --user 0 {name}"))?;
    let apk_dir = dir.join(name);
    fs::create_dir(&apk_dir)?;
    let mut hashes = Vec::new();
    for remote in list.lines().filter_map(|l| l.strip_prefix("package:")) {
        ensure!(
            files::valid_absolute(remote) && remote.ends_with(".apk"),
            "Некорректный путь APK"
        );
        let path = apk_dir.join(format!("{}.apk", hashes.len()));
        hashes.push(files::pull_verified(tv, remote, &path, None)?.1);
    }
    ensure!(!hashes.is_empty(), "Пакет недоступен");
    Ok(hashes)
}
pub fn file_hash(path: &Path) -> Result<String> {
    let mut h = Sha256::new();
    std::io::copy(&mut fs::File::open(path)?, &mut h)?;
    Ok(format!("{:x}", h.finalize()))
}
pub fn load(base: &Path, id: &str, device: &str) -> Result<Snapshot> {
    ensure!(valid_id(id), "Идентификатор копии");
    let snapshot: Snapshot =
        serde_json::from_slice(&fs::read(base.join(id).join("snapshot.json"))?)?;
    ensure!(
        snapshot.device == device && snapshot.id == id,
        "Копия другого устройства или сборки"
    );
    Ok(snapshot)
}
pub fn list(base: &Path, device: &str) -> Result<Vec<Snapshot>> {
    let mut all = Vec::new();
    if base.exists() {
        for e in fs::read_dir(base)? {
            let e = e?;
            if let Ok(s) = load(base, &e.file_name().to_string_lossy(), device) {
                all.push(s)
            }
        }
    }
    all.sort_by_key(|s| std::cmp::Reverse(s.created));
    Ok(all)
}
pub fn journal(base: &Path, id: &str, msg: &str) -> Result<()> {
    ensure!(valid_id(id), "Идентификатор копии");
    let mut f = OpenOptions::new()
        .create(true)
        .append(true)
        .open(base.join(id).join("events.txt"))?;
    writeln!(f, "{}  {}", now(), msg)?;
    f.sync_all()?;
    Ok(())
}
pub fn restore_apk(tv: &Target, base: &Path, s: &Snapshot, name: &str) -> Result<()> {
    ensure!(
        valid_id(&s.id) && valid_package(name) && identity(tv)? == s.device,
        "Копия несовместима"
    );
    let hashes = s.apks.get(name).context("В копии нет APK")?;
    ensure!(
        !hashes.is_empty() && !packages(tv, "")?.contains(name),
        "Уже установлено или нет APK"
    );
    let mut parts: Vec<PathBuf> = Vec::new();
    for (i, digest) in hashes.iter().enumerate() {
        let path = base.join(&s.id).join(name).join(format!("{i}.apk"));
        ensure!(file_hash(&path)? == *digest, "Нарушена целостность APK");
        parts.push(path);
    }
    let paths: Vec<_> = parts
        .iter()
        .map(|p| p.to_string_lossy().to_string())
        .collect();
    let mut args = vec![if paths.len() == 1 {
        "install"
    } else {
        "install-multiple"
    }];
    args.extend(paths.iter().map(String::as_str));
    ensure!(
        tv.run(&args, 300)?.contains("Success") && packages(tv, "")?.contains(name),
        "Android не подтвердил установку"
    );
    Ok(())
}
pub fn restore(tv: &Target, base: &Path, s: &Snapshot, key: Option<&str>) -> Result<Vec<String>> {
    ensure!(s.device == identity(tv)?, "Устройство изменилось");
    let current = read_settings(tv)?;
    let mut writes = Vec::new();
    for field in SCALES {
        if key.is_some_and(|k| k != field) {
            continue;
        }
        let change = s.changes.iter().find(|c| c.key == field);
        if !s.changes.is_empty() && change.is_none() {
            continue;
        }
        let value = s.settings.get(field).context("Повреждённая копия")?;
        validate(field, value)?;
        if current[field] == *value {
            continue;
        }
        if let Some(c) = change {
            ensure!(
                c.to == current[field],
                "После оптимизации {field} изменён вручную. Откат отменён"
            )
        }
        writes.push((field, value));
    }
    if let Some(key) = key {
        if !SCALES.contains(&key) {
            bail!("Недоступный параметр")
        }
    }
    let mut restored = Vec::new();
    for (field, value) in writes {
        journal(base, &s.id, &format!("restore {field} -> {value}"))?;
        set(tv, field, value)?;
        restored.push(field.into());
    }
    journal(base, &s.id, "restore checked")?;
    Ok(restored)
}
#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn no_injection() {
        for v in ["NaN", "-1", "1; id", "22", "null x"] {
            assert!(validate(SCALES[0], v).is_err())
        }
        assert!(validate("adb_enabled", "0").is_err());
        assert!(validate(SCALES[2], "null").is_ok())
    }
    #[test]
    fn immutable() {
        let d = tempfile::tempdir().unwrap();
        let p = d.path().join("b");
        save(&p, &"x").unwrap();
        assert!(save(&p, &"y").is_err());
        assert!(!valid_id("../secret"));
        assert!(valid_id(&id()))
    }
}
