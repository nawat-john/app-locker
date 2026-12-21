# App Locker

A tiny, private app locker for Android 5.0+ that you can read end to end.

* **No internet permission**, ads, analytics or third-party libraries. About 1,000 lines of plain Java; the APK is under 100 KB.
* Lock any app with its own **PIN** or **pattern**. No biometrics, on purpose: nobody can unlock it with your sleeping face or finger.
* A **master code** protects App Locker itself, and the setup offers to lock Settings with it.
* **Disguises:** home-screen shortcuts with any name and picture for any app, and built-in Calculator/Notes disguises for App Locker's own icon.
* **Uninstall resets everything:** locks, disguise shortcuts and the accessibility service all go away. Backups are off, so nothing comes back on reinstall.

## Install

1. Download `app-locker-v*.apk` from [Releases](../../releases) and open it (allow "install unknown apps" for your browser or file manager).
2. Open **App Locker** and create a master code (PIN or pattern). Saying yes to **Lock Settings** is recommended.
3. Tap the red banner and turn on **App Locker** under Accessibility.
   *Android 13+:* if the switch is greyed out, go to Settings → Apps → App Locker → ⋮ → **Allow restricted settings**, then try again.
4. Tap an app → **Lock with PIN** or **Lock with pattern**.

## Why the accessibility permission?

Android only tells an app which other app just opened through an accessibility service (or usage-stats polling, which costs more battery). App Locker asks for the smallest slice of it:

* only the "a window came to the front" event (`typeWindowStateChanged`)
* `canRetrieveWindowContent="false"`: it **cannot read anything on your screen**
* no network permission, so nothing can leave the phone

It is event-driven: no polling, timers, wake locks or foreground service. When you're not switching apps it does nothing at all.

## Behaviour

* After unlocking, an app stays open until you **leave it** (Home or another app) or the **screen turns off**.
* The notification shade, keyboard and permission dialogs don't count as leaving.
* Launchers and phone/call apps can't be locked, so you can't lock yourself out of the home screen or miss an emergency call.
* If the phone's own lock screen is showing (alarm, camera), App Locker waits until you unlock the phone, then covers the app.
* After 5 wrong guesses there's a cooldown: 30 s, doubling each time, up to 16 min.

## Limitations (Android rules, not bugs)

* **Another app's real icon can't be changed** without root. Disguises are home-screen shortcuts, and the original icon stays in the app drawer.
* A locked app may flash for a split second before the lock screen covers it.
* To stop someone uninstalling App Locker, lock **Settings** (and your launcher's uninstall option, if it has one).
* On Android 7.1 and older, whether disguise shortcuts disappear on uninstall depends on your launcher. If they stay, they just stop working.

## Forgot the master code?

Reboot into **Safe Mode** (hold the power-off button on most phones). Third-party accessibility services are off there, so you can uninstall App Locker, which removes every lock.

## Build

```sh
./gradlew test lint assembleRelease   # JDK 17, Android SDK 36
```

Release signing reads `keystore.properties` (gitignored): `storeFile`, `storePassword`, `keyAlias`, `keyPassword`. Without it, the release build is signed with the debug key.

See [docs/PLAN.md](docs/PLAN.md) for the design, the performance budget and the test plan.
