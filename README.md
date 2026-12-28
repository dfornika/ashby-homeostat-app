# Pocket homeostat

A small Android toy based on W. Ross Ashby's homeostat: four linked units that
keep themselves stable, and rewire themselves at random when a disturbance
pushes them out of bounds. You'll shake or tilt the phone to disturb them.

This is milestone 3: the four live dials now feel the phone.

- **Tap** the left or right half of a dial to flick its needle that way.
- **Tilt** the phone to push the needles steadily. Left or right pushes every
  needle that way; forward or back pushes the top pair one way and the bottom
  pair the other. The little spirit level shows the tilt the needles feel.
  "Set level here" makes the way you're holding the phone count as level.
- **Shake** the phone to kick every needle in a random direction.

When a needle stays outside the shaded safe zone for a moment, that unit's
uniselector clicks: the dial flashes, the phone buzzes, and the unit picks new
random input weights. The strip under the dials counts the clicks in the
current hunt and shows a Stable badge once every needle has stayed in its zone
for three seconds.

Hold a tilt and watch: the units keep rewiring until they find a wiring that
holds every needle in its zone despite the push. That is Ashby's
ultrastability, adapting to a lasting change rather than just a knock.

In a desktop browser there's no motion sensor, so a Shake button stands in.

- **Show wiring** (or swipe up on the dials in the app) draws the 12 weights
  over the dials: one curve per unit pushing another, ending in a dot at the
  pushed unit, thicker for stronger, warm for pushing the same way and cool
  for the opposite way. Curves into a unit that just rewired flash.
- **Settings** changes the damping, the safe-zone size and the shake strength
  while it runs, pauses it, and locks any unit's uniselector so its wiring
  can't change, as Ashby did in some of his experiments.

## The web page

The same homeostat also runs in a browser, set in an explanation of what it
is and what to watch for, styled like the
[Introduction to Cybernetics companion](https://dfornika.github.io/intro_to_cybernetics/)
with [Tufte CSS](https://edwardtufte.github.io/tufte-css/). It is published to
GitHub Pages from `main` at https://dfornika.github.io/ashby-homeostat-app/
(Settings → Pages → Source must be set to **GitHub Actions**).

Taps work everywhere. Tilt and shake work in browsers that share the motion
sensor: Chrome on Android does so without asking, and Safari on iOS asks
first, through a "Use motion sensor" button. A "Full screen" button above the
dials gives them the whole screen, through the browser's Fullscreen API, or as
an overlay on the page where there's no such API (Safari on iPhone). Esc or
"Exit full screen" leaves.

```sh
npm run site:dev     # live-reloading page at http://localhost:8081
npm run site         # release build into site/
npm run site:smoke   # check the release build in headless Chrome
```

## How the model works

`src/homeostat/engine.cljc` is pure data in, data out, and runs on the JVM and
in JavaScript. Each needle is a damped spring fed by the other units:

    a_i = gain * (sum_j w_ij x_j) - damping * v_i + d_i

`w` is a 4 x 4 weight matrix whose diagonal is a fixed pull of -1 back to
centre. A uniselector replaces its unit's row of `w` (except that -1) with
new random values in [-1, 1]. The random generator (mulberry32) is seeded and
kept in the state, so a seed always gives the same run on either platform.

`lock` switches a unit's uniselector off and on, and `set-param` changes
`:damping`, `:limit` or `:shake-kick` within the ranges in `adjustable`.

The constants are in `default-params`: gain 6, damping 1.6, safe zone at 1.0,
end stops at 1.5, dwell 0.4 s, stable after 3 s, tilt gain 6, shake kick 6.
With these, all of 100 random starts settled, half within about 5.5 s and the
slowest in about 18 s. A steady tilt `d` adds to `a_i`
(`tilt-disturbance`), and a shake adds a kick to each `v_i` (`shake`).

`src/homeostat/phone.cljs` turns the browser's `devicemotion` events into a
smoothed tilt (with a 3 degree dead zone, so a hand's wobble counts as level)
and shakes (over 14 m/s²), and buzzes with `@capacitor/haptics`.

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
npm test             # engine tests on the JVM and in Node
npm run sync         # release build of the page, copied into android/
npm run apk          # the above, then a debug APK in
                     # android/app/build/outputs/apk/debug/app-debug.apk
npx cap run android  # install on a phone over USB (USB debugging on)
npx cap open android # open the Android project in Android Studio
```

## Layout

- `src/homeostat/engine.cljc`: the homeostat model.
- `src/homeostat/phone.cljs`: motion sensor in, haptic buzz out.
- `src/homeostat/ui.cljs`: the frame loop hook and the UIx dials, shared by
  both front ends.
- `src/homeostat/app.cljs`: the phone app.
- `src/homeostat/site.cljs` and `site/`: the explainer page for GitHub Pages.
- `test/homeostat/engine_test.cljc`: engine tests, run on both platforms.
- `public/`: `index.html`, CSS, and the compiled `js/` (not committed).
- `capacitor.config.json`: app id `io.github.dfornika.homeostat`, web dir `public`.
- `android/`: the native project made by `npx cap add android`, committed.
- `.github/workflows/android.yml`: builds the APK on every push and pull
  request, and attaches it to releases.
- `.github/workflows/pages.yml`: builds and checks the web page on every push
  and pull request, and publishes it from `main`.
