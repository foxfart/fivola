# Device test protocol

Volume key interception can only be tested on a real phone with real HEOS devices. Run this
checklist before every release and after any change to `service`, `core` or `heos`.
Record the date, phone, Android version and FIVOLA version at the top of each run.

| # | Scenario | Expected |
|---|---|---|
| 1 | Spotify plays locally on the phone | Keys control the phone as usual |
| 2 | Spotify Connect → single HEOS speaker | Fine steps on that speaker |
| 3 | Spotify Connect → HEOS group | Fine steps on the group volume |
| 4 | Spotify Connect → non-HEOS device | Normal Spotify behaviour |
| 5 | Tidal on HEOS, Spotify inactive | No interference |
| 6 | Tidal on speaker A, Spotify on speaker B | Only B is controlled |
| 7 | Change the target during playback | New target is controlled right away |
| 8 | Unplug the HEOS device | Keys pass through, automatic reconnect later |
| 9 | Hold a key | Continuous, smooth change |
| 10 | Maximum volume reached | Volume never goes above the limit |
| 11 | Screen off | Fine steps via FIVOLA's media session (if enabled), otherwise normal Spotify behaviour |
| 12 | Leave and rejoin Wi-Fi | No crash, reconnects |
| 13 | Release build from a clean checkout | Builds without signing keys or secrets |
| 14 | Setup after clearing the app data: back arrow and system back on every page | Always the page right before; granted pages say so and offer "Continue" |
| 15 | Force stop in App info, press volume keys, then open FIVOLA | Keys work as without FIVOLA (one volume dialog); setup opens at the key service page only, then the start screen |
| 16 | Restart the phone | Fine steps without opening FIVOLA |
| 17 | Setup with Wi-Fi switched off | "No Wi-Fi" at once on the speaker page; switching Wi-Fi on starts the search |
| 18 | Two phones with different Spotify accounts, each on its own HEOS speaker; skip tracks on both | Each phone controls only its own speaker, also right after a track change |
| 19 | As 18, then move one phone's playback to a computer or pause it | That phone no longer changes any HEOS speaker; the other one is not affected |
| 20 | As 18, both play the same track | No wrong speaker: keys work as usual on both phones until the tracks differ |
| 21 | Set the speaker above the maximum volume in the HEOS app, then press "volume down", or tap the right end of the slider | Volume goes straight to the maximum |
| 22 | Set a low maximum volume, hold "volume up", turn the screen off with the power key, then release both; repeat with "volume down" | The volume stops when the screen turns off, no further vibration; single presses still work with the screen off and on |
| 23 | Give one speaker a higher maximum than the common one; play on it, then on another speaker | Each speaker stops at its own maximum: keys with the screen on and off, slider on the start card, and hint |
| 24 | Group the speaker from 23 with another one, both below their maximum at different levels; hold "volume up", pause, press again; then go far down and up again without a pause; watch each speaker's volume in the HEOS app | The group stops when the first speaker reaches its maximum; no speaker goes above its own maximum; "Copy diagnostics" says "level of loudest member: yes". If possible, repeat with another group leader |

Findings from real devices go to [findings.md](findings.md).
