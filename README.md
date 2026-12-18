# DualSense-Probe-Android

A `joy.cpl` for the PS5 DualSense on Android. Press anything and watch it light up, fire every output by hand, and see exactly which features Android passes through and which only work if an app talks to the controller itself.

![status](https://img.shields.io/badge/status-work_in_progress-orange) ![android](https://img.shields.io/badge/Android-12%2B-3ddc84) ![kotlin](https://img.shields.io/badge/Kotlin-Compose-7f52ff) ![licence](https://img.shields.io/badge/licence-MIT-blue)

## Download

Prebuilt signed APKs (`Android 12+`) live on the [latest release page](https://github.com/danyshs/DualSense-Probe-Android/releases/latest): download `DualSense-Probe-v*.apk` and install it on the phone.

## Two routes to the same controller

```mermaid
flowchart LR
    pad["DualSense"]
    subgraph android["Android mode (default)"]
        direction LR
        kernel["Linux kernel HID driver"] --> sys["Android input service"] --> apis["Key and motion events, vibrator, lights, sensors"]
    end
    subgraph direct["Direct USB mode"]
        direction LR
        claim["App claims the USB HID interface"] --> raw["Raw input and output reports"]
    end
    pad -- "USB or Bluetooth" --> kernel
    pad -- "USB only" --> claim
    apis --> app["Probe app"]
    raw --> app
```

| | Android mode | Direct USB mode |
|---|---|---|
| What it shows | What an ordinary Android game gets today | What an app with its own driver can get |
| How | Only Android's public controller APIs | Takes the pad from the kernel, reads and writes raw reports |
| Transport | USB and Bluetooth | USB |
| Leaving | Nothing to undo | Sends "everything off", hands the pad back to Android |

## What works where

Tested on a Pixel 11 Pro XL, Android 17 (`CD1A.261005.003`).

✅ works, seen or felt on the pad · ⚠️ half works · ❌ not available

| Feature | Android, USB | Android, Bluetooth | Direct USB |
|---|:-:|:-:|:-:|
| Face buttons, L1/R1, L2/R2 click, L3/R3, Create, Options, PS | ✅ | ✅ | ✅ |
| D-pad, sticks, analog triggers | ✅ | ✅ | ✅ |
| Mute button | ❌ | ❌ | ✅ |
| Touchpad | ⚠️ one finger, relative only | ⚠️ one finger, relative only | ✅ two fingers, absolute X/Y |
| Gyroscope, accelerometer | ✅ | ✅ | ✅ |
| Headphone jack detection | ❌ | ❌ | ✅ |
| Battery | ❌ no reading | ✅ | ⚠️ raw value read, percent mapping unconfirmed |
| Rumble, left and right | ⚠️ weak, one feel | ⚠️ weak, one feel | ✅ |
| Lightbar | ❌ call succeeds, nothing lights | ✅ | ✅ |
| Player LEDs | ❌ call succeeds, nothing lights | ✅ | ✅ |
| Mute LED | ❌ | ❌ | ✅ |
| Adaptive triggers | ❌ | ❌ | ✅ |
| Speaker, headphone out, HD haptics | ❌ | ❌ | ✅ |
| Microphone | ✅ | ❌ | ✅ |

## What Android reports, verbatim

The whole `InputDevice` sheet any ordinary app can query, copied row for row from the app's "What Android reports" screen in Android mode. Android builds one merged `DualSense Wireless Controller` device from the kernel's gamepad, motion and touchpad devices; the `audio` rows at the end are the system's full audio device list, not the pad's.

<details>
<summary>Android mode over USB — full sheet</summary>

```text
device DualSense Wireless Controller
key KEYCODE_BUTTON_A (96) true
key KEYCODE_BUTTON_B (97) true
key KEYCODE_BUTTON_X (99) true
key KEYCODE_BUTTON_Y (100) true
key KEYCODE_BUTTON_L1 (102) true
key KEYCODE_BUTTON_R1 (103) true
key KEYCODE_BUTTON_L2 (104) true
key KEYCODE_BUTTON_R2 (105) true
key KEYCODE_BUTTON_THUMBL (106) true
key KEYCODE_BUTTON_THUMBR (107) true
key KEYCODE_BUTTON_START (108) true
key KEYCODE_BUTTON_SELECT (109) true
key KEYCODE_BUTTON_MODE (110) true
axis AXIS_PRESSURE +0.00..+1.00 flat +0.00
axis AXIS_X +0.00..+1079.00 flat +0.00
axis AXIS_Y +0.00..+2403.00 flat +0.00
axis AXIS_GESTURE_X_OFFSET -1.00..+1.00 flat +0.00
axis AXIS_GESTURE_Y_OFFSET -1.00..+1.00 flat +0.00
axis AXIS_HAT_Y -1.00..+1.00 flat +0.00
axis AXIS_HAT_X -1.00..+1.00 flat +0.00
axis AXIS_RTRIGGER +0.00..+1.00 flat +0.00
axis AXIS_GAS +0.00..+1.00 flat +0.00
axis AXIS_RZ -1.00..+1.00 flat +0.00
axis AXIS_Z -1.00..+1.00 flat +0.00
axis AXIS_LTRIGGER +0.00..+1.00 flat +0.00
axis AXIS_BRAKE +0.00..+1.00 flat +0.00
axis AXIS_Y -1.00..+1.00 flat +0.00
axis AXIS_X -1.00..+1.00 flat +0.00
sensor ACCELEROMETER type 1 range +4.00
sensor GYROSCOPE type 4 range +2048.00
vibrator ids 0, 1
light input39:white:player-4 type 10001
light input39:white:player-2 type 10001
light input39:white:player-5 type 10001
light input39:white:player-3 type 10001
light input39:white:player-1 type 10001
light indicator type 10001
battery present true capacity +1.00 status 5
audio in type 15 channels [1, 2, 3, 4] index masks [0x7, 0xf]
audio in type 18 channels [1] index masks []
audio in type 15 channels [1, 2, 3, 4] index masks [0x7, 0xf]
audio in type 25 channels [2] index masks []
audio in type 22 channels [2] index masks [0x3]
audio in type 28 channels [2] index masks []
audio out type 1 channels [1] index masks []
audio out type 2 channels [2] index masks []
audio out type 18 channels [1] index masks []
audio out type 24 channels [1] index masks []
```

</details>

Over Bluetooth the sheet is the same list except one row: the pad's microphone, `audio in type 22`, drops out — there is no way to record from the pad over Bluetooth. The battery line there reads a live 95%, discharging.

Two caveats on the battery line, the one row not settled. An earlier USB repro read the battery flat (-0.01, unknown) with the SELinux denials below behind it, while this capture read 100% full with the pad charging on the cable — and the earlier repro ran with the pad's Bluetooth link off, this one with it paired. Until that difference is pinned down, the battery row above stays grey in the works-where table.

That list is the ceiling for any ordinary Android game. Everything through is input: buttons, D-pad, sticks, analog triggers, motion. Nowhere in it is the mute button, the headphone jack, the speaker, the haptics, or any output beyond two vibrators and six lights.

## Why Android drops USB lightbar and battery calls

Over USB, `requestLights()` and `getBatteryState()` return normally and do nothing. Bluetooth works; Direct USB works. The cause is an SELinux denial:

```mermaid
sequenceDiagram
    participant App
    participant SS as system_server (InputReader)
    participant FS as sysfs LED / battery files
    App->>SS: requestLights(red)
    SS-xFS: write brightness
    Note over SS,FS: avc: denied, tcontext=u:object_r:sysfs:s0
    SS-->>App: returns OK
    Note over App: lightbar unchanged
```

<details>
<summary>Log lines and how to reproduce</summary>

```
E EventHub: Can not write to file, error: Permission denied
E EventHub: Failed to read sysfs battery info: Permission denied
avc: denied { read } for comm="InputReader" name="max_brightness" dev="sysfs"
     scontext=u:r:system_server:s0 tcontext=u:object_r:sysfs:s0 tclass=file permissive=0 bug=b/458240870
avc: denied { read } for comm="binder:1771_1F" name="brightness" dev="sysfs"
     scontext=u:r:system_server:s0 tcontext=u:object_r:sysfs:s0 tclass=file permissive=0 bug=b/458240870
```

1. Plug a DualSense into the phone by USB.
2. From any app, open a lights session on the controller's `InputDevice` and request a colour for the light named `indicator`.
3. `adb logcat -b all | grep -E "EventHub|avc.*system_server.*sysfs"` shows the errors above; the lightbar stays as it was.
4. Pair the same controller over Bluetooth and repeat: the lightbar changes.

The `b/458240870` tag is a catch-all the phone stamps on every `system_server` denial against a plain `sysfs` file, not a report of this problem. `dumpsys input` shows every raw light at brightness -1 over USB, and real values over Bluetooth.

</details>

## Screens

| Screen | What it does |
|---|---|
| Live | Every input drawn on a controller: buttons light, stick dots move, trigger bars climb 0-255, touch points follow your finger |
| Outputs | Rumble, lightbar colour picker, player LEDs, mute LED, trigger resistance; anything the route can't reach is greyed with the reason |
| Debug Mode | "Run All Tests and Generate Log": a guided tour of every feature on both routes, plus a live route trace naming the exact byte, bit or API call behind each event. The log is plain text, scrubbed of Bluetooth addresses, ready for a bug report |

## Code

| Module | What's in it |
|---|---|
| `pad/` | Plain Kotlin, no Android: parses input reports, builds output reports. Tested on the JVM against reports captured from a real pad and golden output bytes |
| `app/` | Jetpack Compose app: the two routes, live screens, outputs, Debug Mode |

```sh
./gradlew test             # pad and app unit tests
./gradlew assembleDebug    # APK in app/build/outputs/apk/debug/
./lint.sh                  # ktlint + detekt, any finding fails
```

Needs JDK 17 and the Android SDK (`compileSdk 35`, `minSdk 31`). App version and version code live in `version.properties`; bumping that file on `main` triggers the GitHub Actions release workflow to build, sign, verify, and publish a release APK.

## Where this is going

```mermaid
flowchart LR
    s1["1. Does the controller work?<br/>this probe"] --> s2["2. Real games<br/>through Winlator"] --> s3["3. SDL support"] --> s4["4. Input library<br/>for any Android app"]
    style s1 fill:#3ddc84,color:#000
```

## Licence

MIT.
