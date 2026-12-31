//! Read-only image admission. No device write primitive is available to an unverified profile.
use anyhow::{ensure, Result};
use serde::Serialize;
use sha2::{Digest, Sha256};
use std::{fs::File, io::Read, path::Path};
#[derive(Debug, Serialize)]
pub struct Preflight {
    pub size: u64,
    pub sha256: String,
    pub format: String,
    pub blocked: Vec<String>,
    pub expanded_size: Option<u64>,
}
fn le(bytes: &[u8]) -> u32 {
    u32::from_le_bytes(bytes[..4].try_into().unwrap())
}
pub fn inspect(path: &Path) -> Result<Preflight> {
    let mut file = File::open(path)?;
    let meta = file.metadata()?;
    ensure!(meta.is_file() && meta.len() > 0, "Ожидался непустой файл");
    let mut head = vec![0u8; meta.len().min(4096) as usize];
    file.read_exact(&mut head)?;
    let mut hasher = Sha256::new();
    hasher.update(&head);
    let size = std::io::copy(&mut file, &mut hasher)? + head.len() as u64;
    ensure!(
        size == meta.len(),
        "Размер файла изменился во время проверки"
    );
    let sha256 = format!("{:x}", hasher.finalize());
    let mut blocked = Vec::new();
    let mut expanded_size = None;
    let format = if head.starts_with(b"ANDROID!") {
        "Android Boot"
    } else if head.starts_with(b"VNDRBOOT") {
        "Android Vendor Boot"
    } else if head.starts_with(b"AVB0") {
        "AVB metadata"
    } else if head.starts_with(b"CrAU") {
        "OTA payload"
    } else if head.starts_with(b"PK\x03\x04") {
        "ZIP"
    } else if head.starts_with(&[0x3a, 0xff, 0x26, 0xed]) {
        if head.len() >= 28 && head[4..6] == [1, 0] && le(&head[12..]) > 0 && le(&head[16..]) > 0 {
            expanded_size = Some(le(&head[12..]) as u64 * le(&head[16..]) as u64);
        } else {
            blocked.push("Повреждён заголовок sparse".into())
        }
        "Android Sparse"
    } else if head.get(1080..1082) == Some(&[0x53, 0xef]) {
        "ext filesystem"
    } else if head.get(512..520) == Some(b"EFI PART") {
        "GPT disk"
    } else {
        "RAW / неизвестный формат"
    };
    let sidecar = path.with_file_name({
        let mut f = path.file_name().unwrap().to_os_string();
        f.push(".sha256");
        f
    });
    if sidecar.exists() {
        let data = std::fs::read_to_string(sidecar)?;
        if !data
            .split_whitespace()
            .next()
            .is_some_and(|s| s.eq_ignore_ascii_case(&sha256))
        {
            blocked.push("SHA-256 не совпадает с файлом .sha256".into());
        }
    } else {
        blocked.push("Нет контрольной суммы поставщика .sha256".into())
    }
    blocked.extend(
        [
            "Нет доверенного ключа производителя для проверки подписи",
            "Нет утверждённого соответствия аппаратной ревизии, разметки и образа",
            "Не подтверждены загрузчик, права записи и метод аппаратного восстановления",
        ]
        .map(str::to_owned),
    );
    Ok(Preflight {
        format: format.into(),
        size,
        sha256,
        blocked,
        expanded_size,
    })
}
#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn checksum_never_grants_write() {
        let dir = tempfile::tempdir().unwrap();
        let p = dir.path().join("test.img");
        std::fs::write(&p, b"ANDROID!test").unwrap();
        let a = inspect(&p).unwrap();
        assert_eq!(a.format, "Android Boot");
        std::fs::write(p.with_extension("img.sha256"), &a.sha256).unwrap();
        assert_eq!(inspect(&p).unwrap().blocked.len(), 3)
    }
    #[test]
    fn truncated_sparse() {
        let d = tempfile::NamedTempFile::new().unwrap();
        std::fs::write(d.path(), [0x3a, 0xff, 0x26, 0xed]).unwrap();
        assert_eq!(inspect(d.path()).unwrap().expanded_size, None)
    }
}
