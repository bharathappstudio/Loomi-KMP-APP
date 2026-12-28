# Loomi — Real-time Messaging. Reinvented.

[![Android](https://img.shields.io/badge/Platform-Android-3DDC84?style=for-the-badge&logo=android&logoColor=white)](https://android.com)
[![Desktop](https://img.shields.io/badge/Platform-Desktop-0078D4?style=for-the-badge&logo=windows&logoColor=white)](https://microsoft.com)
[![macOS](https://img.shields.io/badge/Platform-macOS-000000?style=for-the-badge&logo=apple&logoColor=white)](https://apple.com)
[![iOS](https://img.shields.io/badge/Platform-iOS-007AFF?style=for-the-badge&logo=ios&logoColor=white)](https://apple.com)
<br/>
[![Kotlin](https://img.shields.io/badge/Kotlin-2.2.10-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white)](https://kotlinlang.org)
[![Compose Multiplatform](https://img.shields.io/badge/Compose_Multiplatform-1.7.3-4285F4?style=for-the-badge&logo=jetpackcompose&logoColor=white)](https://www.jetbrains.com/lp/compose-multiplatform/)
[![Firebase](https://img.shields.io/badge/Firebase-34.13.0-FFCA28?style=for-the-badge&logo=firebase&logoColor=black)](https://firebase.google.com)
[![WebRTC](https://img.shields.io/badge/WebRTC-Audio_Calls-FF6B6B?style=for-the-badge&logo=webrtc&logoColor=white)](https://webrtc.org)

<br/>

> **Loomi** is a cross-platform messaging ecosystem built with **Compose Multiplatform** and **Kotlin Multiplatform (KMP)**. It provides a Snapchat-inspired experience across Android, Windows, macOS, Linux, and iOS, with real-time chat and shared UI components.

<br/>

## 🌟 Key Features

- 📱 **Multi-Platform Sync**: Truly native apps for Android and Desktop (JVM), with iOS support via KMP.
- 💬 **Real-time Messaging**: Instant message delivery powered by Firebase Realtime Database.
- 📞 **HD Audio Calls**: Low-latency peer-to-peer audio calls using WebRTC.
- 🔐 **Security status**: Chat is not end-to-end encrypted; see [Security status](#security-status) before using it for sensitive content.
- 🎨 **Shared UI Components**: 95% of the UI code is shared across all platforms using Compose Multiplatform.
- 🖼️ **Dynamic Themes**: Beautiful dark/light modes with smooth gradient transitions.
- 📦 **Native Installers**: Ready-to-use `.msi` (Windows), `.dmg` (macOS), and `.deb` (Linux) packages.

---

## 🛠️ Multi-Platform Tech Stack

| Layer | Technology | Support |
|-------|-----------|---------|
| 🎨 **UI Framework** | Compose Multiplatform | Android, Desktop, iOS |
| 🧠 **Language** | Kotlin Multiplatform | Shared Business Logic |
| 🔥 **Backend / Auth** | Firebase Auth + Realtime DB | Android & Desktop (via REST/SDK) |
| 📞 **Audio Calling** | Stream WebRTC Android / Native | Android (Full Support) |
| 📁 **File Storage** | Firebase Storage | Multimedia sharing |
| 🖼️ **Image Loading** | Coil / Compose Resources | Cross-platform image handling |
| 🔑 **Authentication** | Google Sign-In | Android & Desktop (OAuth2) |

---

## 🏗️ Project Structure

```
Loomi/
├── app/                 ← Android-specific module (Native components)
├── desktop/             ← Multiplatform module (Desktop & iOS)
│   ├── src/
│   │   ├── commonMain/  ← **SHARED UI & LOGIC** (Login, Chat, Theme)
│   │   ├── desktopMain/ ← Desktop JVM-specific code (OkHttp, Gson)
│   │   ├── iosMain/     ← iOS native entry point (UIKit integration)
│   │   └── androidMain/ ← Android multiplatform targets
├── gradle/              ← Version catalogs and configuration
└── build.gradle.kts     ← Top-level build script
```

---

## 🚀 Build & Run Commands

### 📱 Android
```bash
./gradlew :app:installDebug         # Install on connected device
```

### 💻 Desktop (Windows, macOS, Linux)
```bash
./gradlew :desktop:run              # Run the desktop app
./gradlew :desktop:run -t           # Run with live-reload (continuous)
```

Desktop Google sign-in reads the public OAuth client ID and Firebase API key from
`app/google-services.json`. A custom `LOOMI_GOOGLE_CLIENT_ID` can override the
default; register `http://127.0.0.1:5000/callback` as an authorized redirect URI
for that OAuth client. `LOOMI_GOOGLE_CLIENT_SECRET` is optional; the desktop flow
uses PKCE and does not bundle a client secret.

### Supabase profile sync

Supabase stores only each signed-in user's Firebase UID, name, email, profile
photo, and FCM registration ID in `public.user_profiles`. The migration is in
`supabase/migrations/`. Before syncing, enable Firebase as a third-party
authentication provider for the `echo-loomi-app` Firebase project in Supabase;
the table's row-level security policies bind each record to the Firebase UID.

The app is configured with the project's **publishable** key by default; it is
intended for client-side use and is not a database password or service-role key.
You can override it with `LOOMI_SUPABASE_PUBLISHABLE_KEY` or the
`supabasePublishableKey` Gradle property. From the repository root, link the
Supabase CLI and apply the migration with:

```bash
supabase link --project-ref caxrggxymptrpujvtszr
supabase db push
```

The CLI may prompt for the database password interactively; do not put it in
source files or commit it. The Supabase management connection was unavailable
from this development session, so the migration must be applied from an
authorized Supabase CLI session.

### 📦 Generate Installers
```bash
./gradlew :desktop:packageMsi       # Windows (.msi)
./gradlew :desktop:packageExe       # Windows (.exe)
./gradlew :desktop:packageDmg       # macOS (.dmg)
./gradlew :desktop:packageDeb       # Linux (.deb)
./gradlew :desktop:createDistributable # Portable folder
```

### 🌐 Web browser preview

The responsive browser app lives in `web/`. It uses Firebase Google sign-in and reads/writes the same Realtime Database users and chat records as Android and Desktop. The static deployment uses the public Firebase client settings in `app/google-services.json`; it does not include server credentials.

```bash
python3 -m http.server 8000
```

Open `http://localhost:8000/web/` after starting the local server. Before Google sign-in works, enable Google under **Firebase Console → Authentication → Sign-in method** and add `localhost` and `bharathappstudio.github.io` under **Authorized domains**. Realtime Database rules must permit the signed-in user to read contacts/chats and update their own profile.

Pushing changes to `web/` on the default branch deploys the static site to GitHub Pages through `.github/workflows/web-deploy.yml`. GitHub Pages must use the **GitHub Actions** source under **Settings → Pages**. Google login, live text/photo messages, and online presence use the existing Loomi Firebase account; LiveKit audio calls are not implemented in the browser app.

### 🐧 Arch Linux / Archcraft Setup
To build and install on Arch-based systems:
```bash
# 1. Install build dependencies
sudo pacman -S dpkg fakeroot

# 2. Build the .deb package
./gradlew :desktop:packageDeb

# 2. Create a Distributable Folder (Portable)
./gradlew :desktop:createDistributable

# 3. Convert to Arch package using debtap
debtap desktop/build/compose/binaries/main/deb/loomi_1.7.0_amd64.deb

# 4. Install the package
sudo pacman -U loomi-1.7.0-1-x86_64.pkg.tar.zst
```

### 🍎 iOS (Requires Mac + Xcode)
```bash
./gradlew :desktop:embedAndSignAppleFrameworkForXcode
```

---

## Security status

The current chat implementation is **not end-to-end encrypted**. Its fixed-key XOR/Base64 text transformation is obfuscation, not encryption, and media is not end-to-end encrypted. Do not rely on it to protect sensitive content.

LiveKit signing credentials and token minting currently reside in client code. A trusted token service with a defined, authenticated room-membership policy is required before calls can be considered safe. Do not treat calls as securely authorized.

These are known limitations, not security guarantees. A reviewed, maintained E2EE protocol with support for Android, JVM Desktop, and iOS, plus the required service-side authorization contract, must be selected and integrated before either feature can be described as secure.

---

## 🏗️ Getting Started

### Prerequisites
- **Android Studio Ladybug** or **IntelliJ IDEA 2024+**
- **JDK 17+** (Required for Gradle 9.x)
- **CocoaPods** (For iOS dependency management)

### Setup
1. Clone the repo: `git clone https://github.com/bharathappstudio/Loomi.git`
2. Perform a **Gradle Sync**.
3. Create your Firebase project and add `google-services.json` to the `app/` folder.
4. Update `local.properties` with your keystore details.

---

## 📄 License

```
MIT License — Copyright (c) 2025 Bharath App Studio
```

---

<div align="center">

### Built with ❤️ by [Bharath App Studio](https://bharathappstudio.github.io)

[![Kotlin](https://img.shields.io/badge/Kotlin-7F52FF?style=flat-square&logo=kotlin&logoColor=white)](https://kotlinlang.org)
[![Compose](https://img.shields.io/badge/Compose_Multiplatform-4285F4?style=flat-square&logo=jetpackcompose&logoColor=white)](https://www.jetbrains.com/lp/compose-multiplatform/)
[![Firebase](https://img.shields.io/badge/Firebase-FFCA28?style=flat-square&logo=firebase&logoColor=black)](https://firebase.google.com)

</div>
