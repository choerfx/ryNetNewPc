package dev.yzewe.rynet.vpn

import android.app.AlarmManager
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.IpPrefix
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.VpnService
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.PowerManager
import android.os.SystemClock
import dev.yzewe.rynet.Lang
import dev.yzewe.rynet.R
import dev.yzewe.rynet.core.CaRoots
import dev.yzewe.rynet.core.Native
import dev.yzewe.rynet.core.PingSink
import dev.yzewe.rynet.core.SpeedSink
import dev.yzewe.rynet.data.AppIcon
import dev.yzewe.rynet.data.AutoSelect
import dev.yzewe.rynet.data.AutoState
import dev.yzewe.rynet.data.CoreProc
import dev.yzewe.rynet.data.CoreStats
import dev.yzewe.rynet.data.Countries
import dev.yzewe.rynet.data.Diag
import dev.yzewe.rynet.data.Geo
import dev.yzewe.rynet.data.GeoDat
import dev.yzewe.rynet.data.Local
import dev.yzewe.rynet.data.NetMode
import dev.yzewe.rynet.data.PingMode
import dev.yzewe.rynet.data.Pings
import dev.yzewe.rynet.data.Profile
import dev.yzewe.rynet.data.Reports
import dev.yzewe.rynet.data.Selection
import dev.yzewe.rynet.data.Settings
import dev.yzewe.rynet.data.SpeedResult
import dev.yzewe.rynet.data.SpeedRun
import dev.yzewe.rynet.data.SpeedTest
import dev.yzewe.rynet.data.Status
import dev.yzewe.rynet.data.Store
import dev.yzewe.rynet.data.Subs
import dev.yzewe.rynet.data.Subscription
import dev.yzewe.rynet.data.TunRoutes
import dev.yzewe.rynet.data.Tune
import dev.yzewe.rynet.data.VpnState
import dev.yzewe.rynet.data.WhitelistMode
import dev.yzewe.rynet.data.byRemarks
import dev.yzewe.rynet.ui.HomeActivity
import dev.yzewe.rynet.ui.Seed
import dev.yzewe.rynet.vpn.RynetService.Companion.ACTION_CONNECT
import dev.yzewe.rynet.vpn.RynetService.Companion.ACTION_DISCONNECT
import dev.yzewe.rynet.vpn.RynetService.Companion.ACTION_PAUSE
import dev.yzewe.rynet.vpn.RynetService.Companion.ALERTS
import dev.yzewe.rynet.vpn.RynetService.Companion.ALERT_ID
import dev.yzewe.rynet.vpn.RynetService.Companion.BRAND_ACCENT
import dev.yzewe.rynet.vpn.RynetService.Companion.CHANNEL
import dev.yzewe.rynet.vpn.RynetService.Companion.EXTRA_PROFILE
import dev.yzewe.rynet.vpn.RynetService.Companion.EXTRA_REASON
import dev.yzewe.rynet.vpn.RynetService.Companion.EXTRA_SUB
import dev.yzewe.rynet.vpn.RynetService.Companion.FAILING_ALERT_ID
import dev.yzewe.rynet.vpn.RynetService.Companion.FAILING_ALERT_MS
import dev.yzewe.rynet.vpn.RynetService.Companion.NOTIFICATION_ID
import dev.yzewe.rynet.vpn.RynetService.Companion.PAUSED
import dev.yzewe.rynet.vpn.RynetService.Companion.PAUSE_ID
import dev.yzewe.rynet.vpn.RynetService.Details
import dev.yzewe.rynet.vpn.RynetService.Live
import java.net.Inet4Address
import java.net.InetAddress
import org.json.JSONArray
import org.json.JSONObject

internal fun RynetService.builder(channel: String): Notification.Builder = (
    if (Build.VERSION.SDK_INT >= 26) {
        Notification.Builder(this, channel)
    } else {
        @Suppress("DEPRECATION")
        Notification.Builder(
            this
        )
    }
    )
    .apply { accent(Settings.load(this@builder))?.let(::setColor) }

