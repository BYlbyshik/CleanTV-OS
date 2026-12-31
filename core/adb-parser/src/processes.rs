use crate::{report, size_kb, Report};
use regex::Regex;
use serde::{Deserialize, Serialize};

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct Process {
    pub name: String,
    pub pid: u32,
    pub cpu_pct: Option<f64>,
    pub rss_kb: Option<u64>,
}

pub fn ps(raw: &str) -> Report<Vec<Process>> {
    process_table(raw)
}
pub fn top(raw: &str) -> Report<Vec<Process>> {
    process_table(raw)
}

fn process_table(raw: &str) -> Report<Vec<Process>> {
    let mut processes = vec![];
    let mut headers = vec![];
    let ansi = Regex::new(r"\x1b\[[0-9;?]*[a-zA-Z]").unwrap();
    let clean = ansi.replace_all(raw, "");
    for line in clean.lines() {
        let cols: Vec<_> = line.split_whitespace().collect();
        if cols.iter().any(|key| key.eq_ignore_ascii_case("PID")) {
            // Toybox uses brackets for the sorted field, e.g. S[%CPU] or RES[%CPU]NAME.
            headers = cols
                .iter()
                .flat_map(|k| k.split(['[', ']']))
                .filter(|k| !k.is_empty())
                .map(|k| k.to_ascii_uppercase())
                .collect();
            // toybox may repeat the table. Use only its latest snapshot.
            processes.clear();
            continue;
        }
        let at = |options: &[&str]| {
            options.iter().find_map(|k| {
                let index = headers.iter().position(|v| v == k)?;
                cols.get(index).copied()
            })
        };
        let Some(pid) = at(&["PID"]).and_then(|v| v.parse().ok()) else {
            continue;
        };
        let Some(name) = at(&["NAME", "CMD", "COMMAND", "CMDLINE", "ARGS", "COMM"]) else {
            continue;
        };
        let cpu_pct = at(&["%CPU", "CPU%", "PCPU"])
            .and_then(|v| {
                v.trim_end_matches('%')
                    .replace(',', ".")
                    .parse::<f64>()
                    .ok()
            })
            .filter(|v| v.is_finite() && *v >= 0.);
        let rss_kb = at(&["RSS", "RES", "RSZ"]).and_then(|s| size_kb(s, 1024));
        processes.push(Process {
            pid,
            name: name.into(),
            cpu_pct,
            rss_kb,
        });
    }
    let found = !processes.is_empty();
    report(raw, processes, found)
}
