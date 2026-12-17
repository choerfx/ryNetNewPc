package dev.yzewe.rynet

import android.app.Application
import dev.yzewe.rynet.data.AppIcon
import dev.yzewe.rynet.data.Diag
import dev.yzewe.rynet.data.Plugins

class RynetApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Diag.catchCrashes(this)
        runCatching { Lang.adopt(this) }
        runCatching { AppIcon.retire(this) }
        runCatching { Plugins.init(this) }
    }
}