internal fun RynetService.accent(s: Settings): Int? = when {
    s.wallpaperColors && Build.VERSION.SDK_INT >= 31 -> null
    s.seedColor != 0 -> Seed.accent(s.seedColor)
    else -> BRAND_ACCENT
}

internal fun RynetService.notifyPaused(sel: Selection, elapsed: Long = 0, title: String = "") {
    getSystemService(NotificationManager::class.java).notify(PAUSE_ID, pausedNotification(sel, wifi = false, elapsed = elapsed, title = title))
}

internal fun RynetService.pausedNotification(sel: Selection, wifi: Boolean, elapsed: Long = 0, title: String = ""): Notification {
    val nm = getSystemService(NotificationManager::class.java)
    if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(PAUSED) == null) {
        nm.createNotificationChannel(NotificationChannel(PAUSED, getString(R.string.notif_pause_channel), NotificationManager.IMPORTANCE_LOW))
    }
    val resume = Intent(this, RynetService::class.java).setAction(ACTION_CONNECT)
        .putExtra(EXTRA_SUB, sel.sub).putExtra(EXTRA_PROFILE, sel.profile)
    val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    val go = if (Build.VERSION.SDK_INT >= 26) PendingIntent.getForegroundService(this, 3, resume, flags) else PendingIntent.getService(this, 3, resume, flags)
    val open = PendingIntent.getActivity(this, 0, Intent(this, HomeActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
    val b = builder(PAUSED)
        .setSmallIcon(notifIcon())
        .setContentTitle(if (wifi) getString(R.string.notif_paused_wifi) else getString(R.string.notif_paused))
        .setContentIntent(open)
        .setWhen(System.currentTimeMillis())
        .setShowWhen(true)
        .setUsesChronometer(true)
        .addAction(Notification.Action.Builder(null, getString(R.string.notif_resume), go).build())
    val off = PendingIntent.getService(
        this,
        4,
        Intent(this, RynetService::class.java).setAction(ACTION_DISCONNECT).putExtra(EXTRA_REASON, "notification"),
        PendingIntent.FLAG_IMMUTABLE
    )
    val settings = Settings.load(this)
    val live = !wifi && Build.VERSION.SDK_INT >= 36 && settings.requestsLiveUpdate(Build.VERSION.SDK_INT)
    if (wifi) {
        b.setContentText(getString(R.string.notif_paused_wifi_text))
        b.addAction(Notification.Action.Builder(null, getString(R.string.notif_turn_off), off).build())
    } else if (live && Build.VERSION.SDK_INT >= 36) {
        if (title.isNotBlank()) b.setContentText(title)
        val flag = if (settings.liveChip == dev.yzewe.rynet.data.LiveChip.Flag) FlagPair.find(title)?.value else null
        b.setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setUsesChronometer(false)
            .setShortCriticalText(flag ?: dev.yzewe.rynet.ui.uptime(resources, elapsed))
            .addAction(Notification.Action.Builder(null, getString(R.string.notif_turn_off), off).build())
        try {
            b.setRequestPromotedOngoing(true)
        } catch (_: NoSuchMethodError) {
            b.addExtras(android.os.Bundle().apply { putBoolean(Notification.EXTRA_REQUEST_PROMOTED_ONGOING, true) })
        }
    }
    return b.build()
}

internal fun RynetService.notifySwitched(from: String, to: String, why: String) {
    val nm = getSystemService(NotificationManager::class.java)
    if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(ALERTS) == null) {
        nm.createNotificationChannel(NotificationChannel(ALERTS, getString(R.string.notif_alerts_channel), NotificationManager.IMPORTANCE_DEFAULT))
    }
    val open = PendingIntent.getActivity(this, 0, Intent(this, HomeActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
    val n = builder(ALERTS)
        .setSmallIcon(notifIcon())
        .setContentTitle(getString(R.string.notif_switched, from, to))
        .setContentText(why)
        .setContentIntent(open)
        .setAutoCancel(true)
        .build()
    nm.notify(ALERT_ID, n)
}

internal fun RynetService.notifyStillFailing(l: Live) {
    val nm = getSystemService(NotificationManager::class.java)
    if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(ALERTS) == null) {
        nm.createNotificationChannel(NotificationChannel(ALERTS, getString(R.string.notif_alerts_channel), NotificationManager.IMPORTANCE_DEFAULT))
    }
    val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    val pick = PendingIntent.getActivity(
        this,
        9,
        Intent(this, HomeActivity::class.java).putExtra(HomeActivity.EXTRA_SERVERS, true).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        flags
    )
    val again = Intent(this, RynetService::class.java).setAction(ACTION_CONNECT).putExtra(EXTRA_SUB, l.sub).putExtra(EXTRA_PROFILE, l.profile)
    val retry = if (Build.VERSION.SDK_INT >= 26) PendingIntent.getForegroundService(this, 10, again, flags) else PendingIntent.getService(this, 10, again, flags)
    val minutes = (FAILING_ALERT_MS / 60_000L).toInt()
    val text = if (Settings.load(this).autoSelect) {
        getString(R.string.notif_failing_auto, minutes)
    } else {
        getString(R.string.notif_failing, minutes)
    }
    val n = builder(ALERTS)
        .setSmallIcon(notifIcon())
        .setContentTitle(getString(R.string.notif_failing_title, l.title))
        .setContentText(text)
        .setStyle(Notification.BigTextStyle().bigText(text))
        .setContentIntent(pick)
        .setAutoCancel(true)
        .addAction(Notification.Action.Builder(null, getString(R.string.notif_retry), retry).build())
        .addAction(Notification.Action.Builder(null, getString(R.string.notif_another_server), pick).build())
        .build()
    Diag.event(this, "vpn", "state" to "failing_alert", "profile" to l.profile)
    nm.notify(FAILING_ALERT_ID, n)
}

internal fun RynetService.notifyDead(why: String) {
    val nm = getSystemService(NotificationManager::class.java)
    if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(ALERTS) == null) {
        nm.createNotificationChannel(NotificationChannel(ALERTS, getString(R.string.notif_alerts_channel), NotificationManager.IMPORTANCE_DEFAULT))
    }
    val open = PendingIntent.getActivity(this, 0, Intent(this, HomeActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
    val n = builder(ALERTS)
        .setSmallIcon(notifIcon())
        .setContentTitle(getString(R.string.notif_dead))
        .setContentText(why)
        .setStyle(Notification.BigTextStyle().bigText(why))
        .setContentIntent(open)
        .setAutoCancel(true)
        .build()
    nm.notify(ALERT_ID, n)
}

internal fun RynetService.details(l: Live): Details {
    val stats = (statsMap ?: CoreStats.open(this)?.also { statsMap = it })?.read()
    val prev = prevStats
    prevStats = stats
    val (down, up) = if (stats != null && prev != null && stats.generation == prev.generation && stats.at > prev.at) {
        val sec = (stats.at - prev.at) / 1000.0
        ((stats.down - prev.down) / sec).toLong().coerceAtLeast(0) to ((stats.up - prev.up) / sec).toLong().coerceAtLeast(0)
    } else {
        0L to 0L
    }
    val ping = lastPing?.let { getString(R.string.notif_ping, it) }.orEmpty()
    val text = "↓ ${speed(down)} · ↑ ${speed(up)}$ping"
    val big = stats?.let { text + "\n" + getString(R.string.notif_traffic, size(it.down), size(it.up)) }
    return Details(l.title, text, big)
}

internal fun RynetService.notifIcon(): Int = iconRes.takeIf { it != 0 } ?: AppIcon.notif(this).also { iconRes = it }

internal fun RynetService.notification(connected: Boolean, blocked: Boolean = false, details: Details? = null): Notification {
    val open = PendingIntent.getActivity(this, 0, Intent(this, HomeActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
    val stop = PendingIntent.getService(
        this,
        1,
        Intent(this, RynetService::class.java).setAction(ACTION_DISCONNECT).putExtra(EXTRA_REASON, "notification"),
        PendingIntent.FLAG_IMMUTABLE
    )
    val b = builder(CHANNEL)
        .setSmallIcon(notifIcon())
        .setContentTitle(if (blocked) getString(R.string.notif_blocked) else getString(if (connected) R.string.status_on else R.string.status_connecting))
        .setContentIntent(open)
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .setShowWhen(connected)
    if (connected && !blocked) {
        val pause = PendingIntent.getService(this, 2, Intent(this, RynetService::class.java).setAction(ACTION_PAUSE), PendingIntent.FLAG_IMMUTABLE)
        b.addAction(Notification.Action.Builder(null, getString(R.string.notif_pause), pause).build())
    }
    b.addAction(Notification.Action.Builder(null, getString(R.string.disconnect), stop).build())
    val l = live
    val settings = Settings.load(this)
    promoted = connected && !blocked && settings.requestsLiveUpdate(Build.VERSION.SDK_INT)
    val chip = if (promoted && l != null) chipText(settings.liveChip, l) else null
    if (chip != null && Build.VERSION.SDK_INT >= 36) {
        b.setShowWhen(false)
        b.setShortCriticalText(chip)
    } else if (connected && !blocked && l != null && l.since > 0) {
        b.setWhen(l.since).setUsesChronometer(true)
    }
    if (promoted) {
        try {
            b.setRequestPromotedOngoing(true)
        } catch (_: NoSuchMethodError) {
            b.addExtras(android.os.Bundle().apply { putBoolean(Notification.EXTRA_REQUEST_PROMOTED_ONGOING, true) })
        }
    }
    if (connected && !blocked && l != null && !settings.notifyDetails && settings.requestsLiveUpdate(Build.VERSION.SDK_INT) && l.title.isNotBlank()) b.setContentText(l.title)
    if (connected && l != null && settings.notifyDetails) {
        val d = details ?: details(l)
        b.setContentTitle(d.title).setContentText(d.text).setSubText(getString(R.string.status_on))
        d.big?.let { b.setStyle(Notification.BigTextStyle().bigText(it)) }
    }
    failingNotice(b, connected && !blocked)
    return b.build()
}

internal fun RynetService.fgsType(): Int = if (VpnService.prepare(this) == null) ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED else ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE

internal fun RynetService.startInForeground(connected: Boolean, blocked: Boolean = false) {
    val nm = getSystemService(NotificationManager::class.java)
    if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CHANNEL) == null) {
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.channel_vpn), NotificationManager.IMPORTANCE_LOW).apply {
                setShowBadge(false)
            }
        )
    }
    val n = notification(connected, blocked)
    lastShown = null
    shownAs = connected to blocked
    if (Build.VERSION.SDK_INT >= 34) {
        startForeground(NOTIFICATION_ID, n, fgsType())
    } else {
        startForeground(NOTIFICATION_ID, n)
    }
}

