use adb_engine::Adb;
use anyhow::{ensure, Result};
use std::path::{Path, PathBuf};
pub const ADB: &str = if cfg!(windows) { "adb.exe" } else { "adb" };

#[cfg(feature = "bundled")]
const BINARIES: &[(&str, &[u8])] = &[
    #[cfg(windows)]
    (ADB, include_bytes!("../../../tools/bin/windows/adb.exe")),
    #[cfg(windows)]
    (
        "AdbWinApi.dll",
        include_bytes!("../../../tools/bin/windows/AdbWinApi.dll"),
    ),
    #[cfg(windows)]
    (
        "AdbWinUsbApi.dll",
        include_bytes!("../../../tools/bin/windows/AdbWinUsbApi.dll"),
    ),
    #[cfg(windows)]
    (
        "fastboot.exe",
        include_bytes!("../../../tools/bin/windows/fastboot.exe"),
    ),
    #[cfg(target_os = "linux")]
    (ADB, include_bytes!("../../../tools/bin/linux/adb")),
    #[cfg(target_os = "linux")]
    (
        "fastboot",
        include_bytes!("../../../tools/bin/linux/fastboot"),
    ),
    (
        "CleanTV-Launcher.apk",
        include_bytes!("../../../out/CleanTV-Launcher.apk"),
    ),
];
#[cfg(not(feature = "bundled"))]
const BINARIES: &[(&str, &[u8])] = &[];

pub fn prepare(root: &Path) -> Result<PathBuf> {
    use sha2::{Digest, Sha256};
    use std::io::Write;
    let dir = root.join("tools").join(env!("CARGO_PKG_VERSION"));
    std::fs::create_dir_all(&dir)?;
    for &(name, bytes) in BINARIES {
        let path = dir.join(name);
        if !path.exists()
            || backup_engine::file_hash(&path)? != format!("{:x}", Sha256::digest(bytes))
        {
            let mut tmp = tempfile::NamedTempFile::new_in(&dir)?;
            tmp.write_all(bytes)?;
            tmp.as_file().sync_all()?;
            #[cfg(unix)]
            {
                use std::os::unix::fs::PermissionsExt;
                tmp.as_file()
                    .set_permissions(std::fs::Permissions::from_mode(if name.ends_with("apk") {
                        0o600
                    } else {
                        0o700
                    }))?;
            }
            tmp.persist(path)?;
        }
    }
    Ok(dir)
}
pub fn validate(path: &Path) -> Result<Adb> {
    ensure!(
        path.is_absolute()
            && path.is_file()
            && path
                .file_name()
                .and_then(|s| s.to_str())
                .is_some_and(|s| s.eq_ignore_ascii_case(ADB)),
        "Выберите файл {ADB}"
    );
    let adb = Adb::new(path);
    let v = adb.version()?;
    ensure!(
        v.split("1.0.")
            .nth(1)
            .and_then(|v| v.split_whitespace().next()?.parse::<u32>().ok())
            .is_some_and(|n| n >= 41),
        "Нужен современный ADB 1.0.41 или новее"
    );
    Ok(adb)
}
pub fn find(root: &Path, dir: &Path) -> Option<Adb> {
    let mut paths = Vec::new();
    if let Ok(p) = std::fs::read_to_string(root.join("adb.txt")) {
        paths.push(PathBuf::from(p.trim()))
    }
    paths.push(dir.join(ADB));
    for key in ["ANDROID_HOME", "ANDROID_SDK_ROOT"] {
        if let Some(sdk) = std::env::var_os(key) {
            paths.push(PathBuf::from(sdk).join("platform-tools").join(ADB))
        }
    }
    #[cfg(windows)]
    if let Some(app) = std::env::var_os("LOCALAPPDATA") {
        paths.push(
            PathBuf::from(app)
                .join("Android/Sdk/platform-tools")
                .join(ADB),
        )
    }
    #[cfg(unix)]
    paths.push(PathBuf::from("/usr/bin/adb"));
    paths.into_iter().find_map(|p| validate(&p).ok())
}
