package dev.duma.android.hal.service.service

import android.Manifest
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import dev.duma.android.hal.contract.allEvents
import dev.duma.android.hal.contract.allMethods
import dev.duma.android.hal.service.R
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.Collections
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import dev.duma.android.hal.service.BuildConfig
import dev.duma.android.hal.service.auth.DeviceKeyManager
import dev.duma.android.hal.service.auth.permissionList
import dev.duma.android.hal.service.config.ServerConfig
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.content.pm.PackageInfoCompat
import androidx.lifecycle.lifecycleScope
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import android.view.Gravity
import androidx.appcompat.app.ActionBarDrawerToggle
import androidx.appcompat.widget.Toolbar
import androidx.drawerlayout.widget.DrawerLayout
import com.google.android.material.navigation.NavigationView
import dev.duma.android.hal.contract.isInterfaceDefinerOnly
import dev.duma.android.hal.service.plugin.PluginRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import androidx.core.net.toUri

/**
 * Main dashboard activity with TabLayout for organized display of HAL Service status,
 * transports, plugins, broadcast config, and token management.
 */
class DashboardActivity : AppCompatActivity() {

    companion object {
        private const val REQUEST_NOTIFICATION_PERMISSION = 1001
    }

    private lateinit var drawerLayout: DrawerLayout
    private lateinit var contentFrame: FrameLayout
    private var currentSection = 0

