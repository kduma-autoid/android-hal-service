package dev.duma.android.hal.plugins.sunmi.card

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.core.content.ContextCompat
import com.sunmi.card.IDataListener
import com.sunmi.peripheralsdk.CardManager
import dev.duma.android.hal.contract.BaseHalPlugin
import dev.duma.android.hal.contract.CommandResult
import dev.duma.android.hal.contract.EventDescriptor
import dev.duma.android.hal.contract.HalPluginEventCallback
import dev.duma.android.hal.contract.InterfaceBinding
import dev.duma.android.hal.contract.MethodDescriptor
import dev.duma.android.hal.contract.PluginContext
import dev.duma.android.hal.contract.PluginDescriptor
import dev.duma.android.hal.contract.PluginSetting
import dev.duma.android.hal.contract.stripExperimental
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException

/**
 * HAL plugin for the magnetic stripe reader built into Sunmi FLEX 3 and CPad (OrderPAD 3), driven
 * directly over USB (CH340 bridge, see [SunmiMsrProtocol]) — no Sunmi SDK or service needed.
 * Passive reader: it listens continuously and emits every swipe.
 *
 * On devices where Sunmi Peripheral Manager runs its `CardRemote` service (FLEX 3), that service
 * opens the reader too and types every swiped card into the foreground app. The plugin takes the
 * reader over (force-claims the USB interface), which stops the typing. Sunmi only reopens the
 * reader on USB attach, on a restart of its service or when its "MSR function" setting changes; when
 * that happens the plugin notices the lost interface and takes the reader back after
 * [RECLAIM_DELAY_MS]. The clean setup is to switch Sunmi's MSR function off (`sunmiService` in
 * `getInfo`, `sunmi.card.openSunmiSettings`) — then nothing competes for the reader.
 *
 * Supported on Sunmi devices only: 1A86:7523 is a generic CH340 id, and elsewhere it is somebody's
 * USB serial adapter. The [SETTING_TAKE_OVER] setting turns the takeover off; the plugin then leaves
 * the reader (and its USB permission) alone and, where Sunmi's card service runs, listens to swipes
 * through Sunmi's SDK (`CardManager`) instead — Sunmi then also types them into the foreground app.
 *
 * Available while the reader is attached, the app holds USB permission for it and the module
 * answered as a card reader. Permission is requested automatically.
 *
 * Provides the `magneticCardReader` interface as a passive provider: only `getInfo` and the
 * `magneticCardReader.onSwipe` event (no `read`/`write` features).
 */
