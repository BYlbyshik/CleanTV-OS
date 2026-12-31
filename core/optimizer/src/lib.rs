//! Declarative rules, tied to the exact original global settings, never package name alone.
use anyhow::{ensure, Context, Result};
use backup_engine::{validate, Change, Values, SCALES};
use serde::Deserialize;
use std::collections::BTreeMap;
#[derive(Deserialize)]
struct Preset {
    scale: f32,
    only_reduce: bool,
}

pub fn plan(preset: &str, custom: Option<f32>, settings: &Values) -> Result<Vec<Change>> {
    let presets: BTreeMap<String, Preset> =
        serde_json::from_str(include_str!("../../../profiles/optimization.json"))?;
    let rule = if preset == "custom" {
        let scale = custom.context("Укажите масштаб")?;
        ensure!([0.0, 0.5, 1.0].contains(&scale), "Допустимы 0, 0.5, 1");
        Preset {
            scale,
            only_reduce: false,
        }
    } else {
        presets
            .into_iter()
            .find(|(k, _)| k == preset)
            .context("Неизвестный профиль")?
            .1
    };
    let mut result = Vec::new();
    for (key, label) in SCALES.into_iter().zip([
        "Анимация окон",
        "Переходы между экранами",
        "Длительность эффектов",
    ]) {
        let old = settings.get(key).context("Нет исходных параметров")?;
        validate(key, old)?;
        let value = if old == "null" { 1.0 } else { old.parse()? };
        if value == rule.scale || (rule.only_reduce && value < rule.scale) {
            continue;
        }
        result.push(Change {
            key: key.into(),
            from: old.clone(),
            to: rule.scale.to_string(),
            description: label.into(),
        })
    }
    Ok(result)
}
pub fn advice(manufacturer: &str, model: &str, packages: &[String]) -> Vec<String> {
    let mut out=vec!["Пакеты и службы автоматически не отключаются. Изменение анимации влияет на длительность переходов.".into()];
    let profile: serde_json::Value =
        serde_json::from_str(include_str!("../../../profiles/xiaomi/mi-tv-4a.json"))
            .expect("embedded profile");
    if manufacturer.eq_ignore_ascii_case("xiaomi") {
        if profile["aliases"]
            .as_array()
            .unwrap()
            .iter()
            .any(|a| model.to_lowercase().contains(a.as_str().unwrap()))
        {
            out.push(
                "Mi TV 4A · семейство распознано по названию. Ревизия и прошивка не подтверждены."
                    .into(),
            )
        }
        for rule in profile["package_rules"].as_array().unwrap() {
            if packages.iter().any(|p| p == &rule["name"]) {
                out.push(format!(
                    "{} · {}. Совместимость отключения не подтверждена.",
                    rule["name"].as_str().unwrap(),
                    rule["role"].as_str().unwrap()
                ))
            }
        }
    }
    out
}
#[cfg(test)]
mod tests {
    use super::*;
    fn settings() -> Values {
        SCALES
            .into_iter()
            .zip(["1.0", "0", "null"])
            .map(|(k, v)| (k.to_owned(), v.to_owned()))
            .collect()
    }
    #[test]
    fn no_regression() {
        let changes = plan("balanced", None, &settings()).unwrap();
        assert_eq!(changes.len(), 2);
        assert_eq!(changes[1].from, "null");
        assert_eq!(changes[0].to, "0.5")
    }
    #[test]
    fn all_profiles() {
        for (p, v) in [("safe", "0.75"), ("maximum", "0"), ("custom", "0.5")] {
            assert_eq!(plan(p, Some(0.5), &settings()).unwrap()[0].to, v)
        }
        assert!(plan("custom", Some(-1.), &settings()).is_err())
    }
    #[test]
    fn package_advice_only() {
        assert!(advice("Xiaomi", "Mi TV 4A", &["com.miui.analytics".into()]).len() > 2);
        assert_eq!(advice("unknown", "unknown", &[]).len(), 1)
    }
}
