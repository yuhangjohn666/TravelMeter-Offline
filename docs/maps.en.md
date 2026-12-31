# Integrating the AMap Android SDK in a private copy

[Home](../README.en.md) · [简体中文](maps.md)

The public app only renders local maps. These instructions explain how to build your own integration. Setting a key alone has no effect. Make a separate private copy with no push remote pointing to the public project. Keep credentials, signing files, build logs and keyed APKs private.

## 1. Register an Android key

Test the offline build first. Choose a distinct applicationId for your copy. Run `./gradlew :app:signingReport` for the debug certificate SHA-1. Verify the actual installed certificate for release builds. Never share keystores or passwords.

Create an application in the [console](https://console.amap.com/). Follow the [Android key guide](https://lbs.amap.com/api/android-sdk/guide/create-project/get-key), select Android and register the actual applicationId and matching signing certificate SHA-1. Debug and release certificates can differ. Review [terms](https://lbs.amap.com/pages/terms/) and [pricing](https://lbs.amap.com/pages/base_service_price).

## 2. Configure only your private build

Use the [official setup guide](https://lbs.amap.com/api/android-sdk/guide/create-project/android-studio-create-project) to select and pin a compatible map SDK version. Follow its permission, native library and shrinking instructions. Declare android.permission.INTERNET under the manifest root for online tiles. Put `PRIVATE_MAP_KEY=your_value` in your user home directory's `.gradle/gradle.properties`. Merge these examples into your private project.

```kotlin
// app/build.gradle.kts • private copy only
android {
    defaultConfig {
        manifestPlaceholders["mapKey"] =
            providers.gradleProperty("PRIVATE_MAP_KEY").orNull
                ?: error("Set PRIVATE_MAP_KEY outside the repository")
    }
}
```

```xml
<!-- Inside <application> in app/src/main/AndroidManifest.xml -->
<meta-data android:name="com.amap.api.v2.apikey" android:value="${mapKey}" />
```

Local injection keeps the value out of Git. A compiled Android client can still expose it. Restrict the package and signing certificate, monitor usage and rotate an exposed key. Keep server credentials off the device.

## 3. Connect the renderer

1. Inspect [MapBackend.kt](../app/src/main/kotlin/cn/travelmeter/MapBackend.kt) and [MapData](../app/src/main/kotlin/cn/travelmeter/MapPage.kt). Keep LocalMap(data) available when consent is declined, connectivity is unavailable or loading fails.
2. Follow the [privacy checklist](https://lbs.amap.com/api/compliance-center/check-and-reference/sdkhgsy). Explain data use and record actual consent with the SDK privacy APIs before initializing the map. Host [MapView](https://lbs.amap.com/api/android-sdk/guide/create-map/show-map) in Compose AndroidView. Forward lifecycle events, save state and release resources. Reuse the view between fixes.
3. Keep matching, storage and exports in WGS84. Apply the [official coordinate converter](https://lbs.amap.com/api/android-sdk/guide/computing-equipment/coordinate-transformation/) at the display boundary to the marker, segmented track, railways and facilities where required. Cache static geometry and avoid double conversion. Update visible overlays as the camera moves. Suspend follow mode on drag.
4. Test declined consent, airplane mode, network loss, rotation and historical tracks. Check alignment at known stations. For authentication failures, verify the merged manifest, applicationId, certificate and service permissions. Redact keys from issue reports.
