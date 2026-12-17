package dev.yzewe.rynet.ui

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.core.content.IntentCompat
import dev.yzewe.rynet.R

class PluginFileActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val file: Uri? = when (intent?.action) {
            Intent.ACTION_VIEW -> intent.data
            Intent.ACTION_SEND -> IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
            else -> null
        }
        if (file != null && file.scheme == "content" && file.authority?.startsWith(packageName) != true) {
            runCatching { startActivity(SettingsActivity.installPlugin(this, file)) }.onFailure {
                android.widget.Toast.makeText(this, getString(R.string.plugins_open_failed), android.widget.Toast.LENGTH_LONG).show()
            }
        }
        finish()
    }
}
