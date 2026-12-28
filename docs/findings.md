# Findings

Results from testing against real HEOS devices and phones. Every HEOS protocol detail used in
the code is checked against the official *HEOS CLI Protocol Specification* (Denon/Marantz,
Sound United). The PDF is copyrighted and is never committed: keep it locally under `docs/`
(all PDFs are excluded by `.gitignore`).

Local copy of the specification: `docs/HEOS_CLI_Protocol_Specification.pdf`.

- Specification version used: **1.24** (HEOS software 3.88.190, dated 16/07/2025),
  from `https://rn.dmglobal.com/usmodel/HEOS_CLI_ProtocolSpecification-Version-1.24.pdf`.
  The older link `rn.dmglobal.com/euheos/...` returns 404.

This page describes behaviour only. Names, addresses, ids and tracks from the systems used for
testing are left out on purpose; values in examples are invented.

## Test environment

- HEOS: Denon AVR-S970H, Denon Home 150 and Denon Home 250, single, grouped and as a stereo pair,
  firmware 3.139.175
- Phone: Pixel 8a with Android 17 (SDK 37)
- Second phone for the two-phone scenarios 18–20 of the device test protocol: Pixel 10a with
  Android 17 (SDK 37)

## Discovery

- The spec's search target `urn:schemas-denon-com:device:ACT-Denon:1` works: exactly the HEOS
  devices answer it, including the hidden half of a stereo pair (see below).
- Any device can be used as the CLI endpoint; they all report the same system. A volume change sent
  through one device appeared at once on a connection to another one.
- SSDP discovery also works from the Android emulator (the responses are unicast).
- The spec also documents an encrypted TLS port 1265 (self-signed certificate); not used for now.

## Protocol observations vs. specification

- **`pid` is a JSON number, not a string**, and can be **negative** (e.g. `-1000000002`). The spec
  examples show quoted strings. Parse ids leniently (number or string) and keep them as 32-bit
  signed integers or strings, never as unsigned.
- `get_players` returns an extra `ip` field per player that the spec does not list. Useful for
  connecting to a specific device. `gid` only appears when the player is grouped (as per spec).
- `qid`, `sid` in `get_now_playing_media` are JSON numbers too.
- `get_volume` answers with the level in the `message` field (`pid=…&level=18`), no payload.
- Volume level range 0–100 for players and groups. `volume_up`/`volume_down` take `step` 1–10,
  default 5.
- With nothing registered, the device sends no events (`register_for_change_events` defaults to off).
- Envelope `{"heos":{"command","result","message"},"payload"}` and `message` as
  `key=value&key2=value2` confirmed.
- **The first connection to a device can return incomplete data.** Once, a device that had not been
  used before reported volume 0 for another player and a now-playing payload without `sid`. A new
  connection a minute later returned correct data. This matches the "dormant CLI module" note in spec
  2.1.1. Countermeasure: the repository reads all details a second time 5 s after each (re)connect.

### Source IDs seen

| sid | Meaning (spec section 1.1) | `type` |
|---|---|---|
| 3 | TuneIn | `station` |
| 4 | Spotify, also for Spotify Connect ("browse through CLI: no") | `station` |
| 10 | Tidal / Tidal Connect | `song` |
| 1024 | Local USB / DLNA | |

## Spotify Connect on HEOS

### Identifying Spotify Connect

- `sid` is 4, `type` is `"station"`, and `station` repeats the track title (`song == station`).
- `mid` is usually `spotify:track:<id>` while playing. Right after Connect starts it is `"1"` (with
  empty `album`), and it can stay `"1"` during playback, together with a full title, artist and album.
- While Spotify Connect is paused, HEOS reports `stop`, not `pause`, for the speaker. `sid` stays 4 and
  the metadata stays. After Spotify stops, a player can fall back to the media it played before.
- So neither `sid` nor `mid` alone tells who plays or whether anything plays. HEOS does not report the
  Spotify account either.

### Groups

- `gid` **is the leader's `pid`** (as per spec). Confirmed in `get_players` and `get_groups`.
- **Undocumented:** `get_now_playing_media` contains a `gid` field when the player is grouped.
- All group members report the same now-playing media. Play state can differ for a moment
  (the leader reports `play` before the members).
- `event/groups_changed` carries no details: re-read `get_players` / `get_groups`.
- Spotify plays to the group as a whole; when started on a group, `now_playing_changed` arrives for
  every member.

### Stereo pairs

