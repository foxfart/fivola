# Contributing to FIVOLA

Thank you for helping. FIVOLA is a small hobby project, so reviews can take a few days.

## Before you start

- **Bigger changes:** open an issue first and describe what you plan, so that nobody works in vain.
- **Small fixes, typos and translations:** send a pull request right away.
- **Security issues:** do not open a public issue; see [SECURITY.md](SECURITY.md).
- **Conduct:** please follow the [code of conduct](CODE_OF_CONDUCT.md).

## Pull requests

1. Fork the repository and create a branch from `main`.
2. Make your change. Keep one topic per pull request.
3. Run the full check; it must pass (Windows: `gradlew.bat`):

   ```sh
   ./gradlew assembleDebug test lint
   ```

4. Add a line to the "Unreleased" section of [CHANGELOG.md](CHANGELOG.md) if users will notice
   the change.
5. Open the pull request against `main` and fill in the checklist. If your change touches the
   volume keys, the services or the HEOS connection, say which phone, Android version and HEOS
   device you tested it with.

Pull requests are merged with "Squash and merge"; you stay the author of the commit.

## Rules for code and resources

- **Scope:** FIVOLA catches the volume keys only while Spotify Connect plays on a HEOS speaker or
  group. In every other situation the phone must behave as if FIVOLA were not installed.
- **Privacy:** no network access outside the local network, no analytics, no crash reporting, no
  advertising, no Google Play services. No data leaves the phone.
- **Accessibility service:** key events only; no window content.
- **Dependencies:** ask in an issue before adding one. Only free libraries that F-Droid accepts and
  that are compatible with GPL-3.0, only stable releases, versions only in
  `gradle/libs.versions.toml`. A new library is listed with its license text on the about screen.
- **Architecture:** `core` and `heos` are pure Kotlin without `android.*` imports. The volume key
  path is synchronous and never blocks.
- **License header:** every source file starts with `SPDX-License-Identifier: GPL-3.0-or-later` in
  the file's comment syntax.
- **Texts:** every visible text is a string resource: English in `res/values`, translations in
  `res/values-de`, `-fr`, `-es`, `-it` and `-nl`. A new or changed text belongs in all six files.
  Translate what you can; for the rest, say so in the pull request and allow edits by maintainers,
  and the missing translations will be added for you.
- **Comments** explain the code itself. Comments about the HEOS protocol may cite the public
  *HEOS CLI Protocol Specification* with section numbers; never commit the specification itself.
- **Tests:** logic in `core`, `heos`, `service` and the ViewModels comes with unit tests.
- **Lint** runs with warnings as errors. Fix warnings instead of suppressing them.

## No real data

Code, tests, previews, screenshots, issues and commit messages must not contain data from a real
home or account: no speaker, room or group names, IP or MAC addresses, player or group ids, serial
numbers, track titles, artists or Spotify ids. Use invented examples such as "Living room",
"Kitchen", `192.168.1.20`, "Song title" and "Artist".

`sh tools/check-personal-data.sh` finds the most common cases; the CI runs it as well.

## Translations

FIVOLA speaks English, German, French, Spanish, Italian and Dutch. The French, Spanish, Italian and
Dutch texts have not been reviewed by native speakers yet: corrections are very welcome.

A new language needs translations for all strings of all modules: lint fails on a missing
translation. Put them into `res/values-<language>` of each module. Terms that Android shows in its
own settings use the exact wording of Android in that language. The app name stays "FIVOLA".

## Commit messages

English, imperative mood ("Add …", "Fix …"), a short first line, details below it.

## License of contributions

Contributions are accepted under the project's license, GPL-3.0-or-later with the additional terms
described in the [README](README.md#license). You keep the copyright to your work; there is no
contributor license agreement. By submitting a contribution you confirm that you have the right to
license it this way.
