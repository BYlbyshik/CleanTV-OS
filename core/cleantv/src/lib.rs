//! Shared local command service for the CLI and Studio.
mod bundle;
mod workflow;
use adb_engine::{valid_package, Adb, Target};
use anyhow::{bail, ensure, Context, Result};
use backup_engine as backup;
use fs2::FileExt;
use serde_json::{json, Value};
use std::{
    fs,
    path::{Path, PathBuf},
};

fn field<'a>(r: &'a Value, k: &str) -> Result<&'a str> {
    r[k].as_str()
        .filter(|s| !s.trim().is_empty() && !s.contains('\0'))
        .with_context(|| format!("Требуется поле {k}"))
}
pub struct App {
    root: PathBuf,
    backups: PathBuf,
    bin: PathBuf,
    apk: PathBuf,
    adb: Option<Adb>,
}
impl App {
    pub fn local() -> Result<Self> {
        let dirs = directories::ProjectDirs::from("org", "CleanTV", "CleanTV Studio")
            .context("Нет каталога данных")?;
        Self::new(dirs.data_local_dir())
    }
    pub fn new(dir: &Path) -> Result<Self> {
        fs::create_dir_all(dir)?;
        #[cfg(unix)]
        {
            use std::os::unix::fs::PermissionsExt;
            fs::set_permissions(dir, fs::Permissions::from_mode(0o700))?;
        }
        let bin = bundle::prepare(dir)?;
        let adb = bundle::find(dir, &bin);
        let apk = bin.join("CleanTV-Launcher.apk");
        Ok(Self {
            root: dir.into(),
            backups: dir.join("backups"),
            bin,
            apk,
            adb,
        })
    }
    pub fn execute(&mut self, r: &Value, progress: &dyn Fn(&str)) -> Result<Value> {
        let op = field(r, "op")?;
        let _lock = if matches!(
            op,
            "apply"
                | "restore"
                | "restore_apk"
                | "backup"
                | "install"
                | "uninstall"
                | "disable"
                | "enable"
                | "launcher_install"
                | "trim"
                | "reboot"
                | "shell"
                | "push"
        ) {
            let file = fs::OpenOptions::new()
                .create(true)
                .truncate(false)
                .write(true)
                .open(self.root.join("operation.lock"))?;
            file.try_lock_exclusive()
                .context("Уже выполняется другая операция")?;
            Some(file)
        } else {
            None
        };
        match op {
            "open_folder" => {
                open::that(&self.root)?;
                return Ok(json!(self.root));
            }
            "flash" => {
                return Ok(json!(flash_engine::inspect_with_key(
                    Path::new(field(r, "path")?),
                    Some(&self.root.join("firmware-ed25519.pub"))
                )?))
            }
            "fastboot" => {
                let exe = if cfg!(windows) {
                    "fastboot.exe"
                } else {
                    "fastboot"
                };
                let mut path = self.bin.join(exe);
                if !path.is_file() {
                    path = self
                        .adb
                        .as_ref()
                        .context("Fastboot недоступен")?
                        .path()
                        .with_file_name(exe);
                }
                return Ok(json!(flash_engine::fastboot::inspect(&path)?));
            }
            "tools" | "set_adb" => {
                let config = self.root.join("adb.txt");
                let path = if op == "tools" {
                    self.bin.join(bundle::ADB)
                } else {
                    PathBuf::from(field(r, "path")?)
                };
                let adb = bundle::validate(&path)?;
                let version = adb.version()?;
                if op == "tools" {
                    if config.exists() {
                        fs::remove_file(config)?
                    }
                } else {
                    fs::write(config, path.to_string_lossy().as_bytes())?
                }
                self.adb = Some(adb);
                return Ok(json!(version));
            }
            "status" => {
                let mut devices = vec![];
                let mut services = vec![];
                let mut version = None;
                if let Some(adb) = &self.adb {
                    version = Some(adb.version()?);
                    devices = adb.devices()?;
                    services = adb.services().unwrap_or_default();
                }
                return Ok(
                    json!({"folder":self.root,"adb":self.adb.as_ref().map(Adb::path),"version":version,"launcher":self.apk.is_file().then_some(&self.apk),"devices":devices,"services":services}),
                );
            }
            _ => (),
        }
        let adb = self.adb.as_ref().context("Укажите ADB в настройках")?;
        match op {
            "pair" => return Ok(json!(adb.pair(field(r, "address")?, field(r, "code")?)?)),
            "connect" => return Ok(json!(adb.connect(field(r, "address")?)?)),
            "disconnect" => return Ok(json!(adb.disconnect(field(r, "serial")?)?)),
            _ => (),
        }
        let tv = adb.device(field(r, "serial")?)?;
        let package = || -> Result<&str> {
            let p = field(r, "package")?;
            ensure!(valid_package(p), "Имя пакета");
            Ok(p)
        };
        let capture = || -> Result<backup::Snapshot> {
            workflow::check_owner(&tv)?;
            progress("Снимок конфигурации");
            let snapshot = backup::capture(&tv, &self.backups, vec![], false, progress)?;
            let desc = if matches!(op, "enable" | "disable" | "uninstall") {
                format!("{op} {}", package()?)
            } else {
                op.to_owned()
            };
            backup::journal(&self.backups, &snapshot.id, &desc)?;
            Ok(snapshot)
        };
        let output = match op {
            "inspect" | "export" => {
                progress("Системные свойства, память, экран, процессы и пакеты");
                let profile =
                    device_inspector::inspect(|cmd| tv.read(cmd)).map_err(anyhow::Error::msg)?;
                if op == "inspect" {
                    return Ok(json!(profile));
                }
                let format = field(r, "format")?;
                ensure!(matches!(format, "json" | "txt" | "html"), "Формат экспорта");
                let content =
                    device_inspector::export(&profile, format).map_err(anyhow::Error::msg)?;
                let path = self
                    .root
                    .join(format!("CleanTV-{}.{}", backup::id(), format));
                fs::write(&path, content)?;
                json!(path)
            }
            "sample" => json!(workflow::sample(&tv, &self.root)?),
            "history" => workflow::history(&tv, &self.root)?,
            "packages" => {
                let sys = backup::packages(&tv, "-s")?;
                let off = backup::packages(&tv, "-d")?;
                json!(backup::packages(&tv,"")?.into_iter().map(|p|json!({"package":p,"system":sys.contains(&p),"enabled":!off.contains(&p)})).collect::<Vec<_>>())
            }
            "analyze" => json!(package_analyzer::analyze(|cmd| tv.read(cmd), package()?)
                .map_err(anyhow::Error::msg)?),
            "plan" => self.plan(&tv, r, progress)?,
            "apply" => self.apply(&tv, r, progress)?,
            "backup" => {
                let want = r["apks"].as_bool().unwrap_or(false);
                let s = backup::capture_extended(
                    &tv,
                    &self.backups,
                    want,
                    r["media"].as_bool().unwrap_or(false),
                    r["partitions"].as_bool().unwrap_or(false),
                    progress,
                )?;
                json!(format!(
                    "Сохранена копия {} · APK {} · медиа {} · разделы {} · предупреждения {}",
                    s.id,
                    s.apks.len(),
                    s.media.len(),
                    s.partitions.len(),
                    s.warnings.len()
                ))
            }
            "backups" => {
                let mut out = Vec::new();
                for s in backup::list(&self.backups, &backup::identity(&tv)?)? {
                    let keys: Vec<_> = if s.changes.is_empty() {
                        backup::SCALES.into_iter().collect()
                    } else {
                        s.changes.iter().map(|c| c.key.as_str()).collect()
                    };
                    out.push(json!({"id":s.id,"model":s.model,"created":s.created,"changes":keys,"apks":s.apks.len(),"apkNames":s.apks.keys().collect::<Vec<_>>(),"warnings":s.warnings}));
                }
                json!(out)
            }
            "restore" | "restore_apk" => {
                let s = backup::load(&self.backups, field(r, "id")?, &backup::identity(&tv)?)?;
                let _original = capture()?;
                if op == "restore_apk" {
                    backup::restore_apk(&tv, &self.backups, &s, package()?)?;
                    json!("APK восстановлен")
                } else {
                    let restored = backup::restore(&tv, &self.backups, &s, r["key"].as_str())?;
                    json!(format!(
                        "Параметры проверены · восстановлено {}",
                        restored.len()
                    ))
                }
            }
            "logs" => {
                let lines = r["lines"].as_u64().unwrap_or(200).clamp(1, 2000);
                json!(tv.run(
                    &["logcat", "-d", "-v", "threadtime", "-t", &lines.to_string()],
                    30
                )?)
            }
            "shell" => json!(tv.shell(field(r, "command")?)?),
            "interactive" => {
                tv.interactive()?;
                Value::Null
            }
            "screenshot" => {
                let path = self.root.join(format!("CleanTV-{}.png", backup::id()));
                fs::write(&path, tv.screenshot()?)?;
                json!(path)
            }
            "pull" => {
                let dir = Path::new(field(r, "path")?);
                ensure!(dir.is_dir(), "Выберите папку");
                let target = dir.join(format!("CleanTV-{}", backup::id()));
                fs::create_dir(&target)?;
                tv.pull(field(r, "remote")?, &target)?;
                json!(target)
            }
            "push" => {
                let path = Path::new(field(r, "path")?);
                ensure!(path.is_file(), "Файл недоступен");
                tv.push(path, field(r, "remote")?)?;
                json!("Файл отправлен")
            }
            "reboot" => {
                tv.run(&["reboot"], 20)?;
                json!("Запрос на перезагрузку отправлен")
            }
            "trim" => {
                capture()?;
                tv.run(&["shell", "pm trim-caches 1G"], 120)?;
                json!("Android обработал запрос на освобождение до 1 ГиБ свободного места")
            }
            "install" | "launcher_install" => {
                let path = if op == "install" {
                    Path::new(field(r, "path")?)
                } else {
                    &self.apk
                };
                ensure!(
                    path.is_file()
                        && path
                            .extension()
                            .is_some_and(|s| s.eq_ignore_ascii_case("apk")),
                    "APK не найден"
                );
                capture()?;
                tv.install(path)?;
                if op == "launcher_install" {
                    ensure!(
                        backup::packages(&tv, "")?.contains(backup::HOME),
                        "Не удалось подтвердить установку"
                    )
                }
                json!("Установка подтверждена")
            }
            "uninstall" | "disable" | "enable" => {
                let name = package()?;
                ensure!(
                    backup::packages(&tv, "-3")?.contains(name),
                    "Операция доступна только для пользовательских приложений"
                );
                if op != "enable" {
                    guard_package(&tv, name)?
                }
                capture()?;
                match op {
                    "uninstall" => {
                        ensure!(
                            tv.run(&["uninstall", name], 120)?.contains("Success")
                                && !backup::packages(&tv, "")?.contains(name),
                            "Удаление не подтверждено"
                        );
                        json!("Приложение удалено")
                    }
                    _ => {
                        let cmd = if op == "enable" {
                            "enable"
                        } else {
                            "disable-user"
                        };
                        tv.shell(&format!("pm {cmd} --user 0 {name}"))?;
                        ensure!(
                            backup::packages(&tv, "-d")?.contains(name) == (op == "disable"),
                            "Состояние не подтверждено"
                        );
                        json!("Состояние пакета проверено")
                    }
                }
            }
            "launch" | "launcher_open" => {
                if op == "launcher_open" {
                    tv.shell("am start -n org.cleantv.launcher/.MainActivity")?;
                } else {
                    let package = package()?;
                    let output=tv.shell(&format!("monkey -p {package} -c android.intent.category.LEANBACK_LAUNCHER -c android.intent.category.LAUNCHER 1"))?;
                    ensure!(
                        output.contains("Events injected: 1"),
                        "Нет доступной активности"
                    )
                }
                json!("Запрос на запуск отправлен")
            }
            "home_settings" => {
                tv.shell("am start -a android.settings.HOME_SETTINGS")
                    .context(
                        "Прошивка не предоставляет выбор HOME. Используйте настройки телевизора",
                    )?;
                json!("Открыт выбор домашнего экрана")
            }
            _ => bail!("Неизвестная операция"),
        };
        Ok(output)
    }
}
// DevicePolicy also logs unrelated app lists (for example personal apps).
// Look for an actual ComponentName or an explicit owner/admin package field.
fn sensitive_binding(output: &str, name: &str) -> bool {
    let component = format!("{name}/");
    output.lines().any(|line| {
        let lower = line.to_ascii_lowercase();
        if lower.contains("permission denial")
            || lower.contains("permission denied")
            || lower.contains("securityexception")
        {
            return true;
        }
        let fields =
            line.split(|c: char| !(c.is_ascii_alphanumeric() || matches!(c, '.' | '_' | '/')));
        fields.into_iter().any(|field| {
            field.starts_with(&component)
                || (field == name
                    && ["package", "admin", "owner"]
                        .iter()
                        .any(|key| lower.contains(key)))
        })
    })
}
fn guard_package(tv: &Target, name: &str) -> Result<()> {
    let home = backup::home(tv).context("Не удалось определить основной экран")?;
    ensure!(
        home.split('/').next() != Some(name)
            && (package_analyzer::classify(name, Some(false)) != "critical"
                || (name == backup::HOME && !home.starts_with("android/"))),
        "Пакет защищён"
    );
    for cmd in [
        "dumpsys device_policy",
        "settings get secure default_input_method",
        "settings get secure enabled_accessibility_services",
    ] {
        let output = tv.shell(cmd)?;
        ensure!(
            !output.is_empty() && !sensitive_binding(&output, name),
            "Пакет используется системой или не удалось проверить зависимости"
        );
    }
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn administrator_guard_ignores_inventory_but_blocks_components() {
        let name = "org.cleantv.launcher";
        assert!(!sensitive_binding(
            "6: org.cleantv.launcher\n7: com.android.gallery3d",
            name
        ));
        assert!(!sensitive_binding("org.cleantv.launcher2/.Admin", name));
        for line in [
            "ComponentInfo{org.cleantv.launcher/.Admin}",
            "package=org.cleantv.launcher",
            "Permission Denial",
            "a/.Reader:org.cleantv.launcher/.Accessibility",
        ] {
            assert!(sensitive_binding(line, name))
        }
    }
    #[test]
    fn no_blank_ids() {
        assert!(field(&json!({"id":" "}), "id").is_err())
    }
    #[test]
    fn rejects_bad_target() {
        let d = tempfile::tempdir().unwrap();
        let mut app = App::new(d.path()).unwrap();
        assert!(app
            .execute(&json!({"op":"uninstall","package":"android"}), &|_| {})
            .is_err());
    }
}
