# Contributing to Wallet

Contributions, bug reports, bank notification parsers, and UI refinements are welcome!

## Ground Rules

- **Free & Privacy-First Forever:** Do not add analytics SDKs, ad libraries, tracking pixels, telemetry, mandatory accounts, or paid API dependencies.
- **Exact Financial Math:** Always represent monetary values in integer minor units (`Long`, e.g., cents) or `BigDecimal`. Never use `Float` or `Double` for stored balances or transaction calculations.
- **Never Commit Secrets or Real Data:** Never commit `.jks` keystores, OAuth secrets, or real personal bank statements/transactions. Use synthetic test fixtures only.

## Local Development Setup

### Requirements
- **JDK 17**
- **Android SDK 35** (`compileSdk = 35`, `minSdk = 26`)
- **Android Studio Ladybug+** (or Gradle CLI)

### Build & Verify Commands

```bash
# 1. Run all unit, parser, CSV, encryption, migration & 50k-row Room tests (both editions)
./gradlew :app:testGithubStandardDebugUnitTest :app:testGithubAutocaptureDebugUnitTest

# 2. Run Android Lint (must pass with 0 errors)
./gradlew :app:lintGithubStandardDebug :app:lintGithubAutocaptureDebug

# 3. Build debug APKs + synthetic bank notifier test app
./gradlew :app:assembleGithubStandardDebug :app:assembleGithubAutocaptureDebug :test-bank-notifier:assembleDebug
```

## Adding a New Bank Notification Parser

See [docs/BANK_PARSERS.md](docs/BANK_PARSERS.md) for the exact `BankNotificationParser` interface, OTP/declined exclusion rules, and unit test template. You can also submit anonymized sample notifications using the **Bank Parser Request** issue template.

## Pull Request Checklist

- [ ] Code builds cleanly for both `standard` and `autocapture` flavors.
- [ ] All unit tests pass (`:app:testGithubStandardDebugUnitTest :app:testGithubAutocaptureDebugUnitTest`).
- [ ] Android Lint reports 0 errors.
- [ ] Room schema changes include a tested `Migration` and exported schema JSON.
- [ ] UI changes verified in both **Dark Mode** and **Light Mode** with WCAG AA contrast.
