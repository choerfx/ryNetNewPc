package dev.yzewe.rynet.ui

import android.content.Intent
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import dev.yzewe.rynet.R
import dev.yzewe.rynet.data.Profiling
import dev.yzewe.rynet.vpn.RynetService
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun ProfilingSection(vpnOn: Boolean, extra: List<Item> = emptyList()) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var dumping by remember { mutableStateOf(false) }
    var tracing by remember { mutableStateOf(Profiling.isTracing) }
    var note by remember { mutableStateOf<String?>(null) }

    fun share(files: List<File>, title: String) {
        val uris = ArrayList(files.map { FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", it) })
        val send = if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0])
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
        }
        send.setType("application/octet-stream").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        ctx.startActivity(Intent.createChooser(send, title))
    }

    fun dump() {
        dumping = true
        note = null
        scope.launch {
            val files = withContext(Dispatchers.IO) {
                Profiling.clean(ctx)
                val stamp = Profiling.stamp()
                val ui = File(Profiling.exportDir(ctx), "rynet-ui-$stamp.hprof")
                val core = File(Profiling.exportDir(ctx), "rynet-core-$stamp.hprof")
                if (vpnOn) RynetService.dumpHeap(ctx, core.path)
                Profiling.dumpHeap(ui)
                if (vpnOn) repeat(60) { if (!core.exists()) delay(500) }
                listOf(ui, core).filter { it.exists() }
            }
            dumping = false
            if (files.isEmpty()) note = ctx.getString(R.string.settings_prof_dump_failed) else share(files, ctx.getString(R.string.settings_prof_dump_chooser))
        }
    }

    fun trace() {
        if (!tracing) {
            Profiling.clean(ctx)
            runCatching { Profiling.startTrace(ctx) }
                .onSuccess {
                    tracing = true
                    note = ctx.getString(R.string.settings_prof_tracing)
                }
                .onFailure { note = ctx.getString(R.string.settings_prof_trace_failed, it.message) }
        } else {
            val f = Profiling.stopTrace()
            tracing = false
            note = null
            if (f != null && f.exists()) share(listOf(f), ctx.getString(R.string.settings_prof_trace_chooser)) else note = ctx.getString(R.string.settings_prof_trace_empty)
        }
    }

    Header(stringResource(R.string.settings_prof))
    Group(
        listOf(
            Item(
                Glyph.Memory,
                MaterialShapes.Clover4Leaf,
                stringResource(R.string.settings_prof_dump),
                null,
                action = true,
                busy = dumping,
                enabled = !tracing,
                onClick = ::dump
            ),
            Item(
                Glyph.Timer,
                MaterialShapes.Sunny,
                if (tracing) stringResource(R.string.settings_prof_stop) else stringResource(R.string.settings_prof_trace),
                null,
                action = true,
                enabled = !dumping,
                onClick = ::trace
            )
        ) + extra
    )
    note?.let {
        Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 12.dp, top = 12.dp))
    }
}
