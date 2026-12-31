# Android tools

Run `node scripts/tools.mjs` from the repository root to verify and unpack the pinned x86-64 build. The `bundled` feature embeds these binaries and the signed APK. Each user gets a local versioned directory with verified copies. ADB is invoked directly with an argument vector. There is no host command shell.

A source-only build looks for SDK environment variables, the Windows SDK directory, or /usr/bin/adb. Version 1.0.41 or later is required. Studio also accepts the owner's explicit ADB selection. The CLI uses the same setting. Never put signing keys, application data or proprietary firmware here.
