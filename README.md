# Pocket homeostat

A small Android toy based on W. Ross Ashby's homeostat: four linked units that
keep themselves stable, and rewire themselves at random when a disturbance
pushes them out of bounds. You'll shake or tilt the phone to disturb them.

This is milestone 1 ("Hello APK"): a placeholder page that proves the build
pipeline. The homeostat engine comes next.

Stack: ClojureScript with [shadow-cljs](https://github.com/thheller/shadow-cljs)
and [UIx](https://github.com/pitch-io/uix) (React), wrapped as an Android app by
[Capacitor](https://capacitorjs.com/) 9. GitHub Actions builds a debug APK that
you install on your own phone. There is no Play Store build.

## Install on your phone

1. Open the repository on your phone and go to **Releases**. Each tag that
   starts with `v` (for example `v0.1.0`) gets a release with the APK attached.
   Every other build keeps the APK as an artifact on its Actions run (a zip,
   and you need to be signed in to GitHub to download it).
2. Download `pocket-homeostat-<version>.apk`.
3. Open it. The first time, Android asks you to allow your browser to install
   unknown apps; allow it, then go back and install.

To make a release from the phone: **Releases → Draft a new release**, type a new
tag such as `v0.1.1`, and publish. The workflow builds the APK and attaches it
to that release a few minutes later.

### Installing over an earlier build

Android only installs an update over an app signed with the same key. CI signs
with the debug key stored in the repository secret `DEBUG_KEYSTORE_BASE64`.
Until that secret exists, each build gets a throwaway key, and you have to
uninstall the old app before installing a new one.

To set it up once, from a computer with a JDK and the GitHub CLI:

```sh
./scripts/make-debug-keystore.sh
```

It creates `debug.keystore` (gitignored, keep a copy) and stores it as the
secret. The version code is the Actions run number, so each build is newer
than the last.

## Build on a computer

Needs Node 24+, a JDK (21 works) and, for the APK, the Android SDK (Android
Studio 2026.1.4 or newer sets it up).

```sh
npm install
npm run dev          # live-reloading page at http://localhost:8080
npm run sync         # release build of the page, copied into android/
npm run apk          # the above, then a debug APK in
                     # android/app/build/outputs/apk/debug/app-debug.apk
npx cap run android  # install on a phone over USB (USB debugging on)
npx cap open android # open the Android project in Android Studio
```

## Layout

- `src/homeostat/app.cljs`: the UIx page.
- `public/`: `index.html`, CSS, and the compiled `js/` (not committed).
- `capacitor.config.json`: app id `io.github.dfornika.homeostat`, web dir `public`.
- `android/`: the native project made by `npx cap add android`, committed.
- `.github/workflows/android.yml`: builds the APK on every push and pull
  request, and attaches it to releases.
