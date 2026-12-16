# Kontrakt transportów

## CommandTransport — kanał komend

```kotlin
interface CommandTransport {
    val transportId: String        // "aidl", "ws", "http", "intent"
    val displayName: String        // "WebSocket", "HTTP REST"
    fun start(handler: CommandHandler, config: TransportConfig)
    fun stop()
    val isRunning: Boolean
}
```

## EventTransport — kanał eventów

```kotlin
interface EventTransport {
    val transportId: String        // "aidl_callback", "ws_stream", "broadcast"
    val displayName: String
    fun start(config: TransportConfig)
    fun stop()
    val isRunning: Boolean
    val isToggleable: Boolean      // true dla broadcast, intent
    var isEnabled: Boolean         // Runtime toggle w Dashboard
    fun pushEvent(eventName: String, jsonData: String, source: String)  // source = pluginId nadawcy (nagłówek)
    // Przeciążenie z tożsamością implementacji nadawcy; domyślnie deleguje do wersji 3-argumentowej (transport bez miejsca w protokole je ignoruje):
    fun pushEvent(eventName: String, jsonData: String, source: String, sourceId: String?, buildVersionCode: Long)
}
```

## CommandHandler — implementowany przez hal-service

```kotlin
interface CommandHandler {
    suspend fun requestToken(request: String, callerContext: CallerContext): String
    suspend fun execute(token: String, method: String, params: String, callerContext: CallerContext): String
    suspend fun subscribe(token: String, events: String, callerContext: CallerContext): String
    suspend fun unsubscribe(token: String, events: String, callerContext: CallerContext): String
    fun getStatus(): String
    fun describeApi(): String
}
```

## CallerContext

```kotlin
data class CallerContext(
    val transport: String,              // "aidl", "ws", "http", "intent"
    val packageName: String? = null,    // AIDL, Intent
    val certHash: String? = null,       // AIDL, Intent
    val origin: String? = null,         // WS, HTTP
    val remoteAddress: String? = null,  // WS, HTTP
    val callingUid: Int? = null         // AIDL, Intent
)
```

`null` znaczy „nie udało się ustalić", nigdy „pasuje do wszystkiego": ograniczenie klucza serwisowego,
którego nie da się sprawdzić (nieznany pakiet/certyfikat, brak `Origin`), daje `restriction_mismatch`.
Intent zna wywołującego tylko przy `startActivityForResult` (patrz `protocol-intent.md`).

## TransportConfig

```kotlin
data class TransportConfig(
    val port: Int = 8400,
    val context: android.content.Context,
    val enabledBroadcastEvents: Set<String> = emptySet()
)
```

## TransportRegistry

```kotlin
class TransportRegistry {
    fun registerCommand(transport: CommandTransport)
    fun registerEvent(transport: EventTransport)
    fun startAll(handler: CommandHandler, config: TransportConfig)
    fun stopAll()
    fun getCommandTransports(): List<CommandTransport>
    fun getEventTransports(): List<EventTransport>
    fun pushEvent(eventName: String, jsonData: String, source: String, sourceId: String? = null, buildVersionCode: Long = 0L)
    // → iteruje enabled EventTransports, wywołuje pushEvent na każdym (source = pluginId nadawcy; sourceId/buildVersionCode = implementacja nadawcy, przekazywane do 5-argumentowego przeciążenia)
}
```

## KtorServerManager (transport-ktor-core)

```kotlin
class KtorServerManager {
    fun addModule(module: Application.() -> Unit)
    fun start(port: Int)
    fun stop()
}
```

transport-ws i transport-http rejestrują swoje routing/WS handlery
w jednym shared serwerze zamiast stawiać osobne.

## transport-core nie zależy od Ktor

transport-core zawiera tylko interfejsy. Ktor jest w transport-ktor-core.
Transporty nie-Ktorowe (AIDL, Intent, Broadcast) nie zależą od Ktor.
