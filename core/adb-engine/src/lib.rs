//! Serialised ADB transport. No host shell, no implicit target, no retries on mutations.
use serde::Serialize;
use std::{
    io::{Read, Write},
    net::SocketAddr,
    path::{Path, PathBuf},
    process::{Command, Stdio},
    sync::{Arc, Mutex},
    thread,
    time::Duration,
};
use thiserror::Error;
use wait_timeout::ChildExt;

#[derive(Debug, Error)]
pub enum Error {
    #[error("ADB: {0}")]
    Io(#[from] std::io::Error),
    #[error("ADB: превышено время ожидания ({0} с)")]
    Timeout(u64),
    #[error("ADB ({code:?}): {stderr} {stdout}")]
    Exit {
        code: Option<i32>,
        stderr: String,
        stdout: String,
    },
    #[error("ADB: {0}")]
    Invalid(String),
    #[error("ADB: вывод превышает 32 МиБ")]
    Overflow,
}
type Result<T> = std::result::Result<T, Error>;
#[derive(Clone, Debug)]
pub struct Adb {
    path: PathBuf,
    queue: Arc<Mutex<()>>,
}
#[derive(Debug, Serialize, PartialEq)]
pub struct Device {
    pub serial: String,
    pub state: String,
    pub model: String,
}
#[derive(Debug, Serialize, PartialEq)]
pub struct Service {
    pub name: String,
    pub endpoint: String,
    pub pairing: bool,
}
pub fn parse_devices(raw: &str) -> Vec<Device> {
    raw.lines()
        .filter_map(|line| {
            let mut f = line.split_whitespace();
            let serial = f.next()?;
            let state = f.next()?;
            if serial == "List" || serial.starts_with('*') || !valid_serial(serial) {
                return None;
            }
            Some(Device {
                serial: serial.into(),
                state: state.into(),
                model: f
                    .find_map(|s| s.strip_prefix("model:"))
                    .unwrap_or("")
                    .replace('_', " "),
            })
        })
        .collect()
}
pub fn parse_services(raw: &str) -> Vec<Service> {
    raw.lines()
        .filter_map(|line| {
            let mut f = line.split_whitespace();
            let name = f.next()?;
            let ty = f.next()?.trim_end_matches('.');
            if !matches!(
                ty,
                "_adb-tls-pairing._tcp" | "_adb-tls-connect._tcp" | "_adb._tcp"
            ) {
                return None;
            }
            Some(Service {
                name: name.into(),
                endpoint: endpoint(f.next()?).ok()?,
                pairing: ty.contains("pairing"),
            })
        })
        .collect()
}
pub fn valid_serial(s: &str) -> bool {
    !s.is_empty()
        && s.len() <= 255
        && !s.starts_with('-')
        && s.bytes()
            .all(|c| c.is_ascii_alphanumeric() || b"-_.:[]%".contains(&c))
}
pub fn valid_package(s: &str) -> bool {
    !s.is_empty()
        && s.len() <= 255
        && s.split('.').all(|part| {
            part.as_bytes().first().is_some_and(u8::is_ascii_alphabetic)
                && part.bytes().all(|c| c.is_ascii_alphanumeric() || c == b'_')
        })
}
pub fn endpoint(raw: &str) -> Result<String> {
    let raw = raw.trim();
    let addr = raw
        .parse::<SocketAddr>()
        .or_else(|_| raw.parse().map(|ip| SocketAddr::new(ip, 5555)))
        .map_err(|_| Error::Invalid("Укажите IP и порт".into()))?;
    if addr.port() == 0 || addr.ip().is_unspecified() || addr.ip().is_multicast() {
        return Err(Error::Invalid("Недопустимый адрес".into()));
    }
    Ok(addr.to_string())
}
const CAP: usize = 32 * 1024 * 1024;
fn drain(mut pipe: impl Read + Send + 'static) -> thread::JoinHandle<std::io::Result<Vec<u8>>> {
    thread::spawn(move || {
        let mut data = Vec::new();
        pipe.by_ref()
            .take((CAP + 1) as u64)
            .read_to_end(&mut data)?;
        std::io::copy(&mut pipe, &mut std::io::sink())?;
        Ok(data)
    })
}
fn string(bytes: &[u8]) -> String {
    String::from_utf8_lossy(bytes).trim().to_owned()
}
impl Adb {
    pub fn new(path: impl AsRef<Path>) -> Self {
        Self {
            path: path.as_ref().into(),
            queue: Default::default(),
        }
    }
    pub fn path(&self) -> &Path {
        &self.path
    }
    fn process(&self, args: &[&str], input: Option<&str>, seconds: u64) -> Result<Vec<u8>> {
        let _turn = self
            .queue
            .lock()
            .map_err(|_| Error::Invalid("очередь остановлена".into()))?;
        let mut cmd = Command::new(&self.path);
        #[cfg(windows)]
        {
            use std::os::windows::process::CommandExt;
            cmd.creation_flags(0x08000000);
        }
        let mut child = cmd
            .args(args)
            .stdin(if input.is_some() {
                Stdio::piped()
            } else {
                Stdio::null()
            })
            .stdout(Stdio::piped())
            .stderr(Stdio::piped())
            .spawn()?;
        let out = drain(child.stdout.take().unwrap());
        let err = drain(child.stderr.take().unwrap());
        if let Some(code) = input {
            if let Err(e) = writeln!(child.stdin.take().unwrap(), "{code}") {
                let _ = child.kill();
                let _ = child.wait();
                return Err(e.into());
            }
        }
        let Some(status) = child.wait_timeout(Duration::from_secs(seconds))? else {
            let _ = child.kill();
            let _ = child.wait();
            return Err(Error::Timeout(seconds));
        };
        let out = out.join().map_err(|_| Error::Invalid("stdout".into()))??;
        let err = err.join().map_err(|_| Error::Invalid("stderr".into()))??;
        if out.len() > CAP || err.len() > CAP {
            return Err(Error::Overflow);
        }
        if !status.success() {
            return Err(Error::Exit {
                code: status.code(),
                stderr: string(&err),
                stdout: string(&out),
            });
        }
        Ok(out)
    }
    fn host(&self, args: &[&str]) -> Result<String> {
        self.process(args, None, 15).map(|d| string(&d))
    }
    pub fn version(&self) -> Result<String> {
        let text = self.host(&["version"])?;
        if !text.contains("Android Debug Bridge version") {
            return Err(Error::Invalid("неизвестная версия".into()));
        }
        Ok(text.lines().take(2).collect::<Vec<_>>().join(" "))
    }
    pub fn devices(&self) -> Result<Vec<Device>> {
        self.host(&["devices", "-l"]).map(|s| parse_devices(&s))
    }
    pub fn services(&self) -> Result<Vec<Service>> {
        self.host(&["mdns", "services"]).map(|s| parse_services(&s))
    }
    pub fn connect(&self, addr: &str) -> Result<String> {
        let s = self.host(&["connect", &endpoint(addr)?])?;
        if !s.starts_with("connected to ") && !s.starts_with("already connected to ") {
            return Err(Error::Invalid(s));
        }
        Ok(s)
    }
    pub fn disconnect(&self, addr: &str) -> Result<String> {
        self.host(&["disconnect", &endpoint(addr)?])
    }
    pub fn pair(&self, addr: &str, code: &str) -> Result<String> {
        if code.len() != 6 || !code.bytes().all(|b| b.is_ascii_digit()) {
            return Err(Error::Invalid("Ожидается шестизначный код".into()));
        }
        let s = string(&self.process(&["pair", &endpoint(addr)?], Some(code), 35)?);
        if !s.contains("Successfully paired") {
            return Err(Error::Invalid("Сопряжение не подтверждено".into()));
        }
        Ok("Сопряжение подтверждено".into())
    }
    pub fn device(&self, serial: &str) -> Result<Target<'_>> {
        if !valid_serial(serial) {
            return Err(Error::Invalid("Укажите одно устройство".into()));
        }
        let target = Target {
            adb: self,
            serial: serial.into(),
        };
        if target.run(&["get-state"], 8).as_deref().ok() != Some("device") {
            if serial.parse::<SocketAddr>().is_ok() {
                self.connect(serial)?;
            }
            let state = target.run(&["get-state"], 8)?;
            if state != "device" {
                return Err(Error::Invalid(state));
            }
        }
        Ok(target)
    }
}
pub struct Target<'a> {
    adb: &'a Adb,
    pub serial: String,
}
impl Target<'_> {
    pub fn run(&self, args: &[&str], seconds: u64) -> Result<String> {
        let mut v = vec!["-s", self.serial.as_str()];
        v.extend(args);
        let s = string(&self.adb.process(&v, None, seconds)?);
        if s.lines().any(|l| {
            l.starts_with("Failure [")
                || l.starts_with("Error: ")
                || l.starts_with("Exception occurred while executing ")
        }) {
            return Err(Error::Invalid(s));
        }
        Ok(s)
    }
    pub fn shell(&self, cmd: &str) -> Result<String> {
        self.run(&["shell", cmd], 25)
    }
    pub fn read(&self, cmd: &str) -> std::result::Result<String, String> {
        self.shell(cmd).map_err(|e| e.to_string())
    }
    pub fn install(&self, path: &Path) -> Result<()> {
        let path = path.canonicalize()?;
        let result = self.run(&["install", "-r", &path.to_string_lossy()], 240)?;
        if !result.lines().any(|l| l.trim() == "Success") {
            return Err(Error::Invalid(result));
        }
        Ok(())
    }
    pub fn pull(&self, remote: &str, path: &Path) -> Result<()> {
        if !remote.starts_with('/') {
            return Err(Error::Invalid("Нужен абсолютный путь".into()));
        }
        self.run(&["pull", remote, &path.to_string_lossy()], 600)?;
        Ok(())
    }
    pub fn push(&self, path: &Path, remote: &str) -> Result<()> {
        if !remote.starts_with('/') {
            return Err(Error::Invalid("Нужен абсолютный путь".into()));
        }
        self.run(
            &["push", &path.canonicalize()?.to_string_lossy(), remote],
            600,
        )?;
        Ok(())
    }
    pub fn screenshot(&self) -> Result<Vec<u8>> {
        let data = self.adb.process(
            &["-s", &self.serial, "exec-out", "screencap", "-p"],
            None,
            30,
        )?;
        if !data.starts_with(b"\x89PNG\r\n\x1a\n") || !data.ends_with(b"IEND\xaeB\x60\x82") {
            return Err(Error::Invalid("Нет полного кадра PNG".into()));
        }
        Ok(data)
    }
    pub fn interactive(&self) -> Result<()> {
        let status = Command::new(&self.adb.path)
            .args(["-s", &self.serial, "shell"])
            .status()?;
        if !status.success() {
            return Err(Error::Invalid(status.to_string()));
        }
        Ok(())
    }
}
#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn detect() {
        let d=parse_devices("List of devices attached\n* daemon started *\nabc device product:a model:Mi_TV\n1 unauthorized");
        assert_eq!(d.len(), 2);
        assert_eq!(d[0].model, "Mi TV");
        assert_eq!(d[1].state, "unauthorized");
    }
    #[test]
    fn mdns() {
        assert!(parse_services("x _adb-tls-pairing._tcp. 192.168.1.1:41230")[0].pairing)
    }
    #[test]
    fn validation() {
        assert!(!valid_serial("-a"));
        assert!(!valid_package("com.x;echo"));
        assert!(valid_package("com.x_2"));
        assert!(endpoint("127.0.0.1:0").is_err());
        assert_eq!(endpoint("::1").unwrap(), "[::1]:5555");
    }
    #[test]
    fn missing_executable() {
        assert!(Adb::new("missing-test-executable-adb").devices().is_err())
    }
}
