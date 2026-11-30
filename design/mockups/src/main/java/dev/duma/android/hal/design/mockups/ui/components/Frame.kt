@file:OptIn(ExperimentalMaterial3Api::class)

package dev.duma.android.hal.design.mockups.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lan
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Lan
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp

enum class NavDest(val label: String, val icon: ImageVector, val selectedIcon: ImageVector) {
    Overview("Overview", Icons.Outlined.Dashboard, Icons.Filled.Dashboard),
    Hardware("Hardware", Icons.Outlined.Memory, Icons.Filled.Memory),
    Connections("Connections", Icons.Outlined.Lan, Icons.Filled.Lan),
    Access("Access", Icons.Outlined.Key, Icons.Filled.Key),
}

/**
 * Main-destination frame: NavigationBar on compact, NavigationRail (with brand tile + DevBadge) on expanded.
 * Layout type is forced from the window width instead of relying on the adaptive scaffold.
 */
@Composable
fun HalNavFrame(selected: NavDest, attentionBadge: Boolean = false, content: @Composable () -> Unit) {
    @Composable
    fun Icon(d: NavDest) {
        val sel = d == selected
        val ic = @Composable { Icon(if (sel) d.selectedIcon else d.icon, contentDescription = null) }
        if (d == NavDest.Overview && attentionBadge) BadgedBox(badge = { Badge() }) { ic() } else ic()
    }
    if (isExpanded()) {
        Row(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
            NavigationRail(
                header = {
                    Column(Modifier.padding(top = 12.dp, bottom = 8.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        BrandTile(48.dp)
                        DevBadge()
                    }
                },
            ) {
                NavDest.entries.forEach { d ->
                    NavigationRailItem(selected = d == selected, onClick = {}, icon = { Icon(d) }, label = { Text(d.label) })
                }
            }
            Box(Modifier.weight(1f).fillMaxHeight()) { content() }
        }
    } else {
        Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
            Box(Modifier.weight(1f)) { content() }
            NavigationBar {
                NavDest.entries.forEach { d ->
                    NavigationBarItem(selected = d == selected, onClick = {}, icon = { Icon(d) }, label = { Text(d.label) })
                }
            }
        }
    }
}

/** Small top app bar: optional back arrow, title + optional DevBadge, optional settings action. */
@Composable
fun HalTopBar(
    title: String,
    showDev: Boolean = true,
    back: Boolean = false,
    settings: Boolean = false,
    subtitle: String? = null,
) {
    TopAppBar(
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(title, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                if (showDev) DevBadge()
            }
        },
        navigationIcon = {
            if (back) IconButton(onClick = {}) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back") }
        },
        actions = {
            if (settings) IconButton(onClick = {}) { Icon(Icons.Outlined.Settings, "Settings") }
        },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
    )
}

/** Dialog as scrim Box + content (spec 10.5): the caller draws the screen below, this draws on top. */
@Composable
fun ScrimOverlay(scrim: Color = Color.Black.copy(alpha = 0.32f), content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize().background(scrim).clickable(enabled = false) {}, Alignment.Center) { content() }
}

/** Two-pane list-detail for expanded windows: list 360dp, 1dp divider, detail fills the rest. */
@Composable
fun ListDetailRow(list: @Composable () -> Unit, detail: @Composable () -> Unit) {
    Row(Modifier.fillMaxSize()) {
        Surface(Modifier.width(360.dp).fillMaxHeight(), color = MaterialTheme.colorScheme.surface) { list() }
        Box(Modifier.width(1.dp).fillMaxHeight().background(MaterialTheme.colorScheme.outlineVariant))
        Surface(Modifier.weight(1f).fillMaxHeight(), color = MaterialTheme.colorScheme.surface) { detail() }
    }
}

/** Convenience: Surface filling the page so the page colour is always theme surface. */
@Composable
fun PageSurface(content: @Composable () -> Unit) {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) { content() }
}

/**
 * Detail pane rule (spec 5.4): content left-aligned with max width 840dp. Inner content keeps its 16dp margin,
 * so an 8dp start padding puts header, tabs and content on one 24dp left edge.
 */
@Composable
fun DetailPaneFrame(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.widthIn(max = 840.dp).fillMaxHeight().padding(start = 8.dp)) { content() }
    }
}
