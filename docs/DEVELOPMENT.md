# Developer guide

How the app is put together, how to test and debug it without the Android SDK, and the traps
already found. For installing and using the app see the [README](../README.md).

## Stack

- Android, **Java 17**, no Kotlin and no AndroidX. AGP 8.13, compileSdk/targetSdk 35, minSdk 29.
- ARCore 1.58 (`com.google.ar:core`): motion tracking, anchors, planes and raw depth.
- UI built in code (no layout XML). Package `app.mapasenal`.

## Code map

- `core/` — **pure Java**, no Android imports, so it runs and is tested on a desktop JDK.
  - Capture model: `VoxelCloud` (5 cm voxels with hit counts, backed by `LongIntMap`),
    `AnchoredCapture` (voxels stored relative to ARCore anchors, so relocalisation moves them),
    `FrameJumpDetector` (compares the gyroscope yaw with ARCore's camera yaw to catch ARCore
    continuing in a rotated map).
  - Floor plan: `MapBuilder` → `MapResult` (grid, walls, objects, heat maps), `LocalFloor`,
    `WallSegment`, `DetectedObject`, `MapRaster`, `Colormap`.
  - Signal: `Metric` (Wi-Fi RSSI, 4G RSRP/RSRQ/SINR, 5G SS-RSRP/SS-SINR, each with its
    technology, unit, colour scale and "bad" threshold), `Tech` (Wi-Fi, 4G, 5G), `MetricStats`,
    `Sample`.
  - Output: `MapReport` (the text report, `informe.txt`), `Lang` (Spanish/English text and number
    format of the report), `Format`, `Cloud3D`/`ColorCloud` (PLY file and 3D viewer page).
- `capture/` — `SignalSampler` (TelephonyManager/WifiManager every 500 ms), `DepthCollector`,
  `CameraColors`, `HeadingSensor`, `DebugRecorder` (the `debug/` folder of an export),
  `SessionStore` (save, load, zip), `Viewer3D`.
- `ui/` — `SplashActivity` (launcher), `MainActivity`, `CaptureActivity` (GL + ARCore),
  `ResultActivity`, `ViewerActivity` (WebView), `MapRenderer` (heat-map PNG with legend),
  `MiniMapView`, `ZoomImageView`, `SystemBars`, `AppLanguage`, `BaseActivity`.
- `assets/vista_3d.html` — offline WebGL viewer template, filled by `Cloud3D.viewerHtml` with
  `__TITLE__ __POINTS__ __COLORS__ __PATH__ __COLORING__ __LANG__`.

## Floor-plan pipeline

`MapBuilder.build(cloud, samples, path, floorHint, params, progress)`; progress reports a
`MapBuilder.Stage` and the UI shows it in its language.

1. **Reliable voxels**: seen at least twice.
2. **Floor**: `LocalFloor` estimates the floor on 1 m tiles around the walked path. If the walked
   tiles differ by more than `floorLevelsMin` (0.15 m), e.g. a garden down a few steps, each point
   is measured from the highest neighbouring floor not above it. Otherwise a single floor from
   the height histogram. The floor thickness (`floorTop`, 0.06–0.20 m) adapts to the depth noise.
3. **Ceiling** from the histogram (falls back to a default when not seen).
4. **Grid** of 10 cm cells: unknown, free, wall or object. A cell is an object only if it has at
   least `objectFloorRatio` (0.5) times as many hits above the floor as on it, so floor noise does
   not become furniture.
5. **Walls**: Hough lines over tall columns. A wall must reach `min(wallMaxTop = 2.2 m,
   ceiling − margin)`, so walls under high office ceilings still count. Then `mergeParallel`
   joins the two faces of a wall, `snapCorners` closes corners and `splitAtPath` opens a gap
   where the walk goes through (a door).
6. **Objects**: connected groups; groups larger than 2 m² are split by eroding to their cores and
   growing back; mostly empty boxes are dropped; height is the 97th percentile (a few stray points
   near the ceiling do not count); boxes the path crosses for 1 m or more are dropped.
7. **Signal**: inverse-distance interpolation per metric that does not leak through walls and
   fades with the distance to the nearest real sample; stats per metric.

## Heat-map selector

`ResultActivity` shows **Wi-Fi · 4G · 5G · Plan**. A technology can be chosen when one of its
metrics has at least `MapResult.MIN_MAP_SAMPLES` (5) real samples (`canMap(Tech)`,
`mapMetrics(Tech)`). The result opens on Wi-Fi, else 4G, else 5G (`defaultMetric()`). If the
technology has several metrics, a second row chooses RSRP / RSRQ / SINR.

## Languages

- `res/values/strings.xml` is **English** (default) and `res/values-es/strings.xml` Spanish.
  Keep both with the same keys: lint `MissingTranslation`/`ExtraTranslation` are errors.
- `AppLanguage` stores the choice (phone language, Spanish or English) and every activity extends
  `BaseActivity`, which applies it in `attachBaseContext`. Activities set their title
  explicitly, because manifest labels are resolved in the system language.
- Text produced in `core` (report, object descriptions) goes through `Lang`; `MapReport.badShare`
  recognises both languages.
- The 3D viewer takes its language from the URL (`#lang=en`) or from `__LANG__`, baked in when the
  file is written.
- Export file names (`informe.txt`, `mapa_*.png`, `vista_3d.html`, `nube.ply`) stay as they are:
  they are a data format.

## Window insets (Android 15+, targetSdk 35)

