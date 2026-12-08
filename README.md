# terminal-android

**An all-in-one Android terminal emulator that merges Termux and its 7 core plugins into a single side-by-side APK (`com.termux.merged`) with in-process plugin automation, X11 desktop control, and CLI scripting.**

[![Release](https://img.shields.io/github/v/release/Osaka-Research/terminal-android)](https://github.com/Osaka-Research/terminal-android/releases)
[![Build](https://github.com/Osaka-Research/terminal-android/actions/workflows/build.yml/badge.svg)](https://github.com/Osaka-Research/terminal-android/actions/workflows/build.yml)
[![Android](https://img.shields.io/badge/Android-7.0%2B%20(minSdk%2024)-3DDC84?logo=android&logoColor=white)](gradle.properties)
[![License: GPL v3](https://img.shields.io/badge/License-GPLv3-blue.svg)](termux-app/LICENSE.md)
[![GitHub Stars](https://img.shields.io/github/stars/Osaka-Research/terminal-android?style=social)](https://github.com/Osaka-Research/terminal-android)

```mermaid
flowchart LR
    CLI["Shell / ADB / Tasker"] -->|"am broadcast / RUN_COMMAND"| APP["com.termux.merged (:app)"]
    subgraph Unified_APK["Single Unified APK (Shared Process)"]
        APP --> BRIDGE["PluginBridge & SocketListener"]
        BRIDGE --> API["termux-api (:api)"]
        BRIDGE --> BOOT["termux-boot (:boot)"]
        BRIDGE --> WIDGET["termux-widget (:widget)"]
        BRIDGE --> FLOAT["termux-float (:float)"]
        BRIDGE --> STYLE["termux-styling (:styling)"]
        BRIDGE --> TASKER["termux-tasker (:tasker)"]
        BRIDGE --> GUI["termux-gui (:gui)"]
    end
    APP <-->|"sharedUserId + TermuxX11Controller"| X11["com.termux.x11 (:lorie-app)"]
```

[Quick Start](#quick-start) · [Why Unified](#why-unified) · [Features](#features) · [Architecture](#architecture) · [CLI & Bridge Reference](#cli--bridge-reference) · [Configuration](#configuration)

---

## Why Unified

Standard Termux splits hardware APIs, boot scripts, home-screen widgets, floating windows, styling, Tasker integration, and native GUI widgets across 7 separate APKs. That means 7 installs, matching-signature conflicts, scattered permission prompts, separate preference screens, and `adb logcat` just to debug why a boot script or widget failed.

`terminal-android` compiles all 7 plugins into a single Gradle multi-module build under a distinct `applicationId` (`com.termux.merged`), so you can install it side-by-side with upstream `com.termux` while managing every plugin, log stream, backup, and X11 session from one place.

| Capability | Upstream Multi-APK Termux | `terminal-android` (`com.termux.merged`) |
| --- | --- | --- |
| **Installation** | 8 separate APKs with matching release signatures | 1 unified APK (+ optional `com.termux.x11` `sharedUid` APK) |
| **Side-by-side with upstream** | Replaces/conflicts with `com.termux` | Distinct `com.termux.merged` ID coexists with `com.termux` |
| **Permissions setup** | Prompted ad-hoc per plugin on first use | Single optional onboarding wizard (`TermuxOnboardingActivity`) |
| **Cross-plugin automation** | Separate broadcasts/IPC per plugin package | In-process `PluginBridge` + unified `PluginBridgeReceiver` |
| **Plugin debugging** | Requires `adb logcat` per process | In-app 500-entry `LogHistory` viewer with one-tap share |
| **Settings portability** | Configured independently across 7 UIs | Single JSON export/import (`SettingsBackupUtils`) |
| **X11 desktop launch** | Manual `pkg install`, `termux-x11 :0`, and app switch | Managed from Plugins Hub (`TermuxX11Controller`) & `PluginBridge` |

---

## Features

- **7 merged Termux plugins in one process**: Bundles `termux-api`, `termux-boot`, `termux-widget`, `termux-float`, `termux-styling`, `termux-tasker`, and `termux-gui` inside `:app`, initialized automatically in `TermuxApplication`.
- **In-process `PluginBridge` + shell receiver**: Expose and invoke plugin actions (`boot:runNow`, `widget:refresh`, `x11:start`, `x11:stop`, `x11:status`) via `Bundle`-in/`Bundle`-out calls or `am broadcast` to `PluginBridgeReceiver`.
- **Termux:X11 companion orchestration**: Builds `:lorie-app` (`sharedUid` flavor, `com.termux.x11`) signed with the same key so `TermuxX11Controller` shares the process—install `termux-x11-nightly`, start/stop display `:0`, check session state, and open the desktop from the Plugins Hub.
- **Floating terminal Quick Settings tile & launcher shortcuts**: `TermuxFloatTileService` opens the floating terminal directly from Android Quick Settings, alongside app shortcuts for new sessions, failsafe sessions, Float, Plugins, and Settings.
- **Unified in-app log viewer (`LogHistory`)**: Captures the latest 500 `Logger` entries across all merged plugins in an in-memory ring buffer viewable, clearable, and shareable inside `TermuxLogViewerActivity`.
- **Portable JSON settings backup & HTTPS OTA updates**: Export/import `SharedPreferences` across core and 6 plugins as one JSON file (`allowBackup="false"` preserved for binaries), and check any self-hosted `https://` JSON manifest with optional SHA-256 verification.

---

## Quick Start

### Prerequisites

- **JDK 17** (Temurin recommended; see [`.github/workflows/build.yml`](.github/workflows/build.yml))
- **Android SDK** with `platforms;android-36`, `build-tools;36.0.0`, `ndk;29.0.14206865`, and `ndk;23.2.8568313`
- **ADB** for installing on a device or emulator

### 1. Clone and build both APKs

```bash
git clone https://github.com/Osaka-Research/terminal-android.git
cd terminal-android
./gradlew :app:assembleDebug :lorie-app:assembleSharedUidDebug
```

> Gradle automatically downloads and verifies the `apt-android-7` bootstrap archives (`aarch64`, `arm`, `i686`, `x86_64`) via `downloadBootstraps` during compilation.

### 2. Install onto your Android device

Install the ABI-matched (or universal) merged APK, and optionally the `sharedUid` X11 companion APK:

```bash
adb install termux-app/app/build/outputs/apk/debug/termux-app_apt-android-7-debug_universal.apk
adb install termux-x11/lorie-app/build/outputs/apk/sharedUid/debug/termux-x11-universal-sharedUid-debug.apk
```

### 3. Verify from the shell

List registered `PluginBridge` actions or trigger one from `adb shell` (or inside a root/app shell):

```bash
# List all registered PluginBridge actions
adb shell am broadcast -n com.termux.merged/com.termux.app.PluginBridgeReceiver

# Run ~/.termux/boot/ scripts on demand
adb shell am broadcast -n com.termux.merged/com.termux.app.PluginBridgeReceiver \
  --es plugin boot --es action runNow
```

Open **Plugins** from the terminal long-press context menu (or app launcher shortcut) to access all 7 plugin UIs, X11 controls, settings backup/restore, and update settings.

---

## Architecture

The root Gradle build ([`settings.gradle`](settings.gradle)) compiles the terminal host, shared libraries, 7 merged plugin modules, and the `sharedUid` X11 companion from one repository:

| Module | Directory | Role |
| --- | --- | --- |
| `:app` | [`termux-app/app`](termux-app/app) | Main terminal host (`com.termux.merged`), `Plugins Hub`, `Onboarding`, `LogViewer`, `UpdateChecker`, `PluginBridgeReceiver` |
| `:termux-shared` | [`termux-app/termux-shared`](termux-app/termux-shared) | Shared constants, `PluginBridge` registry, `LogHistory` ring buffer, `TermuxAmSocketServer` |
| `:terminal-emulator` & `:terminal-view` | [`termux-app/terminal-emulator`](termux-app/terminal-emulator) | VT terminal emulation and Android view rendering |
| `:api` | [`termux-api/app`](termux-api/app) | Device hardware/OS APIs (`SocketListener` initialized in `TermuxApplication`) |
| `:boot` | [`termux-boot/app`](termux-boot/app) | `BOOT_COMPLETED` runner for `~/.termux/boot/` scripts |
| `:widget` | [`termux-widget/app`](termux-widget/app) | Home-screen widgets and shortcuts for `~/.shortcuts/` |
| `:float` | [`termux-float/app`](termux-float/app) | Resizable overlay terminal window + `TermuxFloatTileService` |
| `:styling` | [`termux-styling/app`](termux-styling/app) | Terminal color schemes and font selector |
| `:tasker` | [`termux-tasker/app`](termux-tasker/app) | Tasker / Locale action plugin |
| `:gui` & `:hbuffers` | [`termux-gui/app`](termux-gui/app) | Protobuf-driven native Android GUI components for CLI scripts |
| `:lorie-app`, `:lorie`, `:shell-loader` | [`termux-x11`](termux-x11) | Separate `com.termux.x11` companion APK (`sharedUid` flavor) + native loader |

---

## CLI & Bridge Reference

### `PluginBridge` Actions (`PluginBridgeReceiver`)

Component: `com.termux.merged/com.termux.app.PluginBridgeReceiver` (`android:exported="false"`). Pass `--es plugin <id> --es action <name>`, or omit extras to list all registered actions.

| Plugin | Action | Description |
| --- | --- | --- |
| `boot` | `runNow` | Executes `~/.termux/boot/` scripts immediately and returns a `summary` string |
| `widget` | `refresh` | Refreshes all `Termux:Widget` home-screen widgets |
| `x11` | `start` | Launches `$PREFIX/bin/termux-x11 :0` via `RunCommandService` |
| `x11` | `stop` | Broadcasts `com.termux.x11.ACTION_STOP` to stop the X11 server |
| `x11` | `status` | Returns `companion_installed`, `native_server_installed`, and `session_running` booleans |

### `RUN_COMMAND` Intent Service

External apps with `com.termux.merged.permission.RUN_COMMAND` can start commands via `com.termux.merged.RUN_COMMAND` targeting `com.termux.merged/com.termux.app.RunCommandService`.

### Self-Hosted Update Manifest (`UpdateManifest`)

Configure any `https://` URL in **Plugins → Updates** returning JSON in the following format (checked manually or every 24 hours when auto-check is enabled):

```json
{
  "version_code": 119,
  "version_name": "0.119.0-merged",
  "apk_url": "https://example.com/releases/termux-merged.apk",
  "sha256": "optional-hex-encoded-sha256",
  "notes": "Optional release notes"
}
```

---

## Configuration

### Build Environment Variables ([`termux-app/app/build.gradle`](termux-app/app/build.gradle))

| Variable | Default | Description |
| --- | --- | --- |
| `TERMUX_PACKAGE_VARIANT` | `apt-android-7` | Bootstrap variant to embed (`apt-android-7` or `apt-android-5`) |
| `TERMUX_APP_VERSION_NAME` | `0.118.0` | Overrides `android.defaultConfig.versionName` (must be SemVer 2.0.0) |
| `TERMUX_APK_VERSION_TAG` | `""` | Custom tag segment for output APK filenames |
| `TERMUX_SPLIT_APKS_FOR_DEBUG_BUILDS` | `1` | Build per-ABI + universal APKs for debug builds (`1` or `0`) |
| `TERMUX_SPLIT_APKS_FOR_RELEASE_BUILDS` | `0` | Build per-ABI + universal APKs for release builds (`1` or `0`) |
| `JITPACK_NDK_VERSION` | `29.0.14206865` | Overrides `ndkVersion` from [`gradle.properties`](gradle.properties) |

> **Note on `SettingsBackupUtils`**: JSON export/import covers `com.termux.merged` plus `api`, `boot`, `float`, `styling`, `tasker`, and `widget` preferences. `termux-gui` preferences are intentionally excluded because they use device-bound `EncryptedSharedPreferences`.

---

## License

Released under the [GNU General Public License v3.0](termux-app/LICENSE.md), with Apache 2.0 exceptions for `terminal-emulator` and `terminal-view` (see [`termux-app/termux-shared/LICENSE.md`](termux-app/termux-shared/LICENSE.md)).

If this unified build saved you setup time, consider starring the repository so others can find it.
