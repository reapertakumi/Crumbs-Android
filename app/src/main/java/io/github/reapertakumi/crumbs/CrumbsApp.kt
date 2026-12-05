package io.github.reapertakumi.crumbs

import android.app.Application
import android.net.ConnectivityManager
import android.net.Network

class CrumbsApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Look.load(this)
        Store.init(this)
        Sync.init(this)
        Updater.schedule(this)
        // A new network (home Wi-Fi, Tailscale coming up): find Crumbs again and send what's waiting.
        if (android.os.Build.VERSION.SDK_INT >= 24) try {
            getSystemService(ConnectivityManager::class.java)?.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    Net.forget()
                    Thumbs.retryFailed()
                    if (Store.ready.value && Store.lib.value.pendingCount > 0) Sync.soon(this@CrumbsApp)
                }
            })
        } catch (_: Exception) {
        }
    }
}
