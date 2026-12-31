# TravelMeter Offline

[简体中文](README.md) · **English** · [Add your own map SDK](docs/maps.en.md) · [Data and licenses](NOTICE.md)

An Android 8.0+ speedometer and trip recorder for passengers. See ground speed, acceleration, ellipsoidal height and likely rail segments on a local vector map. No account or API key is required. The app requests no Internet permission. The app interface is in Simplified Chinese.

## For railfans and frequent travelers

- **Identify tracks from the window.** Leaving Beijing South, which line runs alongside yours? Select 火车 (train), follow station names and bridge or tunnel alerts, then tap the location status for match confidence. Speed works beyond the mapped network.
- **Explore before boarding.** Expand the map, open 线路 (lines) and search for 丰沙. Trace the route from Beijing Fengtai through Sanjiadian and Yanchi toward Guanting. Or search for S2 and tap 八达岭 (Badaling) to inspect nearby tracks.
- **Revisit a ride.** Where did the train reach its peak speed? Did it slow down on a bridge? Compare the passage times with your speed chart and full track. Commuters and long-distance travelers can also save routes and journey times.

## China rail layer · Beijing example

Version 0.7.3 combines **710 catalog entries** across mainland conventional, high-speed, intercity and suburban rail, plus passenger rail in Hong Kong and Macao. This count includes segments, connectors, shared services and pending projects. Start at national scale for the main corridors. Zoom into Beijing or select a route to reveal short connections, stations and branches.

### Offline build

| Railway catalog | Beijing junctions | Live bridge alert |
|:---:|:---:|:---:|
| ![Railway catalog](docs/screens/offline-catalog.png) | ![Beijing junctions](docs/screens/offline-beijing.png) | ![Live bridge alert](docs/screens/offline-live.png) |

These Android emulator screenshots show the public build. Explore local vector maps, search for stations and record journeys without a network connection. Select an image for the full-size view.

### Adding an AMap basemap

AMap provides road and place labels underneath TravelMeter’s local tracks and stations. **The public build is offline only.** See the [private integration guide](docs/maps.en.md).

In Daxing, the Beijing–Shanghai conventional and high-speed lines are distinct. In contrast, the Beijing–Xiong’an intercity and Beijing–Hong Kong high-speed routes share some track. Two labels need not mean two sets of tracks. TravelMeter considers recent movement and heading, but a location on shared track cannot identify a specific train service.

| Explore Beijing | Examples |
|---|---|
| Conventional | Fengtai–Shacheng, Beijing–Baotou, Beijing–Yuanping, Beijing–Guangzhou, Beijing–Shanghai and Beijing–Kowloon |
| High-speed | Beijing to Zhangjiakou, Harbin, Shanghai, Guangzhou and Hong Kong |
| Intercity | Beijing to Tianjin, Xiong’an, Tangshan and Binhai |
| Suburban | S2, Sub-Center, Huairou–Miyun and Tongzhou–Miyun |
| Junctions and test tracks | Beijing underground cross-city link, Xichang, Fengshuang, Northwest Ring and the Beijing railway test loop |

## Revisit a Beijing–Tianjin intercity trip

In this **simulated run**, the live view identifies the Liangshui River bridge. Save the journey and open the **2.83 km** entry in 历史旅程 (history) to see its **231.5 km/h** peak, timestamps and matched segments. Recording stopped on the bridge, so the exit time remains unconfirmed.

| Saved journeys | Route and facilities | Inspect a sample |
|:---:|:---:|:---:|
| ![Saved journeys](docs/screens/offline-history.png) | ![Route and facilities](docs/screens/offline-detail.png) | ![Inspect a sample](docs/screens/offline-speed.png) |

Open 数据分析 (analysis) and tap the descending part of the speed chart. The reading at **08:56:06** was **178.2 km/h**. Tap 原始值 for raw readings. Scroll down for [acceleration and GNSS ellipsoidal height](docs/screens/offline-height.png). Return to trip details for the full track or export GPX and CSV. These values illustrate the app and do not measure an actual train’s performance.

## Build and install

Open the repository root in Android Studio, select JDK 17, install Android SDK Platform 35, sync Gradle and run app. For a terminal build set ANDROID_HOME. The first build downloads dependencies. On Windows replace `./gradlew` with `.\gradlew.bat`.

