use super::Profile;
use regex::Regex;
use serde_json::Value;

const MASK: &str = "[скрыто]";

/// Redact whole private fields first. Also protect against address-like values
/// embedded in vendor display strings; never export the raw property table.
fn redacted(profile: &Profile) -> Result<Value, String> {
    let mut p = profile.clone();
    if p.fingerprint.is_some() {
        p.fingerprint = Some(MASK.into());
    }
    if p.home.is_some() {
        p.home = Some(MASK.into());
    }
    for network in &mut p.networks {
        *network = MASK.into()
    }
    for process in &mut p.processes {
        process.name = MASK.into()
    }
    for pkg in &mut p.packages {
        if pkg.system != Some(true) {
            pkg.name = MASK.into()
        }
    }
    for mount in &mut p.partitions {
        if mount.starts_with("/mnt/") || mount.starts_with("/storage/") {
            *mount = MASK.into()
        }
    }
    let private = Regex::new(
        r"(?ix)
        (?:[\w.+-]+@[\w.-]+)
        |(?:[0-9]{1,3}\.){3}[0-9]{1,3}
        |(?:[a-f0-9]{2}[:-]){5}[a-f0-9]{2}
        |(?:[a-f0-9]{0,4}:){2,}[a-f0-9:]{0,30}
        |(?:serial(?:no)?|ssid|android[_-]?id|imei|token|password|mac)\s*[:=]\s*.+
        |\b[a-f0-9]{16,}\b
    ",
    )
    .unwrap();
    fn scrub(value: &mut Value, pattern: &Regex) {
        match value {
            Value::String(s) => {
                if pattern.is_match(s) {
                    *s = MASK.into()
                }
            }
            Value::Array(values) => {
                for v in values {
                    scrub(v, pattern)
                }
            }
            Value::Object(map) => {
                for v in map.values_mut() {
                    scrub(v, pattern)
                }
            }
            _ => {}
        }
    }
    let mut data = serde_json::to_value(p).map_err(|e| e.to_string())?;
    scrub(&mut data, &private);
    Ok(data)
}

fn escape(s: &str) -> String {
    s.replace('&', "&amp;")
        .replace('<', "&lt;")
        .replace('>', "&gt;")
        .replace('"', "&quot;")
        .replace('\'', "&#39;")
}

fn text_value(value: &Value) -> String {
    match value {
        Value::Null => "—".into(),
        Value::String(s) => s.clone(),
        Value::Array(items) => items.iter().map(text_value).collect::<Vec<_>>().join("\n"),
        Value::Object(obj) => obj
            .iter()
            .map(|(k, v)| format!("{k} = {}", text_value(v)))
            .collect::<Vec<_>>()
            .join("    "),
        _ => value.to_string(),
    }
}

/// Render all three formats from the same privacy-filtered view of the profile.
pub fn export(profile: &Profile, format: &str) -> Result<String, String> {
    let masked = redacted(profile)?;
    let fields = masked.as_object().ok_or("Недопустимый формат профиля")?;
    let title = "CleanTV OS · Диагностика устройства";
    match format.to_lowercase().as_str() {
        "json" => serde_json::to_string_pretty(&masked).map_err(|e| e.to_string()),
        "txt" => {
            let mut out = format!("{title}\n\n");
            for (name, value) in fields {
                out.push_str(&format!("{name}\n{}\n\n", text_value(value)));
            }
            Ok(out)
        }
        "html" => {
            let mut out = format!(
                r#"<!doctype html><html lang="ru"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><meta http-equiv="Content-Security-Policy" content="default-src 'none';style-src 'unsafe-inline'"><title>{title}</title><style>body{{margin:3rem auto;max-width:980px;padding:0 1.5rem;font:16px/1.6 system-ui;color:#172131}}h1{{font-size:1.55rem}}table{{border-collapse:collapse;width:100%}}td,th{{padding:8px 12px;text-align:left;vertical-align:top;border-bottom:1px solid #dfe6ef}}th{{background:#f3f7fa}}td{{white-space:pre-wrap;overflow-wrap:anywhere}}</style></head><body><h1>{title}</h1><table>"#
            );
            for (name, value) in fields {
                out.push_str(&format!(
                    "<tr><th>{}</th><td>{}</td></tr>",
                    escape(name),
                    escape(&text_value(value))
                ));
            }
            out.push_str("</table></body></html>");
            Ok(out)
        }
        _ => Err("Формат должен быть JSON, TXT или HTML".into()),
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn redaction_and_html_escaping() {
        let p = Profile {
            model: Some("<script>alert('a')</script>".into()),
            fingerprint: Some("private_fingerprint".into()),
            home: Some("private.home/.Main".into()),
            networks: vec!["wlan0 fe80::a/64".into()],
            warnings: vec![
                "aa:bb:cc:dd:ee:ff".into(),
                "name@example.org".into(),
                "10.0.0.1".into(),
                "token=personal".into(),
                "fdfe:a::1".into(),
            ],
            packages: vec![adb_parser::Package {
                name: "user.app".into(),
                enabled: Some(true),
                system: None,
            }],
            ..Profile::default()
        };
        for format in ["txt", "html", "json"] {
            let report = export(&p, format).unwrap();
            for private in [
                "private_fingerprint",
                "private.home",
                "fe80",
                "aa:bb",
                "example.org",
                "10.0.0.1",
                "personal",
                "user.app",
                "fdfe",
            ] {
                assert!(!report.contains(private), "{format} {private}");
            }
            assert!(report.contains(MASK));
            if format == "html" {
                assert!(report.contains("&lt;script&gt;"));
                assert!(!report.contains("<script>"))
            }
        }
        assert!(export(&p, "pdf").is_err());
    }
}
