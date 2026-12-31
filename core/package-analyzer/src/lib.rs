//! Inspect packages without reading APK files or inferring change permission.
//! Categories are advisory and must never authorise disabling a package.
use adb_parser::{packages, sections, top, valid_package};
use regex::Regex;
use serde::{Deserialize, Serialize};
use std::collections::BTreeSet;

#[derive(Debug, Default, Clone, Serialize, Deserialize)]
pub struct Analysis {
    pub name: String,
    pub category: String,
    pub version: Option<String>,
    pub system: Option<bool>,
    pub enabled: Option<bool>,
    pub permissions: Vec<String>,
    pub dependencies: Vec<String>,
    pub exported: Vec<String>,
    pub cpu_pct: Option<f64>,
    pub rss_kb: Option<u64>,
    pub warnings: Vec<String>,
}

/// Identify candidates for review, not package identity or trustworthiness.
pub fn classify(name: &str, system: Option<bool>) -> &'static str {
    if matches!(
        name,
        "android"
            | "com.android.systemui"
            | "com.android.settings"
            | "com.android.tv.settings"
            | "com.android.tv"
            | "com.android.providers.media"
            | "com.android.providers.settings"
            | "com.android.bluetooth"
            | "com.android.networkstack"
            | "com.google.android.gms"
            | "com.google.android.gsf"
            | "com.android.packageinstaller"
            | "com.android.permissioncontroller"
            | "com.google.android.permissioncontroller"
            | "com.android.providers.tv"
            | "com.google.android.tvlauncher"
            | "com.google.android.apps.tv.launcherx"
            | "com.android.launcher3"
            | "org.cleantv.launcher"
    ) || name.starts_with("com.android.providers.")
    {
        return "critical";
    }
    match system {
        Some(false) => "user",
        Some(true) => match name {
            "com.miui.msa.global" | "com.miui.systemAdSolution" | "com.xiaomi.mitv.advertise" => {
                "advertising"
            }
            "com.miui.analytics" | "com.xiaomi.analytics" | "com.xiaomi.mitv.statistic" => {
                "analytics"
            }
            name if [
                "com.xiaomi.",
                "com.miui.",
                "com.hisense.",
                "com.sony.",
                "com.tcl.",
                "com.philips.",
            ]
            .iter()
            .any(|prefix| name.starts_with(prefix)) =>
            {
                "manufacturer"
            }
            _ => "preinstalled",
        },
        None => "unknown",
    }
}

fn lookup(list: &str, name: &str) -> bool {
    packages(list).iter().any(|p| p.name == name)
}

fn flag(positive: bool, negative: bool) -> Option<bool> {
    match (positive, negative) {
        (true, false) => Some(true),
        (false, true) => Some(false),
        _ => None,
    }
}

fn details(raw: &str, a: &mut Analysis) {
    let mut permissions = BTreeSet::new();
    let mut dependencies = BTreeSet::new();
    let mut exported = BTreeSet::new();
    let token = Regex::new(r"^[A-Za-z0-9._$-]+$").unwrap();
    let component = Regex::new(r"([A-Za-z0-9_.]+/[.A-Za-z0-9_$]+)").unwrap();
    let marked = Regex::new(r"(?i)\b(?:android:)?exported\s*[:=]\s*true\b").unwrap();
    let mut group = None;
    let mut candidate = None;
    for line in raw.lines() {
        let text = line.trim();
        let indent = line.len() - line.trim_start().len();
        if text.is_empty() {
            continue;
        }
        if let Some(version) = text.strip_prefix("versionName=") {
            if version != "null" && !version.is_empty() {
                a.version = Some(version.to_string())
            }
        }
        if let Some(flags) = text
            .strip_prefix("pkgFlags=[")
            .or_else(|| text.strip_prefix("flags=["))
        {
            if flags
                .split_whitespace()
                .any(|s| s.trim_matches([']', ',']) == "SYSTEM")
            {
                a.system = Some(true)
            }
        }
        if let Some(user) = text.strip_prefix("User 0:") {
            if let Some(state) = user
                .split_whitespace()
                .find_map(|s| s.strip_prefix("enabled="))
            {
                // 0 means default, not necessarily enabled. Prefer PackageManager below.
                a.enabled = match state {
                    "1" => Some(true),
                    "2" | "3" | "4" => Some(false),
                    _ => None,
                };
            }
        }
        if group.is_some_and(|(level, _)| indent <= level) {
            group = None
        }
        match text {
            "requested permissions:"
            | "install permissions:"
            | "runtime permissions:"
            | "grantedPermissions:" => {
                group = Some((indent, true));
                continue;
            }
            "usesLibraries:"
            | "usesOptionalLibraries:"
            | "usesStaticLibraries:"
            | "usesSdkLibraries:"
            | "usesLibraryFiles:" => {
                group = Some((indent, false));
                continue;
            }
            _ => {}
        }
        if let Some((_, is_permission)) = group {
            if let Some(first) = text
                .split([':', ' ', ','])
                .next()
                .filter(|item| token.is_match(item))
            {
                if is_permission && first.contains('.') {
                    permissions.insert(first.into());
                }
                if !is_permission {
                    dependencies.insert(first.into());
                }
            }
        }
        if candidate
            .as_ref()
            .is_some_and(|(level, _)| indent <= *level)
        {
            candidate = None
        }
        if let Some(c) = component.captures(text) {
            if c[1]
                .split_once('/')
                .is_some_and(|(owner, _)| owner == a.name)
            {
                candidate = Some((indent, c[1].to_string()));
            }
        }
        if marked.is_match(text) {
            if let Some((_, component)) = &candidate {
                exported.insert(component.clone());
            }
        }
    }
    a.permissions = permissions.into_iter().collect();
    a.dependencies = dependencies.into_iter().collect();
    a.exported = exported.into_iter().collect();
}

