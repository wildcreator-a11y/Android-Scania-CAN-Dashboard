# Scania Gauges

Standalone Android application for reading live vehicle data from an ESP32 over USB serial.

## Current stage

- USB serial receive-only connection at **115200 baud, 8N1**.
- Newline-delimited JSON input (`\\n` or `\\r\\n`).
- Automatic USB device scan on launch and when an adapter is attached; USB permission request; detach handling; manual **Rescan USB** action.
- Uses the default driver set from `usb-serial-for-android` rather than being tied to CH340. This covers the adapter families supported by that library's default prober; unusual devices may need an additional driver or VID/PID probe entry.
- Dynamic JSON field registry: unknown keys, nested objects, arrays, booleans, strings, numbers and `null` are retained. The app does not require a fixed JSON schema.
- Diagnostic screen shows connection state, packet and malformed-line counters, latest values and per-field update age.

The app does not transmit commands to the ESP32 in this stage.

## ESP32 serial format

Configure the ESP32 UART/USB serial output for 115200 baud, 8 data bits, no parity, 1 stop bit. Send one JSON object per line, terminated by LF or CRLF. Keep each line below 8192 bytes.

## Build

The GitHub Actions workflow builds the debug APK with JDK 17, Android SDK 35 and Gradle 8.9. The APK is published as the `ScaniaGauges-debug` workflow artifact.
