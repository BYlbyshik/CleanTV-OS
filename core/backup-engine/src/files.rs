//! Optional file copies. Device paths never become local path components.
use super::{file_hash, Snapshot};
use adb_engine::Target;
use anyhow::{ensure, Context, Result};
use serde::{Deserialize, Serialize};
use std::{fs, path::Path};

const MEDIA_ROOTS: [&str; 4] = [
    "/sdcard/Pictures",
    "/sdcard/Movies",
    "/sdcard/Music",
    "/sdcard/DCIM",
];
const PARTITIONS: [&str; 3] = ["boot", "dtbo", "vbmeta"];
const BY_NAME: [&str; 2] = ["/dev/block/by-name", "/dev/block/bootdevice/by-name"];

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct Artifact {
    /// Relative to the local snapshot directory.
    pub path: String,
    pub bytes: u64,
    pub sha256: String,
}

pub(super) fn valid_absolute(path: &str) -> bool {
    path.len() <= 4096
        && !path.contains(['\\', '\u{fffd}'])
        && !path.chars().any(char::is_control)
        && path
            .strip_prefix('/')
            .is_some_and(|s| s.split('/').all(|c| !matches!(c, "" | "." | "..")))
}

fn valid_media(root: &str, path: &str) -> bool {
    MEDIA_ROOTS.contains(&root)
        && valid_absolute(path)
        && path
            .strip_prefix(root)
            .is_some_and(|suffix| suffix.starts_with('/'))
}

fn quote(s: &str) -> String {
    format!("'{}'", s.replace('\'', "'\\''"))
}

fn extension(remote: &str) -> String {
    let ext = remote
        .rsplit_once('.')
        .map(|(_, x)| x.to_ascii_lowercase())
        .unwrap_or_default();
    match ext.as_str() {
        "jpg" | "jpeg" | "png" | "webp" | "bmp" | "gif" | "avif" | "heic" | "heif" | "dng"
        | "mp4" | "m4v" | "mov" | "mkv" | "avi" | "ts" | "3gp" | "webm" | "mpeg" | "mp3"
        | "aac" | "m4a" | "flac" | "wav" | "ogg" | "opus" | "wma" | "srt" | "vtt" => ext,
        _ => "bin".into(),
    }
}

fn verify(path: &Path, expected: Option<u64>) -> Result<(u64, String)> {
    let metadata = fs::symlink_metadata(path)?;
    ensure!(
        metadata.file_type().is_file(),
        "Получен файл неподходящего типа"
    );
    let bytes = metadata.len();
    if let Some(size) = expected {
        ensure!(bytes == size, "Размер изменился при копировании")
    } else {
        ensure!(bytes > 0, "Получен пустой файл")
    }
    Ok((bytes, file_hash(path)?))
}

pub(super) fn pull_verified(
    tv: &Target,
    remote: &str,
    path: &Path,
    expected: Option<u64>,
) -> Result<(u64, String)> {
    ensure!(valid_absolute(remote), "Недопустимый путь Android");
    // Reserve the local destination. A remote directory must not trigger a recursive copy.
    fs::OpenOptions::new()
        .create_new(true)
        .write(true)
        .open(path)?;
    let result = tv
        .pull(remote, path)
        .context("ADB не смог прочитать файл")
        .and_then(|_| verify(path, expected));
    if result.is_err() {
        let _ = fs::remove_file(path);
    }
    result
}

// NUL delimiters keep filenames containing spaces unambiguous. Return complete
// entries even when find could not descend into another subdirectory.
fn scan<'a>(root: &str, reply: &'a str, warnings: &mut Vec<String>) -> Vec<&'a str> {
    let mut entries = reply.split('\0');
    if entries.next_back() != Some("0") {
        warnings.push(format!("{root} — список неполный или доступ запрещён"));
    }
    let mut paths = Vec::new();
    for path in entries {
        if valid_media(root, path) {
            paths.push(path)
        } else {
            warnings.push(format!("{root} — пропущен некорректный путь"))
        }
    }
    paths
}

fn media_size(tv: &Target, remote: &str) -> Result<u64> {
    let path = quote(remote);
    // Compare canonical paths against /sdcard, which is itself usually a symlink.
    // Reject links in every component below /sdcard, not just the leaf.
    let suffix = quote(remote.strip_prefix("/sdcard/").context("Каталог")?);
    let status = tv
        .shell(&format!(
            r#"
root=$(readlink -f /sdcard) &&
real=$(readlink -f {path}) &&
[ "$real" = "$root/"{suffix} ] &&
[ -f {path} ] && [ -r {path} ] &&
stat -c %s {path}"#
        ))
        .context("Нет доступа к обычному файлу или обнаружена ссылка")?;
    status.parse().context("Не удалось определить размер файла")
}