- **The hidden partner of a stereo pair has its own `pid`** and sends events and answers
  `get_now_playing_media`, but it is **not listed** in `get_players` and has no `gid` in its
  now-playing data. Pids that are not in `get_players` must be ignored.
- Speakers without power at start do not appear in `get_players`. Expect `players_changed` when they
  come and go.

### Volume behaviour

- Spotify's hardware-key steps on a single speaker are about **6–7 per key press**, sometimes 13 (two
  presses merged).
- In a group, Spotify changes the member volumes and the device sends both
  `player_volume_changed` for the members and `group_volume_changed` for the `gid`.
- **Volume commands are confirmed by an event.** With change events registered, `player/set_volume`
  is answered with `success` and, within the same millisecond, `event/player_volume_changed` for
  that pid, sent to the connection that issued the command as well; also when the level did not change.
- **Group volume, measured on one group only:** an AVR-S970H and a Denon Home 250 as the leader, firmware
  as above. The spec gives nothing but the range 0–100, so other models, firmware versions or larger
  groups may differ. With the AVR as the leader, all levels fitted these rules too, but the members were
  only 2 apart, too close to tell proportions from differences. FIVOLA therefore uses these rules only while
  the group has the level of its loudest member; otherwise the lowest maximum of all members applies.
  "Copy diagnostics" says for each group whether that is the case. The next points are from this group.
- **The volume of a group is the level of its loudest member.** Setting one member's volume changes the
  group level only if the loudest level changes.
- **`group/set_volume` keeps proportions, not differences**, and rounds to whole levels:
  - Down: each member keeps its share of the group level. 20/15 set to 19, 16 and 10 gives 19/14, 16/12
    and 10/8. At 0 all members are at 0 and rise together from there.
  - Up: each member keeps its share of the way to 100, so quieter members rise a little more. 8/1 set to
    20 gives 20/14, 10/1 set to 20 gives 20/12. In steps of 1, all members rise by 1.
  - So turning a group down and up again brings its members closer together: 15/10 set to 5 and back to
    15 gives 15/13.
- `group/set_volume` sends `group_volume_changed` and then `player_volume_changed` for every member whose
  level changes, usually within about 10 ms (once 74 ms). The second copy of a member's event came up to
  0.6 s later.
- **Each `player_volume_changed` event usually arrives twice** with the same level. Handle idempotently.
- `player_now_playing_progress` arrives about once per second while playing. Ignore it.

### A speaker loses power

- **HEOS keeps a powered-off player.** It stays in `get_players` of another HEOS device, and
  `get_volume` keeps answering `success` with the last level for more than a minute after the power
  cut. Then `get_volume` fails once and the player disappears. A missing player in `get_players` is
  therefore no quick sign of an unreachable speaker.
- FIVOLA keeps controlling the powered-off speaker as long as Spotify keeps the Connect session, and
  shows no "Speaker not reachable" hint. Most likely HEOS also confirms the volume commands from its
  cache, like the `get_volume` answers; this has not been observed directly. Then only the check of the
  speaker's own address notices it, and that check runs on the first press after a pause of 30 s, which
  a user who keeps pressing does not make. Switching a speaker off during playback is a deliberate act,
  so this is accepted as a known limitation. To look at it again: capture `adb logcat -s FIVOLA`
  continuously from before the power cut, because the phone's log buffer is small.
- After the power came back, Spotify did not resume on the speaker by itself; playback had to be
  started there again in Spotify.

## What the phone knows about the Spotify Connect device

Read on Android 17 while Spotify Connect played to a HEOS speaker, with the same rights as FIVOLA
unless noted.

- The media session contains title, artist and the track URI (`METADATA_KEY_MEDIA_ID` =
  `spotify:track:<id>`), but no device name. HEOS does not always report the URI (see above), so it can
  confirm a match but not replace title and artist.
- Spotify publishes its Connect devices as Android media routes with their names, and the active one is
  marked as connected. An app without system rights does not get them: `MediaRouter2` returned only the
  phone itself, while the shell user saw all speakers.
- `PlaybackInfo.getVolumeControlId()` is readable but holds only an opaque session id.
- Spotify's playback notification names the device in its sub text, as a sentence in the phone's
  language. FIVOLA does not receive notifications on Android 12 and newer.
- The device names equal the HEOS player names.

## Android behaviour

### Volume keys and accessibility

- Key events injected with `adb shell input keyevent` or the emulator console do not pass through
  accessibility key filtering, so volume key interception can only be tested on a real phone.
