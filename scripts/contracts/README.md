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
excludes demo entries. Keep this snapshot immutable. Record new operations in `additions.tsv` for review.
The migration adds the two software installation error callbacks already emitted by TMS.

## Building the annotation-based catalog

Run `./gradlew validateHalDescriptors generateHalCatalog generateHalSchemas` after changing a migrated module.
The exporter consumes only the declared modules' host-test artifacts, validates their union, writes
`generated/hal/catalog.json` and per-operation JSON Schema, and prints additions, removals and edits.
Check in these files with the declarations. The coverage check compares every original operation against the generated catalog.
The four device and stability projections live under the exporter's build directory.

Run `scripts/contracts/check-negative.sh` to verify that compilation rejects duplicate HAL names, repeated fields, unsupported signatures and unbound interface aliases.
The normal fixture checks inherited handlers, repeatable input fields, multiple named examples,
dispatch and validation. Export does not need to construct a receiver.
