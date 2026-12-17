package dev.yzewe.rynet.data

import android.content.Context
import androidx.annotation.DrawableRes
import dev.yzewe.rynet.R
import dev.yzewe.rynet.core.Native
import java.util.concurrent.ConcurrentHashMap
import org.json.JSONObject

object ServiceCheck {
    enum class Service(val key: String, val title: String, @DrawableRes val icon: Int) {
        ChatGpt("chatgpt", "ChatGPT", R.drawable.ic_service_chatgpt),
        Claude("claude", "Claude", R.drawable.ic_service_claude),
        Gemini("gemini", "Gemini", R.drawable.ic_service_gemini)
    }

    enum class Access { Open, Blocked, Unknown }

    private val cache = ConcurrentHashMap<String, Map<Service, Access>>()

    fun key(p: Profile) = p.remarks + "\n" + p.link.orEmpty()

    fun cached(p: Profile): Map<Service, Access>? = cache[key(p)]

    fun run(ctx: Context, config: String, p: Profile): Map<Service, Access> {
        val s = Settings.load(ctx)
        val json = runCatching {
            JSONObject(Native.services(null, config, p.remarks, 12_000, Tune.json(ctx, s, chain = false, exit = null, servers = false).toString()))
        }.getOrNull()
        val r = Service.entries.associateWith {
            when (json?.optString(it.key)) {
                "ok" -> Access.Open
                "blocked" -> Access.Blocked
                else -> Access.Unknown
            }
        }
        cache[key(p)] = r
        return r
    }
}
