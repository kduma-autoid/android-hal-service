package dev.duma.android.hal.service.e2e

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentFilter
import android.content.ServiceConnection
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Bundle
import android.os.IBinder
import android.os.Looper
import org.robolectric.Shadows.shadowOf

internal const val ACTION_HARDWARE_PLUGIN = "dev.duma.android.hal.HARDWARE_PLUGIN"
internal const val ACTION_HAL_SERVICE = "dev.duma.hal.HAL_SERVICE"

/** Package names of the scenario (plan 18.4); the application ids of the real example flavours and the beta bundle. */
internal object Pkg {
    const val HAL = "dev.duma.android.hal.service"
    const val POS = "dev.duma.android.hal.client.example"
    const val POS_NEXT = "dev.duma.android.hal.client.example.next"
    const val CLIENT = "dev.duma.android.hal.client.example.client"
    const val BETA = "dev.duma.android.hal.plugins.generic.demo.beta.bundle"
}

/**
 * One `<service>` of an installed app: its component, its `<meta-data>`, the binder `onBind` returns, and what
 * the Service would do when its last binder leaves ([onUnbind], e.g. `PluginServiceWrapper.release()`).
 */
internal class FakeService(
    val component: ComponentName,
    val action: String,
    val meta: Map<String, Any>,
    val binder: IBinder,
    val onUnbind: () -> Unit = {},
)

/**
 * What the device's package manager does for the scenario, on top of Robolectric's: installing an app registers its
 * services, bind routing and a package broadcast; uninstalling takes them away again.
 *
 * The in-JVM stand-in has one limit worth knowing: every "app" lives in the one test process and PackageManager is
 * global, so who may see which package is not modelled.
 */
internal class FakePackages(private val app: Application) {
    private val pm get() = shadowOf(app.packageManager)
    private val installed = LinkedHashMap<String, List<FakeService>>()
    private val uids = HashMap<String, Int>()

    /** The services of [pkg] as installed now. */
    fun servicesOf(pkg: String): List<FakeService> = installed[pkg].orEmpty()

    fun isInstalled(pkg: String) = installed.containsKey(pkg)

    /**
     * Installs [pkg] with [services]: package manager entries (with intent filters), bind routing for each component,
     * and (unless [broadcast] is false) `ACTION_PACKAGE_ADDED` followed by an idle main looper. [linuxUid] is the app's
     * linux uid, for `getPackagesForUid` (the caller identity HAL derives from the binder).
     */
    fun installApp(pkg: String, services: List<FakeService>, linuxUid: Int? = null, broadcast: Boolean = true, replacing: Boolean = false) {
        val info = PackageInfo().apply {
            packageName = pkg
            versionName = "0.0.17"
            applicationInfo = ApplicationInfo().apply { packageName = pkg; enabled = true; uid = linuxUid ?: 0 }
        }
        pm.installPackage(info)
        for (s in services) {
            pm.addOrUpdateService(ServiceInfo().apply {
                packageName = s.component.packageName
                name = s.component.className
                exported = true
                metaData = Bundle().apply {
                    s.meta.forEach { (k, v) ->
                        when (v) {
                            is Int -> putInt(k, v)
                            else -> putString(k, v.toString())
                        }
                    }
                }
                applicationInfo = info.applicationInfo
            })
            pm.addIntentFilterForService(s.component, IntentFilter(s.action))
            allowBinding(s.component)
            shadowOf(app).setComponentNameAndServiceForBindServiceForIntent(
                Intent(s.action).setComponent(s.component), s.component, s.binder
            )
        }
        if (linuxUid != null) {
            pm.setPackagesForUid(linuxUid, pkg)
            uids[pkg] = linuxUid
        }
        installed[pkg] = services
        if (broadcast) broadcast(Intent.ACTION_PACKAGE_ADDED, pkg, replacing)
    }

    /** Removes [pkg]: its services stop resolving, then `ACTION_PACKAGE_REMOVED`. */
    fun uninstall(pkg: String, broadcast: Boolean = true) {
        val services = installed.remove(pkg) ?: return
        for (s in services) {
            pm.clearIntentFilterForService(s.component)
            pm.removeService(s.component)
            // Android refuses to bind a component that is no longer installed; Robolectric needs to be told.
            shadowOf(app).declareComponentUnbindable(s.component)
        }
        uids.remove(pkg)?.let { pm.setPackagesForUid(it) }
        runCatching { pm.removePackage(pkg) }
        if (broadcast) broadcast(Intent.ACTION_PACKAGE_REMOVED, pkg)
    }

    /** Undoes [ShadowApplication.declareComponentUnbindable] (a reinstall); Robolectric has no public API for it. */
    private fun allowBinding(component: ComponentName) {
        val instrumentation = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation()
        val shadow = org.robolectric.shadow.api.Shadow.extract<Any>(instrumentation)
        val list = shadow.javaClass.getDeclaredMethod("getUnbindableComponents").apply { isAccessible = true }
            .invoke(shadow) as MutableList<*>
        list.remove(component)
    }

    fun broadcast(action: String, pkg: String, replacing: Boolean = false) {
        app.sendBroadcast(Intent(action, Uri.parse("package:$pkg")).putExtra(Intent.EXTRA_REPLACING, replacing))
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** A bound connection ended: tells the service when it was the last one (what Android does with `onUnbind`). */
    internal fun connectionEnded(component: ComponentName?) {
        val service = installed.values.flatten().firstOrNull { it.component == component } ?: return
        service.onUnbind()
    }
}

/**
 * HAL Service's context: like the application, but it knows which component each `ServiceConnection` was bound to,
 * so `unbindService` reaches [FakePackages.connectionEnded] the way Android's `Service.onUnbind` does. Without it the
 * fake slot would keep HAL's lease for a copy HAL has already let go of.
 */
internal class HalContext(base: Context, private val packages: FakePackages) : ContextWrapper(base) {
    private val bound = HashMap<ServiceConnection, ComponentName>()

    /** As in production (`watchPackages(this)` in HalService): the registry's own-package broadcast filter sees HAL's name. */
    override fun getPackageName(): String = Pkg.HAL

    override fun bindService(service: Intent, conn: ServiceConnection, flags: Int): Boolean {
        val ok = super.bindService(service, conn, flags)
        if (ok) service.component?.let { synchronized(bound) { bound[conn] = it } }
        return ok
    }

    override fun unbindService(conn: ServiceConnection) {
        val component = synchronized(bound) { bound.remove(conn) }
        super.unbindService(conn)
        val remaining = synchronized(bound) { bound.containsValue(component) }
        if (component != null && !remaining) packages.connectionEnded(component)
    }
}
