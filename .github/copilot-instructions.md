# Copilot instructions

## Building (Android app in `src/`)

- Run Gradle from `src/` with the wrapper (`.\gradlew.bat` on Windows, `./gradlew` elsewhere). Set `ANDROID_HOME` or `src/local.properties` (`sdk.dir=...`) first.
- Never pass `--no-daemon`: it starts and discards a fresh build JVM (`-Xmx4096m`) every time. Reuse the warm Gradle and Kotlin daemons.
- A normal build is compile-only: `gradlew assembleDebug -q` (or `assembleLite -q`, see below). Do not run unit tests or lint for it.
- **Do not run unit tests unless the user asks for them or it is a release build.** This holds for bug fixes, new features and changes that add or edit tests too: write or update the tests, but do not run `testDebugUnitTest` (or any other test task) for them. Never append test tasks to a build or install command (e.g. no `assembleLite testDebugUnitTest`).
- Run tests (`testDebugUnitTest`, prefer `--tests <class>` for the area you changed) and `lintDebug` only for a release build (`assembleRelease`) or when explicitly asked.
- For installing on the phone over the remote adb tunnel use `gradlew assembleLite -q` (debuggable, debug-signed, R8-shrunk, about 8 MB instead of about 35 MB) and install `app/build/outputs/apk/lite/app-lite.apk`.

## Releases

- **Never publish a release on your own initiative.** Do not bump `versionCode` / `versionName`, create, move or delete tags, or create, edit or delete GitHub Releases (`gh release ...`) unless the user explicitly asks for that release in the current request. Suggesting one is fine; doing it is not.
- Day-to-day work ends with build, install on the phone, commit and push to `main`; changes accumulate there until the user asks for a release.

## Repository hygiene

- Diagnostic logs sent from the phone land in `pilot-diagnostics/`; they contain user data and must never be committed.