Apps are drawn edge to edge. With the **platform** action bar, the content view starts at the top
of the screen, under the status bar *and* the title bar, and the top `systemBars` inset it
receives already includes both. `SystemBars.padBelowTitleBar` pads by the insets alone and returns
`WindowInsets.CONSUMED`, so children such as the 3D viewer's WebView do not apply them again (it
would add them as `safe-area-inset-top`). Do not add `?android:attr/actionBarSize` on top: that
counts the title bar twice. Full-screen activities use `SystemBars.observe`.

## Icon and splash

The logo (a floor plan filled with a heat map, an access point with its waves) is
[`docs/logo.svg`](logo.svg), on the adaptive-icon canvas of 108 × 108 (visible area 18–90).
Android versions: `drawable/ic_launcher_{background,foreground,monochrome}.xml`,
`mipmap-anydpi/ic_launcher.xml` and `drawable/logo.xml` (rounded, for the splash).
`SplashActivity` uses the same background colour as the icon, and on Android 12+ the system
splash has it too, so the two splashes blend into one.

## Testing without the Android SDK

The Gradle build (`./gradlew testDebugUnitTest lintDebug`) needs the SDK. The core and its tests
do not:

    tools/analysis/setup-env.sh /tmp/mapasenal        # JDK 17 + JUnit jars
    tools/analysis/run-core-tests.sh /tmp/mapasenal   # compiles core + tests, runs every *Test

Tests live in `app/src/test/java/app/mapasenal/core/`. `SyntheticHouse` generates scenes;
`RecordedSession.load(name)` loads the real, anonymised measurements in
`app/src/test/resources/sessions/<name>/`. When fixing a map problem, add a test that fails
before the fix.

## Exports and debug data

"Export data" writes `MapaSenal_<date>.zip`:

- `session.json`: app version, depth support, duration, anchors, map jumps, voxel size, floor
  hint, `path` (x, y, z…) and `samples` (time, position, metric values, and an `extra` object with
  Wi-Fi and cell identifiers).
- `voxels.bin`: big endian, `int` magic `MSN1`, `float` voxel size, `int` n, then n × (ix, iy, iz,
  count).
- `informe.txt`, `mapa_*.png`, `nube.ply`, `vista_3d.html`.
- `debug/`: `info.json` (sensors, ARCore version, parameters), `events.csv` (`map_jump` with yaw
  error, step and gap; `anchor_failed`; pause/resume), `frames.csv.gz` (every AR frame: tracking
  state and failure reason, camera and sensor pose, features), `anchors.csv.gz`, `sensors.csv.gz`
  (`grot` = game rotation vector, accelerometer, gyroscope, magnetometer…), `depth.csv` +
  `depth.bin.gz` (16-bit depth in mm + confidence), `images.csv` + `images/*.jpg` (one photo per
  second with pose and intrinsics), `planes.jsonl.gz`, `points.csv.gz`.

**Exports are private**: the photos show the inside of a home or workplace, and `session.json`
holds network identifiers. Never commit an export. To turn one into a test fixture:

    tools/analysis/anonymise.py <export-folder> app/src/test/resources/sessions/<name>

It keeps relative time, positions, signal values and voxels only.

## Analysing a measurement

The Python tools need numpy.

- `tools/analysis/jumps.py`: `DBG=<export>/debug python3 tools/analysis/jumps.py [step]` prints
  the tracking timeline, `map_jump` events and ARCore yaw minus gyroscope heading over time. A real
  map jump is a step in that offset; the detector should fire at each one.
- `tools/analysis/load.py`: loader for the debug tables and depth frames, for your own scripts.
- `tools/analysis/vox.py`: `voxels.bin` reader (height histograms, floor and ceiling).
- `tools/analysis/contact_sheet.sh`: a private tile of the photos (needs ffmpeg).
- `tools/analysis/diag/run-diag.sh <work-dir> <fixtures-root> <name>…`: rebuilds the plan of a
  session with the current code and prints walls, objects, floor, ceiling and the free-floor
  fraction, plus a PNG of the cell types. `LF.java` dumps the per-tile floor.
- `tools/SyntheticTest.java`: draws the simulated house (see the README).

## What ARCore and the depth camera do in practice

Measured on a Galaxy A16 5G (raw depth 160 × 90):

- Depth noise on the floor is 7–10 cm and median confidence is low; only confidence ≥ 15 is used.
- Plain white walls give neither depth nor ARCore planes, so they can be missing from the plan.
- With the camera close to a plain wall or door, ARCore can lose track and continue in a map
  rotated by tens of degrees. In large offices this happened about 20 times in 6 minutes. The
  gyroscope detector catches it and moves the affected anchors.
- When ARCore later relocalises, lost anchors jump back to their true place.
- People in front of the camera are captured as objects.
- Phones stay connected to a far Wi-Fi access point for a few seconds before roaming, so a weak
  patch at the start of a walk can be real.
- With non-standalone 5G, NR values appear in only part of the samples.

Open ideas: per-voxel time to drop people; fewer small boxes in offices; infer plain walls from
the edge of the seen floor; use ARCore's own relocalisation transform for lost anchors.

## Releases

GitHub Actions (`.github/workflows/build.yml`) runs unit tests and lint on every push and pull
request, then builds the APK. Pushing a `v*` tag publishes a release, signed with the key from the
`KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS` and `KEY_PASSWORD` secrets (debug key without
them). To publish: bump `versionCode` and `versionName` in `app/build.gradle.kts`, commit, tag
`vX.Y.Z` and push the tag. Check the signature with `tools/analysis/apk_cert.py MapaSenal.apk`:
an APK signed with another key does not install over the existing app.
