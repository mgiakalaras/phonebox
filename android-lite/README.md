# PhoneBox Lite

A small native panel for **old Android tablets and phones (Android 4.4 KitKat and later)** that can't run the
full PhoneBox app. The full app needs Android 7+ and a modern WebView; Lite uses plain framework views instead,
so it stays light on devices with 1 GB of RAM.

It talks to the **same desktop agent** over Wi-Fi. Nothing changes on the computer.

## What it shows

Seven dashboards; swipe left or right to change:

- **Overview**: clock and date, weather, CPU / GPU / RAM (with disks) / network with live charts, Now Playing
- **Big Clock**: a clock as big as the screen, the date, the weather and the current song
- **PC Monitor**: larger charts, every disk with free space, system details
- **Music**: big album art and big previous / play-pause / next buttons
- **AI**: the usage limits of your Claude / Codex subscriptions (with when they reset and whether you are ahead of an
  even pace) and the coding sessions running on the computer
- **Gaming & Stream**: the GPU in detail (load, temperatures, power, fan, clock, VRAM), CPU, ping with a chart, OBS
  (live and recording timers, scene, mic, scene buttons) and Discord (voice channel, who is muted, mute / deafen).
  Buttons appear only where PhoneBox's settings allow control, as in the full app.
- **Weather**: now (feels like, humidity, wind, sunrise / sunset), a 10-day forecast with each day's low–high on a
  common scale and the chance of rain, and the Moon: tonight's phase drawn, how much is lit, and the dates of the next
  new, first quarter, full and last quarter moons

Seven themes: Midnight, AMOLED Black, Nyx, Tech (HUD brackets, monospace), Cyberpunk (cut corners, neon),
Terminal and Light, each with its own background (HUD grid, synthwave floor, CRT scanlines, stars…). Backgrounds and
themes are drawn in code, with no image files and nothing animated, so they cost almost nothing. Three sizes: Small,
Normal, Large.

**Night mode** (optional): between the hours you set, the panel switches to Big Clock with AMOLED Black and dims the
screen, and goes back in the morning.

The clock's 12/24 h and seconds follow the computer's display settings; the weather is for the place set on the
computer (Open-Meteo, fetched by the tablet).

## Install and pair

1. Download `PhoneBoxLite.apk` from the latest `lite-v*` release and install it on the device.
   Turn on *Settings › Security › Unknown sources* first.
2. On the computer: PhoneBox settings → turn on **Wi-Fi access** → **Pair a phone over Wi-Fi**.
3. On the device, tap **Scan the QR code** and point the camera at the right-hand QR code. Or open the pairing link ("Copy the link" and send it to yourself), paste it into Lite,
   or type the address, port and code from the link (`h=`, `port=`, `c=`).
4. Confirm that the 8-character check code matches the one on the computer.

Tap the ⚙ at the bottom right (or the status line) for the menu: theme, dashboard, size, night mode, start on boot,
pair again, forget the computer.

## Notes

- **Wi-Fi only.** KitKat has no `adb reverse`, so the USB route of the full app is not available.
- **TLS on KitKat.** Lite turns on TLS 1.2 and all reasonable cipher suites the device has. If the status line
  says the secure connection failed, the device's TLS is too old for the computer's settings; please open an issue
  with the device model.
- Weather uses HTTPS with extra root certificates KitKat lacks, and falls back to plain HTTP if the device can't
  do TLS with the service (only the place's coordinates are sent).

## Signing

Every APK must be signed with the same key, or Android refuses to install it over the previous version. The key is
kept out of the repository, in two GitHub secrets (Settings › Secrets and variables › Actions):

- `LITE_KEYSTORE_B64`: the PKCS12 keystore (alias `lite`), base64-encoded
- `LITE_KEYSTORE_PASSWORD`: its password (store and key)

Keep a copy of the keystore somewhere safe: if it is lost, the next version needs one uninstall.

## Build

```sh
cd android-lite
./gradlew assembleDebug    # JDK 17, Android SDK Platform 35
```
