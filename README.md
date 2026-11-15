# Yaad — Android app

Your notes, passwords, ideas, reminders and "where I kept it" spots — locked with PIN, pattern or fingerprint.

## Get the APK
Every push to GitHub builds the app automatically (Actions tab → latest run → `yaad-apk`, or the Releases page).

## Build it yourself (Android Studio)
1. Install Android Studio (free).
2. File → Open → pick this folder. Let it sync.
3. Build → Build App Bundle(s) / APK(s) → Build APK(s).
4. The APK appears in `app/build/outputs/apk/`.

## Editing the app's screens
The UI lives in `web/index.html` (same file as the web version). After editing it, run
`python3 tools/build_web.py` to copy it into the app.

## Notes
- Signing key: `app/yaad-release.jks` (password `yaadnotes2026`). Keep it — updates must be signed with the same key or Android will refuse to install them over the old version.
- Data is stored privately on the phone. Use Menu → Backup regularly.
