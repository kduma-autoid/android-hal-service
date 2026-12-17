# Create a plugin

This walkthrough targets the contract v4 source tree. Use a checkout of the same revision for the plugin and the host. The annotation processor runs during the Android build.

We'll create a small counter. It works without a device, so you can test routing, validation and catalog export before connecting a driver.

## 1. Enable processing

Start with an Android library module in this repository. Include the module in `settings.gradle.kts`. Add these entries to its Gradle build file.

```kotlin
plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.ksp)
}

dependencies {
    implementation(project(":service:hal-contract"))
    ksp(project(":shared:hal-descriptor-ksp"))
}
```

## 2. Describe and route a command

Put this file in the main source set. The plugin ID is the permission and namespace for this example. KSP expands `increment` to `sample.counter.increment`. It generates the `CounterPluginHal` object in the same package.

```kotlin
package sample.counter

import dev.duma.android.hal.contract.*
import dev.duma.android.hal.descriptor.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.serialization.json.*

@HalPluginSpec("sample.counter", "Counter", "Count items in this process.")
class CounterPlugin : BaseHalPlugin() {
    private val spec = CounterPluginHal.contract
    override val pluginId = spec.id
    override val version = spec.version
    private var count = 0L

    private val registry by lazy {
        Registry(this, CounterPluginHal.routes,
            { CommandResult.unsupportedMethod(it) },
            { CommandResult.badRequest(it) },
            defaultPolicy = ExecutionPolicy.serialized(Mutex()))
    }

    override fun isSupported() = true
    override fun getCapabilities() = listOf(pluginId)
    override fun getDescriptor() = spec.toPluginDescriptor(getCapabilities())
    override fun initialize(pluginContext: PluginContext) {}
    override fun setEventCallback(callback: HalPluginEventCallback?) {}

    override suspend fun onExecute(method: String, params: String): CommandResult {
        val input = try {
            Json.parseToJsonElement(params.ifBlank { "{}" }).jsonObject
        } catch (_: IllegalArgumentException) {
            return CommandResult.badRequest("Expected a JSON object")
        }
        return registry.dispatch(method, input)
    }

    @HalCommand("increment", "Add items to the counter.")
    @HalInput("by", Kind.INTEGER, "Number of items.", required = false,
        minimum = "1", maximum = "100", defaultValue = "1")
    @HalOutput("total", Kind.INTEGER, "Count after this command.")
    @HalExample("First item", "{}", """{"total":1}""")
    @HalExample("Three more", """{"by":3}""", """{"total":4}""")
    internal fun increment(input: JsonObject): CommandResult {
        count += input.getValue("by").jsonPrimitive.long
        return CommandResult.Success(buildJsonObject { put("total", count) }.toString())
    }
}
```

With strict validation the default is applied before the handler runs. A string such as `"3"`, an unknown field or a value outside 1–100 is rejected before `count` changes. A shared mutex protects concurrent updates. Give cancellation commands a separate execution policy if they must interrupt a pending call.

For a hardware plugin, keep the receiver responsible for the connection lifetime and free resources in `dispose()`. An event needs both a payload shape and a named example. Put `@HalEvent` and `@HalEventExample` on the function that emits it. Use a `ShapeProvider` for nested objects, array items and alternatives. The NFC plugin shows how to reuse a named model in a response and an event.

## 3. Test without attaching hardware

Add a JVM test in the same package. Use the repository's Kotlin test and coroutine test dependencies. Import `kotlin.test.*` and `kotlinx.coroutines.test.runTest`.

```kotlin
@Test fun checksBeforeCounting() = runTest {
    val counter = CounterPlugin()
    assertIs<CommandResult.Failure>(
        counter.execute("sample.counter.increment", """{"by":0}""")
    )
    val result = counter.execute("sample.counter.increment", "{}")
    assertEquals(CommandResult.Success("""{"total":1}"""), result)
}
```

For a built-in plugin, register the class in `HalService`. To include it in the generated catalog, follow the drawer module's `DrawerDescriptorTest` and its Gradle test output configuration. Export `CounterPluginHal.contract` without constructing a hardware receiver. Add the module path to the exporter's module list and map the plugin class to its ID in the hardware catalog reader. Record the new public operations and permissions in `scripts/contracts/additions.tsv`.

```sh
./gradlew validateHalDescriptors generateHalCatalog generateHalSchemas
node scripts/contracts/generate-ts.mjs
node scripts/contracts/generate-android.mjs
npm --prefix scripts/contracts/forms ci
npm --prefix scripts/contracts/forms run build
node scripts/contracts/baseline.mjs
```

Review the catalog and schema changes together with the generated SDKs. After installing a matching host, request the plugin's permission and check `system.describe` before invoking the command.

## Inspect the live catalog

Send `{"mode":"summary"}` to `system.describe` to list the operations visible to your token. Use `{"mode":"full"}` for the input and result shapes, named examples, errors and event payloads. Full detail is the default. Both responses include `schemaVersion: 1` and a `detail` field. In hybrid clients the response's `mode` still reports whether the catalog is online or offline.

In a full response, resolve a shape's `model` against the containing plugin's `models`. An omitted type denotes an object. Fields are required unless marked optional or given a default. Nullable fields can explicitly contain JSON null. For alternatives, exactly one branch must match.

For an app with embedded providers, see [Embedded plugins](./embedded-plugins) and [Provider selection](./provider-selection).
