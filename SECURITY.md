# Security & Privacy Policy

Wallet is engineered from the ground up as a **privacy-first, offline-first** personal finance application.

## Security Architecture

| Layer | Implementation |
|---|---|
| **Local Storage** | 100% on-device Room SQLite database. Zero telemetry, zero analytics SDKs, zero ads. |
| **PIN Lock** | Salted `PBKDF2WithHmacSHA256` hash stored in DataStore; plaintext PINs are never saved. |
| **Biometric Lock** | Native Android `BiometricPrompt` + configurable inactivity auto-lock + optional `FLAG_SECURE` screenshot/recents protection. |
| **Encrypted Backups & Cloud Sync** | Authenticated **`AES-256-GCM`** encryption with random IV/salt and `PBKDF2WithHmacSHA256` key derivation (120,000 iterations). Sync passphrases are sealed locally via **Android Keystore** (`AES/GCM/NoPadding`). |
| **Google Drive Scope** | Optional Cloud Sync requests **only** `https://www.googleapis.com/auth/drive.appdata`. Wallet cannot view or touch any of your normal Drive files. |
| **Bank Auto Capture** | Filters strictly by user-approved package names, drops OTP / 2FA / login / declined messages immediately without storing them, never requests SMS or Accessibility permissions, and never logs financial data to `Logcat`. |
| **App Updates** | Downloads signed release APKs over HTTPS from public GitHub Releases and verifies **SHA-256 checksum**, **package name**, **signing certificate digest**, and strictly newer **`versionCode`** before invoking Android's system package installer. |

## Release Signing Certificate Fingerprint

Official signed APKs published on [GitHub Releases](https://github.com/Imtiaz-Bhuiyan/wallet-native-android/releases) are always signed with the same persistent 4096-bit RSA release key:

- **Package Name:** `app.imtiaz.wallet.v2`
- **SHA-1:** `FF:9F:BC:61:C0:7B:92:BB:0E:25:49:AB:46:F0:3A:DE:E8:09:4C:8E`
- **SHA-256:** `BD:BA:B9:E5:2F:BF:C5:AD:B1:0B:C2:D8:7D:A9:BE:5F:6F:85:72:8D:AD:17:B7:7F:63:F7:3D:2B:56:C8:8D:07`

You can independently verify any downloaded APK using `apksigner`:

```bash
apksigner verify --print-certs wallet-standard-v2.2.1.apk
```

## Reporting a Vulnerability

If you discover a security issue (e.g., cryptographic weakness, update verification bypass, notification privacy leak, or database migration bug):

1. **Do not** open a public issue with sensitive exploit details.
2. Report privately via [GitHub Security Advisories](https://github.com/Imtiaz-Bhuiyan/wallet-native-android/security/advisories/new) or contact the maintainer directly.
3. Include affected version, Android OS version, reproduction steps, and expected vs. actual behavior.
