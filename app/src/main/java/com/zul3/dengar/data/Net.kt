package com.zul3.dengar.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Whether the phone is online right now, kept up to date. */
object Net {
    private val _online = MutableStateFlow(true)
    val online: StateFlow<Boolean> = _online

    fun init(ctx: Context) {
        val cm = ctx.getSystemService(ConnectivityManager::class.java) ?: return
        fun check() {
            val caps = cm.activeNetwork?.let { cm.getNetworkCapabilities(it) }
            _online.value = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
        }
        check()
        runCatching {
            cm.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) = check()
                override fun onLost(network: Network) = check()
                override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) = check()
            })
        }
    }
}
