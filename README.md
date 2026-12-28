<h1 align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/images/wordmark-dark.svg">
    <img src="docs/images/wordmark-light.svg" alt="FIVOLA" width="273" height="60">
  </picture>
</h1>
<p align="center"><strong>Fine volume adjustment for Spotify Connect on HEOS.</strong></p>

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/images/steps-dark.svg">
    <img src="docs/images/steps-light.svg" alt="Spotify changes HEOS volume in steps of about 6. FIVOLA uses steps of 1 to 10." width="620">
  </picture>
</p>

<p align="center">
  On HEOS, Spotify's volume keys jump about 6 steps at a time.<br>
  FIVOLA makes every press as small as you like.
</p>
<p align="center">
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-GPL--3.0--or--later-blue" alt="License: GPL-3.0-or-later"></a>
  <img src="https://img.shields.io/badge/Android-8.0%2B-3DDC84" alt="Android 8.0 or newer">
  <img src="https://img.shields.io/badge/status-in%20development-orange" alt="Status: in development">
</p>

## How it works

1. **Play Spotify on a HEOS speaker or group** via Spotify Connect, as you always do.
2. **Press your phone's volume keys,** with the screen on or off.
3. **FIVOLA sets the volume on the speaker** in your steps and, if you like, shows where you are.

**Never too loud:** set a maximum volume that FIVOLA does not go above. Speakers that need higher or
lower numbers for the same loudness, such as an AV receiver, can have their own maximum. A group rises
only until the first of its speakers reaches its maximum.

Everywhere else (other apps, Bluetooth, calls, Spotify on the phone itself) your volume keys work
as if FIVOLA were not installed.

<p align="center">
  <img src="docs/images/screenshot-start.png" alt="Start screen: live status, step size at hand" width="30%">
  <img src="docs/images/screenshot-hint.png" alt="On-screen hint: speaker and volume at a glance" width="30%">
  <img src="docs/images/screenshot-settings.png" alt="Settings: steps, maximum volume for all or single speakers, feedback" width="30%">
</p>
<p align="center">
  <sub><strong>Start screen</strong> with live status · <strong>On-screen hint</strong> with speaker and volume · <strong>Settings</strong> for steps, maximum volume and feedback</sub>
</p>

## Stays out of your way

FIVOLA talks only to HEOS devices in your local network. No account, no analytics, no crash
reporting, no advertising, no Google Play services. It is free software under GPL-3.0-or-later.

## Get FIVOLA

> **Status:** in development. The first release will be 1.0.0.

