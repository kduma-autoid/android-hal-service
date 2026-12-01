@file:OptIn(ExperimentalMaterial3Api::class)

package dev.duma.android.hal.service.ui.connections

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.duma.android.hal.service.R
import dev.duma.android.hal.service.ui.components.CopyableRow
import dev.duma.android.hal.service.ui.components.rememberCopyWithMessage
import dev.duma.android.hal.service.ui.theme.HalType

@Composable
private fun HttpEndpoint.description(): String = stringResource(
    when (this) {
        HttpEndpoint.Token -> R.string.conn_http_token
        HttpEndpoint.Execute -> R.string.conn_http_execute
        HttpEndpoint.Health -> R.string.conn_http_health
        HttpEndpoint.Status -> R.string.conn_http_status
        HttpEndpoint.Describe -> R.string.conn_http_describe
    },
)

/** The HTTP REST row's sheet: the five endpoints and the base URL to copy (spec 6.2). */
@Composable
fun HttpEndpointsSheet(baseUrl: String, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss) { HttpEndpointsContent(baseUrl) }
}

/** The sheet's content, separate from the window so screenshot tests can draw it on a scrim. */
@Composable
fun HttpEndpointsContent(baseUrl: String, modifier: Modifier = Modifier) {
    Column(modifier.navigationBarsPadding().verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
        Text(
            stringResource(R.string.conn_http_title),
            Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            style = MaterialTheme.typography.titleLarge,
        )
        HttpEndpoint.entries.forEach { e ->
            ListItem(
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                overlineContent = { Text(e.verb) },
                headlineContent = { Text(e.path, style = HalType.monoBody) },
                supportingContent = { Text(e.description()) },
            )
        }
        HorizontalDivider(Modifier.padding(vertical = 4.dp))
        CopyableRow(stringResource(R.string.conn_http_base_url), baseUrl, onCopy = rememberCopyWithMessage())
    }
}

/** Scrim + sheet surface, for previews and screenshots (a real sheet lives in its own window). */
@Composable
fun HttpEndpointsSheetPreview(baseUrl: String) {
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.32f)), Alignment.BottomCenter) {
        Surface(
            Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.extraLarge.copy(bottomStart = CornerSize(0.dp), bottomEnd = CornerSize(0.dp)),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            tonalElevation = 1.dp,
        ) {
            Column {
                Box(Modifier.fillMaxWidth().padding(vertical = 12.dp), Alignment.Center) {
                    Box(Modifier.width(32.dp).height(4.dp).background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f), RoundedCornerShape(2.dp)))
                }
                HttpEndpointsContent(baseUrl)
            }
        }
    }
}
