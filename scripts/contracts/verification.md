# HAL contract v4 integration report

## Public surface

The migration inventory at `5f65e6b3` contains 594 public operations across five interfaces and 26 plugins. All 509 commands and 85 previously declared events are present. The only additions to the public inventory are the existing TMS callbacks `sunmi.tms.software.installError` and `sunmi.tms.software.uninstallError`. These bring the public event count to 87. The checked inventory includes permissions, super access, experimental flags, binding priorities and features. Run `node scripts/contracts/baseline.mjs` to compare them. The demo interface and demo providers are tested, but excluded from the public inventory and Hardware navigation.

### Breaking changes

- Build the service, plugin bundles and clients together. The plugin Binder protocol requires v4 for descriptors. Use the appended `getDescriptorPayload()` transaction and read the returned `HalPayload` once. The old string slot is reserved and fails if called.
- `system.describe` now returns `schemaVersion: 1` and `detail`. The default `full` detail includes shapes, named examples and domain errors. Select `{"mode":"summary"}` to discover accessible operations without transferring that metadata. The response field `mode` in a merged catalog describes connection state.
- Read `examples[].input`, `examples[].output` or `examples[].payload` as JSON values. A missing output schema denotes a command without a declared result body. The older three string example fields have been removed. Handwritten descriptor constructors need to migrate to the [annotation API](../../docs/site/content/guides/creating-a-plugin.md).
- The registry validates before acquiring the execution policy. A malformed payload, unknown field in a closed object, missing required field or ambiguous alternative is a bad request. Callers that relied on coercion should send the declared JSON types.

## Verification

Run the Gradle tasks and inventory checks in [README.md](README.md). The export includes 603 operations with demos. `node scripts/contracts/forms/verify.mjs` compiles 920 schemas and checks 927 input, output and event examples plus 859 negative cases. `node scripts/contracts/forms/test.mjs` exercises the same form bundle in Chrome. The read-only workflow also regenerates both SDKs and the standalone bundle, checks for drift, compiles all eight service variants and runs the repository unit tests. Inspect each job result for the revision being reviewed.

| Projection | Contracts | Operations | File bytes | Compact UTF-8 bytes |
| --- | ---: | ---: | ---: | ---: |
| Generic stable | 13 | 104 | 278,983 | 85,458 |
| Generic development | 13 | 104 | 278,983 | 85,458 |
| Sunmi stable | 27 | 430 | 950,211 | 283,719 |
| Sunmi development | 35 | 603 | 1,240,890 | 376,488 |

These are static build projections including shared models. On the Linux build VM, parsing the compact full catalog 50 times with Node during a concurrent Gradle build averaged about 18 ms per parse. This is a host-side smoke measurement. Device latency and filtered wire sizes depend on installed plugins and grants. The ML Kit host test exported an 11,765-byte plugin descriptor without constructing a camera.

## Device checks still required

- Pair the v4 host and a separate provider APK. Check lifecycle, descriptor streaming and handover across processes, including a payload over the inline threshold.
- Exercise each interface with available providers, including selector overrides and unavailable features. Compare real event and result payloads to the declared shapes, especially vendor-dependent RFID, TMS, scanner and NFC data.
- Verify camera permissions and cancellation on each decoder. Test lock contention, disconnect and reconnect for the drawer, light and printer with real peripherals.
- Compare cold and warm catalog latency, memory and transport limits on the supported Android devices. JVM fixtures and browser form validation cannot establish device behavior.
