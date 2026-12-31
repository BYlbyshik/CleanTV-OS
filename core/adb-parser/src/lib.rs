//! Parse text from Android's toolbox, toybox and vendor variants without running commands.
//! Unknown fields are absent. A report differentiates silence, access errors and format changes.

mod memory;
mod processes;
pub use memory::*;
pub use processes::*;
use regex::Regex;
use serde::{Deserialize, Serialize};
use std::collections::{BTreeMap, BTreeSet};

pub type Fields = BTreeMap<String, String>;

#[derive(Debug, PartialEq, Clone, Copy, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum Issue {
    Empty,
    Denied,
    Unavailable,
    Unrecognized,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct Report<T> {
    pub value: T,
    pub issue: Option<Issue>,
}

pub(crate) fn report<T>(raw: &str, value: T, found: bool) -> Report<T> {
    let issue = if raw.trim().is_empty() {
        Some(Issue::Empty)
    } else if raw.lines().any(|l| {
        let lower = l.to_ascii_lowercase();
        [
            "permission denied",
            "permission denial",
            "securityexception",
            "operation not permitted",
        ]
        .iter()
        .any(|e| lower.contains(e))
    }) {
        Some(Issue::Denied)
    } else if !found
        && [
            "no such file",
            "not found",
            "unknown command",
            "can't find service",
        ]
        .iter()
        .any(|token| raw.to_ascii_lowercase().contains(token))
    {
        Some(Issue::Unavailable)
    } else if !found {
        Some(Issue::Unrecognized)
    } else {
        None
    };
    Report { value, issue }
}

pub fn getprop(raw: &str) -> Report<Fields> {
    let mut fields = Fields::new();
    for line in raw.lines().map(str::trim) {
        if let Some((key, value)) = line
            .strip_prefix('[')
            .and_then(|l| l.strip_suffix(']'))
            .and_then(|l| l.split_once("]: ["))
        {
            fields.insert(key.into(), value.into());
        } else if let Some((key, value)) = line.split_once('=') {
            if valid_key(key) {
                fields.insert(key.into(), value.into());
            }
        }
    }
    let found = !fields.is_empty();
    report(raw, fields, found)
}

fn valid_key(key: &str) -> bool {
    !key.is_empty()
        && key
            .bytes()
            .all(|b| b.is_ascii_alphanumeric() || b"._-:".contains(&b))
}

pub fn settings(raw: &str) -> Report<Fields> {
    let value: Fields = raw
        .lines()
        .filter_map(|s| s.trim().split_once('='))
        .filter(|(k, _)| valid_key(k))
        .map(|(k, v)| (k.into(), v.into()))
        .collect();
    let found = !value.is_empty();
    report(raw, value, found)
}

#[derive(Debug, PartialEq, Eq, Clone, Serialize, Deserialize)]
pub struct Package {
    pub name: String,
    pub system: Option<bool>,
    pub enabled: Option<bool>,
}

/// Accept Android's package name grammar, also allowing the special platform package 'android'.
pub fn valid_package(name: &str) -> bool {
    name.len() <= 255
        && (name == "android" || name.contains('.'))
        && name.split('.').all(|segment| {
            segment
                .as_bytes()
                .first()
                .is_some_and(u8::is_ascii_alphabetic)
                && segment
                    .bytes()
                    .all(|c| c.is_ascii_alphanumeric() || c == b'_')
        })
}

pub fn pm(raw: &str) -> Report<Vec<Package>> {
    let names = raw
        .lines()
        .filter_map(|s| {
            let line = s.trim().strip_prefix("package:")?.trim();
            let token = line.split_whitespace().next()?;
            let name = token.rsplit('=').next()?;
            valid_package(name).then_some(name)
        })
        .collect::<BTreeSet<_>>();
    let found = !names.is_empty();
    report(
        raw,
        names
            .into_iter()
            .map(|name| Package {
                name: name.into(),
                system: None,
                enabled: None,
            })
            .collect(),
        found,
    )
}

