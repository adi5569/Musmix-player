package ro.adi.nota

import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.CastConnected
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.mediarouter.media.MediaRouter
import com.google.android.gms.cast.framework.CastState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Legătura dintre interfață și serviciul de redare pentru dispozitivele DLNA și Roku. */
object Transmit {
    /** Dispozitivul DLNA/Roku pe care se transmite acum, dacă e cazul. */
    var connected by mutableStateOf<RendererInfo?>(null)
        private set

    var onConnect: ((RendererInfo) -> Unit)? = null
    var onDisconnect: (() -> Unit)? = null

    fun connect(info: RendererInfo) {
        onConnect?.invoke(info)
    }

    fun disconnect() {
        onDisconnect?.invoke()
    }

    fun markConnected(info: RendererInfo?) {
        connected = info
    }
}

/** Transmite: Chromecast, DLNA și Roku. Se afișează în foaia „Ieșire audio". */
@Composable
fun TransmitPanel(onDone: () -> Unit) {
    val context = LocalContext.current
    val cast = remember { CastBridge.init(context) }
    var routes by remember { mutableStateOf(emptyList<MediaRouter.RouteInfo>()) }
    val found = remember { mutableStateListOf<RendererInfo>() }
    var searching by remember { mutableStateOf(true) }
    var round by remember { mutableIntStateOf(0) }

    DisposableEffect(cast) {
        val selector = cast?.mergedSelector
        if (selector == null) {
            onDispose { }
        } else {
            val router = MediaRouter.getInstance(context)
            fun refresh() {
                routes = router.routes.filter { !it.isDefault && !it.isBluetooth && it.matchesSelector(selector) }
            }
            val callback = object : MediaRouter.Callback() {
                override fun onRouteAdded(router: MediaRouter, route: MediaRouter.RouteInfo) = refresh()
                override fun onRouteRemoved(router: MediaRouter, route: MediaRouter.RouteInfo) = refresh()
                override fun onRouteChanged(router: MediaRouter, route: MediaRouter.RouteInfo) = refresh()
            }
            router.addCallback(selector, callback, MediaRouter.CALLBACK_FLAG_REQUEST_DISCOVERY)
            refresh()
            onDispose { router.removeCallback(callback) }
        }
    }

    LaunchedEffect(round) {
        searching = true
        found.clear()
        val main = Handler(Looper.getMainLooper())
        withContext(Dispatchers.IO) {
            runCatching {
                Discovery.search(context) { info ->
                    main.post { if (found.none { it.id == info.id }) found.add(info) }
                }
            }
        }
        searching = false
    }

    val chromecast = CastBridge.state == CastState.CONNECTED
    val target = Transmit.connected
    val connected = chromecast || target != null
    val name = target?.name ?: CastBridge.deviceName ?: "Chromecast"

    Column {
        Heading(if (connected) "Transmiți pe $name" else "Transmite pe")
        if (connected) {
            Text("Muzica se redă pe dispozitivul de la distanță. Telefonul rămâne telecomanda.")
            TextButton(onClick = {
                if (target != null) Transmit.disconnect() else CastBridge.endSession()
                onDone()
            }) { Text("Oprește transmiterea") }
        } else {
            routes.forEach { route ->
                ListItem(
                    headlineContent = { Text(route.name) },
                    supportingContent = route.description?.takeIf { it.isNotBlank() }?.let { { Text("Chromecast • $it") } }
                        ?: { Text("Chromecast") },
                    leadingContent = { Icon(Icons.Rounded.Cast, null) },
                    colors = androidx.compose.material3.ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
                    modifier = Modifier.clickable {
                        route.select()
                        onDone()
                    },
                )
            }
            found.forEach { device ->
                ListItem(
                    headlineContent = { Text(device.name) },
                    supportingContent = { Text(device.kind.label) },
                    leadingContent = { Icon(Icons.Rounded.Cast, null) },
                    colors = androidx.compose.material3.ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
                    modifier = Modifier.clickable {
                        Transmit.connect(device)
                        onDone()
                    },
                )
            }
            when {
                routes.isEmpty() && found.isEmpty() && searching -> Text("Caut dispozitive…")
                routes.isEmpty() && found.isEmpty() ->
                    Text("Nu am găsit niciun dispozitiv. Telefonul și dispozitivul trebuie să fie în aceeași rețea Wi-Fi.")
                searching -> Text("Mai caut…", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall)
            }
            TextButton(onClick = { round++ }, enabled = !searching) { Text("Caută din nou") }
        }
    }
}

@Composable
internal fun Heading(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 8.dp, bottom = 2.dp),
    )
}
