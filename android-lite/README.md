# PhoneBox Lite

A small native panel for **old Android tablets and phones (Android 4.4 KitKat and later)** that can't run the
full PhoneBox app. The full app needs Android 7+ and a modern WebView; Lite uses plain framework views instead,
so it stays light on devices with 1 GB of RAM.

It talks to the **same desktop agent** over Wi-Fi. Nothing changes on the computer.

## What it shows

- **Clock and date** (12/24 h and seconds follow the computer's display settings)
- **Weather** for the place set on the computer (Open-Meteo, fetched by the tablet)
- **PC stats**: CPU, GPU, RAM and network with live charts; ping, uptime and disks on the status line
- **Now Playing** with album art, progress and previous / play-pause / next

## Install and pair

1. Download `PhoneBoxLite.apk` (GitHub Actions artifact, or a `lite-v*` release) and install it on the device.
   Turn on *Settings › Security › Unknown sources* first.
2. On the computer: PhoneBox settings → turn on **Wi-Fi access** → **Pair a phone over Wi-Fi**.
3. On the device, either open the pairing link ("Copy the link" and send it to yourself), paste it into Lite,
   or type the address, port and code from the link (`h=`, `port=`, `c=`).
4. Confirm that the 8-character check code matches the one on the computer.

Tap the status line at the bottom (or long-press the clock) for the menu: start on boot, pair again, forget the
computer.

## Notes

- **Wi-Fi only.** KitKat has no `adb reverse`, so the USB route of the full app is not available.
- **TLS on KitKat.** Lite turns on TLS 1.2 and all reasonable cipher suites the device has. If the status line
  says the secure connection failed, the device's TLS is too old for the computer's settings; please open an issue
  with the device model.
- Weather uses HTTPS with extra root certificates KitKat lacks, and falls back to plain HTTP if the device can't
  do TLS with the service (only the place's coordinates are sent).

## Build

```sh
cd android-lite
./gradlew assembleDebug    # JDK 17, Android SDK Platform 35
```
