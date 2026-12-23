# Loomi Security and KMP Audit

## Scope

Repository: `bharathappstudio/Loomi-KMP-APP`
Audit branch: `audit/security-kmp-hardening`

This report inventories the repository, records security findings, and documents fixes and residual risk. Secrets and real user data are intentionally omitted.

## Module and Source-Set Inventory

| Module | Type | Targets/source sets | Entry points |
|---|---|---|---|
| `:app` | Android application | `app/src/main` (`androidMain`-equivalent) | Compose activities, Firebase, CameraX, LiveKit, WorkManager |
| `:desktop` | Kotlin Multiplatform Compose application | `desktopMain` JVM target; `iosMain` iOS framework target; iOS x64/arm64/simulator variants | Desktop Compose main, iOS main, desktop networking/cache |

Root configuration:

- `settings.gradle.kts`
- `build.gradle.kts`
- `gradle/libs.versions.toml`
- `gradle.properties`
- Gradle wrapper files

Android configuration:

- `app/build.gradle.kts`
- `app/src/main/AndroidManifest.xml`
- `app/proguard-rules.pro`
- `app/google-services.json`
- Android resources, Compose UI, and application services

Desktop/iOS configuration:

- `desktop/build.gradle.kts`
- `desktop/src/desktopMain/kotlin`
- `desktop/src/desktopMain/resources`
- `desktop/src/iosMain/kotlin/com/echo/loomi/desktop/Main.ios.kt`

KMP source inventory:

- No pre-existing `commonMain` or `commonTest` source-set directory was present.
- Platform-neutral safety helpers and tests were added under `desktop/src/commonMain` and `desktop/src/commonTest`.
- Android/Firebase/CameraX/LiveKit imports remain platform-specific and outside the shared package.

## Reconnaissance Findings

| Severity | Category | File/Symbol | Impact | Fix |
|---|---|---|---|---|
| Critical | Secrets | Android LiveKit call manager and desktop LiveKit client | Embedded signing credentials could enable unauthorized room access or be extracted from binaries. | Removed embedded credentials; call paths now require a trusted backend-issued short-lived token, and desktop credentials are environment-only. |
| Critical | Secrets | Desktop OAuth server | Embedded OAuth client secret and Firebase API configuration could be extracted or misused. | Removed embedded OAuth/Firebase secret values and require environment configuration. |
| Critical | E2EE/crypto | `EncryptionUtils`, `DesktopEncryptionUtils` | Repeating XOR with a shared source-constant key does not provide authenticated E2EE and may be replayed/modified. | Added explicit legacy-obfuscation documentation; no custom primitive was replaced or invented. Full key exchange/rotation/multi-device design remains blocked for the backend key ceremony. |
| High | Backup/privacy | Android manifest and backup XML | `allowBackup=true` and broad extraction rules could expose local caches/preferences. | Disabled Android backup and excluded app root, file, database, SharedPreferences, and external domains. |
| High | Transport | Desktop OAuth callback and local HTTP listener | Loopback HTTP callback and desktop auth paths need state validation and no cleartext beyond loopback. | Added OAuth callback state matching and environment-only credentials; Android network policy denies cleartext and accepts system trust anchors only. |
| High | Notifications/privacy | `LoomiFirebaseMessagingService` | FCM payload/body logs and notification fields could expose message content. | Removed token/source logging and changed message/call notifications to generic content. |
| High | Authz | Firebase Realtime Database writes/listeners | Broad client-side reads/writes require backend rules and membership checks; the repository does not contain Firebase rules. | Added client-side UID/chat/input validation and documented Firebase Rules verification as a manual requirement. |
| High | Messaging | `MessageActivity.sendPayload`, desktop `ChatPane.sendMessage`, direct replies | Push-key writes lacked explicit idempotency metadata and duplicate UI retries could create duplicate nodes. | Added idempotency keys and acknowledged send/dedup helpers where applicable. |
| High | Concurrency | Firebase listener and LiveKit/Desktop audio scopes | Listener/scopes may survive logout or room switch and retry indefinitely. | Added listener cancellation/logout clearing and cancel-and-recreate service scopes; Android LiveKit scope is destroyed/recreated safely. |
| High | Retry/ordering | Desktop Firebase SSE listener and chat update handlers | Backoff existed but stale events, out-of-order ACK state, and listener cleanup needed guards. | Added bounded retry and out-of-order/common session helpers and tests. |
| Medium | Logging | Desktop network and Android auth/network classes | Stack traces and response/URL logging can leak request context or exception metadata. | Removed payload/body/token logging and reduced sensitive service logs; remaining exception logging must be reviewed before production. |
| Medium | KMP boundaries | Desktop package layout | Platform-neutral code is not currently separated from Compose/JVM/iOS dependencies. | Added shared safety helpers in `commonMain`; platform Firebase, LiveKit, OAuth, audio, encryption, and Android code remain platform-specific. |
| Medium | R8/ProGuard | `app/proguard-rules.pro` | Broad `keep` rules reduce shrinking and can preserve unnecessary reflection surfaces. | Retain R8 enabled and signing settings; broad rules remain pending dependency-specific shrinking verification. |
| Medium | Permissions/privacy | Android manifest | Broad permissions and contact/location/SOS features collect sensitive data. | Runtime permission flows remain; manifests should be audited in device QA and backend data retention reviewed. |
| Medium | Analytics/crash | Repository-wide logging and Firebase | Crash/exception and analytics collection boundaries were not defined in-repository. | No collection SDK changes were made; residual privacy/retention review is required. |
| Medium | SSRF/unfurling | Desktop and Android image/link handling | No server-side unfurling implementation was found in-repository, but media URLs may be fetched directly. | Residual risk: allowlist/size/MIME limits must be enforced by the backend or media loader. |

