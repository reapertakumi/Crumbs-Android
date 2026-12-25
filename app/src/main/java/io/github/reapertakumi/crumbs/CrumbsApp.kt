package io.github.reapertakumi.crumbs

import android.app.Activity
import android.app.Application
import android.net.ConnectivityManager
import android.net.Network
import android.os.Bundle

class CrumbsApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Look.load(this)
        Store.init(this)
        Sync.init(this)
        Updater.init(this)
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityStarted(a: Activity) { Updater.visible++ }
            override fun onActivityStopped(a: Activity) { if (--Updater.visible == 0) Updater.onLeave(this@CrumbsApp) }
            override fun onActivityCreated(a: Activity, b: Bundle?) {}
            override fun onActivityResumed(a: Activity) {}
            override fun onActivityPaused(a: Activity) {}
            override fun onActivitySaveInstanceState(a: Activity, b: Bundle) {}
            override fun onActivityDestroyed(a: Activity) {}
        })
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
