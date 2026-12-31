//! The same local command API as Studio, with JSON stdin for private fields.
use anyhow::{ensure, Result};
use clap::Parser;
use serde_json::{json, Value};
#[derive(Parser)]
#[command(
    version,
    about = "CleanTV · local Android TV diagnostics",
    after_help = "Examples:\n  cleantv-cli status\n  cleantv-cli -s emulator-5554 inspect\n  cleantv-cli -s SERIAL plan --profile balanced --upgrade\n  cleantv-cli -s SERIAL apply --id PLAN --yes\nUse --stdin to read a complete JSON request (required for pairing codes)."
)]
struct Args {
    #[arg(default_value = "status")]
    op: String,
    #[arg(short, long)]
    serial: Option<String>,
    #[arg(long)]
    address: Option<String>,
    #[arg(long)]
    path: Option<String>,
    #[arg(long)]
    remote: Option<String>,
    #[arg(long)]
    package: Option<String>,
    #[arg(long)]
    command: Option<String>,
    #[arg(long)]
    id: Option<String>,
    #[arg(long)]
    key: Option<String>,
    #[arg(long)]
    scale: Option<f32>,
    #[arg(long, default_value = "safe")]
    profile: String,
    #[arg(long, default_value = "json")]
    format: String,
    #[arg(long)]
    apks: bool,
    #[arg(long)]
    media: bool,
    #[arg(long)]
    partitions: bool,
    #[arg(long)]
    upgrade: bool,
    #[arg(long)]
    stdin: bool,
    #[arg(long)]
    yes: bool,
}
fn main() -> Result<()> {
    let a = Args::parse();
    let request: Value = if a.stdin {
        serde_json::from_reader(std::io::stdin().lock())?
    } else {
        json!({"op":a.op,"serial":a.serial,"address":a.address,"path":a.path,"remote":a.remote,"package":a.package,"command":a.command,"id":a.id,"key":a.key,"scale":a.scale,"profile":a.profile,"format":a.format,"apks":a.apks,"media":a.media,"partitions":a.partitions,"upgrade":a.upgrade})
    };
    if matches!(
        request["op"].as_str(),
        Some(
            "apply"
                | "restore"
                | "restore_apk"
                | "disable"
                | "enable"
                | "uninstall"
                | "install"
                | "reboot"
                | "trim"
                | "push"
                | "launcher_install"
                | "shell"
                | "interactive"
                | "set_adb"
        )
    ) {
        ensure!(a.yes, "This command requires --yes");
    }
    let result = cleantv::App::local()?.execute(&request, &|text| eprintln!("{text}"))?;
    if !result.is_null() {
        println!("{}", serde_json::to_string_pretty(&result)?)
    }
    Ok(())
}
