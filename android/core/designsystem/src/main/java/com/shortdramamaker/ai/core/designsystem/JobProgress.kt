package com.shortdramamaker.ai.core.designsystem

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

data class StageView(val label: String, val status: String, val progress: Double)

/** Progress driven only by real backend stage statuses (never a fake timer). */
@Composable
fun JobProgressPanel(
    title: String,
    stages: List<StageView>,
    progress: Double,
    demo: Boolean,
    modifier: Modifier = Modifier,
    footer: String? = "You can leave the app — we'll notify you when it's ready.",
    onCancel: (() -> Unit)? = null,
) {
    val animated by animateFloatAsState(progress.toFloat(), label = "progress")
    SdmCard(modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CinematicLoader(size = 48.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleMedium)
                    Text("${(progress * 100).toInt()}%", style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (demo) DemoBadge()
            }
            LinearProgressIndicator(progress = { animated }, modifier = Modifier.fillMaxWidth().height(6.dp)
                .semantics { contentDescription = "${(progress * 100).toInt()} percent complete" })
            stages.forEach { s ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    when (s.status) {
                        "done", "skipped" -> Icon(Icons.Filled.CheckCircle, null, tint = SdmColors.Success, modifier = Modifier.size(20.dp))
                        "running" -> CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        else -> Icon(Icons.Outlined.RadioButtonUnchecked, null, tint = MaterialTheme.colorScheme.outline,
                            modifier = Modifier.size(20.dp))
                    }
                    Spacer(Modifier.width(10.dp))
                    Text(s.label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f),
                        color = if (s.status == "pending") MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface)
                    if (s.status == "running" && s.progress > 0) Text("${(s.progress * 100).toInt()}%",
                        style = MaterialTheme.typography.labelMedium)
                }
            }
            footer?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            onCancel?.let { OutlinedButton(onClick = it, modifier = Modifier.fillMaxWidth()) { Text("Cancel generation") } }
        }
    }
}
