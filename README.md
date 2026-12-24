# Mapa de señal (Signal Map) for Android

English · [Español](README.es.md)

Walk around your home with your phone's camera. The app rebuilds the floor plan, with walls and
furniture and their measurements, and overlays a heatmap of your Wi-Fi, 4G and 5G signal.

Tested in simulation. Built for the Samsung Galaxy A16 5G, which supports ARCore and
camera-based depth (Depth API).

## Requirements

- Android 10 (API 29) or later.
- A device that supports ARCore. Devices with the Depth API give the best results.
- Google Play Services for AR.

## Install

1. Download `MapaSenal.apk` from the [latest release](https://github.com/juanma-pacheco/mapasenal/releases/latest)
   (or build it, see [Building](#building)) and open it on your phone.
2. Android asks for permission to "install unknown apps" from whichever app you open it with
   (Files, Chrome…). Allow it for that app.
3. If prompted when you open the app, install or update **Google Play Services for AR** from the
   Play Store.
4. Grant camera and location access. Android requires location permission to read which 4G/5G
   cell you are connected to. The app does not use GPS and sends nothing to the internet.
5. Keep the phone's location setting (the system-wide toggle) on while you measure.

## Language

The app follows the phone's language: Spanish (Castilian) if the phone is in Spanish, English
otherwise. To change it, open **Language** in the top bar of the main screen and pick the
phone's language, Español or English. The report (`informe.txt`) and the exported 3D viewer use
the same language.

## Measuring

1. Tap "New measurement". Move the phone slowly for a few seconds until the
   "Looking for reference points" notice disappears.
2. Walk slowly through your home holding the phone in front of you at chest height. Point it at
   walls, floor and furniture, and tilt it up and down now and then so that walls are seen from
   floor to ceiling.
3. The minimap in the bottom-left corner shows the areas already seen in grey and your path in
   blue. Go back to any areas that still look empty.
4. Good lighting and walls with some detail help. A plain white wall seen up close is harder.
5. Do not leave the app while measuring. When you come back, tracking may restart.
6. Tap "Finish and process". The floor plan appears in a few seconds.

## Results

- Heatmap selector: **Wi-Fi**, **4G**, **5G** or **Plan** (floor plan only). A technology
  is greyed out when it has fewer than 5 measurements. For 4G and 5G a second row picks the
  quantity: RSRP / RSRQ / SINR for 4G, SS-RSRP / SS-SINR for 5G (whichever your phone reported).
- Colours go from red (bad) to green (good). The mark on the legend shows the "bad" threshold
  (for example −67 dBm for Wi-Fi, the minimum recommended for Wi-Fi calling).
- The coloured area fades the farther it is from a real measurement.
- Furniture is numbered and drawn with its bounding box. The text below lists length × width and
  height. Dashed outlines are surfaces with open space underneath (tables, shelves).
- At the bottom, a summary shows the median, minimum, maximum and the share of measurements below
  the threshold, plus the 4G/5G cells used (PCI, EARFCN, band, CI, TAC). This is useful when
  filing a complaint with your carrier.
- "View in 3D" opens a 3D view of the place: the point cloud coloured with the
  camera's photos, plus the path walked. Drag to rotate, pinch to zoom, and lower the maximum
  height to look inside without the ceiling. Plain walls with no texture do not show up, because
  the camera cannot measure how far they are. Captures made before version 1.6 have no colour
  and are shown coloured by height.
- "Save images" saves a PNG of each map to Pictures/MapaSenal.
- "Export data" writes a zip with everything to Downloads/MapaSenal:
  `session.json` with the measurements and the path, `voxels.bin` with the 3D point cloud, the PNG
  images, `informe.txt` (the report), `nube.ply` with the coloured point cloud (opens in MeshLab,
  CloudCompare, Blender or web viewers) and `vista_3d.html`, the same 3D view, which opens in any
  browser without an internet connection.
- The zip also has a `debug` folder with a debugging log of the capture, so problems such as a
  path that drifts or walls that are not detected can be analysed off the phone. It has every
  AR frame's camera pose as ARCore reported it at the time, each anchor's creation and every
  correction, the phone's motion sensors (accelerometer, gyroscope, magnetometer, rotation
  vectors, gravity), barometer and ambient light, one camera photo and one raw depth image (with
  confidence) per second, the detected planes and the tracking points. The `DebugRecorder` class
  describes the files. **The photos show the rooms you measured**: keep that in mind before
  sharing the zip. A one-minute capture adds about 5–10 MB.

## Expected accuracy

- Walls: positioned to within a few centimetres if they were seen well.
- Furniture: length, width and height to within ±5–10 cm. Tall furniture against a wall
  (wardrobes close to 2 m high) may be merged into the wall.
- Camera depth is used up to 3.5 m; its error grows quickly with distance, so anything farther
  away is discarded.
- The modem reports mobile signal every 1–2 s. On 5G NSA, some phones do not report every 5G
  value.

## How it works

- `core/AnchoredCapture`: AR tracking drifts and ARCore corrects it in jumps when it recognises a
  place it has seen. Points, path and readings are stored relative to ARCore anchors (one per metre
  walked), which ARCore moves when it corrects its map, and are turned into world coordinates with
  the anchors' final poses. That way corrections also apply to what was captured before them.
  Only anchors ARCore is tracking receive new data.
- `core/FrameJumpDetector`: if ARCore loses its bearings (for example with the camera close to a
  plain wall) it can carry on with a new map rotated tens of degrees, and the anchors of the old
  map are left behind. The gyroscope compares the turn ARCore reports between frames with the real
  one; on a jump, the anchors left behind are moved with the estimated change until ARCore
  recognises them again. The capture screen warns when the camera sees too little texture.
- `capture/DepthCollector`: ARCore raw depth (up to 3.5 m, each image placed with the camera pose of
  the moment it was taken) → 3D points → 5 cm voxels, plus tracking points and detected planes.
- `capture/SignalSampler`: reads Wi-Fi and mobile network every 0.5 s and ties each reading to the
  current AR position.
- `core/MapBuilder` (plain Java, no Android dependencies):
  1. finds floor and ceiling from a height histogram; if the floor is not at the same height
     everywhere (steps, a lower patio, vertical drift) it measures it in 1 m zones, starting from
     the height the phone was carried at there, and refers every point to the floor under it;
     it also measures how thick the floor comes out
     (camera depth gives a floor several centimetres thick) so that noise is not taken for furniture;
  2. on a 10 cm grid, marks a cell as wall if it is occupied almost up to the ceiling (2.2 m is enough under
     high office ceilings), or as an
     object if it sits on the floor and is seen at least half as often as the floor under it;
  3. extracts walls as segments (iterative Hough transform, aligned to the dominant orientation,
     with closed corners), merges the two faces of a thick wall into one, and opens a gap where
     the walked path goes through a wall (a door);
  4. groups objects into connected components (large groups are split at one-cell bridges) and
     measures them on the 3D points with an oriented bounding box (height: 97th percentile of the
     points, so a few stray points near the ceiling do not count); boxes the path goes through are
     dropped;
  5. builds the heatmap by inverse-distance weighting, with a distance that penalises crossing
     walls, clipped to the inside of the home.
- `app/src/test`: JUnit tests. They run the processing on a simulated house (`SyntheticHouse`) and on
  five real recordings (anonymised: no cell or Wi-Fi identifiers, no device, operator or dates).
- `tools/SyntheticTest.java`: runs the simulated house and draws the maps as PNG.

## Building

How the code is organised, testing without the Android SDK, the export format and the analysis
tools are described in the [developer guide](docs/DEVELOPMENT.md).

Open the folder in Android Studio, or, with the Android SDK installed:

    ./gradlew assembleRelease

GitHub Actions runs the unit tests and Android Lint on every push and pull request (lint errors fail
the build; warnings show up as annotations). If they pass, it builds the APK (download it from the run's artifacts). Pushing a
`v*` tag also publishes a release with the APK attached. The release key comes from the
`KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS` and `KEY_PASSWORD` repository secrets;
without them the APK is signed with the debug key.

Unit tests and lint:

    ./gradlew testDebugUnitTest lintDebug

To draw the simulated house on your computer (only needs a JDK):

    javac -d build/test app/src/main/java/app/mapasenal/core/*.java \
        app/src/test/java/app/mapasenal/core/SyntheticHouse.java tools/SyntheticTest.java
    java -cp build/test SyntheticTest

## License

[MIT](LICENSE)