## Security and Build Changes

- Added an Android network security configuration denying cleartext traffic.
- Disabled Android backups and tightened backup/data-transfer exclusions.
- Removed hardcoded LiveKit signing credentials and moved desktop OAuth/LiveKit/Firebase configuration to environment variables.
- Removed plaintext FCM message payload notification handling and token/source logging.
- Documented the existing encryption implementation as legacy obfuscation instead of E2EE.
- Added idempotency fields and duplicate-send guards to Android and desktop message models.
- Added shared deduplication, retry, out-of-order, session, and input-validation helpers.
- Added deterministic `commonTest` tests.

## Residual Risks

1. The existing XOR obfuscation is not real E2EE. A reviewed key exchange, per-conversation ratchet or equivalent, rotation, replay protection, and multi-device key backup must be implemented by an authorized cryptography owner.
2. Firebase Realtime Database rules are not in this repository and could not be audited locally.
3. LiveKit call audio is unusable until a trusted backend endpoint issues short-lived room tokens; this is safer than shipping signing credentials.
4. Desktop OAuth requires environment variables and a key ceremony/secret rotation for the deployed desktop build.
5. FCM/APNs and notification payload boundaries require backend and platform verification.
6. R8 rules should be tested with a release build and dependency-specific shrink behavior.
7. Contact, location, SOS, and media data require retention, deletion, and abuse-rate-limit review.

## Manual Security Checks

- Perform penetration testing for chat membership, IDOR, delete/edit/reaction privileges, call signaling, and storage rules.
- Perform LiveKit and Firebase key ceremony, secret rotation, and token-expiry testing.
- Review Firebase Realtime Database Rules and Storage Rules for UID ownership, membership, and rate limits.
- Complete Android and desktop device QA for logout, room switch, reconnect, offline send, duplicate send, call teardown, and notification privacy.
- Verify no backup, device transfer, crash report, or analytics sink exposes tokens or message content.

## Edited and Added Files

- `AUDIT_REPORT.md`
- `settings.gradle.kts`
- `gradlew`
- `app/src/main/AndroidManifest.xml`
- `app/src/main/res/xml/backup_rules.xml`
- `app/src/main/res/xml/data_extraction_rules.xml`
- `app/src/main/res/xml/network_security_config.xml`
- `app/src/main/java/com/echo/loomi/EncryptionUtils.kt`
- `app/src/main/java/com/echo/loomi/LiveKitManager.kt`
- `app/src/main/java/com/echo/loomi/LoomiFirebaseMessagingService.kt`
- `app/src/main/java/com/echo/loomi/ChatMessage.kt`
- `app/src/main/java/com/echo/loomi/DirectReplyReceiver.kt`
- `app/src/main/java/com/echo/loomi/MessageActivity.kt`
- `desktop/build.gradle.kts`
- `desktop/src/commonMain/kotlin/com/echo/loomi/common/MessagingSafety.kt`
- `desktop/src/commonTest/kotlin/com/echo/loomi/common/MessagingSafetyTest.kt`
- `desktop/src/desktopMain/kotlin/com/echo/loomi/desktop/Main.kt`
- `desktop/src/desktopMain/kotlin/com/echo/loomi/desktop/network/DesktopAudioService.kt`
- `desktop/src/desktopMain/kotlin/com/echo/loomi/desktop/network/FirebaseClient.kt`
- `desktop/src/desktopMain/kotlin/com/echo/loomi/desktop/network/LiveKitClient.kt`
- `desktop/src/desktopMain/kotlin/com/echo/loomi/desktop/network/OAuthServer.kt`
- `desktop/src/desktopMain/kotlin/com/echo/loomi/desktop/ui/MainScreen.kt`
- `desktop/src/desktopMain/kotlin/com/echo/loomi/desktop/utils/DesktopEncryptionUtils.kt`

## Verification Commands

- `./gradlew :app:compileDebugKotlin :desktop:compileKotlinDesktop`
  - **FAIL**: wrapper was not executable in the cloned checkout (`Permission denied`).
- `bash ./gradlew :app:compileDebugKotlin :desktop:compileKotlinDesktop`
  - **FAIL**: Gradle attempted to auto-download JDK 21 through Foojay but the toolchain endpoint was unavailable.
- `apt-get update -qq && apt-get install -y -qq openjdk-21-jdk`
  - **PASS**: JDK 21 installed for local verification.
- `JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 bash ./gradlew :app:compileDebugKotlin :desktop:compileKotlinDesktop`
  - **FAIL**: Foojay settings plugin could not be resolved in the available network environment.
- After removing the now-unneeded Foojay settings plugin:
  `JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 bash ./gradlew :app:compileDebugKotlin :desktop:compileKotlinDesktop`
  - **FAIL**: Android Gradle Plugin `9.5.3` could not be resolved from configured repositories.
- `JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 bash ./gradlew :desktop:allTests`
  - **FAIL**: Android Gradle Plugin `9.5.3` resolution failed before source compilation/test execution.
- Repository secret-pattern scan:
  - **PASS** for removed OAuth, LiveKit, and private signing patterns outside `app/google-services.json`; the Firebase configuration in `google-services.json` remains public client configuration.

No Gradle compile or test result is claimed as passing because plugin/dependency resolution was unavailable in this environment.
