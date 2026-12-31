//! Read-only USB inventory. Only `devices` and named `getvar` queries are issued.
//! Values are bootloader claims, never evidence of image compatibility on their own.
use anyhow::{anyhow, bail, ensure, Context, Result};
use serde::Serialize;
use std::{
    collections::BTreeMap,
    io::{self, Read},
    path::Path,
    process::{Command, Stdio},
    thread,
    time::{Duration, Instant},
};
use wait_timeout::ChildExt;

#[derive(Debug, Serialize)]
pub struct FastbootDevice {
    pub serial: String,
    pub variables: BTreeMap<String, String>,
    pub warnings: Vec<String>,
}

const TIMEOUT: Duration = Duration::from_secs(4);
const BUDGET: Duration = Duration::from_secs(25);
const PIPE_LIMIT: u64 = 64 * 1024;

fn read_pipe(mut stream: impl Read + Send + 'static) -> thread::JoinHandle<io::Result<String>> {
    thread::spawn(move || {
        let mut bytes = Vec::new();
        stream
            .by_ref()
            .take(PIPE_LIMIT + 1)
            .read_to_end(&mut bytes)?;
        if bytes.len() as u64 > PIPE_LIMIT {
            io::copy(&mut stream, &mut io::sink())?;
            return Err(io::Error::new(
                io::ErrorKind::InvalidData,
                "Слишком большой ответ Fastboot",
            ));
        }
        Ok(String::from_utf8_lossy(&bytes).into_owned())
    })
}

fn execute(binary: &Path, args: &[&str], timeout: Duration) -> Result<String> {
    let mut command = Command::new(binary);
    #[cfg(windows)]
    {
        use std::os::windows::process::CommandExt;
        command.creation_flags(0x08000000);
    }
    let mut child = command
        .args(args)
        .stdin(Stdio::null())
        .stdout(Stdio::piped())
        .stderr(Stdio::piped())
        .spawn()
        .context("Не удалось запустить Fastboot")?;
    let out = read_pipe(child.stdout.take().expect("piped stdout"));
    let err = read_pipe(child.stderr.take().expect("piped stderr"));
    let status = match child.wait_timeout(timeout) {
        Ok(Some(status)) => status,
        result => {
            let _ = child.kill();
            let _ = child.wait();
            result.context("Ошибка ожидания Fastboot")?;
            bail!("Истекло время ожидания Fastboot")
        }
    };
    // Platform Tools normally prints getvar values to stderr even on success.
    let stderr = err
        .join()
        .map_err(|_| anyhow!("Ошибка чтения stderr Fastboot"))??;
    let stdout = out
        .join()
        .map_err(|_| anyhow!("Ошибка чтения stdout Fastboot"))??;
    let reply = format!("{stdout}\n{stderr}");
    if !status.success() {
        let message = reply
            .lines()
            .find(|line| is_failure(line))
            .or_else(|| reply.lines().find(|line| !line.trim().is_empty()))
            .unwrap_or("");
        bail!(
            "Fastboot ({status}) {}",
            message.chars().take(220).collect::<String>()
        );
    }
    Ok(reply)
}

fn is_failure(line: &str) -> bool {
    let line = line.trim().to_ascii_lowercase();
    line.starts_with("fastboot: error:") || line.starts_with("failed") || line.contains(" failed (")
}

fn variable(reply: &str, key: &str) -> Result<String> {
    let mut found = None;
    for line in reply.lines().map(str::trim) {
        ensure!(!is_failure(line), "Команда getvar завершилась ошибкой");
        let line = line.strip_prefix("(bootloader)").unwrap_or(line).trim();
        // Strip the entire key first. Partition keys contain embedded colons.
        let Some(value) = line
            .strip_prefix(key)
            .and_then(|tail| tail.trim_start().strip_prefix(':'))
        else {
            continue;
        };
        let value = value.trim();
        ensure!(
            !value.is_empty() && value.len() <= 512 && !value.chars().any(char::is_control),
            "Пустой или повреждённый ответ"
        );
        ensure!(
            found.is_none() || found == Some(value),
            "Противоречивые ответы загрузчика"
        );
        found = Some(value);
    }
    Ok(found.context("Переменная недоступна")?.to_owned())
}

fn list(reply: &str) -> Result<Vec<FastbootDevice>> {
    let mut counts = BTreeMap::<String, usize>::new();
    for line in reply.lines() {
        ensure!(!is_failure(line), "Ошибка перечисления устройств Fastboot");
        let mut fields = line.split_whitespace();
        let Some(serial) = fields.next() else {
            continue;
        };
        let state = fields.next();
        ensure!(
            state != Some("no") || fields.next() != Some("permissions"),
            "Нет разрешения на чтение USB-устройств Fastboot"
        );
        if state != Some("fastboot") {
            continue;
        }
        ensure!(
            serial.len() <= 255
                && !serial.starts_with('-')
                && serial
                    .bytes()
                    .all(|c| c.is_ascii_alphanumeric() || b"-_.?".contains(&c)),
            "Неоднозначный USB-идентификатор Fastboot"
        );
        *counts.entry(serial.to_owned()).or_default() += 1;
    }
    Ok(counts
        .into_iter()
        .map(|(serial, count)| {
            let mut warnings = Vec::new();
            if count > 1 || serial.contains('?') {
                warnings
                    .push("USB-идентификатор не уникален или отсутствует. Опрос пропущен".into());
            }
            FastbootDevice {
                serial,
                variables: BTreeMap::new(),
                warnings,
            }
        })
        .collect())
}

