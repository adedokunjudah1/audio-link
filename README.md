# Audio Link

**Play a video or a song on one phone. Hear the sound on a second phone.**

Audio Link sends the sound of a local MP3 or MP4 file from phone A to phone B
over Wi-Fi. Phone A shows the picture and stays quiet. Phone B plays the sound.

[![Build APK](https://github.com/adedokunjudah1/audio-link/actions/workflows/android.yml/badge.svg)](https://github.com/adedokunjudah1/audio-link/actions/workflows/android.yml)
[![License: MIT](https://img.shields.io/badge/License-MIT-yellow.svg)](LICENSE)
![Kotlin](https://img.shields.io/badge/Kotlin-1.9.24-7F52FF?logo=kotlin&logoColor=white)
![Android](https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white)

![How the two phones connect](docs/banner.svg)

## What it does

- **Phone A (host)** opens an MP3 or MP4 file. It reads the audio, encodes it,
  and sends it over Wi-Fi. Its own speaker is silent.
- **Phone B (receiver)** joins with a 4-digit code or a QR code, decodes the
  audio, and plays it with a small buffer.
- For a video file, the picture plays on phone A while phone B plays the sound.
  A sync slider lines the sound up with the picture.

## Features

| Feature | Detail |
| --- | --- |
| Pairing | 4-digit code or QR code, plus Wi-Fi Direct discovery |
| Network | Works on a normal phone hotspot or a Wi-Fi Direct group |
| Audio codec | Opus, 48 kHz, stereo, 20 ms frames, 96 kbit/s |
| Transport | UDP with a small header (sequence number and media position) |
| Buffer | 20 to 600 ms, changed while playing |
| Sync offset | -500 to +500 ms, to match the picture on phone A |
| Native code | None. Opus runs in pure Java (Concentus), so the APK is small |
| Min Android | 8.0 (API 26), target API 34 |

## How it works

```mermaid
flowchart LR
    A["Phone A - host<br/>MP3 / MP4 file"] -->|"decode + resample 48 kHz"| B["Opus encoder<br/>20 ms frames"]
    B -->|"UDP packets"| C(("Wi-Fi<br/>hotspot or P2P"))
    C -->|"UDP packets"| D["Phone B - receiver<br/>ring buffer"]
    D --> E["Opus decoder"]
    E --> F["AudioTrack<br/>phone speaker"]
```

1. Phone B sends `ALINK1 HELLO <code>` to port 48765 on phone A.
2. Phone A answers `ALINK1 OK` when the code is correct, or `ALINK1 DENY`.
3. Phone A streams Opus packets. Each packet has a 12-byte header: magic byte,
   version, sequence number, media position in milliseconds, and payload length.
4. Phone B keeps a buffer of sound ready, so a weak link does not make clicks.

## Use it

1. Install the same APK on both phones.
2. Phone A: turn on the normal hotspot, or press **Start Wi-Fi Direct group**.
3. Phone B: join that same Wi-Fi network.
4. Phone A: press **I am the host (phone A)**, choose a file, and read the IP
   address and the code on the screen. The QR code holds
   `ALINK1:IP:port:code`.
5. Phone B: press **I want the sound (phone B)**, type the IP and the code, then
   press **Join and play sound**.
6. Phone A: press **Start sending**.

A phone hotspot has no internet, so phone B may show "no internet". Keep the
connection anyway.

## The two sliders on phone B

- **Buffer** (20 to 600 ms): how much sound phone B keeps ready before it plays.
  A larger buffer is safer on a weak link but adds delay. Default 150 ms.
- **Sync offset** (-500 to +500 ms): moves the sound earlier or later. Use it to
  line up the sound with the picture on phone A. Default 0 ms.

## Build

Needs JDK 17 and Android SDK 34.

```bash
gradle wrapper --gradle-version 8.7 --distribution-type bin
./gradlew assembleDebug
```

The first command writes the Gradle wrapper jar. The wrapper scripts are in the
repo, but the jar is not stored in Git. Android Studio does this step for you
when you open the project.

The APK is at `app/build/outputs/apk/debug/app-debug.apk`. Install it with:

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

### Automatic builds

GitHub Actions builds the debug APK on every push to `main` and on every pull
request. Open the
[Actions page](https://github.com/adedokunjudah1/audio-link/actions), pick the
newest run, and download `audiolink-debug-apk` from **Artifacts**.

## Tech stack

| Part | Library or API |
| --- | --- |
| Language | Kotlin 1.9.24 |
| Build | Gradle 8.7, Android Gradle Plugin 8.5.2 |
| Opus | [Concentus](https://github.com/lostromb/concentus) 1.0.2 (pure Java) |
| QR code | ZXing core 3.5.3 |
| Media | `MediaExtractor`, `MediaCodec`, `AudioTrack`, `VideoView` |
| UI | Material 3, view binding |

## Project layout

```
app/src/main/java/com/freebuff/audiolink/
├── MainActivity.kt        Choose host or receiver
├── HostActivity.kt        Phone A screen
├── ClientActivity.kt      Phone B screen
├── audio/
│   ├── MediaAudioReader.kt  File decode, resample to 48 kHz, 20 ms frames
│   ├── OpusCodec.kt         Encoder and decoder settings
│   ├── AudioPlayer.kt       AudioTrack output and buffer control
│   └── PcmRing.kt           Ring buffer between the network and the speaker
├── net/
│   ├── Protocol.kt          Constants, header layout, handshake text
│   ├── HostServer.kt        Host UDP server
│   ├── ClientLink.kt        Receiver handshake and receive loop
│   ├── WifiDirectHelper.kt  Wi-Fi Direct group, discovery, connect
│   └── NetUtils.kt          Finds the local IPv4 address
└── ui/QrCode.kt           QR bitmap
```

## Limits

- Opus works at 48 kHz. Files at 44.1 kHz are resampled, so timing is close but
  not exact.
- Phone A shows the video at zero volume and decodes the audio in a second pass.
  The two paths can be 50 to 200 ms apart. Use the sync slider.
- Wi-Fi Direct is not on every phone. The normal hotspot works too.
- The app plays local files only. It does not capture the sound of other apps.
- One receiver at a time.

## License

MIT. See [LICENSE](LICENSE).
