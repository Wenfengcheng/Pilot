# Copilot instructions

## Building (Android app in `src/`)

- Run Gradle from `src/` with the wrapper (`.\gradlew.bat` on Windows, `./gradlew` elsewhere). Set `ANDROID_HOME` or `src/local.properties` (`sdk.dir=...`) first.
- Never pass `--no-daemon`: it starts and discards a fresh build JVM (`-Xmx4096m`) every time. Reuse the warm Gradle and Kotlin daemons.
- A normal build is compile-only: `gradlew assembleDebug -q`. Do not run unit tests or lint for it.
- Run tests (`testDebugUnitTest`, prefer `--tests <class>` for the area you changed) and `lintDebug` only for a release build (`assembleRelease`) or when explicitly asked.

## Repository hygiene

- Diagnostic logs sent from the phone land in `pilot-diagnostics/`; they contain user data and must never be committed.