pub fn packages(raw: &str) -> Vec<Package> {
    pm(raw).value
}

#[derive(Debug, Default, PartialEq, Clone, Serialize, Deserialize)]
pub struct Screen {
    pub physical: Option<(u32, u32)>,
    pub override_size: Option<(u32, u32)>,
    pub density: Option<u32>,
}

pub fn wm(raw: &str) -> Report<Screen> {
    let mut value = Screen::default();
    for (field, val) in raw.lines().filter_map(|l| l.trim().split_once(':')) {
        let size = val
            .trim()
            .split_once(['x', 'X', '×'])
            .and_then(|(w, h)| Some((w.trim().parse::<u32>().ok()?, h.trim().parse::<u32>().ok()?)))
            .filter(|(w, h)| *w > 0 && *h > 0);
        match field.to_ascii_lowercase().as_str() {
            "physical size" | "size" => value.physical = size,
            "override size" => value.override_size = size,
            "physical density" | "override density" | "density" => {
                value.density = val.trim().parse().ok()
            }
            _ => {}
        }
    }
    let found = value != Screen::default();
    report(raw, value, found)
}

#[derive(Debug, Default, Clone, Serialize, Deserialize)]
pub struct Dump {
    pub fields: BTreeMap<String, Vec<String>>,
    pub refresh_hz: Option<f64>,
    pub gpu: Option<String>,
    pub codecs: Vec<String>,
}

/// Extract repeated top-level and nested fields, plus the stable forms found in
/// display, SurfaceFlinger and media.codec dumps. Never assume the first supported mode is active.
pub fn dumpsys(raw: &str) -> Report<Dump> {
    let mut d = Dump::default();
    let refresh=Regex::new(r"(?i)\b(?:renderFrameRate|mActiveRenderRate|refreshRate|refresh.rate|mRefreshRate|fps)\s*[=: ]\s*([0-9.]+)").unwrap();
    let mode = Regex::new(r"\b(?:modeId|mode|mActiveModeId)\s*[=: ]\s*(\d+)").unwrap();
    let identifier = Regex::new(r"\bid\s*[=: ]\s*(\d+)").unwrap();
    let codec =
        Regex::new(r"(?i)\b(?:OMX\.|c2\.)[A-Za-z0-9._-]+|\bvideo/[a-zA-Z0-9.+_-]+").unwrap();
    let mut codecs = BTreeSet::new();
    let hz = |s: &str| {
        refresh
            .captures(s)?
            .get(1)?
            .as_str()
            .parse::<f64>()
            .ok()
            .filter(|v| *v > 0.0 && *v <= 1000.0)
    };
    for line in raw.lines().map(str::trim) {
        if let Some((key, val)) = line.split_once([':', '=']) {
            let key = key.trim();
            if !key.is_empty() && key.len() <= 128 && !val.trim().is_empty() {
                d.fields
                    .entry(key.into())
                    .or_default()
                    .push(val.trim().into());
            }
        }
        if d.gpu.is_none() {
            if let Some(info) = line.strip_prefix("GLES:") {
                d.gpu = info
                    .split(',')
                    .nth(1)
                    .or_else(|| info.split(',').next())
                    .map(str::trim)
                    .filter(|s| !s.is_empty())
                    .map(String::from);
            }
        }
        if d.refresh_hz.is_none() {
            let prefix = line
                .split(
                    [
                        "supportedModes",
                        "supported modes",
                        "SupportedModes",
                        "mSupportedModes",
                    ]
                    .iter()
                    .find(|k| line.contains(**k))
                    .copied()
                    .unwrap_or("\0"),
                )
                .next()
                .unwrap_or_default();
            if !prefix.starts_with('{') && !prefix.starts_with("DisplayMode") {
                d.refresh_hz = hz(prefix);
            }
            if d.refresh_hz.is_none() {
                if let Some(active) = mode.captures(prefix).and_then(|m| m.get(1)) {
                    for entry in line
                        .split('{')
                        .skip(1)
                        .filter_map(|s| s.split_once('}').map(|(x, _)| x))
                    {
                        if identifier
                            .captures(entry)
                            .and_then(|m| m.get(1))
                            .is_some_and(|id| id.as_str() == active.as_str())
                        {
                            d.refresh_hz = hz(entry);
                            if d.refresh_hz.is_some() {
                                break;
                            }
                        }
                    }
                }
            }
        }
        for item in codec.find_iter(line) {
            let name = item.as_str().trim_end_matches('.');
            if !name.to_ascii_lowercase().contains("audio")
                && !name.to_ascii_lowercase().contains("encoder")
            {
                codecs.insert(name.to_string());
            }
        }
    }
    d.codecs = codecs.into_iter().collect();
    let found = !d.fields.is_empty() || d.refresh_hz.is_some() || !d.codecs.is_empty();
    report(raw, d, found)
}

