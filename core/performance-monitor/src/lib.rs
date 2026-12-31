//! Single read-only ADB round-trip per measurement. There are no background workers.
//! CPU is the fraction of busy ticks over an explicit idle interval, not load average.

use adb_parser::{df, meminfo, net_dev, ps, sections, stat, temperatures, top, Process};
use serde::{Deserialize, Serialize};
use std::time::{SystemTime, UNIX_EPOCH};

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct Sample {
    pub timestamp: u64,
    pub cpu_pct: Option<f64>,
    pub ram_total_mb: Option<u64>,
    pub ram_available_mb: Option<u64>,
    pub storage_total_mb: Option<u64>,
    pub storage_free_mb: Option<u64>,
    pub temperature_c: Option<f64>,
    pub rx_bytes: Option<u64>,
    pub tx_bytes: Option<u64>,
    pub processes: Vec<Process>,
    pub warnings: Vec<String>,
}

pub const THERMAL: &str = r#"for z in /sys/class/thermal/thermal_zone*; do
    [ -r "$z/temp" ] || continue
    read -r value < "$z/temp" || continue
    read -r sensor < "$z/type" || sensor=$z
    printf '%s %s\n' "$sensor" "$value"
done"#;

// Don't let a denied optional read hide successful sections. Read /proc/stat *after*
// running top, so that its own startup cost isn't charged to the quiet CPU window.
fn command() -> String {
    format!(
        r#"
echo ::cleantv::memory
cat /proc/meminfo
echo ::cleantv::storage
df -k /data 2>/dev/null || df /data
echo ::cleantv::network
cat /proc/net/dev
echo ::cleantv::thermal
{THERMAL}
echo ::cleantv::processes
top -b -n 1 -s 3 -o PID,RES,%CPU,NAME 2>/dev/null || top -b -n 1 2>/dev/null || top -n 1 2>/dev/null || ps
echo ::cleantv::initial
if head -n 1 /proc/stat; then
    sleep 0.25 2>/dev/null || sleep 1
    echo ::cleantv::final
    head -n 1 /proc/stat
fi
echo ::cleantv::end"#
    )
}

pub fn sample(mut shell: impl FnMut(&str) -> Result<String, String>) -> Result<Sample, String> {
    let reply = shell(&command())?;
    let timestamp = SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map_err(|e| e.to_string())?
        .as_secs();
    let mut result = parse_sample(&reply, timestamp)?;
    if result.processes.is_empty() {
        if let Ok(rows) = shell("ps -A -o PID,RSS,NAME 2>/dev/null || ps") {
            result.processes = ps(&rows).value;
        }
    }
    if result.processes.is_empty() {
        result.warnings.push("Таблица процессов недоступна".into());
    }
    Ok(result)
}

fn parse_sample(reply: &str, timestamp: u64) -> Result<Sample, String> {
    let parts = sections(reply);
    let read = |name: &str| parts.get(name).map(String::as_str).unwrap_or_default();
    let mut warnings = vec![];
    let memory = meminfo(read("memory")).value;
    let disks = df(read("storage")).value;
    // df /data can report an underlying mountpoint rather than /data directly.
    let storage = disks.iter().find(|p| p.mount == "/data").or_else(|| {
        if disks.len() == 1 {
            disks.first()
        } else {
            None
        }
    });
    let cpu_pct = stat(read("initial")).and_then(|first| stat(read("final"))?.usage_since(first));
    let sensors = temperatures(read("thermal"));
    let temperature_c = sensors.iter().map(|t| t.celsius).reduce(f64::max);
    let processes = top(read("processes")).value;
    let interfaces = net_dev(read("network")).value;
    let mut external = interfaces.iter().filter(|n| n.interface != "lo").peekable();
    let (rx_bytes, tx_bytes) = if external.peek().is_some() {
        (
            external
                .clone()
                .try_fold(0u64, |acc, i| acc.checked_add(i.rx_bytes)),
            external.try_fold(0u64, |acc, i| acc.checked_add(i.tx_bytes)),
        )
    } else {
        (None, None)
    };
    if memory.total_kb.is_none()
        && storage.is_none()
        && cpu_pct.is_none()
        && processes.is_empty()
        && temperature_c.is_none()
        && rx_bytes.is_none()
    {
        return Err(
            "Не удалось прочитать показатели. Проверьте подключение и разрешения ADB.".into(),
        );
    }
    if cpu_pct.is_none() {
        warnings.push("Недоступна разница счётчиков CPU из /proc/stat".into());
    }
    if memory.available_kb.is_none() {
        warnings.push("MemAvailable недоступен".into());
    }
    if storage.is_none() {
        warnings.push("Размер /data недоступен".into());
    }
    if temperature_c.is_none() {
        warnings.push("Датчики температуры недоступны".into());
    }
    if rx_bytes.is_none() {
        warnings.push("Статистика интерфейсов недоступна".into());
    }
    Ok(Sample {
        timestamp,
        cpu_pct,
        ram_total_mb: memory.total_kb.map(|m| m / 1024),
        ram_available_mb: memory.available_kb.map(|m| m / 1024),
        storage_total_mb: storage.map(|s| s.total_kb / 1024),
        storage_free_mb: storage.map(|s| s.available_kb / 1024),
        temperature_c,
        rx_bytes,
        tx_bytes,
        processes,
        warnings,
    })
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn readings_do_not_include_guest_twice_or_loopback() {
        let reply="::cleantv::initial\ncpu 10 5 5 60 20 0 0 0 0 0\n::cleantv::final\ncpu 25 5 10 100 40 0 0 0 10 0\n::cleantv::memory\nMemTotal: 1048576 kB\nMemAvailable: 524288 kB\n::cleantv::storage\n/dev/block/dm-3 8192 2048 6144 25% /data\n::cleantv::network\nlo: 512 0 0 0 0 0 0 0 256\nwlan0: 128 0 0 0 0 0 0 0 64\n::cleantv::thermal\ncpu-0 52000\ngpu 47\n::cleantv::processes\nPID NAME %CPU RES\n33 org.example 15,0 20M";
        let s = parse_sample(reply, 12345).unwrap();
        assert_eq!(s.timestamp, 12345);
        assert_eq!(s.cpu_pct, Some(25.0));
        assert_eq!(s.temperature_c, Some(52.0));
        assert_eq!(s.rx_bytes, Some(128));
        assert_eq!(s.tx_bytes, Some(64));
        assert_eq!(s.storage_free_mb, Some(6));
        assert_eq!(s.ram_total_mb, Some(1024));
        assert_eq!(s.ram_available_mb, Some(512));
        assert_eq!(s.processes[0].rss_kb, Some(20 * 1024));
        assert_eq!(s.processes[0].cpu_pct, Some(15.0));
        assert!(s.warnings.is_empty());
    }
    #[test]
    fn no_data_is_not_zero() {
        assert!(sample(|_| Err("offline".into())).is_err());
        assert!(parse_sample("Permission denied", 0).is_err());
        let s = parse_sample("::cleantv::memory\nMemTotal: 65536 kB\n", 0).unwrap();
        assert_eq!(s.cpu_pct, None);
        assert_eq!(s.ram_available_mb, None);
        assert!(!s.warnings.is_empty());
    }
}
