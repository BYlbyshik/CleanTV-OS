//! Read-only image admission. No device write primitive is available to an unverified profile.
pub mod fastboot;
use anyhow::{ensure, Result};
use ed25519_dalek::{Signature, VerifyingKey};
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
    pub checksum_verified: bool,
    pub signature_verified: bool,
}
fn le(bytes: &[u8]) -> u32 {
    u32::from_le_bytes(bytes[..4].try_into().unwrap())
}
pub fn inspect(path: &Path) -> Result<Preflight> {
    inspect_with_key(path, None)
}
fn small_file(path: &Path, max: u64) -> Result<Vec<u8>> {
    let file = File::open(path)?;
    ensure!(file.metadata()?.is_file(), "Ожидался файл");
    let mut buf = Vec::new();
    file.take(max + 1).read_to_end(&mut buf)?;
    ensure!(
        buf.len() as u64 <= max,
        "Слишком большой файл подписи или контрольной суммы"
    );
    Ok(buf)
}
/// Only an independently configured trust anchor is accepted. An image cannot supply its own key.
pub fn inspect_with_key(path: &Path, trusted_key: Option<&Path>) -> Result<Preflight> {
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
    let mut checksum_verified = false;
    let mut signature_verified = false;
    if sidecar.exists() {
        let data = small_file(&sidecar, 4096)?;
        let line = std::str::from_utf8(&data)?.trim();
        checksum_verified = line.lines().count() == 1
            && line
                .split_whitespace()
                .next()
                .is_some_and(|s| s.eq_ignore_ascii_case(&sha256));
        if !checksum_verified {
            blocked.push("SHA-256 не совпадает с файлом .sha256".into());
        }
        let sig = sidecar.with_extension("sha256.sig");
        if let Some(key) = trusted_key.filter(|p| p.exists()) {
            if sig.exists() {
                let raw: [u8; 32] = small_file(key, 32)?.try_into().map_err(|_| {
                    anyhow::anyhow!("Публичный ключ Ed25519 должен содержать 32 байта")
                })?;
                let verifier = VerifyingKey::from_bytes(&raw)?;
                let signature = Signature::from_slice(&small_file(&sig, 64)?)?;
                signature_verified =
                    checksum_verified && verifier.verify_strict(&data, &signature).is_ok();
                if !signature_verified {
                    blocked.push("Подлинность подписанной контрольной суммы не подтверждена".into())
                }
            } else {
                blocked.push("Нет отдельной подписи .sha256.sig".into())
            }
        }
    } else {
        blocked.push("Нет контрольной суммы поставщика .sha256".into())
    }
    if !trusted_key.is_some_and(|p| p.exists()) {
        blocked.push("Нет независимо полученного ключа Ed25519 для проверки подписи".into());
    }
    blocked.extend(
        [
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
        checksum_verified,
        signature_verified,
    })
}
#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn signed_manifest_does_not_authorise_flashing() {
        use ed25519_dalek::{Signer, SigningKey};
        let dir = tempfile::tempdir().unwrap();
        let image = dir.path().join("system.img");
        std::fs::write(&image, b"test").unwrap();
        let bytes = inspect(&image).unwrap().sha256;
        let sk =
            SigningKey::from_bytes(&Sha256::digest(dir.path().to_string_lossy().as_bytes()).into());
        let key = dir.path().join("trusted.pub");
        std::fs::write(&key, sk.verifying_key().to_bytes()).unwrap();
        std::fs::write(image.with_extension("img.sha256"), &bytes).unwrap();
        std::fs::write(
            image.with_extension("img.sha256.sig"),
            sk.sign(bytes.as_bytes()).to_bytes(),
        )
        .unwrap();
        let signed = inspect_with_key(&image, Some(&key)).unwrap();
        assert!(signed.signature_verified && !signed.blocked.is_empty());
        std::fs::write(&image, b"changed").unwrap();
        assert!(
            !inspect_with_key(&image, Some(&key))
                .unwrap()
                .signature_verified
        );
    }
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
