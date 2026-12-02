# Schedule GitHub release 1.0.5 — error and fix report

Release label: `1.0.5` (GitHub release/tag name, as requested).

The attached APK is the already-built universal artifact. Its embedded Android package metadata remains `versionName 1.0.1` and `versionCode 2`; the APK was not rebuilt or modified for this GitHub release.

## Reported errors and fixes

1. **Release APK closed immediately at launch.** R8 removed generic signature information required by Gson `TypeToken`. The release keep rules now preserve `Signature` and `TypeToken` classes. See [issue-1-crash.md](issue-1-crash.md) and [crash-log.txt](crash-log.txt).
2. **Teacher and group choices appeared empty during onboarding.** A failed decode/load was silently converted into an empty list, and the UI kept showing a loading placeholder. Gson response models are retained in release builds; the UI now reports loading, empty, and error states and allows retry. See [issue-2-onboarding-lists.md](issue-2-onboarding-lists.md).
3. **Transient API failures had no retry policy.** API requests now make up to five attempts for network/JSON failures and HTTP 408, 429, and 5xx responses, with backoff. Offline mode continues to use local data. See [issue-3-api-retries.md](issue-3-api-retries.md).

## Artifact

- File: `Schedule_1.0.5_universal.apk` (GitHub asset filename)
- Embedded package: `com.malerupt.schedule`
- Embedded version: `1.0.1` (`versionCode` 2)
- SHA-256: `2AD3C5E5EDF5420BF7D2A3DE73ECE3643CCC984FCBE4D4838F52A80E0022D365`
- The APK is signed with the same release certificate as the prior APK.

