package dev.duma.android.hal.plugins.msr605x

import dev.duma.android.hal.contract.toPluginDescriptor
import dev.duma.android.hal.descriptor.*
import kotlinx.serialization.json.*

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import dev.duma.android.hal.contract.BaseHalPlugin
import dev.duma.android.hal.contract.CommandResult
import dev.duma.android.hal.contract.HalPluginEventCallback
import dev.duma.android.hal.contract.PluginContext
import dev.duma.android.hal.contract.PluginDescriptor
import dev.duma.android.hal.contract.PluginSetting
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException

/**
 * HAL plugin for the MSR605X USB magnetic stripe reader/writer (VID 0x0801, PID 0x0003), driven
 * directly over USB HID. Ported from the `msr605x.py` driver.
 *
 * The reader is hot-pluggable: the plugin reports itself available only while the device is
 * attached *and* the app holds USB permission for it. Permission is requested automatically when
 * the reader is detected — there is no API method for it.
 *
 * The MSR605X only reads a card after it was armed with a read command, one swipe per command.
 * By default the plugin keeps it armed in the background ("listening") and reports every swipe as
 * the [EVENT_SWIPE] event and the unified `magneticCardReader.onSwipe` event — so the reader behaves
 * like a passive one (cf. `sunmi.card`). The "listen automatically" plugin setting (hal-service →
 * plugin details) decides whether it starts on its own; `msr605x.setListening` switches it at runtime.
 *
 * While armed the device answers nothing but a hard reset, so every other command pauses listening
 * (hard reset), runs, and re-arms. Card operations (read/write/erase) wait for a swipe for up to
 * `timeoutMs`; `msr605x.cancel` aborts such a wait. Reads also emit the swipe events.
 */
