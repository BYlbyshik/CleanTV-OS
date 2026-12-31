use crate::{report, Fields, Report};
use serde::{Deserialize, Serialize};
use std::collections::BTreeSet;

#[derive(Debug, Default, PartialEq, Eq, Clone, Serialize, Deserialize)]
pub struct Memory {
    pub total_kb: Option<u64>,
    pub available_kb: Option<u64>,
    pub free_kb: Option<u64>,
    pub cached_kb: Option<u64>,
}

/// Return KiB. Some Android tools append a B, some an iB, and some use lowercase.
pub(crate) fn size_kb(raw: &str, default_bytes: u64) -> Option<u64> {
    let s = raw.trim();
    let boundary = s
        .find(|c: char| c != '.' && !c.is_ascii_digit())
        .unwrap_or(s.len());
    let (digits, suffix) = s.split_at(boundary);
    let scale: u64 = match suffix.to_ascii_lowercase().as_str() {
        "" => default_bytes,
        "b" => 1,
        "k" | "kb" | "kib" => 1024,
        "m" | "mb" | "mib" => 1024 * 1024,
        "g" | "gb" | "gib" => 1024 * 1024 * 1024,
        "t" | "tb" | "tib" => 1024u64.pow(4),
        _ => return None,
    };
    if digits.contains('.') {
        let v = digits.parse::<f64>().ok()? * scale as f64 / 1024.;
        if !(0.0..u64::MAX as f64).contains(&v) {
            return None;
        }
        return Some(v.round() as u64);
    }
    let bytes = digits.parse::<u64>().ok()?.checked_mul(scale)?;
    Some(bytes / 1024)
}

pub fn meminfo(raw: &str) -> Report<Memory> {
    let mut m = Memory::default();
    for (field, total) in raw.lines().filter_map(|s| s.split_once(':')) {
        let kb = size_kb(&total.split_whitespace().collect::<String>(), 1024);
        match field.trim() {
            "MemTotal" => m.total_kb = kb,
            "MemAvailable" => m.available_kb = kb,
            "MemFree" => m.free_kb = kb,
            "Cached" => m.cached_kb = kb,
            _ => {}
        }
    }
    report(raw, m.clone(), m != Memory::default())
}