- `uiautomator dump` temporarily unbinds accessibility services; do not use it while testing keys.
- **The release of a key can get lost.** When the screen turns off while a volume key is held, the
  accessibility service has received the key-down but never gets the key-up: Android filters keys through
  accessibility services only while the device is interactive. Reproduced on a real phone: a repeat that
  waits for the key-up runs on without end. FIVOLA therefore repeats a held key only while the screen is on.

### Screen off: remote-volume media session

- With the screen off, volume keys bypass accessibility key filtering and go to the top playing
  media session (Spotify's remote session, 16 steps).
- FIVOLA's own `MediaSession` with `setPlaybackToRemote(VolumeProvider)` (absolute, max 100) and state
  PLAYING gets them instead. After a state change of Spotify it re-enters PLAYING (PAUSED → PLAYING) to
  move back to the top. This gives fine steps with the screen off, also after track changes.
- The session posts no notification, so no second player appears on the lock screen.
- With the screen off, the step vibration works only with the accessibility usage.

### Local network permission (Android 17)

- Apps targeting SDK 37 need the runtime permission `ACCESS_LOCAL_NETWORK` (NEARBY_DEVICES group) for
  any LAN traffic; without it discovery finds nothing and connections time out
  (https://developer.android.com/privacy-and-security/local-network-permission).
- The system dialog does not mention the local network: it asks whether the app may "find nearby
  devices, connect to them and determine their relative position", the standard wording of the
  NEARBY_DEVICES group.
- Dismissing that dialog with Back returns "not granted" to the app but records no user decision
  (no `USER_SET` flag in `dumpsys package`), so the next request shows the dialog again.

### Force stop

- **A force stop switches the accessibility service off.** It has to be switched on again in the
  accessibility settings. Restarting the phone leaves it on.
- Notification access and runtime permissions survive a force stop.
- **Two volume dialogs.** Android can restart the process within a second after a force stop. If FIVOLA
  then opens its remote-volume session although no key service consumes the keys, two remote sessions
  are active, FIVOLA's and Spotify's, and the volume keys bring up two volume dialogs. The session
  therefore exists only while the key service runs.

### Notification access switched off and on

- When access ends, Spotify counts as inactive within milliseconds and the keys pass through.
- After switching it on again, Android connects the listener service at once but delivers no media
  sessions to the old subscription. Most likely Android drops the subscription when access ends. Every
  connect and disconnect of the listener service therefore renews it; fine steps are then back within
  50 ms, without restarting Spotify.

### Wi-Fi

- `cmd wifi status` keeps reporting "Wifi is enabled" while Wi-Fi is switched off in the Internet
  panel; use screenshots or `dumpsys connectivity` to see the state.

## Results of the device test protocol

FIVOLA 0.1.0, debug build, Pixel 8a with Android 17; scenarios 18–20 also with a Pixel 10a
with Android 17. Scenarios are those of the [device test protocol](device-test-protocol.md).

| # | Observed | Result |
|---|---|---|
| 1 | Phone volume changed, no HEOS change | pass |
| 2 | Exactly ±1 per press, hint shown | pass |
| 3 | Group volume in steps of 1 | pass |
| 4 | No HEOS change | pass |
| 5 | Tested with TuneIn: keys changed the phone volume only | pass |
| 6 | Not run with Tidal; in 7, a speaker playing TuneIn was not touched | n/a |
| 7 | The first press after the switch already changed the new speaker, no other one | pass |
| 8 | Keys kept being intercepted until Spotify dropped the Connect session (see "A speaker loses power") | limitation |
| 9 | Smooth change (400 ms delay, 120 ms repeat), no jumps | pass |
| 10 | Limit held with the screen on and off; hint "Maximum" and a distinct vibration | pass |
| 11 | Steps of 1, no hint, no Android volume dialog | pass |
| 12 | "No Wi-Fi" on the start card, intercepting again 0.2 s after Wi-Fi returned | pass |
| 13 | Unsigned APK; the build needs `ANDROID_HOME` or `local.properties` | pass |
| 14–17 | As expected | pass |
| 18–21 | As expected (run on 2026-12-20) | pass |
| 22 | As expected (run on 2026-12-26) | pass |
| 23 | Every speaker stopped at its own maximum: held key, screen off and slider (run on 2026-12-28) | pass |
| 24 | No member above its own maximum, also after going far down and up in one go; the group then stopped earlier, because its members were closer together. Run with each of the two members as the leader (2026-12-28) | pass |

## Open questions

- Do other models, firmware versions and larger groups spread a group volume in the same way? Does an AVR
  as the group leader, with members far apart?
- Is a speaker that HEOS powers on via a smart plug announced with `players_changed`?