```sh
git clone https://github.com/yuhangjohn666/TravelMeter-Offline.git
cd TravelMeter-Offline
./gradlew :core:test :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
```

Install `app/build/outputs/apk/debug/app-debug.apk`. If another build uses the same package with a different signature, export your trips first and consider changing applicationId in your copy for a side-by-side install. Uninstalling deletes local data.

## Your first trip

1. **Get a fix.** Enable system location, tap the status below the speed and grant precise location while using the app. Try outdoors or beside a window. Speed works away from railway lines and before recording. Tap the status for coordinates, accuracy, satellites and matching details.
2. **Choose a mode.** Tap 汽车 (car), 火车 (train) or 飞机 (plane). Plane mode zooms out and shows GPS ground speed. With automatic switching enabled, ten continuous seconds above 150 km/h can switch car to train. At least 500 km/h for ten seconds can switch car or train to plane. Both require reliable native speed and consistent movement. Manual readings cannot trigger a switch.
3. **Explore.** Drag and pinch the map. Tap the crosshair to follow again. The second dock button rotates the display. Expand the map and tap 线路 to find a line or station, for example S2. Dashed orange segments were pending at the snapshot date and are excluded from matching. Parallel and shared tracks can remain ambiguous. Tap a facility to inspect its known attributes and source.
4. **Record.** Tap 开始旅程 to start. Allow notifications for the stop control. Tap 结束旅程 to save locally. The clock opens 历史旅程 (history). Open a trip for the full track, segments, bridges, tunnels and mode changes. In 数据分析 (analysis), tap a chart to inspect a sample or select 原始值 for raw readings.
5. **Export.** GPX separates valid track segments at gaps. CSV includes raw samples, displayed speeds and quality flags. Exports contain precise locations. Check the destination before sharing, as the system picker may offer cloud storage.
6. **Import.** After recording, expand the map and open 数据包. Import a WGS84 GeoJSON FeatureCollection or GeoJSONL with one Feature per line, longitude first. This replaces the supplemental pack only. Restore the Beijing sample at any time. Built-in railways and trips remain intact.

## Tunnels and missing readings

A dash means speed is unavailable. Network and cached locations give position context only. Native speed in m/s is multiplied by 3.6. Speed estimated from displacement is labeled separately. Acceleration requires consecutive valid readings. GNSS height is relative to the WGS84 ellipsoid.

Tap the digits or 手动设速, enter the onboard display reading, adjust by ±1 or ±5 and tap 应用速度. The label 手动参考 identifies this reference. Automatic recovery takes three reliable satellite speed samples when enabled. Tap 恢复自动 to resume immediately. Manual notes never fill gaps or change measured distance, top speed or acceleration.

## Speed effects

![Emulated speed effects for car, train and plane](docs/screens/v073-modes.png)

Each threshold must be exceeded in km/h. A missing or low reading leaves a soft sky-blue glow. Streaks move left, accelerate and develop longer tails up to the final band.

| Mode | Trails | Lavender | Glacier | Dawn | Silver-blue |
|---|---:|---:|---:|---:|---:|
| 汽车 · Car | 60 | 80 | 95 | 105 | **115** |
| 火车 · Train | 120 | 160 | 250 | 300 | **340** |
| 飞机 · Plane | 290 | 300 | 340 | 380 | **800** |

Preview while stationary using manual speed. In car mode 115.0 keeps dawn colors and 115.1 activates the final band. Here is the same simulated speed in all three modes.

![Same speed, three modes](docs/screens/v073-same-speed.png)

See [SpeedEffects.kt](app/src/main/kotlin/cn/travelmeter/SpeedEffects.kt) for thresholds and [SpeedSky.kt](app/src/main/kotlin/cn/travelmeter/SpeedSky.kt) for gradients and streaks. These visual thresholds do not indicate speed limits or actual flight phases. Map coverage and dates vary. Do not rely on the app for navigation or driving decisions.

Original code uses the [MIT License](LICENSE). Map data © [OpenStreetMap contributors](https://www.openstreetmap.org/copyright) under ODbL 1.0. See [credits](NOTICE.md).
