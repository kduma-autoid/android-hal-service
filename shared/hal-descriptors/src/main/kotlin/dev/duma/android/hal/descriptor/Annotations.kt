package dev.duma.android.hal.descriptor

import kotlin.reflect.KClass

/** KSP generates an unbound registration factory, suitable for a JVM export or a hardware receiver. */
@Target(AnnotationTarget.CLASS)
@Retention(AnnotationRetention.BINARY)
annotation class HalPluginSpec(
    val id: String, val name: String, val description: String, val version: Int = 1,
    val family: String = "", val experimental: Boolean = false, val isInterface: Boolean = false,
    val devices: Array<String> = ["generic", "sunmi"]
)

@Target(AnnotationTarget.CLASS)
@Retention(AnnotationRetention.BINARY)
annotation class HalHandler(val plugin: KClass<*>)

@Target(AnnotationTarget.CLASS)
@Retention(AnnotationRetention.BINARY)
@Repeatable
annotation class HalProvider(val interfaceId: String, val priority: Int, val features: Array<String> = [])

@Target(AnnotationTarget.CLASS)
@Retention(AnnotationRetention.BINARY)
@Repeatable
annotation class HalFeature(val key: String, val description: String)

@Target(AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.BINARY)
annotation class HalCommand(
    val name: String, val description: String, val permission: String = "", val group: String = "",
    val experimental: Boolean = false, val superRequired: Boolean = false, val feature: String = "",
    val input: KClass<out ShapeProvider> = NoShape::class,
    val output: KClass<out ShapeProvider> = NoShape::class,
    val examples: KClass<out ExampleProvider> = NoExamples::class
)

/** Policy key bound by the plugin. The empty key uses the registry's default policy. */
@Target(AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.BINARY)
annotation class HalExecution(val group: String)

@Target(AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.BINARY)
@Repeatable
annotation class HalImplements(val method: String)

@Target(AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.BINARY)
@Repeatable
annotation class HalInput(
    val name: String, val type: Kind, val description: String, val required: Boolean = true,
    val nullable: Boolean = false, val defaultValue: String = "", val allowedValues: Array<String> = [],
    val minimum: String = "", val maximum: String = "", val unit: String = "", val format: String = "",
    val feature: String = "", val featureAbove: String = ""
)

@Target(AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.BINARY)
@Repeatable
annotation class HalOutput(
    val name: String, val type: Kind, val description: String, val required: Boolean = true,
    val nullable: Boolean = false
)

@Target(AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.BINARY)
@Repeatable
annotation class HalExample(val title: String, val input: String = "{}", val output: String = "")

@Target(AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.BINARY)
@Repeatable
annotation class HalError(val code: String, val type: String, val description: String)

@Target(AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.BINARY)
annotation class HalEvent(
    val name: String, val description: String, val payload: KClass<out ShapeProvider>,
    val permission: String = "", val experimental: Boolean = false, val group: String = ""
)

@Target(AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.BINARY)
@Repeatable
annotation class HalEventExample(val title: String, val payload: String)

/** Implement as Kotlin objects. No constructor, Android context or runtime reflection is required. */
fun interface ShapeProvider { fun shape(): Shape }
fun interface ExampleProvider { fun examples(): List<CommandExample> }
object NoExamples : ExampleProvider { override fun examples() = emptyList<CommandExample>() }
object NoShape : ShapeProvider { override fun shape(): Shape = error("Missing schema") }
