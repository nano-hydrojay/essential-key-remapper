# Essential Remapper

A local-only Android utility that intercepts the physical Essential Key on Nothing phones and remaps it to your own actions. Built and tested on the Nothing Phone (3a).

- **Package ID:** `io.github.nanohydrojay.essentialremapper`
- **Minimum Android:** Android 9 (API 28)
- **Network access:** None. Zero `INTERNET` permission, zero trackers, zero background telemetry.

## What It Does

- Captures Essential Key presses on-device through an isolated Android Accessibility Service.
- Lets you assign custom local actions without routing key events through cloud services.
- Styled to match Nothing OS with four dark palettes (Black, Red, Yellow, Gray), a swipeable first-run setup guide, and an adaptive + monochrome icon that works with the Nothing Icon Pack.

## Privacy & Security Model

Accessibility Services carry broad capabilities on Android, so this app is deliberately built to have no way to move data off your phone:

- **No `INTERNET` permission:** Even if something tried to phone home, the OS blocks all network sockets.
- **No camera, mic, or storage snooping:** Only the permissions strictly required for key interception and local configuration are requested.
- **Reproducible CI builds:** Every release APK is compiled and signed inside GitHub Actions from public source, published alongside a `SHA256SUMS.txt` checksum.

You can verify the manifest permissions yourself on any downloaded APK before installing.

## Installation

### 1. Download the release
Go to the [Releases](https://github.com/nano-hydrojay/essential-key-remapper/releases) page and download both files from the latest tag:
- `EssentialRemapper-release.apk`
- `SHA256SUMS.txt`

### 2. Verify the SHA-256 checksum (recommended)
Compare the APK hash against `SHA256SUMS.txt` before sideloading.

**Windows (PowerShell):**
```powershell
(Get-FileHash .\EssentialRemapper-release.apk -Algorithm SHA256).Hash.ToLower()
Get-Content .\SHA256SUMS.txt
```

**Linux / macOS:**
```bash
sha256sum -c SHA256SUMS.txt
```

### 3. Install the APK
Transfer `EssentialRemapper-release.apk` to your phone and tap it in your file manager (or install via `adb install EssentialRemapper-release.apk`).

If you previously installed an older debug build (`com.example.essentialremapper`), uninstall it first so the package signatures do not clash.

### 4. Enable the Accessibility Service
1. Open **Essential Remapper** and swipe through the quick setup guide.
2. Go to **Settings -> Accessibility -> Essential Key Remapper** and toggle it **ON**.

**Android 13+ "Restricted setting" note:** Because this APK is sideloaded rather than installed from the Play Store, Android will gray out the Accessibility toggle at first. To unlock it:
1. Open **Settings -> Apps -> Essential Remapper**.
2. Tap the three-dot menu in the top-right corner and select **Allow restricted settings**.
3. Return to **Settings -> Accessibility -> Essential Key Remapper** and turn it on.

## Updating

All official releases are signed with the same release key. Download the new APK, verify its checksum, and install it right over the previous version—your configuration and Accessibility permission stay intact.

## Building From Source

Requires JDK 17+ and the Android SDK.

```bash
git clone [https://github.com/nano-hydrojay/essential-key-remapper.git](https://github.com/nano-hydrojay/essential-key-remapper.git)
cd essential-key-remapper
./gradlew assembleDebug
```

For signed release builds (`./gradlew assembleRelease`), supply your own keystore details via Gradle/CI environment secrets.

---

Built by `@NANO-HYDROJAY`.
