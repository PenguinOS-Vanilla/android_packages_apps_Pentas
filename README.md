# Pentas

The Yasvara game and video sidebar. It opens over a running game or video app and keeps every per-game control in one place.

## What it does

- **Sidebar:** live FPS, CPU, GPU and RAM tiles; a thermal profile switcher; media controls; brightness; quick toggles and tools; a rail with session time, ping, screen recording and app shortcuts that open in a Layang window.
- **Tuner:** per-game clocks, render resolution and supersampling, display colour, GLES driver, GPU composition, touch report rate with edge and grip filtering, and Dolby profiles. The same editors appear on each game's page in the app.
- **On-screen widgets:** Classic, Mini, Processes and Temperature. Each one reads data only while it is shown.
- **Thermal and charging:** profile selection for mi_thermal_engine, custom throttle curves, charging curves and bypass charging.
- **Sessions:** frame-rate and thermal recordings with charts.

## Architecture

- The persistent main process (`android.uid.system`) runs only the thermal and clock control plane.
- Activities and the sidebar run in `:ui`.
- system_server's PentasService binds `session.SessionService` once per game or video session, so an idle device runs no sidebar code.

| Package | Contents |
|---|---|
| `session` | session lifecycle, call policy, the system settings a session borrows |
| `overlay` | sidebar windows, pages, tiles, widgets, capture |
| `ui.kit`, `ui.tuning` | shared M3 Expressive components and per-game editors |
| `app` | library, game page, global profile, settings |
| `thermal`, `charging`, `touch`, `telemetry`, `audio` | backends |

## Build

Pentas is built with the ROM:

```bash
./build.sh onyx Pentas
```

SELinux policy lives in `sepolicy/`; include `sepolicy/sepolicy.mk` from the device BoardConfig.
It names only types the common Qualcomm vendor policy defines; device-only nodes are granted
by the device's own sepolicy.

## PenguinOS

This branch runs on PenguinOS, which has none of Yasvara's system services. Pentas
checks at runtime which platform pieces are present (`device/PlatformSupport.kt`,
`device/DeviceSupport.kt`) and hides what it can't drive; when Yasvara's PentasService
appears, Pentas leaves the session policy to it.

- **Sessions:** PenguinOS `GameSpaceService` binds `SessionService` while a game is in
  front. The game lists are PenguinOS's: Settings.System `gamespace_game_list`
  (`pkg=1` added, `pkg=2` detected), `gamespace_denied_list` and
  `gamespace_auto_game_detect`. Pentas never writes `pkg=0` to the game list.
- **Control plane:** the persistent main process applies thermal profiles, global clocks
  and touch orientation. Every node, setting and property Pentas changes is recorded in a
  boot-scoped ledger, so a crash in either process hands back the device's own values.
- **Platform contracts:** the home-swipe lock is Settings.Secure `ax_gaming_gesture_lock`,
  the three-finger screenshot Settings.System `three_finger_gesture`, render resolution
  goes through `GameManager`, rail shortcuts open in LMOFreeform, and recording uses
  SystemUI's screen recorder.
- **Without pantaud:** network latency is pinged and the process list sampled in-app.
- **Dolby:** through Nada when present, otherwise the XiaomiDolby or LunarisDolby control
  provider.
- **Device tree:** set `ro.pentas.thermal_daemon=true` only for Yasvara's thermal daemon,
  never for the stock `mi_thermald`. HBM and DC dimming appear once the device names its
  panel node, with `ro.pentas.display.{hbm,dc}_node` and the optional
  `ro.pentas.display.{hbm,dc}_{on,off}` values, and grants Pentas write access to it.
  Clock controls show read-only until the device chowns the node to system.

## Credits

Pentas began as a fork of [chaldeaprjkt's GameSpace](https://github.com/chaldeaprjkt/packages_apps_GameSpace).

## License

Apache License 2.0. See [LICENSE.md](LICENSE.md).
