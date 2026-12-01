# NAS 3D Player for Meta Quest 3

A native Quest 3 video player for 3D and VR video that streams straight from a NAS over SMB. Nothing is copied to the headset first.

- **Stereo 3D movies:** side-by-side (SBS) and over-under (OU/TAB), half and full resolution, on a big virtual cinema screen you can resize, move and grab.
- **VR video:** 180° (VR180) and 360° in mono, SBS or OU.
- **NAS streaming:** SMB2/SMB3 with login or guest access, folder browsing, and full seeking. Reads are pipelined ahead of the playhead so high-bitrate 8K files keep up on Wi-Fi.
- **Auto-detects the format** from common filename tags (`3D`, `HSBS`, `SBS`, `LR`, `OU`, `TAB`, `180`, `VR180`, `360`, `TB`, ...). If it guesses wrong, pick the right type in the player and it's remembered for that file.
- **Hardware decoding** via ExoPlayer (H.264, HEVC, VP9, AV1 where the Quest supports it), with MP4, MKV, MOV, WebM, TS/M2TS and more.
- **Resume:** remembers where you stopped in each file. It pauses when you open the system menu, and a long-press of the Meta button recenters the screen and controls.
- **Finds your NAS for you:** *Scan network* uses Bonjour/mDNS plus a quick sweep of the local subnet for SMB servers, and *Find shares* lists the shares on a server so you don't have to type them.
- **Backgrounds:** a starfield, a black void, or your own room (passthrough).
- **Menu stays out of the way:** it hides when a video starts and after a few seconds idle; press any button to bring it back.

## Stack

| Piece | Choice |
|---|---|
| App framework | [Meta Spatial SDK](https://developers.meta.com/horizon/develop/spatial-sdk) 0.15 (Kotlin, native Android) |
| Video | AndroidX Media3 ExoPlayer, rendered straight into a compositor layer (`VideoSurfacePanelRegistration`) |
| SMB | [smbj](https://github.com/hierynomus/smbj) 0.15 + BouncyCastle (for NTLM on Android) |
| UI | Jetpack Compose panel |

## Project layout

```
smb-core/   Pure-JVM library: SMB browsing, share listing, streaming reader, LAN scan, format detection. Has its own tests.
tools/      make_skybox.py regenerates the starfield background texture.
app/        The Quest app.
  MainActivity.kt          Spatial activity: control panel, recenter, pause on system menu
  player/SmbDataSource.kt  ExoPlayer DataSource for smb:// URIs
  player/VideoScreen.kt    Flat / 180° / 360° stereo screen
  player/PlayerController  ExoPlayer and playback state
  ui/                      Compose screens (NAS list, add NAS, browser, player controls)
  data/                    Saved NAS logins (password encrypted with Android Keystore), resume positions
```

## Build and install

You need Android Studio (or the Android SDK command-line tools) with **SDK Platform 34**, plus a Quest 3 in [developer mode](https://developers.meta.com/horizon/documentation/native/android/mobile-device-setup/).

```bash
./gradlew :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

On the headset, open **Library → Unknown Sources → NAS 3D Player**. You can also open the project in Android Studio and press Run with the headset plugged in.

To run the SMB unit tests on their own, without the Android SDK:

```bash
cd smb-core && ../gradlew test
```

## Using it

1. Tap **Scan network** and pick your NAS (or **Add manually** with its IP address). Enter your username and password (blank username = guest), tap **Find shares** and pick the share, then **Test** and **Save**. Text is typed with the keyboard on the panel.
2. Tap the NAS to browse it. Only folders and video files are shown; tap **Show all files** to see everything.
3. Tap a video to play it. The badge next to each file shows the detected format.
4. The menu hides as soon as the video starts. Press any controller button (or pinch) to bring it back; it hides again after a few seconds. From there you can change the video type, screen size and distance, background, or recenter. Point at the screen and grab it to move it.

### NAS settings

- Enable **SMB2/SMB3** on the NAS (on Synology: Control Panel → File Services → SMB → Advanced, with minimum SMB2). SMB1 isn't supported.
- The headset and the NAS must be on the same network. Use 5 GHz or 6 GHz Wi-Fi for 4K/8K files; a Wi-Fi 6E router helps a lot with 8K.
- If the hostname doesn't resolve, use the IP address.

### Filename tags it recognizes

| Tag in filename | Detected as |
|---|---|
| `3D`, `SBS`, `HSBS`, `Half-SBS`, `LR` | Flat 3D side-by-side |
| `OU`, `H-OU`, `TAB`, `TB` | Flat 3D over-under |
| `180`, `VR180`, `180x180`, `_180_LR` | 180° SBS (VR180 is assumed stereo unless tagged `mono`) |
| `360` | 360° mono |
| `360_TB`, `360_OU` / `360_SBS` | 360° over-under / side-by-side |

Half vs. full packing is worked out from the frame size, so a 1920×1080 Half-SBS file and a 3840×1080 Full-SBS file both show at 16:9.

## Known limits (MVP)

- Apple spatial video (MV-HEVC) and fisheye-projected 180° clips aren't handled yet.
- No subtitle picker or audio-track picker yet.
- Changing the video type rebuilds the screen, which can cause a brief black frame.
