package dev.yzewe.rynet

import android.app.LocaleManager
import android.content.Context
import android.os.Build
import android.os.LocaleList
import java.util.Locale

object Lang {
    private val NEAR_RUSSIAN = setOf("be", "kk")

    val ru: Boolean get() = Locale.getDefault().language == "ru"

    val locale: Locale get() = if (ru) Locale.forLanguageTag("ru") else Locale.ENGLISH

    fun adopt(ctx: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val lm = ctx.getSystemService(LocaleManager::class.java) ?: return
        if (!lm.applicationLocales.isEmpty) return
        val system = lm.systemLocales
        if (system.isEmpty || system[0].language !in NEAR_RUSSIAN) return
        lm.applicationLocales = LocaleList.forLanguageTags("ru")
    }
}