pub(super) fn media(tv: &Target, dir: &Path, s: &mut Snapshot, progress: &dyn Fn(&str)) {
    if fs::create_dir(dir.join("media")).is_err() {
        s.warnings
            .push("Не удалось создать каталог медиа на компьютере".into());
        return;
    }
    for root in MEDIA_ROOTS {
        progress(&format!("Проверка медиа · {root}"));
        let command = format!(
            r#"if [ -d {root} ] && [ -r {root} ] && [ ! -L {root} ]; then
find {root} ! -type d -print0 2>/dev/null
printf '%s' "$?"
else printf '1'; fi"#
        );
        let Ok(raw) = tv.shell(&command) else {
            s.warnings.push(format!("{root} — ошибка чтения каталога"));
            continue;
        };
        let paths = scan(root, &raw, &mut s.warnings);
        for (i, path) in paths.iter().enumerate() {
            progress(&format!(
                "Копирование · {root} · {} / {}",
                i + 1,
                paths.len()
            ));
            let relative = format!("media/{:08}.{}", s.media.len(), extension(path));
            match media_size(tv, path)
                .and_then(|expected| pull_verified(tv, path, &dir.join(&relative), Some(expected)))
            {
                Ok((bytes, sha256)) => {
                    s.media.insert(
                        (*path).into(),
                        Artifact {
                            path: relative,
                            bytes,
                            sha256,
                        },
                    );
                }
                Err(err) => s.warnings.push(format!("{path} — {err}")),
            }
        }
    }
}

fn active_suffix<'a>(suffix: &'a str, slot: &str, ab: bool) -> Option<&'a str> {
    let normalized = match slot {
        "" => "",
        "a" | "_a" => "_a",
        "b" | "_b" => "_b",
        _ => return None,
    };
    match suffix {
        "_a" | "_b" if normalized.is_empty() || suffix == normalized => Some(suffix),
        "" if !normalized.is_empty() || !ab => Some(normalized),
        _ => None,
    }
}

fn partition_candidates(name: &str, suffix: &str) -> Vec<String> {
    if !PARTITIONS.contains(&name) || !matches!(suffix, "" | "_a" | "_b") {
        return Vec::new();
    }
    let mut candidates = Vec::new();
    for slot in [suffix, ""] {
        candidates.extend(BY_NAME.iter().map(|root| format!("{root}/{name}{slot}")));
        if slot.is_empty() {
            break;
        }
    }
    candidates
}

fn partition_source(tv: &Target, name: &str, suffix: &str) -> Result<(String, Option<u64>)> {
    let candidates = partition_candidates(name, suffix);
    let reply = tv
        .shell(&format!(
            r#"for p in {}; do
    if [ -b "$p" ] && [ -r "$p" ]; then
        echo "$p"
        blockdev --getsize64 "$p" 2>/dev/null || true
        break
    fi
done"#,
            candidates.join(" ")
        ))
        .context("Не удалось проверить доступ")?;
    let mut lines = reply.lines();
    let source = lines.next().context("Нет читаемого блочного устройства")?;
    ensure!(
        candidates.iter().any(|entry| source == entry),
        "Неожиданный путь раздела"
    );
    let size = lines
        .next()
        .and_then(|s| s.trim().parse::<u64>().ok())
        .filter(|n| *n > 0);
    Ok((source.into(), size))
}