fn collect(mut run: impl FnMut(&[&str]) -> Result<String>) -> Result<Vec<FastbootDevice>> {
    let deadline = Instant::now() + BUDGET;
    let mut devices = list(&run(&["devices"])?)?;
    for device in &mut devices {
        if !device.warnings.is_empty() {
            continue;
        }
        let mut keys: Vec<String> = [
            "product",
            "hw-revision",
            "variant",
            "version-bootloader",
            "secure",
            "unlocked",
            "is-userspace",
            "current-slot",
            "slot-count",
            "has-slot:boot",
            "max-download-size",
            "partition-size:boot",
            "partition-size:recovery",
            "partition-size:super",
            "partition-size:vbmeta",
            "partition-size:system",
        ]
        .into_iter()
        .map(String::from)
        .collect();
        let mut index = 0;
        while let Some(key) = keys.get(index) {
            if Instant::now() >= deadline {
                device
                    .warnings
                    .push("Достигнут общий лимит времени опроса Fastboot".into());
                break;
            }
            let start = Instant::now();
            let response = run(&["-s", &device.serial, "getvar", key]);
            match response.and_then(|reply| variable(&reply, key)) {
                Ok(value) => {
                    device.variables.insert(key.clone(), value);
                }
                Err(error) => {
                    device.warnings.push(format!("{key}: {error}"));
                    if start.elapsed() >= TIMEOUT {
                        break;
                    }
                }
            }
            if key == "has-slot:boot" {
                let value = |name: &str| device.variables.get(name).map(String::as_str);
                if matches!(value("current-slot"), Some("a" | "b" | "_a" | "_b"))
                    || matches!(value("has-slot:boot"), Some("yes" | "true" | "1"))
                    || matches!(value("slot-count"), Some("2" | "0x2"))
                {
                    for partition in ["boot", "vendor_boot", "init_boot", "vbmeta", "system"] {
                        for slot in ["a", "b"] {
                            keys.push(format!("partition-size:{partition}_{slot}"));
                        }
                    }
                }
            }
            index += 1;
        }
    }
    Ok(devices)
}

/// Inspect devices already in Fastboot. This never changes the current Android boot mode.
/// The caller supplies the path to its bundled executable. No PATH lookup is performed.
pub fn inspect(binary: &Path) -> Result<Vec<FastbootDevice>> {
    let path = binary.canonicalize().context("Не найден файл Fastboot")?;
    ensure!(path.is_file(), "Ожидался исполняемый файл Fastboot");
    collect(|args| execute(&path, args, TIMEOUT))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn reads_named_variables_without_guessing() {
        assert_eq!(
            variable(
                "OKAY\r\n(bootloader) partition-size:boot_a: 0x02000000\r\nFinished.",
                "partition-size:boot_a"
            )
            .unwrap(),
            "0x02000000"
        );
        assert_eq!(
            variable("product: tv:board:03\nFinished.", "product").unwrap(),
            "tv:board:03"
        );
        for bad in [
            "secure-boot: yes",
            "secure:",
            "secure: yes\nsecure: no",
            "secure: yes\nFAILED (remote: missing)",
        ] {
            assert!(variable(bad, "secure").is_err());
        }
    }

    #[test]
    fn never_targets_ambiguous_identifiers() {
        let devices = collect(|args| {
            assert_eq!(args, ["devices"]);
            Ok("dupe\tfastboot\ndupe fastboot\n???? fastboot\nignored device".into())
        })
        .unwrap();
        assert_eq!(devices.len(), 2);
        assert!(devices
            .iter()
            .all(|d| d.variables.is_empty() && !d.warnings.is_empty()));
        assert!(list("-s fastboot").is_err());
        assert!(list("tcp:127.0.0.1:99 fastboot").is_err());
        assert!(list("???? no permissions (user)").is_err());
        assert!(list("\n").unwrap().is_empty());
    }

    #[test]
    fn collects_partial_profiles_and_only_issues_reads() {
        let devices = collect(|args| match args {
            ["devices"] => Ok("tv1\tfastboot\ntv2 fastboot".into()),
            ["-s", serial, "getvar", key] => match (*serial, *key) {
                ("tv1", "current-slot") => Ok("current-slot: b".into()),
                ("tv1", "partition-size:boot_b") => Ok("partition-size:boot_b: 0x100000".into()),
                (_, "product") => Ok(format!("product: {serial}")),
                _ => bail!("unsupported"),
            },
            _ => panic!("unexpected command"),
        })
        .unwrap();
        assert_eq!(devices[0].variables["partition-size:boot_b"], "0x100000");
        assert_eq!(devices[1].variables["product"], "tv2");
        assert!(!devices[0].warnings.is_empty());
        assert!(devices[1].warnings.iter().all(|w| !w.contains("boot_b")));
    }

    #[test]
    fn rejects_missing_binary() {
        let directory = tempfile::tempdir().unwrap();
        assert!(inspect(&directory.path().join("not-installed")).is_err());
    }
}
