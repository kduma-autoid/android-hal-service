package dev.duma.android.hal.service.ui.grant

import android.content.Context
import android.graphics.drawable.Drawable
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import dev.duma.android.hal.service.service.HalService
import dev.duma.android.hal.service.ui.state.AndroidHalSource

/** Resolves the Android-side facts of a request (app label and icon, registry interface names) for [GrantRequestMapper]. */
object GrantRequestInputFactory {

    fun create(
        context: Context,
        clientId: String,
        packageName: String?,
        origin: String?,
        requestedPermissions: List<String>?,
        deadlineMs: Long,
    ): GrantRequestInput {
        val label = packageName?.let { appInfo(context, it)?.let { info -> context.packageManager.getApplicationLabel(info).toString() } }
        return GrantRequestInput(
            clientId = clientId,
            packageName = packageName,
            origin = origin,
            requestedPermissions = requestedPermissions,
            deadlineMs = deadlineMs,
            appLabel = label,
            interfaceNames = registryNames(),
        )
    }

    /** Full UI state including the app icon (Compose host). */
    fun uiState(input: GrantRequestInput, context: Context): GrantRequestUiState {
        val state = GrantRequestMapper.map(input)
        if (state.kind != ClientKind.App || input.packageName == null) return state
        val icon = runCatching { appIcon(context, input.packageName) }.getOrNull()
        return state.copy(appIcon = icon?.toBitmap(ICON_PX, ICON_PX)?.asImageBitmap())
    }

    private fun appIcon(context: Context, packageName: String): Drawable? = context.packageManager.getApplicationIcon(packageName)

    private fun appInfo(context: Context, packageName: String) =
        try { context.packageManager.getApplicationInfo(packageName, 0) } catch (_: Exception) { null }

    /** Interface id -> display name from the registry (the definer plugin's name); empty while the registry is not up. */
    private fun registryNames(): Map<String, String> {
        val registry = HalService.pluginRegistry ?: return emptyMap()
        return try {
            val names = registry.getAllDescriptors().associate { it.pluginId to it.name }
            registry.getRegisteredInterfaces().associate { contract ->
                contract.interfaceId to AndroidHalSource.interfaceDisplayName(
                    contract.interfaceId, registry.definerForInterface(contract.interfaceId)?.let { names[it] },
                )
            }
        } catch (_: Exception) {
            emptyMap()
        }
    }

    private const val ICON_PX = 120
}