@HalPluginSpec("msr605x", "MSR605X: Magnetic Card Reader/Writer", "Reads and writes magnetic stripe cards with the MSR605X USB reader/writer. Works on any device with USB host support.")
@HalProvider("magneticCardReader", 100, ["read", "write"])
class Msr605xPlugin(
    private val appContext: Context? = null
) : BaseHalPlugin() {

    override val pluginId = "msr605x"
    override val version = 1

    private val mutex = Mutex()
    private var callback: HalPluginEventCallback? = null
    private var pluginContext: PluginContext? = null
    private var receiversRegistered = false

    @Volatile private var transport: Msr605xTransport? = null
    @Volatile private var device: Msr605xDevice? = null
    @Volatile private var pendingSwipe: Deferred<*>? = null
    @Volatile private var permissionPending = false

    /** Model / firmware of the opened device, so `getInfo` doesn't have to interrupt listening. */
    @Volatile private var cachedModel: String? = null
    @Volatile private var cachedFirmware: String? = null

    // --- Background listening ---
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val listenLock = Any()
    /** Guarded by [listenLock]. */
    private var listenJob: Job? = null
    /** Commands currently holding the reader; listening resumes when this drops to 0. Guarded by [listenLock]. */
    private var activeCommands = 0
    @Volatile private var listeningEnabled = true
    @Volatile private var disposed = false

    private val usbManager: UsbManager?
        get() = appContext?.getSystemService(Context.USB_SERVICE) as? UsbManager

    private val usbReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, intent: Intent) {
            if (intent.action == ACTION_USB_PERMISSION) permissionPending = false
            @Suppress("DEPRECATION")
            val dev = intent.getParcelableExtra<UsbDevice>(UsbManager.EXTRA_DEVICE) ?: return
            if (!isMsr605x(dev)) return
            when (intent.action) {
                UsbManager.ACTION_USB_DEVICE_ATTACHED -> onAttached(dev)
                UsbManager.ACTION_USB_DEVICE_DETACHED -> onDetached()
                ACTION_USB_PERMISSION -> {
                    val granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)
                    pluginContext?.setPluginAvailable(granted)
                    if (granted) startListeningIfIdle()
                }
            }
        }
    }

    // --- Lifecycle ---

    override fun isSupported(): Boolean =
        appContext?.packageManager?.hasSystemFeature(PackageManager.FEATURE_USB_HOST) ?: false

    override fun getCapabilities(): List<String> = listOf(CAPABILITY)

    override fun getSettings(): List<PluginSetting> = listOf(
            PluginSetting(
                key = SETTING_AUTO_LISTEN,
                title = "Listen for card swipes automatically",
                description = "Keep the reader armed in the background and report every swipe as an event. " +
                    "When off, cards are read only by msr605x.read / magneticCardReader.read " +
                    "(or after msr605x.setListening).",
                default = true
            )
        )

    override fun onSettingChanged(key: String, value: Boolean) {
        if (key != SETTING_AUTO_LISTEN) return
        listeningEnabled = value
        if (value) startListeningIfIdle() else stopListening()
    }

    override fun initialize(pluginContext: PluginContext) {
        this.pluginContext = pluginContext
        listeningEnabled = pluginContext.getBooleanSetting(SETTING_AUTO_LISTEN, default = true)
        val ctx = appContext ?: return
        val filter = IntentFilter().apply {
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
            addAction(ACTION_USB_PERMISSION)
        }
        ContextCompat.registerReceiver(ctx, usbReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        receiversRegistered = true

        val dev = findDevice()
        if (dev != null) onAttached(dev, emit = false) else pluginContext.setPluginAvailable(false)
    }

    override fun dispose() {
        disposed = true
        stopListening()
        pendingSwipe?.cancel()
        scope.cancel()
        closeDevice()
        if (receiversRegistered) {
            try {
                appContext?.unregisterReceiver(usbReceiver)
            } catch (_: Exception) {
                // Already unregistered.
            }
            receiversRegistered = false
        }
    }

    override fun setEventCallback(callback: HalPluginEventCallback?) {
        this.callback = callback
    }

    @HalEvent("attached", "The MSR605X was plugged in.", group = "Device", payload = AttachedPayload::class)
    @HalEventExample("Example", "{}")
    private fun onAttached(dev: UsbDevice, emit: Boolean = true) {
        val granted = usbManager?.hasPermission(dev) == true
        if (!granted) requestPermission(dev)
        pluginContext?.setPluginAvailable(granted)
        if (emit) emitEvent(EVENT_ATTACHED, "{}")
        if (granted) startListeningIfIdle()
    }

    @HalEvent("detached", "The MSR605X was unplugged.", group = "Device", payload = DetachedPayload::class)
    @HalEventExample("Example", "{}")
    private fun onDetached() {
        stopListening() // before closing: the loop must not keep polling a closed connection
        pendingSwipe?.cancel()
        closeDevice()
        permissionPending = false
        pluginContext?.setPluginAvailable(false)
        emitEvent(EVENT_DETACHED, "{}")
    }

    private fun requestPermission(dev: UsbDevice) {
        val ctx = appContext ?: return
        val usb = usbManager ?: return
        if (permissionPending) return
        permissionPending = true
        val intent = Intent(ACTION_USB_PERMISSION).setPackage(ctx.packageName)
        // The system fills in EXTRA_DEVICE / EXTRA_PERMISSION_GRANTED, so the intent must be mutable.
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
        usb.requestPermission(dev, PendingIntent.getBroadcast(ctx, 0, intent, flags))
    }

    private fun findDevice(): UsbDevice? = usbManager?.deviceList?.values?.firstOrNull(::isMsr605x)

    private fun isMsr605x(dev: UsbDevice) =
        dev.vendorId == Msr605xProtocol.VENDOR_ID && dev.productId == Msr605xProtocol.PRODUCT_ID

    /** Opens the device lazily, or throws [DeviceUnavailableException]. */
    private fun openDevice(): Msr605xDevice {
        device?.let { return it }
        val usb = usbManager ?: throw DeviceUnavailableException("USB host not available")
        val dev = findDevice() ?: throw DeviceUnavailableException("MSR605X not connected")
        if (!usb.hasPermission(dev)) {
            requestPermission(dev)
            throw DeviceUnavailableException("USB permission not granted")
        }
        val t = UsbHidTransport(usb, dev)
        transport = t
        return Msr605xDevice(t).also { device = it }
    }

    private fun closeDevice() {
        device = null
        cachedModel = null
        cachedFirmware = null
        transport?.let { runCatching { it.close() } }
        transport = null
    }

    private class DeviceUnavailableException(message: String) : Exception(message)

    /**
     * Starts the background listening loop unless it is off, already running, a command holds the
     * reader, or the reader isn't attached with permission.
     */
    private fun startListeningIfIdle() {
        synchronized(listenLock) {
            if (disposed || !listeningEnabled || activeCommands > 0 || listenJob?.isActive == true) return
            val dev = findDevice() ?: return
            if (usbManager?.hasPermission(dev) != true) return
            listenJob = scope.launch { listenLoop() }
        }
    }

    /** Stops listening without waiting; the loop hard-resets the reader as it unwinds. */
    private fun stopListening() {
        synchronized(listenLock) {
            listenJob?.cancel()
            listenJob = null
        }
    }

    /** Arms the reader, reports the swipe, re-arms — until cancelled or the reader goes away. */
    private suspend fun listenLoop() {
        Log.d(TAG, "listening started")
        try {
            while (currentCoroutineContext().isActive) {
                val result = try {
                    mutex.withLock { openDevice().listen() }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: DeviceUnavailableException) {
                    Log.i(TAG, "listening stopped: ${e.message}")
                    return
                } catch (e: Exception) {
                    Log.w(TAG, "listening: reader error, retrying", e)
                    if (e is IOException) closeDevice()
                    delay(LISTEN_RETRY_MS)
                    continue
                }
                if (result.status == null) {
                    Log.w(TAG, "listening: unexpected response from MSR605X")
                    continue
                }
                emitSwipe(result)
            }
        } finally {
            Log.d(TAG, "listening paused/stopped")
        }
    }

    /**
     * Runs [block] with exclusive use of the reader: pauses listening first (cancel + wait, so the
     * reader is hard-reset out of its armed state) and re-arms it once no command holds the reader.
     */
    private suspend fun <T> exclusive(block: suspend () -> T): T {
        val job = synchronized(listenLock) {
            activeCommands++
            listenJob.also { listenJob = null }
        }
        try {
            job?.cancelAndJoin()
            return block()
        } finally {
            synchronized(listenLock) { activeCommands-- }
            startListeningIfIdle()
        }
    }

    // --- Descriptor ---

    override fun getDescriptor() = Msr605xPluginHal.contract.toPluginDescriptor(getCapabilities())

    private val registry by lazy {
        val api = dev.duma.android.hal.interfaces.magneticCardReader
        val routes = Msr605xPluginHal.routes.implement(api, Msr605xPluginHal.aliases, api.features.keys)
        Registry(this, routes, { CommandResult.unsupportedMethod(it) }, { CommandResult.badRequest(it) },
            mode = ValidationMode.OBSERVE, report = { Log.w(TAG, it.toString()) }, features = api.features.keys)
    }

    override suspend fun onExecute(method: String, params: String): CommandResult {
        val input = try {
            Json.parseToJsonElement(params.ifBlank { "{}" }).jsonObject
        } catch (_: IllegalArgumentException) {
            return CommandResult.badRequest("Invalid JSON params")
        }
        return registry.dispatch(method, input)
    }

    private suspend fun guarded(method: String, block: suspend () -> CommandResult): CommandResult {
        return exclusive { mutex.withLock {
            withContext(Dispatchers.IO) {
                try {
                    block()
                } catch (e: DeviceUnavailableException) {
                    Log.i(TAG, "$method: ${e.message}")
                    CommandResult.unavailable(e.message ?: "MSR605X unavailable")
                } catch (e: Msr605xTimeoutException) {
                    CommandResult.timeout(e.message ?: "Timed out waiting for card")
                } catch (e: IllegalArgumentException) {
                    CommandResult.badRequest(e.message ?: "Invalid parameters")
                } catch (e: JSONException) {
                    CommandResult.badRequest(e.message ?: "Invalid parameters")
                } catch (e: CancellationException) {
                    // Our own cancel() aborted the swipe; a cancellation of the caller propagates.
                    if (currentCoroutineContext().isActive) {
                        CommandResult.Failure("cancelled", "Operation cancelled")
                    } else {
                        throw e
                    }
                } catch (e: IOException) {
                    Log.w(TAG, "$method: USB I/O error", e)
                    closeDevice() // reopen on next call
                    CommandResult.internalError(e.message ?: "USB I/O error")
                } catch (e: Exception) {
                    Log.w(TAG, "$method failed", e)
                    CommandResult.internalError(e.message ?: "MSR605X error")
                }
            }
        } }
    }

    @HalImplements("magneticCardReader.getInfo")
    @HalCommand("getInfo", "Connection state, USB permission, model, firmware and whether background listening is on.", group = "Device", output = GetInfoOutput::class)
    @HalExample("Example", "{}", "{\"connected\":true,\"permission\":true,\"model\":\"3\",\"firmware\":\"REVH2.39\",\"listening\":true}")
    internal suspend fun handleGetInfo(unified: Boolean): CommandResult {
        cachedInfo(unified)?.let { return it }
        return guarded("$CAPABILITY.getInfo") {
            getInfo(unified = unified)
        }
    }

    @HalImplements("magneticCardReader.read")
    @HalError("timeout", "TIMEOUT", "No card was swiped within the requested time.")
    @HalError("cancelled", "CANCELLED", "The pending operation was cancelled.")
    @HalCommand("read", "Wait for a card swipe and read the ISO 7811 tracks. Tracks are returned without sentinels; \"\" = empty track, null = read error.", group = "Card", input = ReadInput::class, output = ReadOutput::class)
    @HalExample("Example", "{\"timeoutMs\":15000}", "{\"status\":\"ok\",\"track1\":\"B4111111111111111^DOE/JOHN^2512101123400001\",\"track2\":\"4111111111111111=25121011234000010001\",\"track3\":\"\"}")
    internal suspend fun handleRead(json: JsonObject, unified: Boolean): CommandResult {
        return guarded("$CAPABILITY.read") {
            read(JSONObject(json.toString()), unified = unified)
        }
    }

    @HalError("timeout", "TIMEOUT", "No card was swiped within the requested time.")
    @HalError("cancelled", "CANCELLED", "The pending operation was cancelled.")
    @HalCommand("readRaw", "Wait for a card swipe and read raw track data (hex).", group = "Card", input = ReadRawInput::class, output = ReadRawOutput::class)
    @HalExample("Example", "{\"timeoutMs\":15000}", "{\"status\":\"ok\",\"track1\":\"a2c4...\",\"track2\":\"\",\"track3\":\"\"}")
    internal suspend fun handleReadRaw(json: JsonObject): CommandResult {
        return guarded("$CAPABILITY.readRaw") {
            readRaw(JSONObject(json.toString()))
        }
    }

    @HalImplements("magneticCardReader.write")
    @HalError("timeout", "TIMEOUT", "No card was swiped within the requested time.")
    @HalError("cancelled", "CANCELLED", "The pending operation was cancelled.")
    @HalCommand("write", "Wait for a card swipe and write ISO 7811 tracks (data without sentinels). Omitted tracks are left untouched.", group = "Card", input = WriteInput::class, output = WriteOutput::class)
    @HalExample("Example", "{\"track1\":\"B4111111111111111^DOE/JOHN^2512101123400001\",\"track2\":\"4111111111111111=2512101\",\"timeoutMs\":15000}", "{\"status\":\"ok\"}")
    internal suspend fun handleWrite(json: JsonObject): CommandResult {
        return guarded("$CAPABILITY.write") {
            write(JSONObject(json.toString()))
        }
    }

    @HalError("timeout", "TIMEOUT", "No card was swiped within the requested time.")
    @HalError("cancelled", "CANCELLED", "The pending operation was cancelled.")
    @HalCommand("writeRaw", "Wait for a card swipe and write raw track data (hex). Switches the device to 8 bits per character first.", group = "Card", input = WriteRawInput::class, output = WriteRawOutput::class)
    @HalExample("Example", "{\"track1\":\"a2c4e6\",\"timeoutMs\":15000}", "{\"status\":\"ok\"}")
    internal suspend fun handleWriteRaw(json: JsonObject): CommandResult {
        return guarded("$CAPABILITY.writeRaw") {
            writeRaw(JSONObject(json.toString()))
        }
    }

    @HalError("timeout", "TIMEOUT", "No card was swiped within the requested time.")
    @HalError("cancelled", "CANCELLED", "The pending operation was cancelled.")
    @HalCommand("erase", "Wait for a card swipe and erase the given tracks.", group = "Card", input = EraseInput::class, output = EraseOutput::class)
    @HalExample("Example", "{\"tracks\":[1,2,3],\"timeoutMs\":15000}", "{\"status\":\"ok\"}")
    internal suspend fun handleErase(json: JsonObject): CommandResult {
        return guarded("$CAPABILITY.erase") {
            erase(JSONObject(json.toString()))
        }
    }

    @HalCommand("setCoercivity", "Set write coercivity: \"hi\" (Hi-Co) or \"lo\" (Lo-Co).", group = "Settings", input = SetCoercivityInput::class, output = SetCoercivityOutput::class)
    @HalExample("Example", "{\"mode\":\"hi\"}", "{\"mode\":\"hi\"}")
    internal suspend fun handleSetCoercivity(json: JsonObject): CommandResult {
        return guarded("$CAPABILITY.setCoercivity") {
            setCoercivity(JSONObject(json.toString()))
        }
    }

    @HalCommand("getCoercivity", "Get the current write coercivity.", group = "Settings", output = GetCoercivityOutput::class)
    @HalExample("Example", "{}", "{\"mode\":\"hi\"}")
    internal suspend fun handleGetCoercivity(): CommandResult {
        return guarded("$CAPABILITY.getCoercivity") {
            ok(JSONObject().put("mode", openDevice().getCoercivity() ?: JSONObject.NULL))
        }
    }

    @HalCommand("setBpi", "Set bits per inch (210 or 75) for the given tracks.", group = "Settings", input = SetBpiInput::class, output = SetBpiOutput::class)
    @HalExample("Example", "{\"track1\":210,\"track2\":75,\"track3\":210}", "{\"track1\":210,\"track2\":75,\"track3\":210}")
    internal suspend fun handleSetBpi(json: JsonObject): CommandResult {
        return guarded("$CAPABILITY.setBpi") {
            setBpi(JSONObject(json.toString()))
        }
    }

    @HalCommand("setBpc", "Set bits per character (5-8) for all three tracks.", group = "Settings", input = SetBpcInput::class, output = SetBpcOutput::class)
    @HalExample("Example", "{\"track1\":7,\"track2\":5,\"track3\":5}", "{\"track1\":7,\"track2\":5,\"track3\":5}")
    internal suspend fun handleSetBpc(json: JsonObject): CommandResult {
        return guarded("$CAPABILITY.setBpc") {
            setBpc(JSONObject(json.toString()))
        }
    }

    @HalCommand("setLeadingZeros", "Set leading zeros (0-255) for tracks 1&3 and track 2.", group = "Settings", input = SetLeadingZerosInput::class, output = SetLeadingZerosOutput::class)
    @HalExample("Example", "{\"track13\":61,\"track2\":22}", "{\"track13\":61,\"track2\":22}")
    internal suspend fun handleSetLeadingZeros(json: JsonObject): CommandResult {
        return guarded("$CAPABILITY.setLeadingZeros") {
            setLeadingZeros(JSONObject(json.toString()))
        }
    }

    @HalCommand("getLeadingZeros", "Get the leading-zero settings.", group = "Settings", output = GetLeadingZerosOutput::class)
    @HalExample("Example", "{}", "{\"track13\":61,\"track2\":22}")
    internal suspend fun handleGetLeadingZeros(): CommandResult {
        return guarded("$CAPABILITY.getLeadingZeros") {
            val (t13, t2) = openDevice().getLeadingZeros() ?: return@guarded deviceRefused("getLeadingZeros")
            ok(JSONObject().put("track13", t13).put("track2", t2))
        }
    }

    @HalCommand("setLed", "Set the LEDs: off, green, yellow (green+yellow), red or all.", group = "Device", input = SetLedInput::class)
    @HalExample("Example", "{\"led\":\"green\"}")
    internal suspend fun handleSetLed(json: JsonObject): CommandResult {
        return guarded("$CAPABILITY.setLed") {
            setLed(JSONObject(json.toString()))
        }
    }

    @HalCommand("commTest", "Run the device communication test.", group = "Device", output = CommTestOutput::class)
    @HalExample("Example", "{}", "{\"ok\":true}")
    internal suspend fun handleCommTest(): CommandResult {
        return guarded("$CAPABILITY.commTest") {
            ok(JSONObject().put("ok", openDevice().commTest()))
        }
    }

    @HalCommand("reset", "Reset the device; hard reset also aborts a pending operation.", group = "Device", input = ResetInput::class)
    @HalExample("Example", "{\"hard\":false}")
    internal suspend fun handleReset(json: JsonObject): CommandResult {
        return guarded("$CAPABILITY.reset") {
            val dev = openDevice()
            if (JSONObject(json.toString()).optBoolean("hard", false)) dev.hardReset() else dev.reset()
            CommandResult.Success()
        }
    }

    @HalImplements("magneticCardReader.cancel")
    @HalCommand("cancel", "Abort a pending swipe wait (read/write/erase).", group = "Card", output = CancelOutput::class)
    @HalExample("Example", "{}", "{\"cancelled\":true}")
    internal suspend fun handleCancel(): CommandResult {
        val swipe = pendingSwipe
        swipe?.cancel(CancellationException("Cancelled by client"))
        return CommandResult.Success(JSONObject().put("cancelled", swipe != null).toString())
    }

    @HalCommand("setListening", "Turn background listening on or off until restart (the default comes from the plugin's \"listen automatically\" setting). While listening every swipe is reported as msr605x.swipe / magneticCardReader.onSwipe; other commands pause it briefly.", group = "Device", input = SetListeningInput::class, output = SetListeningOutput::class)
    @HalExample("Example", "{\"enabled\":true}", "{\"listening\":true}")
    internal suspend fun handleSetListening(json: JsonObject): CommandResult {
        return setListening(JSONObject(json.toString()))
    }

    private suspend fun getInfo(unified: Boolean): CommandResult {
        val permission = hasPermission()
        if (permission && cachedModel == null) {
            val d = openDevice()
            cachedModel = d.getModel()
            cachedFirmware = d.getFirmware()
        }
        return infoResult(unified, permission)
    }

    /** getInfo without touching the reader: when it isn't usable, or model/firmware are cached. */
    private fun cachedInfo(unified: Boolean): CommandResult? {
        val permission = hasPermission()
        return if (!permission || cachedModel != null) infoResult(unified, permission) else null
    }

    private fun hasPermission(): Boolean = findDevice()?.let { usbManager?.hasPermission(it) } == true

    private fun infoResult(unified: Boolean, permission: Boolean): CommandResult {
        val info = JSONObject()
        if (unified) info.put("name", "MSR605X")
        info.put("connected", findDevice() != null)
        if (!unified) info.put("permission", permission)
        if (permission) {
            info.put("model", cachedModel ?: JSONObject.NULL)
            info.put("firmware", cachedFirmware ?: JSONObject.NULL)
        }
        if (!unified) info.put("listening", listeningEnabled)
        return ok(info)
    }

    private suspend fun setListening(json: JSONObject): CommandResult {
        if (!json.has("enabled")) return CommandResult.badRequest("enabled (boolean) is required")
        val enabled = try {
            json.getBoolean("enabled")
        } catch (e: JSONException) {
            return CommandResult.badRequest("enabled must be a boolean")
        }
        listeningEnabled = enabled
        if (enabled) {
            startListeningIfIdle()
        } else {
            val job = synchronized(listenLock) { listenJob.also { listenJob = null } }
            job?.cancelAndJoin()
        }
        return ok(JSONObject().put("listening", enabled))
    }

    private suspend fun read(json: JSONObject, unified: Boolean): CommandResult {
        val dev = openDevice()
        val result = swipe { dev.read(timeoutOf(json)) }
        if (result.status == null) return CommandResult.internalError("Unexpected response from MSR605X")
        val (tracks, native) = emitSwipe(result)
        return ok(if (unified) tracks else native)
    }

    /** Emits the native and unified swipe events; returns their payloads (tracks, tracks + status). */
    @HalEvent("swipe", "A card was swiped: while listening in the background (the default) or during msr605x.read / magneticCardReader.read.", group = "Card", payload = SwipePayload::class)
    @HalEventExample("Example", "{\"status\":\"ok\",\"track1\":\"B4111111111111111^DOE/JOHN^2512101123400001\",\"track2\":\"4111111111111111=25121011234000010001\",\"track3\":\"\"}")
    private fun emitSwipe(result: Msr605xProtocol.ReadResult<String>): Pair<JSONObject, JSONObject> {
        val tracks = JSONObject()
            .put("track1", result.track1 ?: JSONObject.NULL)
            .put("track2", result.track2 ?: JSONObject.NULL)
            .put("track3", result.track3 ?: JSONObject.NULL)
        val native = JSONObject(tracks.toString()).put("status", Msr605xProtocol.describeStatus(result.status))
        emitEvent(EVENT_SWIPE, native.toString())
        emitEvent(EVENT_ON_SWIPE, tracks.toString())
        return tracks to native
    }

    private suspend fun readRaw(json: JSONObject): CommandResult {
        val dev = openDevice()
        val result = swipe { dev.readRaw(timeoutOf(json)) }
        if (result.status == null) return CommandResult.internalError("Unexpected response from MSR605X")
        return ok(
            JSONObject()
                .put("status", Msr605xProtocol.describeStatus(result.status))
                .put("track1", result.track1?.toHex() ?: JSONObject.NULL)
                .put("track2", result.track2?.toHex() ?: JSONObject.NULL)
                .put("track3", result.track3?.toHex() ?: JSONObject.NULL)
        )
    }

    private suspend fun write(json: JSONObject): CommandResult {
        val tracks = (1..3).map { i ->
            json.optStringOrNull("track$i")?.also {
                require(Msr605xProtocol.isValidIso(i, it)) { "track$i contains invalid characters or is too long" }
            }
        }
        require(tracks.any { !it.isNullOrEmpty() }) { "Nothing to write" }
        val dev = openDevice()
        val status = swipe { dev.write(tracks[0], tracks[1], tracks[2], timeoutOf(json)) }
        return statusResult(status, "write_failed")
    }

    private suspend fun writeRaw(json: JSONObject): CommandResult {
        val tracks = (1..3).map { i -> json.optStringOrNull("track$i")?.let { parseHex(it, "track$i") } }
        require(tracks.any { it != null && it.isNotEmpty() }) { "Nothing to write" }
        val dev = openDevice()
        dev.setBpc(8, 8, 8) ?: return deviceRefused("setBpc")
        val status = swipe { dev.writeRaw(tracks[0], tracks[1], tracks[2], timeoutOf(json)) }
        return statusResult(status, "write_failed")
    }

    private suspend fun erase(json: JSONObject): CommandResult {
        val arr = json.optJSONArray("tracks") ?: JSONArray()
        val tracks = (0 until arr.length()).map { arr.getInt(it) }.toSet()
        require(tracks.isNotEmpty() && tracks.all { it in 1..3 }) { "tracks must be a non-empty subset of [1,2,3]" }
        val dev = openDevice()
        val status = swipe { dev.erase(1 in tracks, 2 in tracks, 3 in tracks, timeoutOf(json)) }
        return statusResult(status, "erase_failed")
    }

    private suspend fun setCoercivity(json: JSONObject): CommandResult {
        val dev = openDevice()
        val applied = when (val mode = json.optString("mode")) {
            "hi" -> dev.setHiCo()
            "lo" -> dev.setLoCo()
            else -> throw IllegalArgumentException("mode must be \"hi\" or \"lo\", got \"$mode\"")
        }
        return if (applied) ok(JSONObject().put("mode", json.getString("mode"))) else deviceRefused("setCoercivity")
    }

    private suspend fun setBpi(json: JSONObject): CommandResult {
        val requested = (1..3).mapNotNull { i -> if (json.has("track$i")) i to json.getInt("track$i") else null }
        require(requested.isNotEmpty()) { "Give at least one of track1, track2, track3" }
        requested.forEach { (_, bpi) -> require(bpi == 210 || bpi == 75) { "BPI must be 210 or 75" } }
        val dev = openDevice()
        val out = JSONObject()
        for ((track, bpi) in requested) {
            if (!dev.setBpi(track, bpi)) return deviceRefused("setBpi track$track")
            out.put("track$track", bpi)
        }
        return ok(out)
    }

    private suspend fun setBpc(json: JSONObject): CommandResult {
        val (t1, t2, t3) = (1..3).map { json.getInt("track$it") }
        Msr605xProtocol.buildBpc(t1, t2, t3) // validates 5..8
        val applied = openDevice().setBpc(t1, t2, t3) ?: return deviceRefused("setBpc")
        return ok(JSONObject().put("track1", applied.first).put("track2", applied.second).put("track3", applied.third))
    }

    private suspend fun setLeadingZeros(json: JSONObject): CommandResult {
        val t13 = json.getInt("track13")
        val t2 = json.getInt("track2")
        Msr605xProtocol.buildLeadingZeros(t13, t2) // validates 0..255
        if (!openDevice().setLeadingZeros(t13, t2)) return deviceRefused("setLeadingZeros")
        return ok(JSONObject().put("track13", t13).put("track2", t2))
    }

    private suspend fun setLed(json: JSONObject): CommandResult {
        val command = when (val led = json.optString("led")) {
            "off" -> Msr605xProtocol.CMD_ALL_LED_OFF
            "green" -> Msr605xProtocol.CMD_GREEN_LED_ON
            "yellow" -> Msr605xProtocol.CMD_YELLOW_LED_ON
            "red" -> Msr605xProtocol.CMD_RED_LED_ON
            "all" -> Msr605xProtocol.CMD_ALL_LED_ON
            else -> throw IllegalArgumentException("led must be off, green, yellow, red or all, got \"$led\"")
        }
        openDevice().setLed(command)
        return CommandResult.Success()
    }

    // --- Helpers ---

    /** Runs a swipe-waiting operation as a child job so [pendingSwipe] can be cancelled by `cancel`. */
    private suspend fun <T> swipe(block: suspend () -> T): T = coroutineScope {
        val job = async { block() }
        pendingSwipe = job
        try {
            job.await()
        } finally {
            pendingSwipe = null
        }
    }

    private fun timeoutOf(json: JSONObject): Long {
        val timeout = json.optLong("timeoutMs", DEFAULT_TIMEOUT_MS)
        require(timeout in 1..MAX_TIMEOUT_MS) { "timeoutMs must be 1-$MAX_TIMEOUT_MS" }
        return timeout
    }

    private fun statusResult(status: Char?, failureCode: String): CommandResult =
        if (status == Msr605xProtocol.STATUS_OK) {
            ok(JSONObject().put("status", "ok"))
        } else {
            CommandResult.Failure(failureCode, "MSR605X: ${Msr605xProtocol.describeStatus(status)}")
        }

    private fun deviceRefused(what: String) = CommandResult.Failure("device_error", "MSR605X rejected $what")

    private fun ok(json: JSONObject) = CommandResult.Success(json.toString())

    private fun JSONObject.optStringOrNull(key: String): String? =
        if (has(key) && !isNull(key)) getString(key) else null

    private fun parseHex(value: String, field: String): ByteArray {
        val hex = value.filterNot { it.isWhitespace() }
        require(hex.length % 2 == 0 && hex.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }) {
            "$field must be a hex string"
        }
        return hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    }

    private fun ByteArray.toHex() = joinToString("") { "%02x".format(it) }

    private fun emitEvent(event: String, data: String) {
        callback?.onEvent(event, data)
    }

    companion object {
        private const val TAG = "Msr605x"
        private const val CAPABILITY = "msr605x"
        private const val EVENT_SWIPE = "msr605x.swipe"
        private const val EVENT_ATTACHED = "msr605x.attached"
        private const val EVENT_DETACHED = "msr605x.detached"
        // Unified `magneticCardReader` interface event, emitted alongside the native swipe event.
        private const val EVENT_ON_SWIPE = "magneticCardReader.onSwipe"
        private const val ACTION_USB_PERMISSION = "dev.duma.android.hal.plugins.msr605x.USB_PERMISSION"
        private const val DEFAULT_TIMEOUT_MS = 15_000L
        private const val MAX_TIMEOUT_MS = 120_000L
        private const val LISTEN_RETRY_MS = 1_000L
        private const val SETTING_AUTO_LISTEN = "autoListen"
    }
}
