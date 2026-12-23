# ScaniaHUD 2 — clean project foundation

A new Android project. The previous ScaniaHUD project is untouched and is not copied into this codebase.

## Stage 1
- USB host connection to ESP32/CH340.
- Serial: **115200 baud, 8N1**.
- One newline-delimited JSON object per packet.
- Generic parser retains all scalar keys, including unknown/future properties.
- Signal registry stores latest raw values and receive timestamps.
- Diagnostic screen displays received properties and packet/error counters.

No gauges, floating overlays, brightness automation, CAN decoding, or calculation formulas are included yet.

## Current ESP32 JSON contract
Checked against the current `CAN_Scania.ino`; emitted every 150 ms:

| Key | Meaning |
|---|---|
| `ign` | Ignition state |
| `eng` | Engine-running state |
| `spd` | Speed, km/h |
| `cc` | Cruise-control set speed, km/h |
| `temp` | Ambient temperature, °C |
| `baro` | Barometric pressure, kPa |
| `ax0`, `ax1`, `ax2` | Axle weights, raw integer values |
| `odo` | Total distance, km |
| `trip` | Trip distance in tenths of km |
| `ill_pct` | Scania illumination/dimmer percentage |
| `acc` | ACC active |
| `ill` | Illumination active |
| `rev` | Reverse gear active |
| `brk` | Parking brake state |
| `lmask` | Exterior-lights bit mask |
| `ped_b` | Brake pedal state |
| `ped_c` | Clutch pedal state |

No conversions are applied in this first diagnostic stage; displayed values are the raw JSON values. Future/unknown scalar keys are also accepted.

## Existing ESP32 commands (not yet transmitted)
- `SRC:<srcCode>\\n`
- `TXT:<station>|<freq>|<fullTrack>\\n`
- `VOL:<volume>\\n`

This first stage is receive-only so it cannot change existing media behavior before input testing.

## Packages
- `data/usb` — USB serial lifecycle and line framing
- `data/json` — JSON protocol parser
- `data/signals` — raw signal model and registry
- `MainActivity` — temporary diagnostics screen

## Build
Open the folder in Android Studio with JDK 17 and Android SDK 35. Gradle sync and run the `app` configuration on the Android head unit or another USB-host-capable Android device.
