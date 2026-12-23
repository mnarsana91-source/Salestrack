# SalesTrack Android WebView App (GitHub Actions Builder)

A ready-to-build offline Android WebView wrapper for **SalesTrack Follow-up** (`com.salestrack.app`).
GitHub Actions builds the installable `.apk` automatically — **no Android Studio or PC needed** for updates!

## Folder Structure
- `app/src/main/assets/index.html` — The complete offline SalesTrack web app (replace this anytime to update the app).
- `app/src/main/java/com/salestrack/app/MainActivity.kt` — Native WebView shell with stable `localStorage` (`WebViewAssetLoader`), WhatsApp/Call links, native Save picker (CSV/JSON export), File picker (JSON import), and clipboard copy.
- `.github/workflows/build-apk.yml` — Automated GitHub Actions APK builder (runs Gradle `8.14.3` directly, so no `gradle-wrapper.jar` binary is required).

## Quick Setup on GitHub
1. Create a new **private** repository on GitHub (e.g. `salestrack-android`).
2. Extract this ZIP on your phone or PC.
3. Upload all files and folders into the repository root.
   - **Important for GitHub Web UI:** Browsers sometimes skip hidden folders starting with `.` (like `.github/`). After uploading, confirm `.github/workflows/build-apk.yml` appears in your repo. If it is missing, click **Add file → Create new file**, type `.github/workflows/build-apk.yml`, and paste its contents.
4. *(Recommended)* Add signing secrets so future updates install **over** the old APK without wiping your saved data:
   - Go to **Settings → Secrets and variables → Actions → New repository secret** and add:
     - `KEYSTORE_BASE64` (Base64 string of your `.jks` keystore)
     - `KEYSTORE_PASSWORD`
     - `KEY_ALIAS`
     - `KEY_PASSWORD`
   - Without these secrets, GitHub Actions builds a fallback **Debug APK** automatically so you can test immediately.
5. Open the **Actions** tab → **Build SalesTrack APK** → download the `.apk` directly from **Artifacts** (no unzip needed!) and install on your Android phone.

## Updating Later
- Replace `app/src/main/assets/index.html` with your updated HTML file (or your exported `sales_followup_tracker.html` renamed to `index.html`) and commit to `main`.
- GitHub Actions automatically rebuilds a new APK with an incremented `versionCode`.

## Tech Stack
- AGP `8.13.2` · Gradle `8.14.3` · Kotlin `2.2.21` · JDK `17`
- `compileSdk = 36` · `targetSdk = 36` · `minSdk = 24`
- AndroidX Core KTX `1.17.0`, AppCompat `1.7.1`, Material `1.13.0`, Activity KTX `1.10.1`, WebKit `1.14.0`

## Changelog (latest)
- Keyboard no longer covers form fields; forms resize to the visible area and scroll the focused field into view.
- Status/navigation bars, notch and app theme now match (light/dark follows the in-app toggle).
- Back button closes an open form first; confirm dialogs use native Android dialogs.
- Corrupted storage is kept as a copy instead of being overwritten; first launch starts empty (use Data > Load Sample Data for a demo).
- Dealers can be deleted (if no entries are linked); duplicate dealer names are blocked.
- Cancelling "Add New Dealer" returns to the form you were filling in.
- "Later" on the backup banner no longer fakes a backup date.
- Enter saves the form; names auto-capitalise; number fields show a numeric keypad.

## v3
- New **To-Do** tab: quick-add box, optional date/time, dealer link, notes, and reminders (at the time, 10 min, 1 hour or 1 day before).
- Reminders are native Android notifications (survive app close and phone restarts). Menu > Test reminder sends one in 10 seconds.
- Simpler UI: one-line summary instead of KPI cards, search with a collapsible Filter, floating + button, and a single menu (⋯) for copy, dark mode and data.
- To-dos due today or overdue also appear in the Today tab; backups include to-dos.

## Updates keep your data
The APK is signed with the fixed key in `app/signing/`, so each new build installs over the previous one without wiping data (keep this repo private).
