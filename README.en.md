# CastDim

An Android utility: **when an external monitor is attached over Type-C, CastDim takes the tablet down to the system minimum brightness; when the cable is pulled, the previous brightness and the previous auto-brightness mode come back.**

[中文说明](README.md)

> The in-app interface is currently Chinese only. Prebuilt APK: [Releases](https://github.com/owenlinmz/castdim/releases).

Targets Android 8.0 (API 26) and later, `targetSdkVersion` 32 (Android 12L); every interface used is available at API 26. Android 13 and later is untested — stricter rules for notification permission and foreground service types can change behaviour.

The interface follows the system language: Chinese for Chinese locales, English for everything else. The app name is localised the same way — "投屏省电" in Chinese, `CastDim` elsewhere. Only Simplified Chinese is provided, so Traditional Chinese locales also get Simplified.

## Why it exists

Driving a monitor through a Type-C to HDMI adapter turns the tablet into a second screen, but the tablet's own panel keeps its backlight on and keeps drawing power. Locking the device is not a substitute: with mirrored output the external display goes dark as well. What is needed is something that touches only the local backlight and leaves the external output alone.

## How it works

| Stage | Approach |
| --- | --- |
| Detection | Listens for display add/remove events and `android.intent.action.HDMI_PLUGGED`, and enumerates non-default displays |
| Dimming | With `WRITE_SETTINGS`, switches brightness mode to manual, then writes system brightness 0 (the device resolves this to its lowest supported level) |
| Restore | Writes back the saved brightness value and the original brightness mode; the mode is restored last, so auto-brightness does not immediately override the value |
| Staying alive | Foreground service with a low-importance ongoing notification, event driven: no polling, no `WakeLock`, no network |
| Safety net | Restores on disconnect, pause, stop, shutdown and boot; the original snapshot is persisted so the tablet cannot be left at minimum brightness |

CastDim does **not** use root, ADB, Shizuku, an accessibility service or a black overlay, and it requests no network permission.

## Permissions

Three, none of them a runtime prompt:

- `WRITE_SETTINGS` — change system brightness; granted manually in system settings
- `FOREGROUND_SERVICE` — keep the listener running
- `RECEIVE_BOOT_COMPLETED` — optional restart of the listener after boot

## Usage

1. Install the APK and open CastDim.
2. Tap the first button (grant write-settings) and allow it on the page that opens.
3. Tap the second button to start monitoring.
4. Allow background activity for CastDim in the system app-launch manager, and keep its notification.
5. Attach a monitor: the tablet dims. Unplug the cable: brightness returns.

If nothing happens on plug-in, enable the compatibility mode for external-display detection and try again. If it still fails, keep the monitor connected, tap the share-diagnostics button and file the output as an issue.

## Build

No Android Studio and no Gradle. JDK 17 or later plus the official Android SDK Build-Tools are enough:

```bash
python build.py
```

The script looks for a usable JDK in `CASTDIM_JAVA_HOME`, then `JAVA_HOME`, then `PATH`, and accepts Java 17 or later only. When nothing suitable is found it lists the candidates it checked and how to point it at the right one:

```bash
CASTDIM_JAVA_HOME=/path/to/jdk17 python build.py
```

Required SDK packages are downloaded and checksum-verified into the project-local `.tools/` (not committed). The script then compiles, packages, signs and writes `output/CastDim-1.1.0-debug.apk`.

The signing keystore is generated into `.signing/` on first build and is not committed. **A different keystore means a different signature: uninstall the previous build before installing the new one.**

## Known limitations

- Minimum brightness is not display-off. The LCD backlight still runs; power draw drops, but the saving has not been measured precisely.
- A force-stop or an OS-initiated process kill can prevent a timely restore; reopening the app or restarting monitoring attempts recovery. Stop monitoring and restore brightness before uninstalling.
- Some video and reading apps set their own window brightness, which can override the system value.
- Vendors expose the `HDMI_PLUGGED` broadcast and external displays differently; non-Huawei devices need to be tested, with the compatibility mode as a fallback.
- Only `WRITE_SETTINGS` is requested. CastDim does not modify the system and does not try to work around the platform's display control.