internal fun RynetService.size(b: Long): String = when {
    b >= 1L shl 30 -> getString(R.string.notif_size_gb).format(Lang.locale, b / (1L shl 30).toDouble())
    b >= 1L shl 20 -> getString(R.string.notif_size_mb).format(Lang.locale, b / (1L shl 20).toDouble())
    b >= 1L shl 10 -> getString(R.string.notif_size_kb).format(Lang.locale, b shr 10)
    else -> getString(R.string.notif_size_b, b)
}

internal fun RynetService.speed(bps: Long): String = size(bps) + getString(R.string.notif_per_second)

private val FlagPair = Regex("[\\x{1F1E6}-\\x{1F1FF}]{2}")

internal fun RynetService.chipText(kind: dev.yzewe.rynet.data.LiveChip, l: RynetService.Live): String? = when (kind) {
    dev.yzewe.rynet.data.LiveChip.Timer -> null
    dev.yzewe.rynet.data.LiveChip.Flag -> FlagPair.find(l.title)?.value
    dev.yzewe.rynet.data.LiveChip.Ping -> lastPing?.takeIf { it > 0 }?.let { getString(R.string.notif_chip_ping, it) }
    dev.yzewe.rynet.data.LiveChip.Traffic -> coreStats()?.let { size(it.up + it.down) }
    dev.yzewe.rynet.data.LiveChip.Connections -> coreStats()?.let { (it.tcpActive + it.udpActive).toString() }
}