pub(super) fn partitions(tv: &Target, dir: &Path, s: &mut Snapshot, progress: &dyn Fn(&str)) {
    let suffix = tv.shell("getprop ro.boot.slot_suffix").ok();
    let slot = tv.shell("getprop ro.boot.slot").ok();
    let ab = tv.shell("getprop ro.build.ab_update").ok();
    let active = match (suffix.as_deref(), slot.as_deref(), ab.as_deref()) {
        (Some(s), Some(t), Some(a)) => active_suffix(s, t, matches!(a, "true" | "1")),
        _ => None,
    };
    let folder = dir.join("partitions");
    if fs::create_dir(&folder).is_err() {
        s.warnings
            .push("Не удалось создать локальный каталог разделов".into());
        return;
    }
    for name in PARTITIONS {
        let Some(slot) = active else {
            s.warnings
                .push(format!("{name} — не удалось подтвердить активный слот"));
            continue;
        };
        progress(&format!("Чтение раздела · {name}{slot}"));
        let transfer = partition_source(tv, name, slot).and_then(|(source, size)| {
            let part = source
                .rsplit('/')
                .next()
                .context("Некорректное имя раздела")?;
            let relative = format!("partitions/{part}.img");
            let (bytes, sha256) = pull_verified(tv, &source, &dir.join(&relative), size)?;
            if size.is_none() {
                s.warnings.push(format!(
                    "{part} — размер источника недоступен, проверьте полноту копии"
                ));
            }
            Ok((
                source,
                Artifact {
                    path: relative,
                    bytes,
                    sha256,
                },
            ))
        });
        match transfer {
            Ok((source, artifact)) => {
                s.partitions.insert(source, artifact);
            }
            Err(err) => s.warnings.push(format!("{name} — {err}")),
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn restrict_remote_paths_and_local_extensions() {
        let root = "/sdcard/Pictures";
        for bad in [
            "/sdcard/Pictures2/a.jpg",
            "/sdcard/Pictures/../private",
            "/sdcard/Pictures/a/./b",
            "/sdcard/Pictures//a",
            "/sdcard/Pictures/a\nb",
            "/sdcard/Pictures/..\\b",
            "/data/data/a",
            "Pictures/a",
        ] {
            assert!(!valid_media(root, bad));
        }
        assert!(!valid_media("/sdcard/Download", "/sdcard/Download/a"));
        assert!(valid_media(root, "/sdcard/Pictures/ТВ/Фото 1.jpg"));
        assert_eq!(extension("movie.MP4"), "mp4");
        assert_eq!(extension("photo.jpg.exe"), "bin");
        assert_eq!(quote("it's $(id).jpg"), "'it'\\''s $(id).jpg'");
    }
    #[test]
    fn scan_keeps_accessible_files_and_reports_each_failure() {
        let mut warnings = vec![];
        let files = scan(
            "/sdcard/DCIM",
            "/sdcard/DCIM/a b.jpg\0/sdcard/DCIM/../x\0/sdcard/DCIM/b\nc\x001",
            &mut warnings,
        );
        assert_eq!(files, ["/sdcard/DCIM/a b.jpg"]);
        assert_eq!(warnings.len(), 3);
        assert!(scan("/sdcard/DCIM", "0", &mut warnings).is_empty());
        assert_eq!(warnings.len(), 3);
    }
    #[test]
    fn only_known_partitions_and_active_slot() {
        assert_eq!(active_suffix("", "", true), None);
        assert_eq!(active_suffix("", "", false), Some(""));
        assert_eq!(active_suffix("", "b", true), Some("_b"));
        assert_eq!(active_suffix("_a", "b", true), None);
        assert_eq!(active_suffix("_c", "", true), None);
        assert!(partition_candidates("userdata", "_a").is_empty());
        assert!(partition_candidates("dtbo", "../../").is_empty());
        let paths = partition_candidates("boot", "_a");
        assert_eq!(paths[0], "/dev/block/by-name/boot_a");
        assert!(paths
            .iter()
            .all(|p| !p.contains("_b/") && !p.ends_with("_b")));
        assert_eq!(partition_candidates("vbmeta", "").len(), 2);
    }
    #[test]
    fn verify_before_inventory() {
        let tmp = tempfile::tempdir().unwrap();
        let file = tmp.path().join("f");
        fs::write(&file, b"abc").unwrap();
        let (size, digest) = verify(&file, Some(3)).unwrap();
        assert_eq!(size, 3);
        assert_eq!(digest, super::super::hash("abc"));
        assert!(verify(&file, Some(4)).is_err());
        assert!(verify(tmp.path(), None).is_err());
        fs::write(&file, b"").unwrap();
        assert!(verify(&file, None).is_err());
        assert!(verify(&file, Some(0)).is_ok());
    }
    #[test]
    fn old_snapshots_deserialize_without_file_metadata() {
        let old = r#"{"id":"12345678","device":"hash","created":1,"model":"TV","settings":{},"home":null,"packages":[],"disabled":[],"changes":[],"apks":{},"warnings":[]}"#;
        let s: Snapshot = serde_json::from_str(old).unwrap();
        assert!(s.media.is_empty() && s.partitions.is_empty());
    }
}