Until then, [build it yourself](#build-it-yourself): with the Android SDK installed it takes one
command. You need Android 8.0 or newer and a HEOS speaker, soundbar or AV receiver in the same
network. The app walks you through two permissions: **notification access**, so FIVOLA can see
what Spotify plays, and an **accessibility service**, so it can catch the volume keys. It explains
and checks each one.

---

## Known limitations

- **A speaker that loses power while Spotify plays on it.** HEOS keeps reporting such a speaker
  for up to about a minute and may even confirm volume commands for it, and Spotify keeps its
  Connect session for a while, too. Until Spotify drops the session, FIVOLA keeps controlling the
  speaker, so the volume keys have no effect. Afterwards they work as usual. When the speaker is
  back, start playback on it again in Spotify. See [docs/findings.md](docs/findings.md).
- **Two people playing the same track at the same time.** HEOS does not tell which Spotify account a
  speaker plays for, so FIVOLA recognises your speaker by the title and artist of the track. If you
  play a track on a device that is not part of HEOS, such as a computer, while someone else plays the
  same track on a HEOS speaker, your volume keys change the volume of that speaker. If the same track
  plays on two separate HEOS speakers, FIVOLA does nothing and the volume keys work as usual.
- **Only private IPv4 addresses.** For your safety, FIVOLA connects only to speakers with an address
  from 10.x.x.x, 172.16.x.x to 172.31.x.x, 192.168.x.x or 169.254.x.x. This applies to the automatic
  search and to an address you enter yourself. Practically every home network uses these ranges.
  FIVOLA does not work in networks that give speakers other addresses, such as public ones (some
  universities and companies) or 100.64.x.x to 100.127.x.x. Host names and IPv6 addresses cannot be
  entered.
- **Speakers in another subnet or VLAN.** The automatic search usually does not reach them. Enter the
  IP address of a speaker yourself; your router has to let the phone connect to the speakers on TCP
  port 1255.

## Build it yourself

Building FIVOLA needs no accounts, no signing keys and no extra tools besides the JDK and the
Android SDK.

### Requirements

- **JDK 17 or newer** (for example [Eclipse Temurin](https://adoptium.net/))
- **Android SDK** with platform **37.2** (`platforms;android-37.2`)
  - Easiest: install [Android Studio](https://developer.android.com/studio), open the project,
    and let it install what is missing.
  - Command line only: install the
    [command-line tools](https://developer.android.com/studio#command-line-tools-only), run
    `sdkmanager --licenses` and `sdkmanager "platforms;android-37.2" "platform-tools"`, and
    point `ANDROID_HOME` (or `sdk.dir` in a file `local.properties`) at the SDK. Gradle
    downloads the matching build tools on the first build.

### Build and install

Connect your phone with USB debugging switched on, then:

```sh
git clone https://github.com/foxfart/fivola.git
cd fivola
./gradlew installDebug        # Windows: gradlew.bat installDebug
```

That is the one command. It builds the app and installs it on the connected phone. The debug
build is signed with the Android SDK's own debug key, which Gradle creates for you.

Gradle has to know where the Android SDK is. A fresh clone does not tell it, so the first build
stops with "SDK location not found" unless `ANDROID_HOME` points at the SDK, or a file
`local.properties` in the project folder contains `sdk.dir=/path/to/Android/Sdk` (on Windows for
example `sdk.dir=C\:\\Users\\you\\AppData\\Local\\Android\\Sdk`). Android Studio writes that file
for you when it opens the project; `local.properties` is never committed.

Other useful commands:

| Command | What it does |
|---|---|
| `./gradlew assembleDebug` | Builds `app/build/outputs/apk/debug/app-debug.apk` without installing it |
| `./gradlew assembleRelease` | Builds an optimised release APK; unsigned unless you set up a key (see below) |
| `./gradlew test` | Runs all unit tests |
| `./gradlew lint` | Runs Android Lint |

The debug build has the app ID `io.github.foxfart.fivola.debug`, so it can live next to a
release build. To give your own release build a different ID as well, add
`-Pfivola.applicationIdSuffix=.selfbuilt` to the command.

### After installing: allow restricted settings

On Android 13 and newer, an app installed from a file or over USB may not use notification
access or an accessibility service at first (the switch is greyed out). Open
*Settings → Apps → FIVOLA → ⋮ → Allow restricted settings*, then try again. The app's setup
screens explain and check every permission.

### Developer mode

Developer mode helps with testing and bug reports. To switch it on, open *Settings → FIVOLA* (the
entry with the version number) and tap *Version* seven times. *Settings* then has a new entry
*Developer*, which shows:

- what FIVOLA currently does with the volume keys and why
- the Spotify session, the HEOS connection, and all speakers and groups with their volume
- a log of the latest volume key presses
- a console that sends raw HEOS commands to a speaker; they take effect on the real device

*Copy diagnostics* copies a plain-text report for a bug report. You can post it in public: speakers
and groups appear as "Speaker 1" or "Group 1", addresses only as a range such as 192.168.x.x, and
instead of track titles it says whether phone and speaker show the same title and artist. FIVOLA does
not send it anywhere. The *Developer* screen itself shows the real names, so check screenshots
before you share them. *Turn developer mode off* hides the entry again.

### Optional: sign your release build

Create a file `keystore.properties` in the project folder (it is ignored by Git):

```properties
storeFile=/path/to/your.keystore
storePassword=…
keyAlias=…
keyPassword=…
```

The same values can come from the environment variables `FIVOLA_STORE_FILE`,
`FIVOLA_STORE_PASSWORD`, `FIVOLA_KEY_ALIAS` and `FIVOLA_KEY_PASSWORD`. See
[keystore.properties.example](keystore.properties.example).

## Project structure

| Module | Content |
|---|---|
| `app` | Activity, navigation, dependency graph (`AppGraph`) |
| `designsystem` | Material 3 theme (Petrol with Dynamic Color), shared composables |
| `feature-onboarding` | Setup flow for the permissions |
| `feature-status` | Start screen |
| `feature-settings` | Settings |
| `service` | Accessibility service, notification listener, media session, `InterceptionEngine` |
| `core` | Spotify detection, target resolution, interception policy, volume logic (pure Kotlin) |
| `heos` | HEOS CLI client, discovery, live state (pure Kotlin) |
| `tools/heos-cli` | Desktop tool for experiments in the LAN (not part of the app) |

UI and services only talk to the engine; only the engine knows `core` and `heos`.

To try the HEOS client from a desktop machine in the same network:

```sh
./gradlew :tools:heos-cli:installDist
tools/heos-cli/build/install/heos-cli/bin/heos-cli discover
tools/heos-cli/build/install/heos-cli/bin/heos-cli state auto 60
tools/heos-cli/build/install/heos-cli/bin/heos-cli <device-ip>      # interactive
```

On Windows, run `gradlew.bat :tools:heos-cli:installDist` and use `heos-cli.bat` in the same folder.

Findings from tests with real devices are in [docs/findings.md](docs/findings.md).

## Languages

English is the default. FIVOLA is also available in German, French, Spanish, Italian and
Dutch. Translations live in `res/values-<language>` of each module; on Android 13 and newer
you can pick FIVOLA's language per app in the system settings.

The French, Spanish, Italian and Dutch translations have not been reviewed by native speakers
yet. If a text sounds odd or does not match the names in your phone's settings, please open
an issue.

## Protocol reference

FIVOLA implements the publicly documented *HEOS CLI Protocol Specification* published by
Denon/Marantz (Sound United). The specification itself is copyrighted and not part of this
repository.

## Trademarks

Spotify, HEOS, Denon and Marantz are trademarks of their respective owners. This project is not
affiliated with, endorsed or sponsored by them.

## License

Copyright (C) 2026 foxfart

FIVOLA is free software: you can redistribute it and/or modify it under the terms of the
[GNU General Public License](LICENSE) as published by the Free Software Foundation, either version 3
of the License, or (at your option) any later version. It comes without any warranty.

This covers the code, the documentation, the icon and the wordmark. Third-party material keeps its
own license: the Gradle wrapper and the Material Icons (Apache License 2.0), and the two icons of the
on-screen hint from Lucide (ISC License) and Feather (MIT License). The app lists its libraries and
icons with their license texts under *About FIVOLA*.

### Modified versions

Two additional terms apply under section 7 of the GPL:

- Modified versions must be marked in a reasonable way as different from the original FIVOLA
  (section 7c).
- The license grants no rights under trademark law to the name "FIVOLA" or its logo (section 7e).

If you publish a modified version, please give it its own name and icon, so that nobody mistakes it
for the original.

### Contributions

Contributions are welcome under the same license as the project (GPL-3.0-or-later, including the
additional terms above). You keep the copyright to your work; there is no contributor license
agreement. By submitting a contribution you confirm that you have the right to license it this way.
See [CONTRIBUTING.md](CONTRIBUTING.md) for how to contribute and [SECURITY.md](SECURITY.md) for
reporting security issues.
