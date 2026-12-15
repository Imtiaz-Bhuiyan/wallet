# Signing Keys, GitHub Actions & Automatic Releases

## 1. Generating a Persistent Release Keystore

Generate ONE persistent release keystore and store a secure offline recovery backup (never commit `.jks` files to Git):

```bash
keytool -genkeypair -v \
  -keystore wallet-release.jks \
  -alias wallet_release \
  -keyalg RSA -keysize 4096 -validity 10000
```

Base64-encode the keystore for GitHub Actions Secrets:

```bash
base64 -w 0 wallet-release.jks > wallet-release.b64
```

## 2. Required GitHub Repository Secrets

Add these secrets under **Settings → Secrets and variables → Actions**:

| Secret Name | Purpose |
|---|---|
| `WALLET_KEYSTORE_BASE64` | Base64-encoded contents of `wallet-release.jks` |
| `WALLET_KEYSTORE_PASSWORD` | Keystore password |
| `WALLET_KEY_ALIAS` | Key alias (e.g. `wallet_release`) |
| `WALLET_KEY_PASSWORD` | Key password |

## 3. Publishing a New Release

Tag and push any semantic version (`v2.0.0`, `v2.1.0`, `v2.1.0-beta.1`):

```bash
git tag v2.0.0
git push origin v2.0.0
```

`.github/workflows/release.yml` automatically:
1. Computes `versionCode = major * 10000 + minor * 100 + patch`.
2. Runs unit tests and Android Lint.
3. Signs the `githubRelease` APK with the persistent keystore.
4. Generates `wallet-vX.Y.Z.apk.sha256` and `update-metadata.json`.
5. Publishes a GitHub Release while preserving all prior releases for rollback.

## 4. How In-App Auto Updates Verify Safety

1. Wallet queries public GitHub Releases (no embedded private tokens).
2. Compares `versionCode > BuildConfig.VERSION_CODE` and channel (`Stable` vs `Beta`).
3. Downloads the APK to app cache with progress tracking.
4. Verifies:
   - Exact **SHA-256 checksum**
   - Exact **package name** match
   - Exact **signing certificate digest** match against the installed app
   - Strictly newer **`versionCode`**
5. Launches Android's standard `ACTION_VIEW` package installer via `FileProvider` (user confirms installation as required by Android).

For future Google Play distribution, build the `play` flavor (`./gradlew :app:bundlePlayRelease`), which disables the GitHub APK updater and uses Google Play Core In-App Updates.