    private val sectionTitles = arrayOf("Dashboard", "Transports", "Broadcasts", "Plugins", "Interfaces", "Tokens", "Security")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isStatusBarContrastEnforced = true
            window.navigationBarColor = Color.TRANSPARENT
        } else {
            window.navigationBarColor = Color.BLACK
        }
        window.statusBarColor = ContextCompat.getColor(this, R.color.purple_700)

        val toolbar = Toolbar(this).apply {
            val ta = context.obtainStyledAttributes(intArrayOf(androidx.appcompat.R.attr.colorPrimary))
            setBackgroundColor(ta.getColor(0, Color.parseColor("#6200EE")))
            ta.recycle()
            setTitleTextColor(Color.WHITE)
            title = "Dashboard"
            setOnApplyWindowInsetsListener { v, insets ->
                v.setPadding(v.paddingLeft, insets.systemWindowInsetTop, v.paddingRight, v.paddingBottom)
                insets
            }
        }

        contentFrame = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f)
        }

        val mainContent = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(toolbar)
            addView(contentFrame)
        }

        val navigationView = NavigationView(this).apply {
            layoutParams = DrawerLayout.LayoutParams(
                DrawerLayout.LayoutParams.WRAP_CONTENT,
                DrawerLayout.LayoutParams.MATCH_PARENT,
                Gravity.START
            )

            val versionText = try {
                val info = packageManager.getPackageInfo(packageName, 0)
                "v${info.versionName} (${PackageInfoCompat.getLongVersionCode(info)})"
            } catch (_: Exception) { "" }

            addHeaderView(LinearLayout(this@DashboardActivity).apply {
                orientation = LinearLayout.VERTICAL
                val ta = context.obtainStyledAttributes(intArrayOf(androidx.appcompat.R.attr.colorPrimary))
                setBackgroundColor(ta.getColor(0, Color.parseColor("#6200EE")))
                ta.recycle()
                setPadding(48, 48, 48, 32)
                setOnApplyWindowInsetsListener { v, insets ->
                    v.setPadding(v.paddingLeft, insets.systemWindowInsetTop + 48, v.paddingRight, v.paddingBottom)
                    insets
                }
                addView(TextView(this@DashboardActivity).apply {
                    text = "HAL Service"
                    setTextColor(Color.WHITE)
                    textSize = 20f
                    setTypeface(null, android.graphics.Typeface.BOLD)
                })
                addView(TextView(this@DashboardActivity).apply {
                    text = versionText
                    setTextColor(Color.parseColor("#CCFFFFFF"))
                    textSize = 14f
                })
            })

            sectionTitles.forEachIndexed { index, title ->
                menu.add(0, index, index, title)
            }
            menu.setGroupCheckable(0, true, true)
            menu.findItem(0)?.isChecked = true

            // Demo link at the bottom
            val demoId = sectionTitles.size + 1
            menu.add(1, demoId, demoId, "Open Web Demo").apply {
                isCheckable = false
            }

            setNavigationItemSelectedListener { item ->
                if (item.itemId == demoId) {
                    try {
                        startActivity(Intent(Intent.ACTION_VIEW, "https://hal.duma.dev/".toUri()))
                    } catch (_: android.content.ActivityNotFoundException) {
                        Toast.makeText(this@DashboardActivity, "No browser available", Toast.LENGTH_SHORT).show()
                    }
                    drawerLayout.closeDrawers()
                } else {
                    currentSection = item.itemId
                    toolbar.title = sectionTitles[currentSection]
                    refreshCurrentTab()
                    drawerLayout.closeDrawers()
                }
                true
            }
        }

        drawerLayout = DrawerLayout(this).apply {
            // It holds the focus, in touch mode too. A key press (a scanner typing) would draw the focus
            // highlight over the whole screen, and touching it does not take that away again.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) defaultFocusHighlightEnabled = false
            addView(mainContent)
            addView(navigationView)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
                    v.systemGestureExclusionRects = listOf(
                        android.graphics.Rect(0, 0, 80, v.height)
                    )
                }
            }
        }

        setSupportActionBar(toolbar)
        val toggle = ActionBarDrawerToggle(this, drawerLayout, toolbar, 0, 0)
        drawerLayout.addDrawerListener(toggle)
        toggle.syncState()

        setContentView(drawerLayout)

        requestMissingPermissions()
        // Only when opened, not when recreated: a keyboard coming or going does that, such as a scanner
        // handed back on Stop, and it would start the service the user has just stopped.
        if (savedInstanceState == null) autoStartService()
    }

    override fun onResume() {
        super.onResume()
        refreshCurrentTab()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (currentSection == 0) refreshCurrentTab()
    }

    private fun refreshCurrentTab() {
        contentFrame.removeAllViews()
        when (currentSection) {
            0 -> contentFrame.addView(buildDashboardTab())
            1 -> contentFrame.addView(buildTransportsTab())
            2 -> contentFrame.addView(buildBroadcastsTab())
            3 -> contentFrame.addView(buildPluginsTab())
            4 -> contentFrame.addView(buildInterfacesTab())
            5 -> contentFrame.addView(buildTokensTab())
            6 -> contentFrame.addView(buildSecurityTab())
        }
    }

    // ==================== Tab 1: Dashboard ====================

    private fun buildDashboardTab(): View {
        val layout = tabContent()

        // Service status
        val running = HalService.isServiceRunning
        layout.addView(TextView(this).apply {
            text = if (running) "Service status: running" else "Service status: stopped"
            textSize = 16f
            setTypeface(null, Typeface.BOLD)
            setTextColor(if (running) Color.parseColor("#2E7D32") else Color.parseColor("#C62828"))
            setPadding(0, 0, 0, 16)
        })

        // Start/Stop
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 0, 0, 16)
        }
        row.addView(Button(this).apply {
            text = "Start"
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = 8
            }
            setOnClickListener {
                HalServiceLauncher.start(this@DashboardActivity)
                pollServiceReady()
            }
        })
        row.addView(Button(this).apply {
            text = "Stop"
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = 8
            }
            setOnClickListener {
                HalServiceLauncher.stop(this@DashboardActivity)
                refreshCurrentTab()
            }
        })
        layout.addView(row)

        // Endpoint info
        val boundHost = HalService.boundHost
        val boundPort = HalService.boundPort
        val displayHost = boundHost.takeIf { it != "0.0.0.0" } ?: "localhost"
        // When bound to all interfaces (development "LAN access" mode), surface the device's
        // own LAN addresses so it's clear where other machines on the network can reach it.
        val lanAddresses = if (boundHost == "0.0.0.0") deviceLanAddresses() else emptyList()
        layout.addView(sectionHeader("Endpoints"))
        layout.addView(TextView(this).apply {
            text = buildString {
                appendLine("Bind address: $boundHost")
                appendLine("Port: $boundPort")
                appendLine("WebSocket: ws://$displayHost:$boundPort/ws")
                appendLine("HTTP API: http://$displayHost:$boundPort/api")
                if (lanAddresses.isNotEmpty()) {
                    appendLine()
                    appendLine("Reachable on this network:")
                    for (ip in lanAddresses) {
                        appendLine("  http://$ip:$boundPort/api")
                        appendLine("  ws://$ip:$boundPort/ws")
                    }
                }
                appendLine()
                appendLine("POST /api/token — Request token")
                appendLine("POST /api/execute — Execute command")
                appendLine("GET  /api/health — Health check")
                appendLine("GET  /api/status — Service status")
                appendLine("GET  /api/describe — API description")
            }
            textSize = 13f
            setTypeface(Typeface.MONOSPACE, Typeface.NORMAL)
        })

        // Development-only server toggles. Defaults match a production build (localhost:8400);
        // each option is opt-in. "LAN access as local" treats remote/LAN callers like local ones
        // until a proper remote-access mode exists.
        if (BuildConfig.DEVELOPMENT) {
            val serverConfig = HalService.serverConfig ?: ServerConfig(this)
            layout.addView(sectionHeader("Server (development)"))

            val portField = EditText(this).apply {
                setText(serverConfig.getPort().toString())
                hint = ServerConfig.DEFAULT_PORT.toString()
                inputType = InputType.TYPE_CLASS_NUMBER
                isEnabled = serverConfig.isCustomPortEnabled()
            }
            val customPortCheck = CheckBox(this).apply {
                text = "Custom port"
                textSize = 14f
                isChecked = serverConfig.isCustomPortEnabled()
                setOnCheckedChangeListener { _, checked -> portField.isEnabled = checked }
            }
            layout.addView(customPortCheck)
            layout.addView(portField)

            val lanCheck = CheckBox(this).apply {
                text = "LAN access as local (bind 0.0.0.0 instead of 127.0.0.1)"
                textSize = 14f
                isChecked = serverConfig.isLanAccessAsLocal()
            }
            layout.addView(lanCheck)

            layout.addView(Button(this).apply {
                text = "Save server settings"
                setOnClickListener {
                    val customPort = customPortCheck.isChecked
                    val port = portField.text.toString().trim().toIntOrNull()
                    if (customPort && (port == null || port !in 1..65535)) {
                        Toast.makeText(
                            this@DashboardActivity,
                            "Invalid port (1-65535)",
                            Toast.LENGTH_SHORT
                        ).show()
                        return@setOnClickListener
                    }
                    serverConfig.setCustomPortEnabled(customPort)
                    if (port != null && port in 1..65535) serverConfig.setPort(port)
                    serverConfig.setLanAccessAsLocal(lanCheck.isChecked)
                    Toast.makeText(
                        this@DashboardActivity,
                        "Saved. Restarting server…",
                        Toast.LENGTH_SHORT
                    ).show()
                    restartService()
                }
            })
            layout.addView(TextView(this).apply {
                text = "Saving restarts the server to apply. Development builds only."
                textSize = 12f
                setTextColor(Color.GRAY)
                setPadding(0, 4, 0, 0)
            })
        }

        return wrapInScrollView(layout)
    }

    // ==================== Tab 2: Transports ====================

    private fun buildTransportsTab(): View {
        val layout = tabContent()

        val registry = HalService.transportRegistry
        if (registry == null) {
            layout.addView(notRunningText())
            return wrapInScrollView(layout)
        }

        val commandTransports = registry.getCommandTransports()
        val eventTransports = registry.getEventTransports()

        if (commandTransports.isEmpty() && eventTransports.isEmpty()) {
            layout.addView(TextView(this).apply {
                text = "No transports registered"
                textSize = 13f
                setTextColor(Color.GRAY)
            })
        }

        if (commandTransports.isNotEmpty()) {
            layout.addView(sectionHeader("Command Transports"))
            for (transport in commandTransports) {
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    setPadding(0, 8, 0, 8)
                }

                row.addView(TextView(this).apply {
                    text = "${transport.displayName}"
                    textSize = 14f
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                })

                row.addView(statusBadge(transport.isRunning))

                if (transport.transportId == "intent") {
                    try {
                        val cls = Class.forName("dev.duma.android.hal.transport.intent.IntentTransport")
                        val companion = cls.getDeclaredField("Companion").get(null)
                        val getter = companion.javaClass.getMethod("getIsTransportEnabled")
                        val setter = companion.javaClass.getMethod("setIsTransportEnabled", Boolean::class.java)

                        @Suppress("UseSwitchCompatOrMaterialCode")
                        row.addView(Switch(this).apply {
                            isChecked = getter.invoke(companion) as Boolean
                            setOnCheckedChangeListener { _, isChecked -> setter.invoke(companion, isChecked) }
                        })
                    } catch (_: Exception) { }
                }

                layout.addView(row)
                layout.addView(divider())
            }
        }

        if (eventTransports.isNotEmpty()) {
            layout.addView(sectionHeader("Event Transports"))
            for (transport in eventTransports) {
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    setPadding(0, 8, 0, 8)
                }

                row.addView(TextView(this).apply {
                    text = "${transport.displayName}"
                    textSize = 14f
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                })

                row.addView(statusBadge(transport.isRunning))

                if (transport.isToggleable) {
                    @Suppress("UseSwitchCompatOrMaterialCode")
                    row.addView(Switch(this).apply {
                        isChecked = transport.isEnabled
                        setOnCheckedChangeListener { _, isChecked -> transport.isEnabled = isChecked }
                    })
                }

                layout.addView(row)
                layout.addView(divider())
            }
        }

        return wrapInScrollView(layout)
    }

    // ==================== Tab 3: Broadcasts ====================

    private fun buildBroadcastsTab(): View {
        val layout = tabContent()

        val pluginReg = HalService.pluginRegistry
        val config = HalService.broadcastConfig
        if (pluginReg == null || config == null) {
            layout.addView(notRunningText())
            return wrapInScrollView(layout)
        }

        val allEvents = pluginReg.getSupportedDescriptors()
            .flatMap { it.allEvents }
            .distinctBy { it.name }

        if (allEvents.isEmpty()) {
            layout.addView(TextView(this).apply {
                text = "No events available"
                textSize = 13f
                setTextColor(Color.GRAY)
            })
        } else {
            layout.addView(TextView(this).apply {
                text = "Events forwarded via Android Broadcast:"
                textSize = 13f
                setPadding(0, 0, 0, 8)
            })

            for (event in allEvents) {
                layout.addView(CheckBox(this).apply {
                    text = "${event.name} — ${event.description}"
                    textSize = 13f
                    isChecked = config.isEventEnabled(event.name)
                    setOnCheckedChangeListener { _, isChecked ->
                        if (isChecked) config.enableEvent(event.name)
                        else config.disableEvent(event.name)
                    }
                })
            }
        }

        return wrapInScrollView(layout)
    }

    // ==================== Tab 4: Plugins ====================

    private fun buildPluginsTab(): View {
        val layout = tabContent()

        val pluginReg = HalService.pluginRegistry
        if (pluginReg == null) {
            layout.addView(notRunningText())
            return wrapInScrollView(layout)
        }

        // Interface definers (interface.*) have no API of their own — the Interfaces tab lists them;
        // here they only sit in the collapsed group so the plugin list shows real plugins.
        val (definers, descriptors) = pluginReg.getAllDescriptors().partition { it.isInterfaceDefinerOnly }
        val unsupportedIds = pluginReg.getUnsupportedPluginIds()
        val unavailableIds = pluginReg.getUnavailablePluginIds()
        val experimentalIds = pluginReg.getExperimentalPluginIds()

        // Unsupported (never supported) and unavailable (registered but hardware absent now) are both hidden.
        val hiddenNonExpIds = unsupportedIds + unavailableIds

        val normal = descriptors.filter { it.pluginId !in hiddenNonExpIds && it.pluginId !in experimentalIds }.sortedBy { it.name }
        val experimental = descriptors.filter { it.pluginId in experimentalIds && it.pluginId !in hiddenNonExpIds }.sortedBy { it.name }
        val unavailable = descriptors.filter { it.pluginId in unavailableIds && it.pluginId !in unsupportedIds }.sortedBy { it.name }
        val unsupported = descriptors.filter { it.pluginId in unsupportedIds }.sortedBy { it.name }
        val definersSorted = definers.sortedBy { it.name }
        val hidden = experimental + unavailable + unsupported + definersSorted

        if (normal.isEmpty() && hidden.isEmpty()) {
            layout.addView(TextView(this).apply {
                text = "No plugins registered"
                textSize = 13f
                setTextColor(Color.GRAY)
            })
        } else {
            for (desc in normal) {
                layout.addView(buildPluginBlock(desc, pluginReg, isUnsupported = false, isUnavailable = false, isExperimental = false))
                layout.addView(divider())
            }

            if (hidden.isNotEmpty()) {
                val hiddenContainer = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    visibility = View.GONE
                }

                for (desc in experimental) {
                    hiddenContainer.addView(buildPluginBlock(desc, pluginReg, isUnsupported = false, isUnavailable = false, isExperimental = true))
                    hiddenContainer.addView(divider())
                }
                for (desc in unavailable) {
                    hiddenContainer.addView(buildPluginBlock(desc, pluginReg, isUnsupported = false, isUnavailable = true, isExperimental = desc.pluginId in experimentalIds))
                    hiddenContainer.addView(divider())
                }
                for (desc in unsupported) {
                    hiddenContainer.addView(buildPluginBlock(desc, pluginReg, isUnsupported = true, isUnavailable = false, isExperimental = desc.pluginId in experimentalIds))
                    hiddenContainer.addView(divider())
                }
                for (desc in definersSorted) {
                    hiddenContainer.addView(buildPluginBlock(desc, pluginReg, isUnsupported = false, isUnavailable = false, isExperimental = false))
                    hiddenContainer.addView(divider())
                }

                val parts = mutableListOf<String>()
                if (experimental.isNotEmpty()) parts.add("${experimental.size} experimental")
                if (unavailable.isNotEmpty()) parts.add("${unavailable.size} unavailable")
                if (unsupported.isNotEmpty()) parts.add("${unsupported.size} unsupported")
                val pluginParts = parts.joinToString(" + ").let { if (it.isEmpty()) "" else it + " plugin${if (hidden.size - definersSorted.size != 1) "s" else ""}" }
                val definerPart = if (definersSorted.isEmpty()) "" else "${definersSorted.size} interface definer${if (definersSorted.size != 1) "s" else ""}"
                val collapsedLabel = listOf(pluginParts, definerPart).filter { it.isNotEmpty() }.joinToString(" + ")

                val toggleButton = Button(this).apply {
                    text = collapsedLabel
                    setOnClickListener {
                        if (hiddenContainer.visibility == View.GONE) {
                            hiddenContainer.visibility = View.VISIBLE
                            text = "Hide hidden plugins"
                        } else {
                            hiddenContainer.visibility = View.GONE
                            text = collapsedLabel
                        }
                    }
                }

                layout.addView(toggleButton)
                layout.addView(hiddenContainer)
            }
        }

        return wrapInScrollView(layout)
    }

    private fun buildPluginBlock(desc: dev.duma.android.hal.contract.PluginDescriptor, pluginReg: PluginRegistry, isUnsupported: Boolean, isUnavailable: Boolean, isExperimental: Boolean): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 8, 0, 8)
            val isExperimentalEnabled = isExperimental && HalService.experimentalConfig?.isPluginEnabled(desc.pluginId) == true
            if (isUnsupported || isUnavailable || (isExperimental && !isExperimentalEnabled)) alpha = 0.5f
            isClickable = true
            isFocusable = true
            setBackgroundResource(android.R.attr.selectableItemBackground.let { attr ->
                val ta = obtainStyledAttributes(intArrayOf(attr))
                val resId = ta.getResourceId(0, 0)
                ta.recycle()
                resId
            })
            setOnClickListener {
                startActivity(Intent(this@DashboardActivity, PluginDetailActivity::class.java).apply {
                    putExtra(PluginDetailActivity.EXTRA_PLUGIN_ID, desc.pluginId)
                })
            }

            addView(TextView(this@DashboardActivity).apply {
                text = desc.name
                textSize = 15f
                setTypeface(null, Typeface.BOLD)
            })

            addView(TextView(this@DashboardActivity).apply {
                text = desc.pluginId
                textSize = 13f
                setTextColor(Color.GRAY)
            })

            addView(TextView(this@DashboardActivity).apply {
                text = "Version: ${desc.version}"
                textSize = 13f
            })

            val info = pluginReg.getPluginInfo(desc.pluginId)
            val sourceText = when (info?.source) {
                PluginRegistry.PluginSource.EXTERNAL -> "External (${info.packageName})"
                PluginRegistry.PluginSource.BUILT_IN -> "Built-in"
                else -> "Unknown"
            }
            addView(TextView(this@DashboardActivity).apply {
                text = "Source: $sourceText"
                textSize = 13f
            })

            addView(TextView(this@DashboardActivity).apply {
                text = "Capabilities: ${desc.capabilities.joinToString(", ")}"
                textSize = 13f
            })

            val infoParts = mutableListOf<String>()
            val methodCount = desc.allMethods.size
            val eventCount = desc.allEvents.size
            if (methodCount > 0) infoParts.add("$methodCount methods")
            if (eventCount > 0) infoParts.add("$eventCount events")
            if (isUnsupported) infoParts.add("UNSUPPORTED")
            if (isUnavailable) infoParts.add("UNAVAILABLE")
            if (isExperimental) infoParts.add("EXPERIMENTAL")

            if (infoParts.isNotEmpty()) {
                addView(TextView(this@DashboardActivity).apply {
                    text = infoParts.joinToString(", ")
                    textSize = 13f
                    when {
                        isUnsupported -> {
                            setTypeface(null, Typeface.BOLD)
                            setTextColor(Color.parseColor("#C62828"))
                        }
                        isUnavailable -> {
                            setTypeface(null, Typeface.BOLD)
                            setTextColor(Color.parseColor("#8E24AA"))
                        }
                        isExperimental -> {
                            setTypeface(null, Typeface.BOLD)
                            setTextColor(Color.parseColor("#E65100"))
                        }
                        else -> setTextColor(Color.DKGRAY)
                    }
                })
            }
        }
    }

    // ==================== Tab 5: Interfaces ====================

    private fun buildInterfacesTab(): View {
        val layout = tabContent()

        val pluginReg = HalService.pluginRegistry
        if (pluginReg == null) {
            layout.addView(notRunningText())
            return wrapInScrollView(layout)
        }

        val interfaces = pluginReg.getRegisteredInterfaces().sortedBy { it.interfaceId }
        if (interfaces.isEmpty()) {
            layout.addView(TextView(this).apply {
                text = "No interfaces registered"
                textSize = 13f
                setTextColor(Color.GRAY)
            })
        } else {
            for (contract in interfaces) {
                layout.addView(buildInterfaceBlock(contract, pluginReg))
                layout.addView(divider())
            }
        }

        return wrapInScrollView(layout)
    }

    private fun buildInterfaceBlock(contract: dev.duma.android.hal.contract.InterfaceContract, pluginReg: PluginRegistry): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 8, 0, 8)
            isClickable = true
            isFocusable = true
            setBackgroundResource(android.R.attr.selectableItemBackground.let { attr ->
                val ta = obtainStyledAttributes(intArrayOf(attr))
                val resId = ta.getResourceId(0, 0)
                ta.recycle()
                resId
            })
            setOnClickListener {
                startActivity(Intent(this@DashboardActivity, InterfaceDetailActivity::class.java).apply {
                    putExtra(InterfaceDetailActivity.EXTRA_INTERFACE_ID, contract.interfaceId)
                })
            }

            addView(TextView(this@DashboardActivity).apply {
                text = contract.interfaceId
                textSize = 15f
                setTypeface(null, Typeface.BOLD)
            })
            addView(TextView(this@DashboardActivity).apply {
                text = "Version: ${contract.version}"
                textSize = 13f
            })
            // "available" is about the hardware being there, not about the user's choice — counting a
            // provider the user switched off as unavailable made the Dashboard read like a fault.
            val implementors = pluginReg.getAllInterfaceImplementors(contract.interfaceId)
            val available = implementors.count { it.available && it.supported }
            val total = implementors.size
            addView(TextView(this@DashboardActivity).apply {
                text = "${contract.methods.size} methods · $available/$total providers available"
                textSize = 13f
                setTextColor(Color.DKGRAY)
            })
            if (contract.features.isNotEmpty()) {
                addView(TextView(this@DashboardActivity).apply {
                    text = "Features: ${contract.features.joinToString(", ") { it.key }}"
                    textSize = 13f
                    setTextColor(Color.GRAY)
                })
            }
        }
    }

    // ==================== Tab 4: Tokens ====================

    private fun buildTokensTab(): View {
        val dao = HalService.tokenDao
        if (dao == null) {
            val layout = tabContent()
            layout.addView(notRunningText())
            return wrapInScrollView(layout)
        }

        val recyclerView = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(this@DashboardActivity)
            setPadding(32, 16, 32, 32)
            clipToPadding = false
        }

        val emptyView = TextView(this).apply {
            text = "No active tokens"
            textSize = 13f
            setTextColor(Color.GRAY)
            setPadding(32, 32, 32, 32)
            visibility = View.GONE
        }

        val container = FrameLayout(this).apply {
            addView(recyclerView)
            addView(emptyView)
        }

        val swipeRefresh = SwipeRefreshLayout(this).apply {
            addView(container)
        }

        val adapter = TokenAdapter(emptyView, recyclerView)
        recyclerView.adapter = adapter

        val touchHelper = ItemTouchHelper(object : ItemTouchHelper.SimpleCallback(0, ItemTouchHelper.LEFT or ItemTouchHelper.RIGHT) {
            override fun onMove(rv: RecyclerView, vh: RecyclerView.ViewHolder, target: RecyclerView.ViewHolder) = false
            override fun onSwiped(vh: RecyclerView.ViewHolder, direction: Int) {
                val position = vh.bindingAdapterPosition
                val token = adapter.tokens[position]
                AlertDialog.Builder(this@DashboardActivity)
                    .setTitle("Revoke token")
                    .setMessage("Revoke token for client \"${token.clientId}\"?")
                    .setPositiveButton("Revoke") { _, _ ->
                        lifecycleScope.launch {
                            withContext(Dispatchers.IO) { dao.deleteByToken(token.token) }
                            loadTokens(adapter, swipeRefresh)
                        }
                    }
                    .setNegativeButton("Cancel") { _, _ ->
                        adapter.notifyItemChanged(position)
                    }
                    .setOnCancelListener {
                        adapter.notifyItemChanged(position)
                    }
                    .show()
            }
        })
        touchHelper.attachToRecyclerView(recyclerView)

        swipeRefresh.setOnRefreshListener { loadTokens(adapter, swipeRefresh) }
        loadTokens(adapter, swipeRefresh)
        return swipeRefresh
    }

    private fun loadTokens(adapter: TokenAdapter, swipeRefresh: SwipeRefreshLayout) {
        swipeRefresh.isRefreshing = true
        val dao = HalService.tokenDao ?: return

        lifecycleScope.launch {
            val tokens = withContext(Dispatchers.IO) { dao.getAll() }
            swipeRefresh.isRefreshing = false
            adapter.tokens = tokens
            adapter.notifyDataSetChanged()
        }
    }

    private inner class TokenAdapter(
        private val emptyView: View,
        private val recyclerView: RecyclerView
    ) : RecyclerView.Adapter<TokenAdapter.VH>() {
        var tokens: List<dev.duma.android.hal.service.auth.TokenEntity> = emptyList()
            set(value) {
                field = value
                emptyView.visibility = if (value.isEmpty()) View.VISIBLE else View.GONE
                recyclerView.visibility = if (value.isEmpty()) View.GONE else View.VISIBLE
            }
        private val dateFormat = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())

        inner class VH(val layout: LinearLayout) : RecyclerView.ViewHolder(layout)

        override fun onCreateViewHolder(parent: android.view.ViewGroup, viewType: Int): VH {
            val layout = LinearLayout(parent.context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, 12, 0, 12)
                layoutParams = RecyclerView.LayoutParams(MATCH_PARENT, RecyclerView.LayoutParams.WRAP_CONTENT)
            }
            return VH(layout)
        }

        override fun getItemCount() = tokens.size

        override fun onBindViewHolder(holder: VH, position: Int) {
            val token = tokens[position]
            holder.layout.removeAllViews()

            holder.layout.addView(TextView(this@DashboardActivity).apply {
                text = "Client: ${token.clientId} (${token.clientType})"
                textSize = 14f
                setTypeface(null, Typeface.BOLD)
            })

            val permList = token.permissionList
            val permText = if (permList.isEmpty()) "Permissions: none (service methods only)"
                else "Permissions:\n" + permList.joinToString("\n") { "  \u2022 $it" }
            holder.layout.addView(TextView(this@DashboardActivity).apply {
                text = permText
                textSize = 13f
            })

            val bindingParts = mutableListOf<String>()
            token.boundPackageName?.let { bindingParts.add("App: $it") }
            token.boundCertHash?.let { bindingParts.add("Cert: ${it.take(12)}...") }
            token.boundOrigin?.let { bindingParts.add("Origin: $it") }
            if (bindingParts.isNotEmpty()) {
                holder.layout.addView(TextView(this@DashboardActivity).apply {
                    text = bindingParts.joinToString("\n")
                    textSize = 13f
                })
            }

            holder.layout.addView(TextView(this@DashboardActivity).apply {
                val grantedByLabel = token.grantedBy.let {
                    val parts = it.split(":", limit = 2)
                    val source = parts[0].replace("_", " ")
                    if (parts.size > 1) "$source (${parts[1]})" else source
                }
                text = "Granted by: $grantedByLabel at ${dateFormat.format(Date(token.grantedAt))}"
                textSize = 13f
            })

            holder.layout.addView(TextView(this@DashboardActivity).apply {
                text = if (token.expiresAt != null) "Expires: ${dateFormat.format(Date(token.expiresAt))}" else "Expires: never"
                textSize = 13f
            })

            val tokenPreview = "${token.token.take(5)}...${token.token.takeLast(5)}"
            holder.layout.addView(TextView(this@DashboardActivity).apply {
                text = "Token: $tokenPreview"
                textSize = 12f
                setTextColor(Color.GRAY)
            })

            holder.layout.addView(TextView(this@DashboardActivity).apply {
                text = "Swipe to revoke"
                textSize = 11f
                setTextColor(Color.GRAY)
                setPadding(0, 4, 0, 0)
            })
        }
    }

    // ==================== Tab 6: Security ====================

    private fun buildSecurityTab(): View {
        val layout = tabContent()

        // Permissions
        layout.addView(sectionHeader("Permissions"))

        val canOverlay = Settings.canDrawOverlays(this)
        layout.addView(TextView(this).apply {
            text = "Overlay: " + if (canOverlay) "GRANTED" else "NOT GRANTED"
            textSize = 14f
            setTextColor(if (canOverlay) Color.parseColor("#2E7D32") else Color.parseColor("#C62828"))
            setPadding(0, 4, 0, 4)
        })
        if (!canOverlay) {
            layout.addView(Button(this).apply {
                text = "Enable overlay permission"
                setOnClickListener {
                    startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
                }
            })
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val canNotify = ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            layout.addView(TextView(this).apply {
                text = "Notifications: " + if (canNotify) "GRANTED" else "NOT GRANTED"
                textSize = 14f
                setTextColor(if (canNotify) Color.parseColor("#2E7D32") else Color.parseColor("#C62828"))
                setPadding(0, 4, 0, 4)
            })
            if (!canNotify) {
                layout.addView(Button(this).apply {
                    text = "Enable notifications"
                    setOnClickListener {
                        ActivityCompat.requestPermissions(
                            this@DashboardActivity,
                            arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                            REQUEST_NOTIFICATION_PERMISSION
                        )
                    }
                })
            }
        }

        // Super permissions
        layout.addView(sectionHeader("Super Permissions"))
        val superPrefs = getSharedPreferences("hal_super", MODE_PRIVATE)
        @Suppress("UseSwitchCompatOrMaterialCode")
        layout.addView(Switch(this).apply {
            text = "Allow super permissions via user dialog"
            textSize = 14f
            isChecked = superPrefs.getBoolean("allow_super_via_dialog", false)
            setOnCheckedChangeListener { _, isChecked ->
                superPrefs.edit().putBoolean("allow_super_via_dialog", isChecked).apply()
            }
        })
        layout.addView(TextView(this).apply {
            text = "When disabled, super permissions can only be granted via service key JWT."
            textSize = 12f
            setTextColor(Color.GRAY)
            setPadding(0, 4, 0, 0)
        })

        // Device Key
        layout.addView(sectionHeader("Device Key"))
        val deviceKeyManager = DeviceKeyManager(getSharedPreferences("hal_device_key", MODE_PRIVATE))

        val keyText = TextView(this).apply {
            text = deviceKeyManager.getSecretBase64()
            textSize = 12f
            typeface = Typeface.MONOSPACE
            setTextIsSelectable(true)
            setPadding(0, 8, 0, 4)
            visibility = if (deviceKeyManager.isEnabled()) View.VISIBLE else View.GONE
        }

        val copyButton = Button(this).apply {
            text = "Copy key to clipboard"
            visibility = if (deviceKeyManager.isEnabled()) View.VISIBLE else View.GONE
            setOnClickListener {
                val clipboard = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("HAL Device Key", deviceKeyManager.getSecretBase64()))
                Toast.makeText(this@DashboardActivity, "Key copied to clipboard", Toast.LENGTH_SHORT).show()
            }
        }

        @Suppress("UseSwitchCompatOrMaterialCode")
        layout.addView(Switch(this).apply {
            text = "Enable device key authentication"
            textSize = 14f
            isChecked = deviceKeyManager.isEnabled()
            setOnCheckedChangeListener { _, isChecked ->
                deviceKeyManager.setEnabled(isChecked)
                val vis = if (isChecked) View.VISIBLE else View.GONE
                keyText.visibility = vis
                copyButton.visibility = vis
            }
        })
        layout.addView(keyText)
        layout.addView(copyButton)
        layout.addView(TextView(this).apply {
            text = "When enabled, clients can use JWT tokens signed with this device key (HS256). The key is unique to this device."
            textSize = 12f
            setTextColor(Color.GRAY)
            setPadding(0, 4, 0, 0)
        })

        return wrapInScrollView(layout)
    }

    // ==================== Helpers ====================

    private fun tabContent(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(32, 16, 32, 32)
    }

    private fun wrapInScrollView(content: View): ScrollView = ScrollView(this).apply {
        addView(content)
    }

    private fun sectionHeader(title: String): TextView = TextView(this).apply {
        text = title
        textSize = 16f
        setTypeface(null, Typeface.BOLD)
        setPadding(0, 24, 0, 8)
    }

    private fun statusBadge(running: Boolean): TextView = TextView(this).apply {
        text = if (running) "Running" else "Stopped"
        textSize = 13f
        setTextColor(if (running) Color.parseColor("#2E7D32") else Color.parseColor("#C62828"))
        setPadding(16, 0, 16, 0)
    }

    private fun notRunningText(): TextView = TextView(this).apply {
        text = "Service not running"
        textSize = 14f
        setPadding(0, 16, 0, 0)
        setTextColor(Color.GRAY)
    }

    private fun divider(): View = View(this).apply {
        layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, 1).apply {
            setMargins(0, 4, 0, 4)
        }
        setBackgroundColor(Color.LTGRAY)
    }

    // ==================== Service lifecycle ====================

    private fun autoStartService() {
        if (!HalService.isServiceRunning) {
            HalServiceLauncher.start(this)
            pollServiceReady()
        }
    }

    private fun pollServiceReady() {
        lifecycleScope.launch {
            repeat(10) {
                delay(500)
                if (HalService.isServiceRunning) {
                    refreshCurrentTab()
                    return@launch
                }
            }
        }
    }

    /** Non-loopback IPv4 addresses of this device, used to show reachable URLs when the server is
     *  bound to all interfaces (development "LAN access" mode). Empty on any lookup error. */
    private fun deviceLanAddresses(): List<String> =
        try {
            Collections.list(NetworkInterface.getNetworkInterfaces())
                .filter { it.isUp && !it.isLoopback }
                .flatMap { Collections.list(it.inetAddresses) }
                .filterIsInstance<Inet4Address>()
                .filterNot { it.isLoopbackAddress }
                .mapNotNull { it.hostAddress }
                .distinct()
        } catch (_: Exception) {
            emptyList()
        }

    /** Stops the service and starts a fresh instance so config changes (e.g. bind address/port)
     *  take effect. */
    private fun restartService() {
        HalServiceLauncher.stop(this)
        lifecycleScope.launch {
            // Wait for the running instance to tear down before starting a fresh one.
            var waited = 0
            while (HalService.isServiceRunning && waited < 3000) {
                delay(100)
                waited += 100
            }
            delay(200)
            HalServiceLauncher.start(this@DashboardActivity)
            pollServiceReady()
        }
    }

    // ==================== Permission handling ====================

    private fun getColorFromAttr(attr: Int): Int {
        val ta = obtainStyledAttributes(intArrayOf(attr))
        val color = ta.getColor(0, Color.BLACK)
        ta.recycle()
        return color
    }

    private fun requestMissingPermissions() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                ActivityCompat.requestPermissions(
                    this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQUEST_NOTIFICATION_PERMISSION
                )
            }
        }

        if (!Settings.canDrawOverlays(this)) {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }
    }
}
