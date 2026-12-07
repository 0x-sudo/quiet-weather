# Quiet Weather

A small, calm weather app for Android.
Built with Material 3 Expressive.

## Features

- Current weather, hourly and 16-day forecast
- Air quality, UV, pollen, sun and moon
- Weather map: radar, rain forecast, satellite, wind, warnings
- Tap the map to see the weather at any place
- Saved places and current location
- Small home screen widgets
- Follows your phone's colors and theme

## Privacy

- No account
- No ads
- No tracking
- No Google Play Services

The app talks only to the weather and map services listed below.

## Requirements

- Android 8.0 or newer
- 64-bit ARM phone (arm64-v8a)

## Build

You need:

- JDK 17 or newer
- Android SDK Platform 37.2 and Build Tools 37.0.0

Then run:

```sh
./gradlew :app:assembleRelease
```

The APK is in `app/build/outputs/apk/release/`.

Local builds use the debug key unless you set a release key.

## GitHub releases

Add these repository secrets for your Android release key:

- `ANDROID_KEYSTORE_BASE64`: the keystore file encoded as Base64
- `ANDROID_KEYSTORE_PASSWORD`: the keystore password
- `ANDROID_KEY_ALIAS`: the key alias
- `ANDROID_KEY_PASSWORD`: the key password

Keep a backup of your release key. Use the same key for updates.
Bump the app version in `app/build.gradle.kts` for each new release.
Push a tag such as `v0.1.0` to build `quiet-weather.apk` and attach it to a draft release.
Review the draft before publishing.

## Data and credits

- Weather: [Open-Meteo](https://open-meteo.com) (CC BY 4.0)
- Radar: [RainViewer](https://www.rainviewer.com)
- Rain forecast: [ECCC GeoMet](https://eccc-msc.github.io/open-data/)
- Satellite: [NASA GIBS](https://nasa-gibs.github.io/gibs-api-docs/)
- Warnings: [NWS](https://www.weather.gov), [MeteoAlarm](https://meteoalarm.org)
- Map: [OpenFreeMap](https://openfreemap.org), [OpenMapTiles](https://openmaptiles.org), © [OpenStreetMap](https://www.openstreetmap.org/copyright) contributors
- Map engine: [MapLibre](https://maplibre.org) (BSD)
- Font: Google Sans Flex (OFL 1.1)
- Icons: Solar Icons by 480 Design (CC BY 4.0)

Full license texts are in `app/src/main/assets/licenses/`.

## License

App code: [MIT](LICENSE).

Some free services allow personal use only.
Check their terms before you publish the app.
