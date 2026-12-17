package dev.yzewe.rynet.data

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.annotation.StringRes
import dev.yzewe.rynet.R

enum class AppIcon(@StringRes val title: Int, private val alias: String, val res: Int, val notif: Int) {
    Classic(R.string.settings_icon_classic, "MainActivity", R.mipmap.ic_launcher, R.drawable.ic_shield),
    Cat(R.string.settings_icon_cat, "IconCat", R.mipmap.ic_launcher_cat, R.drawable.ic_notif_cat),
    Vector(R.string.settings_icon_vector, "IconLayout", R.mipmap.ic_launcher_vector, R.drawable.ic_notif_vector),
    G26(R.string.settings_icon_g26, "IconG26", R.mipmap.ic_launcher_g26, R.drawable.ic_notif_g26),
    Dots(R.string.settings_icon_dots, "IconDots", R.mipmap.ic_launcher_dots, R.drawable.ic_notif_dots);

    private fun component(ctx: Context) = ComponentName(ctx.packageName, "dev.yzewe.rvpn.ui.$alias")

    private fun enabled(ctx: Context): Boolean = when (ctx.packageManager.getComponentEnabledSetting(component(ctx))) {
        PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
        PackageManager.COMPONENT_ENABLED_STATE_DEFAULT -> this == Classic
        else -> false
    }

    companion object {
        private val retired = listOf("IconBsod", "IconOffline", "IconAurora")

        fun retire(ctx: Context) {
            val pm = ctx.packageManager
            val stale = retired.map { ComponentName(ctx.packageName, "dev.yzewe.rvpn.ui.$it") }
                .filter { runCatching { pm.getComponentEnabledSetting(it) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED }.getOrDefault(false) }
            if (stale.isEmpty()) return
            val flags = PackageManager.DONT_KILL_APP
            pm.setComponentEnabledSetting(Classic.component(ctx), PackageManager.COMPONENT_ENABLED_STATE_DEFAULT, flags)
            stale.forEach { pm.setComponentEnabledSetting(it, PackageManager.COMPONENT_ENABLED_STATE_DEFAULT, flags) }
        }

        fun current(ctx: Context): AppIcon = entries.firstOrNull { it.enabled(ctx) } ?: Classic

        fun notif(ctx: Context): Int = runCatching { current(ctx).notif }.getOrDefault(R.drawable.ic_shield)

        fun apply(ctx: Context, icon: AppIcon) {
            val pm = ctx.packageManager
            val flags = PackageManager.DONT_KILL_APP
            pm.setComponentEnabledSetting(
                icon.component(ctx),
                if (icon == Classic) PackageManager.COMPONENT_ENABLED_STATE_DEFAULT else PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                flags
            )
            for (other in entries) {
                if (other == icon) continue
                pm.setComponentEnabledSetting(
                    other.component(ctx),
                    if (other == Classic) PackageManager.COMPONENT_ENABLED_STATE_DISABLED else PackageManager.COMPONENT_ENABLED_STATE_DEFAULT,
                    flags
                )
            }
            runCatching { dev.yzewe.rynet.vpn.RynetService.iconChanged(ctx) }
            runCatching { dev.yzewe.rynet.widget.ToggleWidget.refresh(ctx) }
            runCatching {
                ctx.startActivity(
                    Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setComponent(icon.component(ctx))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                )
            }
        }
    }
}
