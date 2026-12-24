---
name: mapasenal
description: Working on the MapaSenal ("Signal Map") Android app in this repository - ARCore floor plan plus Wi-Fi/4G/5G heat map. Use when changing the floor-plan pipeline (MapBuilder, walls, objects, floor, LocalFloor), the heat-map selector, languages, splash/icon, window insets, the 3D viewer, when analysing an exported measurement (MapaSenal_<date>.zip, debug folder, map jumps), adding tests or fixtures, or preparing a release.
---

# MapaSenal

Read [docs/DEVELOPMENT.md](../../../docs/DEVELOPMENT.md) first: code map, pipeline, languages,
insets, export format, tools and release process. User docs: README.md / README.es.md (keep
both in step when behaviour changes).

## Rules

- **Exports are private.** They contain photos of homes and workplaces and network identifiers.
  Never commit, upload or quote them; look at photos only locally. Test fixtures are made with
  `tools/analysis/anonymise.py` and only with the owner's consent; recordings of workplaces are
  not added as fixtures at all: write a synthetic test instead.
- No Android SDK is assumed: verify `core` changes with `tools/analysis/setup-env.sh <dir>` and
  `tools/analysis/run-core-tests.sh <dir>`; Android/UI code is verified by CI
  (`./gradlew testDebugUnitTest lintDebug`) and by screenshots from a device. Say which one you
  used.
- A map fix comes with a test that fails on the old code.
- Strings: English in `res/values`, Spanish in `res/values-es`, same keys in both.
- Releases: bump `versionCode`/`versionName`, tag `vX.Y.Z`; after CI, check the APK signature
  with `tools/analysis/apk_cert.py` (must match the fingerprint in that script). Ask the
  maintainer before tagging.

## Analysing an export

1. Unzip into a temporary directory outside the repo; read `informe.txt` and
   `debug/events.csv`.
2. `DBG=<export>/debug python3 tools/analysis/jumps.py` for tracking and map jumps.
3. View the app's `mapa_*.png`; optionally `tools/analysis/contact_sheet.sh` (private).
4. Make a temporary fixture with `tools/analysis/anonymise.py <export> <tmp>/sessions/<name>`
   and run `tools/analysis/diag/run-diag.sh <work-dir> <tmp> <name>`.
5. Reproduce the problem in a test, fix `core`, rerun the core tests.

## Known traps

- Edge to edge (Android 15+): the top inset already includes the platform title bar; pad by the
  insets alone and consume them (`SystemBars.padBelowTitleBar`).
- `LinearLayout` children without LayoutParams are MATCH_PARENT wide: centre text with
  `setGravity`.
- Plain walls give no depth; ARCore may jump to a rotated map near them; people show up as objects.
