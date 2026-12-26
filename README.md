# Essential Key Remapper

A **100% offline, open-source, zero-internet** remapper for the Nothing Essential Key featuring a dot-matrix UI, zero-lag iPhone-style camera shutter, lock-screen misfire protection, pocket guard, media controls, and one-thumb utilities.
## Privacy & Security Architecture
- **No INTERNET permission:** Android's kernel blocks all outbound/inbound network sockets.
- **No CAMERA permission:** Double-pressing launches your stock Camera app securely; pressing inside the camera only taps the shutter button.
- **Strict Accessibility Scope:** Only listens for window package switches and the Essential Key scan code.
- **No Cloud Backup & No Logs:** Zero analytics SDKs, zero third-party networking libraries, and zero logcat logging.
- **Reproducible CI Releases:** Built by GitHub Actions with SHA256SUMS.txt.
## One-Time Setup (PC + USB ADB)
adb install EssentialRemapper-release.apk
adb shell pm disable-user --user 0 com.nothing.ntessentialspace
adb shell pm disable-user --user 0 com.nothing.ntessentialrecorder
## Restore Stock Essential Space
adb shell pm enable com.nothing.ntessentialspace
adb shell pm enable com.nothing.ntessentialrecorder
