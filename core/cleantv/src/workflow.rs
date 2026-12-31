use super::*;
use backup_engine::{self as backup, Change, Snapshot, Values, HOME};
use performance_monitor::Sample;
use serde::{Deserialize, Serialize};

#[derive(Serialize, Deserialize)]
struct Plan {
    id: String,
    device: String,
    identity: String,
    created: u64,
    settings: Values,
    profile: String,
    scale: Option<f32>,
    changes: Vec<Change>,
    warnings: Vec<String>,
    before: Sample,
    upgrade: bool,
    apk_hash: Option<String>,
}
pub fn sample(tv: &Target, dir: &Path) -> Result<Sample> {
    let measurement =
        performance_monitor::sample(|cmd| tv.read(cmd)).map_err(anyhow::Error::msg)?;
    let key = backup::hash(&tv.serial);
    let mut db = db(dir)?;
    let tx = db.transaction()?;
    tx.execute(
        "INSERT INTO sample (device,data) VALUES (?1,?2)",
        (&key, serde_json::to_string(&measurement)?),
    )?;
    tx.execute("DELETE FROM sample WHERE device=?1 AND id NOT IN (SELECT id FROM sample WHERE device=?1 ORDER BY id DESC LIMIT 720)",[key])?;
    tx.commit()?;
    Ok(measurement)
}
fn db(dir: &Path) -> Result<rusqlite::Connection> {
    let conn = rusqlite::Connection::open(dir.join("history.sqlite"))?;
    conn.execute_batch("CREATE TABLE IF NOT EXISTS sample (id INTEGER PRIMARY KEY,device TEXT NOT NULL,data TEXT NOT NULL); CREATE INDEX IF NOT EXISTS sample_device ON sample(device,id);")?;
    Ok(conn)
}
pub fn history(tv: &Target, dir: &Path) -> Result<Value> {
    let conn = db(dir)?;
    let mut stmt =
        conn.prepare("SELECT data FROM sample WHERE device=?1 ORDER BY id DESC LIMIT 180")?;
    let rows = stmt.query_map([backup::hash(&tv.serial)], |row| row.get::<_, String>(0))?;
    let mut out = Vec::<Value>::new();
    for row in rows {
        out.push(serde_json::from_str(&row?)?);
    }
    out.reverse();
    Ok(json!(out))
}
pub fn check_owner(tv: &Target) -> Result<()> {
    let user = tv
        .shell("am get-current-user")
        .or_else(|_| tv.shell("cmd activity get-current-user"))?;
    ensure!(
        user == "0",
        "Изменения доступны только для владельца Android (пользователь 0)"
    );
    Ok(())
}
impl App {
    pub fn plan(&self, tv: &Target, r: &Value, progress: &dyn Fn(&str)) -> Result<Value> {
        check_owner(tv)?;
        progress("Сбор профиля и проверка совместимости");
        let profile = device_inspector::inspect(|cmd| tv.read(cmd)).map_err(anyhow::Error::msg)?;
        let device = format!(
            "{} {}",
            profile.manufacturer.as_deref().unwrap_or_default(),
            profile.model.as_deref().unwrap_or("Android")
        );
        let upgrade = r["upgrade"].as_bool().unwrap_or(false);
        let apk_hash = if upgrade {
            ensure!(
                profile.api.is_some_and(|v| v >= 23),
                "Не подтверждён Android API 23+"
            );
            Some(backup::file_hash(&self.apk).context("Нет встроенного APK")?)
        } else {
            None
        };
        let preset = field(r, "profile")?;
        let scale = r["scale"].as_f64().map(|n| n as f32);
        let settings = backup::read_settings(tv)?;
        let changes = optimizer::plan(preset, scale, &settings)?;
        let packages: Vec<_> = profile.packages.into_iter().map(|p| p.name).collect();
        let mut warnings = optimizer::advice(
            profile.manufacturer.as_deref().unwrap_or_default(),
            profile.model.as_deref().unwrap_or_default(),
            &packages,
        );
        if upgrade {
            warnings.push("Будет установлен или обновлён CleanTV Launcher. Выбор основного экрана вручную. Откат параметров не удаляет APK.".into())
        }
        progress("Исходный замер");
        let before = sample(tv, &self.root)?;
        if let (Some(a), Some(t)) = (before.ram_available_mb, before.ram_total_mb) {
            if t > 0 && a * 10 < t {
                warnings.push(format!("Доступно менее 10 % ОЗУ ({a} МиБ)"))
            }
        }
        for p in before
            .processes
            .iter()
            .filter(|p| {
                p.cpu_pct.is_some_and(|c| c >= 25.) || p.rss_kb.is_some_and(|k| k > 150 * 1024)
            })
            .take(4)
        {
            warnings.push(format!("Высокое потребление ресурсов в момент замера · {}. Проверьте процесс в мониторинге.",p.name))
        }
        let plan = Plan {
            id: backup::id(),
            device,
            identity: backup::identity(tv)?,
            created: backup::now(),
            settings,
            profile: preset.into(),
            scale,
            changes,
            warnings,
            before,
            upgrade,
            apk_hash,
        };
        let dir = self.root.join("plans");
        fs::create_dir_all(&dir)?;
        backup::save(&dir.join(&plan.id), &plan)?;
        Ok(json!(plan))
    }
    pub fn apply(&self, tv: &Target, r: &Value, progress: &dyn Fn(&str)) -> Result<Value> {
        let id = field(r, "id")?;
        ensure!(backup::valid_id(id), "Идентификатор плана");
        let path = self.root.join("plans").join(id);
        let plan: Plan = serde_json::from_slice(
            &fs::read(&path).context("План недоступен. Сформируйте новый.")?,
        )?;
        ensure!(
            plan.id == id && (plan.created..=plan.created + 900).contains(&backup::now()),
            "План устарел"
        );
        check_owner(tv)?;
        ensure!(plan.identity == backup::identity(tv)?, "Другое устройство");
        ensure!(
            plan.changes == optimizer::plan(&plan.profile, plan.scale, &plan.settings)?,
            "План изменён"
        );
        if plan.upgrade {
            ensure!(
                Some(backup::file_hash(&self.apk)?) == plan.apk_hash,
                "APK изменился"
            )
        }
        ensure!(plan.upgrade || !plan.changes.is_empty(), "Нет изменений");
        progress("Резервная копия исходного состояния");
        let s = backup::capture(tv, &self.backups, plan.changes.clone(), false, progress)?;
        ensure!(
            s.device == plan.identity
                && s.settings
                    .iter()
                    .all(|(k, v)| plan.settings.get(k).is_none_or(|old| old == v)),
            "Исходное состояние изменилось. Пересоберите план."
        );
        fs::rename(&path, path.with_extension("used"))?;
        self.commit(tv, &plan, &s, progress).with_context(|| {
            format!(
                "Копия {}. Сверьте журнал и выполните откат при необходимости",
                s.id
            )
        })
    }
    fn commit(
        &self,
        tv: &Target,
        plan: &Plan,
        s: &Snapshot,
        progress: &dyn Fn(&str),
    ) -> Result<Value> {
        let log = |line: &str| backup::journal(&self.backups, &s.id, line);
        if plan.upgrade {
            progress("Установка CleanTV Launcher");
            log("install CleanTV Launcher")?;
            tv.install(&self.apk)?;
            ensure!(
                backup::packages(tv, "")?.contains(HOME),
                "Установка не подтверждена"
            );
            log("launcher installed")?;
        }
        for c in &plan.changes {
            progress(&c.description);
            ensure!(
                backup::identity(tv)? == s.device && backup::read_settings(tv)?[&c.key] == c.from,
                "Изменение состояния во время операции"
            );
            log(&format!("apply {} -> {}", c.key, c.to))?;
            if let Err(e) = backup::set(tv, &c.key, &c.to) {
                let rollback = backup::restore(tv, &self.backups, s, None);
                bail!(
                    "Ошибка записи {}: {e}. Результат отката параметров: {rollback:?}",
                    c.key
                )
            }
            log(&format!("verified {}", c.key))?;
        }
        progress("Проверка системных функций");
        let mut checks = Vec::new();
        for (label, cmd, needle) in [
            ("Загрузка Android", "getprop sys.boot_completed", "1"),
            ("Менеджер пакетов", "pm path android", "package:"),
            ("Дисплей", "wm size", "size:"),
        ] {
            let result = if tv.shell(cmd).is_ok_and(|v| v.contains(needle)) {
                "подтверждено"
            } else {
                "не подтверждено"
            };
            checks.push(format!("{label} · {result}"))
        }
        checks.push(format!(
            "HOME · {}",
            backup::home(tv).unwrap_or_else(|| "не определён".into())
        ));
        if plan.upgrade {
            checks.push("Установка CleanTV Launcher подтверждена".into())
        }
        checks.push(
            "Проверьте пульт, эфир, HDMI/CEC, звук, DRM, HDR, сеть и сон на телевизоре.".into(),
        );
        let actual = backup::read_settings(tv)?;
        ensure!(
            plan.changes.iter().all(|c| actual[&c.key] == c.to),
            "Проверка параметров не пройдена"
        );
        progress("Повторный замер и запись отчёта");
        let after = sample(tv, &self.root)?;
        let path = self.backups.join(&s.id).join("comparison.json");
        let result = json!({"backup":s.id,"before":plan.before,"after":after,"checks":checks,"report":path,"changes":plan.changes});
        let mut local = result.clone();
        local.as_object_mut().unwrap().remove("report");
        backup::save(&path, &local)?;
        log("comparison saved")?;
        Ok(result)
    }
}
#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn sqlite_is_local() {
        let dir = tempfile::tempdir().unwrap();
        let conn = db(dir.path()).unwrap();
        assert_eq!(
            conn.query_row("SELECT COUNT(*) FROM sample", [], |row| row
                .get::<_, i64>(0))
                .unwrap(),
            0
        );
    }
}
