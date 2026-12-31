use device_inspector::{export, inspect};

#[test]
fn unavailable_shell_or_invalid_properties_fail_closed() {
    assert!(inspect(|_| Err("disconnected".into())).is_err());
    assert!(inspect(|_| Ok("Permission denied".into())).is_err());
}

#[test]
fn conflicting_evidence_and_unavailable_optional_telemetry() {
    let p=inspect(|cmd|match cmd {
        "getprop"=>Ok("[ro.product.vendor.model]: [Sample]\n[ro.boot.flash.locked]: [1]\n[ro.boot.vbmeta.device_state]: [unlocked]\n[ro.serialno]: [secret-value]".into()),
        "pm list packages --user 0"=>Ok("package:org.known\npackage:org.partial".into()),
        "pm list packages -s --user 0"=>Ok("package:org.known".into()),
        "pm list packages -d --user 0"=>Ok("package:org.known".into()),
        "pm list packages -e --user 0"=>Ok("package:org.known".into()),
        _=>Err("Unknown command".into())
    }).unwrap();
    assert_eq!(p.model.as_deref(), Some("Sample"));
    assert_eq!(p.bootloader.as_deref(), Some("conflict"));
    assert_eq!(p.revision, None);
    assert_eq!(p.root, None);
    assert_eq!(p.ram_total_mb, None);
    assert_eq!(p.packages[0].system, Some(true));
    assert_eq!(p.packages[0].enabled, None);
    assert_eq!(p.packages[1].system, None);
    assert!(!export(&p, "JSON").unwrap().contains("secret-value"));
    assert!(!p.warnings.is_empty());
}
