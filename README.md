# Gravity Log

Gravity Log is an Android app for measuring and logging local gravitational
acceleration, `g`. It uses the phone's three-axis accelerometer and can tag
each reading with coordinates and a city and country.

## Download

[Download the Android APK](https://github.com/mhasan08/GravityLog/releases/latest)

On the release page, download the signed `.apk` file under **Assets** and
open it on a device running Android 13 or later.

## Build and run

1. Open the `GravityLog` project folder in Android Studio.
2. Select **JDK 21** as the Gradle JDK and install **Android SDK Platform 35**
   if prompted.
3. Select an Android 13 or later device, such as a Pixel 7 Pro, and click
   **Run**.

With the Android SDK configured, you can also build from the project root:

```bash
./gradlew assembleDebug
```

The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`.

## Take a reading

1. Tap **Measure and save**. Grant precise location if you want a GPS tag.
2. Put the phone on a firm surface. The app waits three seconds, then averages
   the magnitude of the acceleration samples over ten seconds. The result is
   reported in m/s².
3. Open **Details** under a saved reading to see its sample count, sample
   standard deviation, and any available location data. Use **Export CSV**
   to save a copy of the readings.

The sample standard deviation describes the spread of the samples within one
run. The estimate can also be affected by movement and accelerometer
calibration.

## Location and data

Readings are stored in SQLite on the device. If the phone gets a satellite
GPS fix while offline, the app can still save the coordinates. Android's system
geocoder may need internet access to look up the city and country. If no
location fix is available, the app saves the gravity reading and timestamp.

Made by MH.
