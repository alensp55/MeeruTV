# Meeru TV

Meeru TV is an Android TV home screen with live video behind your favorite apps.
It starts with a beach view from Meeru Island in the Maldives. After 30 seconds of inactivity,
the app icons fade away, leaving the video, clocks and weather on screen.

The [catalog](app/src/main/assets/cameras.tsv) includes 60 views, from Norwegian fjords and Italian volcanoes
to the Golden Horn in Istanbul. Compatible streams play directly on the home screen. Some entries open in
a web player or the YouTube app, and some are recordings. Camera names and several controls are in Russian.

## Use the remote

| Action | Control |
| --- | --- |
| Browse cameras | Select the grid icon, then use the directional pad. |
| Open a camera | Press **OK**. Press **Back** to close the picker. |
| Mute or unmute the background | Select the speaker icon. |
| Reveal hidden icons | Press a direction or **OK** once. Press again to act. |
| Return from an external player | Press **Home** if Meeru TV is your default launcher. |

Meeru TV remembers the selected background and mute setting. It keeps the screen awake while Home is visible
and stops background playback when you open another app.

When you switch backgrounds, the current video keeps playing while Meeru TV checks the next playlist.
If the check fails, the current camera stays on. If playback stalls, the player tries to reconnect.
After two unsuccessful attempts to start a new stream, it returns to the previous camera.

## Build and try it

You'll need an Android TV device running Android 8.0 or later (API 26+), JDK 17, Android SDK Platform 34,
Build Tools 34.0.0 and Android SDK Platform-Tools. Set `ANDROID_HOME` to the SDK directory.
The first build needs internet access to download dependencies.

Run the Gradle wrapper from the repository root.

**Windows PowerShell**

```powershell
.\gradlew.bat testReleaseUnitTest lintRelease assembleRelease
```

**Linux or macOS**

```sh
./gradlew testReleaseUnitTest lintRelease assembleRelease
```

The APK is written to `app/build/outputs/apk/release/app-release.apk`. The release build uses your local
debug key for sideloading. Configure your own signing key before distributing an APK. Keep keys outside Git.

Enable debugging on the TV and authorize your computer. Replace `SERIAL` with the device ID from `adb devices`.

```sh
adb devices
adb -s SERIAL install -r app/build/outputs/apk/release/app-release.apk
adb -s SERIAL shell am start -n dev.meerutv.home/com.gathin.tvhome.MainActivity
```

Try the remote, video and sound before changing the default Home app. If your TV supports launcher selection,
choose **Meeru TV** in its Home app settings. Keep the original launcher enabled so you can switch back.

## Customize the home screen

- **Favorite apps.** Edit `dock_apps` in [config.xml](app/src/main/res/values/config.xml) before building.
  The launcher skips packages that aren't installed.
- **Home weather.** The default city is Saint Petersburg, Russia. Change `HOME` in
  [Conditions.java](app/src/main/java/com/gathin/tvhome/Conditions.java) to your latitude and longitude.
- **Camera weather.** Each entry supplies its own coordinates and time zone. Underwater views show nearby
  air temperature. Panoramic views use approximate locations.

The weather panel sends the configured coordinates to [Open-Meteo](https://open-meteo.com/) every 15 minutes
and requests uncached locations when you switch cameras. It shows temperatures in Celsius and hides readings
older than one hour. Weather data is provided under [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/).

## Add an HLS camera without rebuilding

Launch the app once. Create a UTF-8 file named `cameras.tsv` with one camera per line and **tabs** between fields.
The example below uses a placeholder URL. Replace it with an HTTPS playlist you have permission to play.

```tsv
pier	Europe/Oslo	https://example.org/pier/live.m3u8	Harbor pier	69.65,18.96	HLS
```

| Field | Value |
| --- | --- |
| 1 | Unique ID using letters A–Z or a–z, digits, hyphens or underscores |
| 2 | IANA time zone |
| 3 | Direct HTTPS playlist URL with a path ending in `.m3u8` |
| 4 | Display name |
| 5 | Latitude and longitude separated by a comma |
| 6 | `HLS` |
| 7 | Optional HTTPS thumbnail URL |

Copy the file to the TV, then reopen the camera picker.

```sh
adb -s SERIAL push cameras.tsv /sdcard/Android/data/dev.meerutv.home/files/cameras.tsv
```

This replaces the previous custom file. Keep all your extra cameras in it. The picker appends valid entries
to the built-in catalog and skips duplicate IDs and URLs. Push an empty file to restore the built-in list.
Keep passwords and temporary access tokens out of the file.

## Credits and license

Meeru TV is an independent modification of the
[CleanYourTV launcher](https://github.com/Gathin23/cleanyourtv/tree/3e06c1b2e731aff1b9f5d169c59d9e4d4a3fe4be/launcher).

- [MIT license](LICENSE)
- [Outfit font license](FONT-LICENSE-OFL.txt)
- [Fluent Emoji icons license](ICONS-LICENSE-FLUENT-EMOJI.txt)

Streams and previews belong to their respective owners. Use only sources you have permission to play.
Availability depends on the provider and can change over time.
