# Changelog

All notable changes are listed here. Versions follow [Semantic Versioning](https://semver.org/).

## Unreleased

- Project setup: Gradle modules `app`, `designsystem`, `feature-onboarding`, `feature-status`,
  `feature-settings`, `service`, `core`, `heos`
- Material 3 theme in Petrol with Dynamic Color, splash screen, edge-to-edge
- English as default language, German translation, per-app language on Android 13+
- French, Spanish, Italian and Dutch translations
- Build without keys: debug build via `./gradlew installDebug`, optional release signing
- CI: build, unit tests and lint on every push and pull request
- HEOS CLI client, SSDP discovery, live state and a fake HEOS
  server for tests (`heos`); Spotify detection, target resolution, interception policy and
  volume controller (`core`); the `heos-cli` desktop developer tool (`tools/heos-cli`)
- Interception engine: while Spotify Connect plays on a HEOS speaker or group, the volume keys
  set the speaker volume in fine steps; in every other situation they work as usual
- Volume keys with the screen off through FIVOLA's own remote-volume media session (on by default)
- Optional on-screen hint with speaker and volume, and optional vibration per step
- HEOS connection only on Wi-Fi or Ethernet, while Spotify Connect plays or the app is open,
  plus two minutes
- Settings stored on the phone: main switch, step size, maximum volume, repeat rate, manual HEOS
  address, on-screen hint, vibration and screen-off mode
- Start screen with a live status card (active with volume slider, ready, or a problem with one
  clear action), the main switch and quick step choices
- Setup flow that explains each permission, skips what is already granted, helps with greyed-out
  switches, finds the speakers and lets you try it out
- Settings for volume, feedback, screen off, HEOS connection, repeat rate, language and
  permissions; about screen with license, source code, privacy and third-party licenses
- Developer mode (tap the version seven times) with engine details, key log, HEOS console and
  copyable diagnostics
- Redesigned on-screen hint with volume bar, "Mute" at 0 and "Maximum" at the limit; a distinct
  vibration when the maximum stops a step; "Speaker not reachable" when the speaker does not answer,
  after which the keys work as usual until it is back
- Quick Settings tile to switch fine volume steps on and off
- Optional one-time notification when the volume key service stops or a permission is taken away
- A speaker that lost power is noticed at the first key press: every volume change must be confirmed
  by HEOS, and the speaker itself is checked after a pause. Until it answers again, the keys work as
  usual; there is no fixed waiting time any more
- Faster back to fine steps when Wi-Fi returns: FIVOLA first tries the HEOS device it used last
  time instead of searching, and searches again within seconds when the first search finds nothing
- Setup explains that Android calls the local network permission "Nearby devices", closing its
  dialog without a choice is no longer shown as a refusal, and the "FIVOLA never" lists use a neutral
  icon; the volume slider on the start card is easier to see; the license reads "GPL-3.0-or-later"
  everywhere
- Debug builds write a developer log to logcat (tag `FIVOLA`); release builds log nothing
- No more second Android volume dialog after a force stop: FIVOLA's own media session for the
  screen-off mode exists only while the volume key service runs and no permission is missing
- Setup: back always goes to the page before, also when its permission is granted already; that
  page then says so and offers "Continue"
- When a permission goes missing after setup was completed, e.g. the volume key service after a
  force stop, FIVOLA opens setup with the missing pages only and then the start screen, instead of
  starting over with the welcome page
- Setup says at once when the phone has no Wi-Fi and opens the Wi-Fi settings; the search for
  speakers shows "Nothing found" after ten seconds instead of running on without a hint
- A faulty or malicious device that poses as a HEOS speaker can no longer make FIVOLA run out of
  memory: the length of its answers, the number of waiting events, names and titles are limited, and
  reported volumes stay between 0 and 100
- FIVOLA connects only to private IPv4 addresses (10.x, 172.16 to 172.31, 192.168.x, 169.254.x):
  other addresses that a device reports, the search finds or someone enters are not used
- FIVOLA no longer looks at media sessions of apps other than Spotify, and the privacy texts say that
  Spotify's title and artist are compared with what HEOS reports, on the phone only
- On Android 12 and newer, Android is told not to deliver any notifications to FIVOLA; notification
  access serves only to see Spotify's media session
- No request to Google Play services for an emoji font any more; emoji come from the phone's own font
- A damaged settings file no longer stops FIVOLA from starting; it starts with the default settings
- A HEOS device that accepts connections but closes them at once is no longer tried every second:
  FIVOLA waits longer each time and uses another speaker if the search finds one
- Spotify is recognised again right after notification access was switched off and on; before, FIVOLA had
  to be stopped and started first
- App theme setting: light, dark or the same as the device (default)
- The message "Developer mode is on" after tapping the version seven times now stays long enough to read;
  before, it disappeared at once
- New wordmark on the start screen and on the welcome page of the setup, and a matching app icon:
  rising volume bars form the left side of the "A". The splash screen shows the same shape in colours
  that are visible in light and dark
- The start screen shows the volume out of the maximum volume from the settings, e.g. 10 / 30, instead of
  always out of 100
- While Spotify Connect is paused, the start screen says so instead of claiming that Spotify plays on a
  device that is not part of HEOS
- Several people can use Spotify Connect on different HEOS speakers at the same time: FIVOLA controls a
  speaker only if its track matches the one on the phone. Before, a speaker on which someone else played
  Spotify could be controlled while the own Spotify played on a computer, was paused or changed tracks
- When a speaker is louder than the maximum volume, "volume down" and the slider on the start screen
  bring it straight to the maximum
- "Copy diagnostics" no longer contains speaker names, ids or addresses, so the report can be posted in
  public; it now says whether title and artist on the phone match each speaker
- Clearer on-screen hint: wider, with a speaker icon in Petrol, an easily visible bar, and "Maximum"
  and "Speaker not reachable" marked in the warning colour
- New setting for the colours of the on-screen hint: contrast (the opposite of the device, default), same
  as the device, light or dark
- Without Dynamic Color, cards and switched-off switches are tinted in Petrol; before, they had the purple
  tint of Material's default colours
- The about screen names the copyright holder, lists all libraries and icons in the app and opens the
  full text of every license; the README explains the terms for modified versions and contributions
- A reconnect that is asked for right when the HEOS connection drops, e.g. because the screen turns on,
  is no longer lost; before, FIVOLA could wait for the regular retry instead
- The volume no longer keeps rising or falling by itself when the screen turns off while a volume key is
  held: Android does not report the release then, so FIVOLA went on up to the maximum volume and kept
  vibrating. Holding a key also ends at the maximum and at 0, with a single vibration at the maximum
- Speakers can have their own maximum volume, higher or lower than the common one, e.g. for an AV receiver
  that needs higher numbers for the same loudness. A group rises only until the first of its speakers
  reaches its own maximum