/// Parse free or free -k output. Toybox free without -k reports bytes on older releases.
pub fn free(raw: &str) -> Report<Memory> {
    free_with_units(raw, 1024)
}
pub fn free_with_units(raw: &str, unit_bytes: u64) -> Report<Memory> {
    let mut headers = vec![];
    let mut m = Memory::default();
    for row in raw.lines() {
        let cells: Vec<_> = row.split_whitespace().collect();
        if cells.first() == Some(&"total") {
            headers = cells;
            continue;
        }
        if cells.first() == Some(&"Mem:") {
            let val = |name: &str| {
                let col = headers.iter().position(|v| *v == name)?;
                size_kb(cells.get(col + 1)?, unit_bytes)
            };
            m.total_kb = val("total");
            m.free_kb = val("free");
            m.available_kb = val("available");
            m.cached_kb = val("cached").or_else(|| val("buff/cache"));
        }
    }
    report(raw, m.clone(), m != Memory::default())
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct FileSystem {
    pub source: Option<String>,
    pub mount: String,
    pub total_kb: u64,
    pub available_kb: u64,
}

pub fn df(raw: &str) -> Report<Vec<FileSystem>> {
    let mut out = vec![];
    let mut unit = 1024;
    let mut previous = None;
    for line in raw.lines() {
        let cols: Vec<_> = line.split_whitespace().collect();
        if cols.is_empty() {
            continue;
        }
        if cols[0].eq_ignore_ascii_case("filesystem") {
            if let Some(size) = cols.get(1) {
                unit = match size.to_ascii_lowercase().as_str() {
                    "512-blocks" => 512,
                    "1m-blocks" => 1024 * 1024,
                    _ => 1024,
                }
            }
            continue;
        }
        if cols.len() == 1 {
            previous = Some(cols[0]);
            continue;
        }
        let stacked =
            cols[0].as_bytes().first().is_some_and(u8::is_ascii_digit) && previous.is_some();
        let start = usize::from(!stacked);
        let source = if stacked {
            previous.take().unwrap()
        } else {
            cols[0]
        };
        previous = None;
        let (Some(total), Some(avail)) = (
            cols.get(start).and_then(|s| size_kb(s, unit)),
            cols.get(start + 2).and_then(|s| size_kb(s, unit)),
        ) else {
            continue;
        };
        if total < avail {
            continue;
        }
        let mounted = cols.last().filter(|s| s.starts_with('/')).copied();
        let mount = mounted.unwrap_or(source);
        if !mount.starts_with('/') {
            continue;
        }
        out.push(FileSystem {
            source: mounted.map(|_| source.into()),
            mount: mount.into(),
            total_kb: total,
            available_kb: avail,
        });
    }
    let found = !out.is_empty();
    report(raw, out, found)
}

#[derive(Debug, Default, Clone, Serialize, Deserialize)]
pub struct CpuInfo {
    pub cores: Option<u32>,
    pub hardware: Option<String>,
    pub model: Option<String>,
    pub mhz: Vec<u32>,
}

pub fn cpuinfo(raw: &str) -> Report<CpuInfo> {
    let mut info = CpuInfo::default();
    let mut ids = BTreeSet::new();
    for (k, v) in raw.lines().filter_map(|l| l.split_once(':')) {
        let v = v.trim();
        if v.is_empty() {
            continue;
        }
        match k.trim() {
            "processor" => {
                if let Ok(id) = v.parse::<u32>() {
                    ids.insert(id);
                }
            }
            "Processor" | "model name" => info.model = Some(v.into()),
            "Hardware" => info.hardware = Some(v.into()),
            "cpu MHz" => {
                if let Ok(mhz) = v.parse::<f64>() {
                    if (0.0..=100_000.).contains(&mhz) {
                        info.mhz.push(mhz.round() as u32)
                    }
                }
            }
            _ => {}
        }
    }
    if !ids.is_empty() {
        info.cores = Some(ids.len() as u32);
    }
    let found = info.cores.is_some()
        || info.hardware.is_some()
        || info.model.is_some()
        || !info.mhz.is_empty();
    report(raw, info, found)
}

#[derive(Debug, PartialEq, Eq, Clone, Copy, Serialize, Deserialize)]
pub struct Ticks {
    pub total: u64,
    pub idle: u64,
}

impl Ticks {
    pub fn usage_since(&self, start: Ticks) -> Option<f64> {
        let interval = self.total.checked_sub(start.total)?;
        let idle = self.idle.checked_sub(start.idle)?;
        if interval == 0 {
            return None;
        }
        Some(interval.checked_sub(idle)? as f64 / interval as f64 * 100.0)
    }
}

/// Ignore guest time because it is already included in user/nice counters.
pub fn stat(raw: &str) -> Option<Ticks> {
    let mut cpu = raw
        .lines()
        .map(str::split_whitespace)
        .find(|v| v.clone().next() == Some("cpu"))?;
    let fields = cpu
        .by_ref()
        .skip(1)
        .take(8)
        .map(|s| s.parse::<u64>().ok())
        .collect::<Option<Vec<_>>>()?;
    let idle = fields
        .get(3)?
        .checked_add(fields.get(4).copied().unwrap_or(0))?;
    let total = fields.iter().try_fold(0u64, |acc, i| acc.checked_add(*i))?;
    Some(Ticks { total, idle })
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct Thermometer {
    pub name: String,
    pub celsius: f64,
}

/// Input is one "type reading" pair per thermal zone. Kernel readings are normally millidegrees.
pub fn temperatures(raw: &str) -> Vec<Thermometer> {
    raw.lines()
        .filter_map(|l| {
            let (name, value) = l.trim().rsplit_once(char::is_whitespace)?;
            let mut celsius = value.parse::<f64>().ok()?;
            if celsius.abs() > 200.0 {
                celsius /= 1000.0
            }
            if !(-80.0..=200.0).contains(&celsius) || name.trim().is_empty() {
                return None;
            }
            Some(Thermometer {
                name: name.trim().into(),
                celsius,
            })
        })
        .collect()
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct NetworkCounters {
    pub interface: String,
    pub rx_bytes: u64,
    pub tx_bytes: u64,
}

pub fn net_dev(raw: &str) -> Report<Vec<NetworkCounters>> {
    let counters: Vec<_> = raw
        .lines()
        .filter_map(|l| {
            let (interface, values) = l.trim().split_once(':')?;
            let mut cols = values.split_whitespace();
            let rx_bytes = cols.next()?.parse().ok()?;
            let tx_bytes = cols.nth(7)?.parse().ok()?;
            Some(NetworkCounters {
                interface: interface.into(),
                rx_bytes,
                tx_bytes,
            })
        })
        .collect();
    let found = !counters.is_empty();
    report(raw, counters, found)
}

/// Separate a read-only multi-command shell response into named parts. Ignore any
/// content before the first marker (e.g. diagnostic output from a vendor shell).
pub fn sections(raw: &str) -> Fields {
    let mut fields = Fields::new();
    let mut key = None;
    for line in raw.lines() {
        if let Some(section) = line
            .strip_prefix("::cleantv::")
            .filter(|s| super::valid_key(s))
        {
            fields.insert(section.to_string(), String::new());
            key = Some(section);
        } else if let Some(body) = key.and_then(|key| fields.get_mut(key)) {
            body.push_str(line);
            body.push('\n');
        }
    }
    fields
}