#[derive(Debug, PartialEq, Eq, Clone, Serialize, Deserialize)]
pub struct Interface {
    pub name: String,
    pub state: Option<String>,
    pub addresses: Vec<String>,
}

pub fn ip(raw: &str) -> Report<Vec<Interface>> {
    let mut links = BTreeMap::<String, Interface>::new();
    let mut current = None;
    for line in raw.lines() {
        let mut parts = line.split_whitespace().peekable();
        if parts
            .peek()
            .is_some_and(|v| v.trim_end_matches(':').parse::<u32>().is_ok())
        {
            parts.next();
            current = parts
                .next()
                .map(|s| {
                    s.trim_end_matches(':')
                        .split('@')
                        .next()
                        .unwrap_or_default()
                })
                .filter(|v| valid_key(v));
        }
        if let Some(name) = current {
            let link = links.entry(name.into()).or_insert_with(|| Interface {
                name: name.into(),
                state: None,
                addresses: vec![],
            });
            while let Some(part) = parts.next() {
                match part {
                    "state" => link.state = parts.next().map(String::from),
                    "inet" | "inet6" => {
                        if let Some(addr) = parts.next() {
                            if addr
                                .split('/')
                                .next()
                                .is_some_and(|s| s.parse::<std::net::IpAddr>().is_ok())
                            {
                                link.addresses.push(addr.to_string())
                            }
                        }
                    }
                    _ => {}
                }
            }
        }
    }
    let found = !links.is_empty();
    report(raw, links.into_values().collect(), found)
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct LogEntry {
    pub time: Option<String>,
    pub level: String,
    pub tag: String,
    pub pid: Option<u32>,
    pub tid: Option<u32>,
    pub message: String,
}

pub fn logcat(raw: &str) -> Report<Vec<LogEntry>> {
    let thread=Regex::new(r"^\s*((?:\d{4}-)?\d\d-\d\d \d\d:\d\d:\d\d(?:\.\d+)?)\s+(?:\S+\s+)?(\d+)\s+(\d+)\s+([VDIWEFS])\s+([^:]+):\s?(.*)$").unwrap();
    let brief = Regex::new(
        r"^\s*(?:(\d\d-\d\d \d\d:\d\d:\d\d(?:\.\d+)?)\s+)?([VDIWEFS])/([^(]+)\(\s*(\d+)\):\s?(.*)$",
    )
    .unwrap();
    let mut entries = vec![];
    for l in raw.lines() {
        if let Some(c) = thread.captures(l) {
            entries.push(LogEntry {
                time: Some(c[1].into()),
                pid: c[2].parse().ok(),
                tid: c[3].parse().ok(),
                level: c[4].into(),
                tag: c[5].trim().into(),
                message: c[6].into(),
            });
        } else if let Some(c) = brief.captures(l) {
            entries.push(LogEntry {
                time: c.get(1).map(|m| m.as_str().to_string()),
                pid: c[4].parse().ok(),
                tid: None,
                level: c[2].into(),
                tag: c[3].trim().into(),
                message: c[5].into(),
            });
        }
    }
    let found = !entries.is_empty();
    report(raw, entries, found)
}
