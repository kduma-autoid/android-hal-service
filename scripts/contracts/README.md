# HAL hardware contract checks

Run from the repository root with JDK 21, the Android SDK (36.1) and Node 22.

```sh
npm --prefix docs/site ci
./gradlew :plugins:mlkit:plugin-mlkit-scanner-camera-lib:testDebugUnitTest --tests '*DescriptorExportTest'
node scripts/contracts/baseline.mjs plugins/mlkit/plugin-mlkit-scanner-camera-lib/build/exports/testDebugUnitTest/mlkit.scanner.camera.json
```

The reference at 5f65e6b3 covers 5 public interfaces, 26 plugins, 509 commands and 85 events.
The compact documentation inventory occupies 193,310 UTF-8 bytes. This measures the full
source catalog including paths and example values. A device's filtered `system.describe`
depends on its hardware and grants. The second measurement uses an actual plugin payload
serialized on the Android library's unit test classpath, without an emulator.

Each TSV row records a kind, owner, name, permission, experimental status and super access.
Provider rows record plugin, interface, priority and features. The reference deliberately
excludes demo entries. Review diffs before accepting an API change with
`node scripts/contracts/baseline.mjs --write`. The regular check is read-only.
