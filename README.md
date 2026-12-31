# Vani — 100% Offline Android Voice Assistant

Vani runs completely offline (notice `AndroidManifest.xml` does **not** even declare `android.permission.INTERNET`).

## Key Capabilities
1. **100% Offline Voice Recognition (Vosk):** Automatically bundled inside the APK by `.github/workflows/build.yml`.
2. **Phonetic & Fuzzy Contact/Group Matching:** Understands partial or accent-varied names (`"Raj"` -> `"Rajesh Sharma / Rajkumar"`), reads options aloud, and executes on `"pehla"`, `"haan"`, or `"kar do"`.
3. **WhatsApp Auto-Open, Type, Send & Close:** Uses `WhatsAppBotService` (AccessibilityService) to open a person or group chat, send your dictated message, and return to Home screen automatically.
4. **Offline SMS Groups:** Create local contact groups in the Groups tab to broadcast SMS with zero internet.
5. **Offline Reminders & Memory Vault:** Parses Hinglish/English times (`"10 minute baad"`, `"kal subah 8 baje"`), schedules exact `AlarmManager` alerts that speak aloud offline, and stores personal facts locally in SQLite.
6. **Device Controls:** Torch on/off, open installed apps by voice, volume controls, time/date, and battery status.

## Building via GitHub Actions
1. Push this folder to a GitHub repository.
2. Open the **Actions** tab and run **Build Vani Offline APK** (or push to `main`).
3. The workflow automatically downloads the offline Vosk Indian-English model (`vosk-model-small-en-in-0.4`, or choose `vosk-model-small-hi-0.22` via manual dispatch), embeds it in `app/src/main/assets/model-offline/`, and uploads both Debug and Release APKs as downloadable artifacts.
