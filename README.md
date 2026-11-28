# DRAGON AI Studio — Android app

A phone app for the DRAGON AI Studio that runs on your computer. You get the full studio on your phone:

- chat
- pipeline
- approvals
- voice commands through the phone's microphone
- spoken replies in Hindi or English

The AI, speech recognition and your projects stay on your computer. The phone talks only to your computer, over your own Wi-Fi.

## Build the APK (about 5 minutes the first time)

1. Install **Android Studio** (free) from https://developer.android.com/studio.
2. Open the project: **File → Open**, then choose this `android` folder. Wait for "Gradle sync" to finish. The first time, it downloads the Android build tools, so it needs internet.
   - If Android Studio offers to upgrade the Android Gradle Plugin, you can accept.
3. Build it: **Build → Build App Bundle(s) / APK(s) → Build APK(s)**. When it finishes, click **locate**. The file is `app/build/outputs/apk/debug/app-debug.apk`.
   - From a terminal instead: `gradlew.bat assembleRelease` (Windows) or `./gradlew assembleRelease`. The result is `app/build/outputs/apk/release/app-release.apk`.
4. Install it on your phone. Copy the APK to the phone and open it, and allow **Install unknown apps** for your file manager when Android asks.
   - Or plug in the phone with USB debugging on and press ▶ Run in Android Studio.

**Or let GitHub build it (no installs):** put this `android` folder in a GitHub repository (as the top folder). `.github/workflows/build-apk.yml` builds the APK on every push; download it from the repository's **Actions** tab → the latest run → **Artifacts → DRAGON-AI-apk**.

The release build is signed with Android Studio's debug key, so it installs directly. For the Play Store, create your own key with **Build → Generate Signed Bundle / APK**.

## Use it

1. On the computer, start `DRAGON-AI-Studio.exe` and choose **2** ("this computer + the DRAGON phone app").
   - Without the .exe: `npm run lan`.
   - The window shows an address like `http://192.168.1.5:4310` and an 8-letter **pairing code**. The studio's top bar shows them too, on the 📱 button.
2. Windows asks whether Node.js may use the network: allow it on **Private networks**.
3. On the phone, open **DRAGON AI** and type the address and the pairing code. Phone and computer must be on the same Wi-Fi.
4. Hold the big 🎙 button and speak, for example *"Dragon, ek shopping website banao jisme login, payment system, product search aur dark mode ho."* Release it to send. Tick **Speak replies** to hear the answers.

The phone stays paired. To connect to a different computer, use **📱 Change laptop** in the top bar.

## How it works

| Part | What it does |
|---|---|
| `MainActivity` | The connect screen; the studio in a WebView; file attachments (gallery or files); downloads; keeping the screen on while the app is open |
| `NativeBridge` | `window.DragonNative` for the studio page: start and stop recording, live level, partial audio, speak or stop speaking (Android TextToSpeech, Hindi or Indian English), change computer |
| `WavRecorder` | 16 kHz mono 16-bit audio, the format whisper.cpp wants. It uses the `VOICE_RECOGNITION` source plus Android's noise suppressor and gain control when the phone has them. Audio is kept in memory only and capped at 60 s. |

Security:

- The studio is reachable from the Wi-Fi only in LAN mode (option 2), and only with the pairing code.
- After pairing, the code is kept in an HttpOnly cookie.
- Wrong codes are rate-limited: 10 per 10 minutes.

## Limits

- **Push-to-talk only on the phone.** Hands-free "Hey Dragon" works in the browser on the computer.
- **Preview tab.** Generated apps run on the computer, so open their preview there. The phone shows the code, pipeline, tests and reports.
- **Plain http.** The phone uses plain http on your home network. This is a local address, so there is no certificate. Use it on a trusted Wi-Fi, not on public networks.
