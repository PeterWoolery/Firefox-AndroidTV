# Firefox Android TV (ARM64)

Desktop-style Android TV browser built on official **Mozilla Firefox Stable** (`GeckoView` ARM64 + Mozilla Android Components from `maven.mozilla.org`), tailored for the **Nvidia Shield Pro**.

## Features
- **Firefox Stable Gecko engine (ARM64-only):** Automatically tracks official Firefox Stable releases from `maven.mozilla.org`.
- **Desktop mode by default:** Loads desktop sites with a compact desktop-style top tab strip and toolbar.
- **Dual TV navigation:**
  - Full **D-pad focus navigation** across tabs, URL bar, toolbar, and add-ons dialog.
  - Smooth **D-pad virtual mouse cursor** on web pages (with hover, click/hold, and edge auto-scrolling), toggleable anytime via the **Cursor** button or remote **Menu** key.
  - Push upward at the top edge of the page (or press **Menu**) to jump back to the toolbar.
- **Standard `addons.mozilla.org` extensions:** Built-in D-pad Add-ons Manager plus direct "Add to Firefox" installs from `https://addons.mozilla.org`.

## Local development (NixOS)
```bash
nix-shell
./scripts/setup-android-sdk.sh   # first time only (downloads Android SDK 37.2 into .agent/android-sdk)
./gradlew assembleDebug
./scripts/install-shield.sh 192.168.1.177:5555
```

## Automated GitHub Actions APK Releases
`.github/workflows/release.yml` checks `maven.mozilla.org` daily for new Firefox Stable versions, updates `version.properties`, builds an ARM64 APK, and publishes it to **GitHub Releases**.

### One-time release signing setup (recommended)
To ensure new releases upgrade in-place on your Shield Pro without losing tabs, logins, or extensions, generate a keystore once and store it in **GitHub Settings → Secrets and variables → Actions**:

```bash
keytool -genkeypair -v -keystore release.jks -keyalg RSA -keysize 2048 -validity 10000 -alias release
base64 -w 0 release.jks
```

Add these 4 repository secrets:
- `ANDROID_KEYSTORE_BASE64`: base64 output of `release.jks`
- `ANDROID_KEYSTORE_PASSWORD`: keystore password
- `ANDROID_KEY_ALIAS`: `release`
- `ANDROID_KEY_PASSWORD`: key password