class SunmiCardPlugin(
    private val context: Context? = null
) : BaseHalPlugin() {

    override val pluginId = "sunmi.card"
    override val version = 2

    private var callback: HalPluginEventCallback? = null
    private var pluginContext: PluginContext? = null
    private var receiverRegistered = false

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val readerLock = Any()
    /** Guarded by [readerLock]. */
    private var readerJob: Job? = null
    @Volatile private var disposed = false
    /** [SETTING_TAKE_OVER]: false = leave the reader alone. */
    @Volatile private var takeOver = true
    /** Guarded by [readerLock]: the SDK listener is registered (takeover off, Sunmi service bound). */
    private var sdkListening = false
    /** Guarded by [readerLock]: an SDK bind was started and not yet undone with [CardManager.destroy]. */
    private var sdkBound = false

    private val sdkListener = object : IDataListener.Stub() {
        override fun onResult(data: String?) {
            if (data.isNullOrEmpty() || takeOver) return
            emitSwipe(SunmiMsrProtocol.parseConcatenated(data))
        }
    }

    /** True while the plugin holds the reader and it answered as a card reader. */
    @Volatile private var connected = false
    @Volatile private var firmwareVersion: String? = null
    @Volatile private var serialNumber: String? = null

    private val usbManager: UsbManager?
        get() = context?.getSystemService(Context.USB_SERVICE) as? UsbManager

    private val permissions: UsbPermissionRequester? = context?.let { ctx ->
        // Sees no reader while the takeover is off, so a pending or delayed request does nothing.
        UsbPermissionRequester(ctx, ACTION_USB_PERMISSION, scope, TAG, { if (takeOver) findDevice() else null }) { startReader(settle = false) }
    }

    private val usbReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, intent: Intent) {
            @Suppress("DEPRECATION")
            val dev = intent.getParcelableExtra<UsbDevice>(UsbManager.EXTRA_DEVICE) ?: return
            if (!isCardReader(dev)) return
            when (intent.action) {
                UsbManager.ACTION_USB_DEVICE_ATTACHED -> onAttached(dev, settle = true)
                UsbManager.ACTION_USB_DEVICE_DETACHED -> onDetached()
                ACTION_USB_PERMISSION ->
                    permissions?.onResult(intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false))
            }
        }
    }

    // --- Lifecycle ---

    override fun isSupported(): Boolean =
        Build.BRAND.equals("SUNMI", ignoreCase = true) &&
            context?.packageManager?.hasSystemFeature(PackageManager.FEATURE_USB_HOST) == true

    override fun getSettings(): List<PluginSetting> = listOf(
        PluginSetting(
            key = SETTING_TAKE_OVER,
            title = "Take the card reader over",
            description = "HAL claims the built-in magnetic card reader (a CH340 USB device, 1A86:7523) and delivers " +
                "swipes through its API, which also stops Sunmi typing them into the app in front. Turn off to leave " +
                "the reader to Sunmi or to another app; Sunmi picks it up again when its service next opens it " +
                "(after a restart, or when its MSR function is switched off and on).",
            default = true,
        ),
    )

    override fun onSettingChanged(key: String, value: Boolean) {
        if (key != SETTING_TAKE_OVER || value == takeOver) return
        takeOver = value
        if (value) {
            Log.i(TAG, "takeover turned on")
            stopSdk()
            markDisconnected()
            connectIfAttached(afterStartup = false)
        } else {
            Log.i(TAG, "takeover turned off; releasing the card reader")
            stopReader()
            permissions?.reset()
            markDisconnected()
            startSdk()
        }
    }

    override fun getCapabilities(): List<String> = listOf(CAPABILITY)

    override fun initialize(pluginContext: PluginContext) {
        this.pluginContext = pluginContext
        val ctx = context ?: return
        val filter = IntentFilter().apply {
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
            addAction(ACTION_USB_PERMISSION)
        }
        ContextCompat.registerReceiver(ctx, usbReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        receiverRegistered = true
        pluginContext.setPluginAvailable(false)
        takeOver = pluginContext.getBooleanSetting(SETTING_TAKE_OVER, true)
        if (!takeOver) {
            Log.i(TAG, "takeover is off; leaving the card reader to Sunmi")
            startSdk()
            return
        }
        connectIfAttached(afterStartup = true)
    }

    // --- Sunmi SDK (takeover off) ---

    /** Listens to swipes through Sunmi's card service, where it runs; the plugin stays unavailable otherwise. */
    private fun startSdk() {
        val ctx = context ?: return
        if (!sunmiServiceInstalled()) {
            Log.i(TAG, "no Sunmi card service; the card reader is unavailable while the takeover is off")
            return
        }
        synchronized(readerLock) {
            if (disposed || takeOver || sdkBound) return
            sdkBound = true
        }
        try {
            CardManager.init(ctx) { success -> onSdkBound(success) }
        } catch (e: Exception) {
            Log.w(TAG, "cannot bind Sunmi's card service: ${e.message}")
            synchronized(readerLock) { sdkBound = false }
        }
    }

    private fun onSdkBound(success: Boolean) {
        synchronized(readerLock) {
            if (!success || disposed || takeOver || !sdkBound || sdkListening) {
                if (!success) Log.w(TAG, "Sunmi's card service did not bind")
                return
            }
            try {
                CardManager.registerDataListener(sdkListener)
                sdkListening = true
            } catch (e: Exception) {
                Log.w(TAG, "cannot listen to Sunmi's card service: ${e.message}")
                return
            }
        }
        Log.i(TAG, "listening to swipes through Sunmi's card service")
        updateSdkAvailability()
    }

    private fun stopSdk() {
        val ctx = context ?: return
        synchronized(readerLock) {
            if (sdkListening) {
                try { CardManager.unregisterDataListener(sdkListener) } catch (_: Exception) { /* service gone */ }
                sdkListening = false
            }
            if (sdkBound) {
                try { CardManager.destroy(ctx) } catch (_: Exception) { /* not bound */ }
                sdkBound = false
            }
        }
    }

    /** Through the SDK the plugin is available while the reader is attached. */
    private fun updateSdkAvailability() {
        val listening = synchronized(readerLock) { sdkListening }
        if (listening && !takeOver) pluginContext?.setPluginAvailable(findDevice() != null)
    }

    private fun sdkConnected(): Boolean =
        synchronized(readerLock) { sdkListening } && try { CardManager.isConnected() } catch (_: Exception) { false }

    private fun sdkString(read: () -> String?): String? =
        try { read()?.takeIf { it.isNotBlank() } } catch (_: Exception) { null }

    /** Takes over a reader that is already attached; Sunmi opened it long ago, so no settle wait. */
    private fun connectIfAttached(afterStartup: Boolean) {
        if (!takeOver) return
        val dev = findDevice() ?: return
        when {
            usbManager?.hasPermission(dev) == true -> startReader(settle = false)
            // Not at once at startup: a bundle serving this plugin may be about to displace this built-in copy.
            afterStartup -> permissions?.requestAfterStartup()
            else -> permissions?.request(dev)
        }
    }

    override fun dispose() {
        disposed = true
        permissions?.close()
        stopReader()
        stopSdk()
        scope.cancel()
        if (receiverRegistered) {
            try {
                context?.unregisterReceiver(usbReceiver)
            } catch (_: Exception) {
                // Already unregistered.
            }
            receiverRegistered = false
        }
    }

    override fun setEventCallback(callback: HalPluginEventCallback?) {
        this.callback = callback
    }

    private fun onAttached(dev: UsbDevice, settle: Boolean) {
        if (!takeOver) {
            updateSdkAvailability()
            return
        }
        if (usbManager?.hasPermission(dev) != true) {
            permissions?.request(dev)
            return
        }
        startReader(settle)
    }

    private fun onDetached() {
        stopReader()
        permissions?.reset()
        markDisconnected()
    }

    private fun findDevice(): UsbDevice? = usbManager?.deviceList?.values?.firstOrNull(::isCardReader)

    private fun isCardReader(dev: UsbDevice) =
        dev.vendorId == SunmiMsrProtocol.VENDOR_ID && dev.productId == SunmiMsrProtocol.PRODUCT_ID

    private fun markDisconnected() {
        connected = false
        firmwareVersion = null
        serialNumber = null
        pluginContext?.setPluginAvailable(false)
    }

    // --- Reader loop ---

    /**
     * Starts the reader loop unless it is running. [settle] waits first when the reader was just
     * plugged in and Sunmi's service is about to open and initialise it.
     */
    private fun startReader(settle: Boolean) {
        synchronized(readerLock) {
            if (disposed || !takeOver || readerJob?.isActive == true) return
            val wait = if (settle && sunmiServiceInstalled()) ATTACH_SETTLE_MS else 0L
            readerJob = scope.launch {
                if (wait > 0) delay(wait)
                readerLoop()
            }
        }
    }

    private fun stopReader() {
        synchronized(readerLock) {
            readerJob?.cancel()
            readerJob = null
        }
    }

    private suspend fun readerLoop() {
        var failedIdentifications = 0
        try {
            while (currentCoroutineContext().isActive) {
                val usb = usbManager ?: return
                val dev = findDevice() ?: return
                if (!usb.hasPermission(dev)) {
                    permissions?.request(dev)
                    return
                }
                val uart = try {
                    Ch340Uart(usb, dev)
                } catch (e: IOException) {
                    Log.w(TAG, "cannot open the card reader: ${e.message}")
                    markDisconnected()
                    delay(RETRY_DELAY_MS)
                    continue
                }
                val outcome = try {
                    session(uart)
                } catch (e: IOException) {
                    Log.w(TAG, "card reader I/O error: ${e.message}")
                    SessionEnd.LOST
                } finally {
                    uart.close()
                }
                when (outcome) {
                    SessionEnd.NOT_A_READER -> {
                        markDisconnected()
                        if (++failedIdentifications >= MAX_IDENTIFY_ATTEMPTS) {
                            Log.w(TAG, "1A86:7523 did not answer as the Sunmi card reader; giving up")
                            return
                        }
                        delay(RECLAIM_DELAY_MS)
                    }
                    SessionEnd.LOST -> {
                        // Turned off or stopped: the interface was released on purpose.
                        if (!takeOver || !currentCoroutineContext().isActive) return
                        // Usually Sunmi's service opening the reader again: let it finish its
                        // initialisation, then take the reader back.
                        Log.i(TAG, "card reader taken over or gone; reclaiming in ${RECLAIM_DELAY_MS} ms")
                        markDisconnected()
                        failedIdentifications = 0
                        delay(RECLAIM_DELAY_MS)
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } finally {
            // With the takeover off, availability follows the SDK path, which may already be up.
            if (!disposed && takeOver) markDisconnected()
        }
    }

    private enum class SessionEnd { NOT_A_READER, LOST }

    /** Identifies the module, then reports swipes until the interface is lost. */
    private suspend fun session(uart: Ch340Uart): SessionEnd {
        uart.transact(SunmiMsrProtocol.CMD_STATUS)
        uart.transact(SunmiMsrProtocol.CMD_ENABLE)
        val version = SunmiMsrProtocol.parseVersion(uart.transact(SunmiMsrProtocol.CMD_VERSION))
            ?: return SessionEnd.NOT_A_READER
        val serial = SunmiMsrProtocol.parseSerial(uart.transact(SunmiMsrProtocol.CMD_SERIAL))
        firmwareVersion = version
        serialNumber = serial
        connected = true
        pluginContext?.setPluginAvailable(true)
        Log.i(TAG, "card reader ready: $version (sn $serial)")

        val assembler = SunmiMsrProtocol.FrameAssembler()
        var lostReads = 0
        while (currentCoroutineContext().isActive) {
            when (val r = uart.read(READ_TIMEOUT_MS)) {
                is Ch340Uart.ReadResult.Data -> {
                    lostReads = 0
                    val dropped = assembler.droppedBytes
                    for (frame in assembler.add(r.bytes, r.length)) emitSwipe(SunmiMsrProtocol.parseTracks(frame))
                    if (assembler.droppedBytes > dropped) {
                        Log.w(TAG, "dropped ${assembler.droppedBytes - dropped} bytes outside a card frame")
                    }
                }
                Ch340Uart.ReadResult.Timeout -> lostReads = 0
                Ch340Uart.ReadResult.Lost -> {
                    if (++lostReads >= LOST_READS_THRESHOLD) return SessionEnd.LOST
                    delay(LOST_READ_BACKOFF_MS)
                }
            }
        }
        return SessionEnd.LOST
    }

    private fun emitSwipe(tracks: SunmiMsrProtocol.Tracks) {
        // Tracks.toString() gives lengths only: never log the track contents.
        if (Log.isLoggable(TAG, Log.DEBUG)) Log.d(TAG, "swipe: $tracks")
        val native = JSONObject()
            .put("raw", tracks.raw)
            .put("track1", tracks.track1 ?: JSONObject.NULL)
            .put("track2", tracks.track2 ?: JSONObject.NULL)
            .put("track3", tracks.track3 ?: JSONObject.NULL)
        callback?.onEvent(EVENT_SWIPE, native.toString())
        // Unified interface event: tracks without sentinels, "" for a missing track.
        val unified = JSONObject()
        listOf(tracks.track1, tracks.track2, tracks.track3).forEachIndexed { i, track ->
            unified.put("track${i + 1}", track.orEmpty().removePrefix("%").removePrefix(";").removeSuffix("?"))
        }
        callback?.onEvent(EVENT_ON_SWIPE, unified.toString())
    }

    // --- Sunmi service state ---

    private fun sunmiServiceInstalled(): Boolean {
        val ctx = context ?: return false
        val intent = Intent(SUNMI_CARD_SERVICE_ACTION).setPackage(SUNMI_PACKAGE)
        return ctx.packageManager.resolveService(intent, 0) != null
    }

    /**
     * Whether Sunmi's own MSR handling competes for the reader: `absent` (`CardService` missing or
     * disabled — Peripheral Manager disables it at boot when the firmware's `ph_enable_cardService`
     * is false, as on CPad), `enabled` (it types swipes and grabs the reader on attach), `disabled`,
     * or `unknown`.
     */
    private fun sunmiServiceState(): String {
        if (!sunmiServiceInstalled()) return "absent"
        val value = try {
            Settings.System.getString(context?.contentResolver ?: return "unknown", SUNMI_MSR_SETTING)
        } catch (e: Exception) {
            return "unknown"
        }
        // Sunmi treats a missing value as disabled.
        return if (value?.toIntOrNull()?.let { it != 0 } == true) "enabled" else "disabled"
    }

    private fun openSunmiSettings(): CommandResult {
        val ctx = context ?: return CommandResult.unavailable("No context")
        if (!sunmiServiceInstalled()) return CommandResult.unavailable("Sunmi card reader service not installed")
        val intent = Intent(SUNMI_MSR_SETTINGS_ACTION).setPackage(SUNMI_PACKAGE)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (ctx.packageManager.resolveActivity(intent, 0) == null) {
            return CommandResult.unavailable("Sunmi card reader settings screen not found")
        }
        // The plugin runs in a background service. From Android 10 on, the system silently drops an
        // activity start from there unless the app may draw over other apps, so without that grant
        // "opened" would be a lie.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && !Settings.canDrawOverlays(ctx)) {
            return CommandResult.unavailable(
                "Android blocks opening screens from the background: allow this app to display over other apps, " +
                    "or open Sunmi's card reader settings on the device"
            )
        }
        ctx.startActivity(intent)
        return CommandResult.Success(JSONObject().put("opened", true).toString())
    }

    // --- Descriptor ---

    override fun getDescriptor() = fullDescriptor().let {
        if (BuildConfig.WITH_EXPERIMENTAL) it else it.stripExperimental()
    }

    private fun fullDescriptor(): PluginDescriptor = PluginDescriptor.withFlatLists(
        pluginId = pluginId,
        name = "Sunmi: Magnetic Card Reader (FLEX 3, CPad)",
        description = "Built-in magnetic stripe reader of the Sunmi FLEX 3 and CPad, driven directly over USB; " +
            "reports card swipes and stops Sunmi typing them into the foreground app.",
        version = version,
        experimental = true,
        capabilities = getCapabilities(),
        // Passive provider of the unified `magneticCardReader` interface (below an active reader).
        interfaces = listOf(InterfaceBinding(interfaceId = "magneticCardReader", priority = 50)),
        methods = listOf(
            MethodDescriptor(
                "$CAPABILITY.getInfo",
                "Card reader info: mode = how swipes arrive (usb: HAL holds the reader; sunmiSdk: the takeover is " +
                    "off and Sunmi's card service passes them on, typing them too; off: neither); connected = the " +
                    "reader answers on that path; version / sn of the module; " +
                    "sunmiService = Sunmi's own MSR handling (enabled competes for the reader and types swipes " +
                    "while it holds it; disabled; absent; unknown).",
                CAPABILITY,
                experimental = true,
                exampleParameters = "{}",
                exampleOutput = """{"name": "Sunmi MSR", "version": "MEGAHUNT SecureHead Reader V5.0.0F-S", "sn": "12345678", "mode": "usb", "connected": true, "attached": true, "permission": true, "sunmiService": "disabled"}"""
            ),
            MethodDescriptor(
                "$CAPABILITY.openSunmiSettings",
                "Open Sunmi's card reader settings screen, where its MSR function can be switched off so it " +
                    "no longer competes for the reader.",
                CAPABILITY,
                experimental = true,
                exampleParameters = "{}",
                exampleOutput = """{"opened": true}"""
            )
        ),
        events = listOf(
            EventDescriptor(
                EVENT_SWIPE,
                "Fired when a magnetic stripe card is swiped. Tracks keep their sentinels and are null when not on the card; raw = present tracks concatenated.",
                CAPABILITY,
                exampleEvent = """{"raw": "%B4111111111111111^DOE/JOHN^2512101123400001?;4111111111111111=25121011234000010001?", "track1": "%B4111111111111111^DOE/JOHN^2512101123400001?", "track2": ";4111111111111111=25121011234000010001?", "track3": null}"""
            )
        )
    )

    // --- Execute ---

    private fun sdkMode(): Boolean = !takeOver && synchronized(readerLock) { sdkListening }

    private fun isConnected(): Boolean = if (takeOver) connected else sdkConnected()

    override suspend fun onExecute(method: String, params: String): CommandResult = try {
        when (method) {
            "$CAPABILITY.getInfo" -> CommandResult.Success(
                JSONObject()
                    .put("name", READER_NAME)
                    .put("version", (if (sdkMode()) sdkString(CardManager::getVersion) else firmwareVersion) ?: JSONObject.NULL)
                    .put("sn", (if (sdkMode()) sdkString(CardManager::getSn) else serialNumber) ?: JSONObject.NULL)
                    .put("mode", when { takeOver -> "usb"; sdkMode() -> "sunmiSdk"; else -> "off" })
                    .put("connected", isConnected())
                    .put("attached", findDevice() != null)
                    .put("permission", findDevice()?.let { usbManager?.hasPermission(it) } == true)
                    .put("sunmiService", sunmiServiceState())
                    .toString()
            )
            "$CAPABILITY.openSunmiSettings" -> openSunmiSettings()
            "magneticCardReader.getInfo" -> CommandResult.Success(
                JSONObject().put("name", READER_NAME).put("connected", isConnected()).toString()
            )
            else -> CommandResult.unsupportedMethod(method)
        }
    } catch (e: Exception) {
        CommandResult.internalError(e.message ?: "Card reader error")
    }

    companion object {
        private const val TAG = "SunmiCard"
        private const val CAPABILITY = "sunmi.card"
        private const val EVENT_SWIPE = "sunmi.card.swipe"
        private const val EVENT_ON_SWIPE = "magneticCardReader.onSwipe"
        private const val READER_NAME = "Sunmi MSR"
        private const val SETTING_TAKE_OVER = "takeOver"
        private const val ACTION_USB_PERMISSION = "dev.duma.android.hal.plugins.sunmi.card.USB_PERMISSION"

        private const val SUNMI_PACKAGE = "com.sunmi.peripheralmanager"
        private const val SUNMI_CARD_SERVICE_ACTION = "com.sunmi.mscard.service"
        private const val SUNMI_MSR_SETTINGS_ACTION = "com.sunmi.card.action.MSR_MANAGE"
        private const val SUNMI_MSR_SETTING = "msr_function_enabled"

        /** After a fresh attach Sunmi opens the reader and spends up to ~4 s initialising it. */
        private const val ATTACH_SETTLE_MS = 5_000L
        private const val RECLAIM_DELAY_MS = 5_000L
        private const val RETRY_DELAY_MS = 2_000L
        private const val MAX_IDENTIFY_ATTEMPTS = 3
        private const val READ_TIMEOUT_MS = 500
        private const val LOST_READS_THRESHOLD = 3
        private const val LOST_READ_BACKOFF_MS = 50L
    }
}