pub fn analyze(
    mut shell: impl FnMut(&str) -> Result<String, String>,
    package: &str,
) -> Result<Analysis, String> {
    if !valid_package(package) {
        return Err("Недопустимый идентификатор пакета".into());
    }
    let lists = shell(&format!(
        r#"
echo ::cleantv::all
pm list packages --user 0 {package}
echo ::cleantv::system
pm list packages -s --user 0 {package}
echo ::cleantv::third
pm list packages -3 --user 0 {package}
echo ::cleantv::enabled
pm list packages -e --user 0 {package}
echo ::cleantv::disabled
pm list packages -d --user 0 {package}
echo ::cleantv::end"#
    ));
    let sections = sections(&lists.unwrap_or_default());
    let has = |k: &str| sections.get(k).is_some_and(|s| lookup(s, package));
    let dump = shell(&format!("dumpsys package {package}")).unwrap_or_default();
    if !has("all") && !dump.contains(&format!("Package [{package}]")) {
        return Err("Не удалось подтвердить наличие пакета в профиле владельца".into());
    }
    let mut result = Analysis {
        name: package.into(),
        ..Analysis::default()
    };
    details(&dump, &mut result);
    if has("system") || has("third") {
        result.system = flag(has("system"), has("third"))
    }
    if has("enabled") || has("disabled") {
        result.enabled = flag(has("enabled"), has("disabled"))
    }
    result.category = classify(package, result.system).into();
    let table=shell("top -b -n 1 -s 3 -o PID,RES,%CPU,NAME 2>/dev/null || top -b -n 1 2>/dev/null || top -n 1 2>/dev/null || ps").unwrap_or_default();
    let processes: Vec<_> = top(&table)
        .value
        .into_iter()
        .filter(|p| {
            p.name == package
                || p.name
                    .strip_prefix(package)
                    .is_some_and(|suffix| suffix.starts_with(':'))
        })
        .collect();
    if !processes.is_empty() {
        result.rss_kb = processes
            .iter()
            .try_fold(0u64, |sum, p| sum.checked_add(p.rss_kb?));
        result.cpu_pct = processes
            .iter()
            .try_fold(0.0, |sum, p| Some(sum + p.cpu_pct?))
            .filter(|n| n.is_finite());
    }
    if result.version.is_none() {
        result.warnings.push("Версия пакета недоступна".into());
    }
    if result.exported.is_empty() {
        result.warnings.push(
            "Нет явных отметок exported=true. Это не исключает доступных извне компонентов.".into(),
        );
    }
    if result.permissions.is_empty() {
        result
            .warnings
            .push("Список разрешений пуст или недоступен".into());
    }
    if result.system.is_none() || result.enabled.is_none() {
        result
            .warnings
            .push("Тип или состояние пакета не подтверждены".into())
    }
    if result.cpu_pct.is_none() || result.rss_kb.is_none() {
        result
            .warnings
            .push("Недостаточно данных о запущенных процессах пакета".into())
    }
    Ok(result)
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn package_dump_respects_boundaries_and_default_state() {
        let mut a = Analysis {
            name: "org.example".into(),
            ..Analysis::default()
        };
        details("Package [org.example]:\n  versionName=2.1\n  User 0: enabled=0\n  pkgFlags=[ SYSTEM HAS_CODE ]\n  requested permissions:\n    android.permission.FOO\n  install permissions:\n    android.permission.FOO: granted=true\n  usesLibraries:\n    android.test.runner\n  org.example/.Public\n    exported=true\n  org.example/.Private exported=false\n  other.app/.Activity exported=true",&mut a);
        assert_eq!(a.permissions, ["android.permission.FOO"]);
        assert_eq!(a.dependencies, ["android.test.runner"]);
        assert_eq!(a.enabled, None);
        assert_eq!(a.system, Some(true));
        assert_eq!(a.version.as_deref(), Some("2.1"));
        assert_eq!(a.exported, ["org.example/.Public"]);
    }
    #[test]
    fn malformed_names_never_reach_shell() {
        for name in [
            "org.app;reboot",
            "org.app\nid",
            "org..abc",
            "-x",
            "org.$var",
            "org.app foo",
        ] {
            assert!(analyze(|_| panic!("invalid package reached shell"), name).is_err());
        }
    }
    #[test]
    fn exact_package_and_child_processes_only() {
        let analysis=analyze(|cmd| {
            if cmd.contains("::cleantv::all"){
                Ok("::cleantv::all\npackage:org.app\n::cleantv::third\npackage:org.app\n::cleantv::enabled\npackage:org.app\n::cleantv::disabled\npackage:org.app.pro".into())
            }else if cmd.starts_with("top "){
                Ok("PID NAME RES %CPU\n1 org.app 100 1\n2 org.app:service 200 2\n3 org.app.pro 300 3".into())
            }else{Err("denied".into())}
        },"org.app").unwrap();
        assert_eq!(analysis.category, "user");
        assert_eq!(analysis.enabled, Some(true));
        assert_eq!(analysis.rss_kb, Some(300));
        assert_eq!(analysis.cpu_pct, Some(3.0));
    }
    #[test]
    fn names_alone_do_not_imply_ad_package() {
        assert_eq!(classify("com.miui.msa.global", None), "unknown");
        assert_eq!(classify("com.miui.msa.global", Some(false)), "user");
        assert_eq!(classify("com.miui.msa.global", Some(true)), "advertising");
        assert_eq!(classify("com.android.systemui", Some(false)), "critical");
        assert_eq!(classify("com.xiaomi.sample", Some(true)), "manufacturer");
        assert_eq!(classify("org.example", Some(true)), "preinstalled");
    }
}
