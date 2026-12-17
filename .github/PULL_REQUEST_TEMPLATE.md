## Summary

<!-- Briefly describe what this pull request changes and why. -->

## Type of Change

- [ ] Bug fix (non-breaking change that fixes an issue)
- [ ] New feature (non-breaking change that adds functionality)
- [ ] UI / Design System refinement
- [ ] Bank notification parser / CSV importer improvement
- [ ] Documentation / CI / Tooling

## Verification Checklist

- [ ] Tested on both `standard` and `autocapture` editions (`./gradlew :app:testGithubStandardDebugUnitTest :app:testGithubAutocaptureDebugUnitTest`)
- [ ] Android Lint passes with 0 errors (`./gradlew :app:lintGithubStandardDebug :app:lintGithubAutocaptureDebug`)
- [ ] Verified in both **Dark Mode** and **Light Mode** (no text clipping, contrast issues, or overflow)
- [ ] All monetary calculations use integer minor units (`Long`) or `BigDecimal` (no floating-point)
- [ ] Zero secrets, keystores, trackers, or real personal financial data committed

## Screenshots (if UI changed)

<!-- Attach before/after screenshots in Dark and Light mode where applicable. -->
