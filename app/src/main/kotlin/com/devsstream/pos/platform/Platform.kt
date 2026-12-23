package com.devsstream.pos.platform

import android.content.Context
import android.content.SharedPreferences
import android.net.ConnectivityManager
import android.net.Network
import android.os.SystemClock
import android.provider.Settings
import androidx.core.content.edit
import com.devsstream.pos.backend.ServerState
import com.devsstream.pos.backend.ServerStateStore
import com.devsstream.pos.domain.MonotonicClock
import com.devsstream.pos.domain.TimeAnchor
import com.devsstream.pos.domain.TimeAnchorStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.serialization.json.Json

class AndroidMonotonicClock(context: Context) : MonotonicClock {
    private val bootCount =
        Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, 0)

    override fun elapsedMillis(): Long = SystemClock.elapsedRealtime()
    override fun bootId(): Int = bootCount
}

class PrefsTimeAnchorStore(private val prefs: SharedPreferences) : TimeAnchorStore {
    override fun load(): TimeAnchor? {
        if (!prefs.contains("server")) return null
        return TimeAnchor(
            serverMillis = prefs.getLong("server", 0),
            elapsedMillis = prefs.getLong("elapsed", 0),
            bootId = prefs.getInt("boot", 0),
            verified = prefs.getBoolean("verified", false),
        )
    }

    override fun save(anchor: TimeAnchor) = prefs.edit {
        putLong("server", anchor.serverMillis)
        putLong("elapsed", anchor.elapsedMillis)
        putInt("boot", anchor.bootId)
        putBoolean("verified", anchor.verified)
    }
}

/** The fake server's "disk". commit() so an order is saved before the response is sent. */
class PrefsServerStateStore(private val prefs: SharedPreferences) : ServerStateStore {
    private var cached: ServerState? = null

    @Synchronized
    override fun load(): ServerState? =
        cached ?: prefs.getString("state", null)?.let { Json.decodeFromString<ServerState>(it) }.also { cached = it }

    @Synchronized
    override fun save(state: ServerState) {
        prefs.edit(commit = true) { putString("state", Json.encodeToString(state)) }
        cached = state
    }
}

interface Connectivity {
    val online: StateFlow<Boolean>
}

class AndroidConnectivity(context: Context, scope: CoroutineScope) : Connectivity {
    /** Test hook: behaves like airplane mode for the fake API and the sync. */
    val forceOffline = MutableStateFlow(false)

    private val connected = MutableStateFlow(false)

    init {
        val manager = context.getSystemService(ConnectivityManager::class.java)
        connected.value = manager.activeNetwork != null
        manager.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) { connected.value = true }
            override fun onLost(network: Network) { connected.value = false }
        })
    }

    override val online: StateFlow<Boolean> =
        combine(connected, forceOffline) { connected, offline -> connected && !offline }
            .stateIn(scope, SharingStarted.Eagerly, connected.value)
}
