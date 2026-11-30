# Screenshot tests (hal-service)

Roborazzi + Robolectric render the UI to PNGs without a device. They are **opt-in**: a plain
`./gradlew test` (and CI) skips them and writes nothing.

```
# new Compose components (ComponentsScreenshotTest) and the old View UI (CurrentUiScreenshotTest)
./gradlew :service:hal-service:testGenericDevelopmentDebugUnitTest -Phal.screenshots=true

# only one class
./gradlew :service:hal-service:testGenericDevelopmentDebugUnitTest --tests '*ComponentsScreenshotTest' -Phal.screenshots=true

# choose the output root (default: service/hal-service/build/outputs/roborazzi)
./gradlew ... -Phal.screenshots=true -Phal.screenshots.dir=/abs/path
```

Output layout: `<root>/stage0/<name>-<device>-<light|dark>.png` (Compose, subdir chosen per test class) and
`<root>/current/<name>-<cfg>.png` (old UI).

Writing a Compose screenshot test: extend `ComposeScreenshotTest("subdir")` and call
`captureScreen("name", ScreenshotDevice.Phone | PhoneTall | Pos | Flex3, dark = false) { Screen(...) }`.
Devices: phone 411x891dp xxhdpi, pos 1280x800dp mdpi, flex3 1506x847dp at 204dpi. Fake data lives in
`ui/preview/PreviewData.kt`. The harness only records PNGs; it never compares.
