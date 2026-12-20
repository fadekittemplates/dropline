package com.haider.dropline.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.haider.dropline.data.Account
import com.haider.dropline.data.JobStatus
import com.haider.dropline.data.Platform
import com.haider.dropline.data.PostJob
import com.haider.dropline.data.Store
import com.haider.dropline.work.Scheduler
import java.io.File

@Composable
fun QueueScreen(onNew: () -> Unit) {
    val ctx = LocalContext.current
    val jobs by Store.jobs.collectAsState()
    val accounts by Store.accounts.collectAsState()
    var toDelete by remember { mutableStateOf<PostJob?>(null) }

    val upcoming = jobs.filter { it.status == JobStatus.SCHEDULED || it.status == JobStatus.POSTING }.sortedBy { it.scheduledAt }
    val past = jobs.filter { it !in upcoming }.sortedByDescending { it.scheduledAt }

    if (jobs.isEmpty()) {
        Column(
            Modifier.fillMaxSize().padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("Nothing scheduled yet", style = MaterialTheme.typography.titleLarge)
            Text(
                "Pick a video, write or generate a caption, choose a time.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp, bottom = 16.dp),
            )
            Button(onClick = onNew) { Text("Schedule a post") }
        }
        return
    }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item { Text("Coming up", style = MaterialTheme.typography.headlineSmall) }
        if (upcoming.isEmpty()) {
            item { Text("Nothing waiting.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        items(upcoming, key = { it.id }) { j ->
            JobCard(j, targetsText(j, accounts),
                onPostNow = { Scheduler.cancel(ctx, j.id); Scheduler.runNow(ctx, j.id) },
                onDelete = { toDelete = j })
        }
        if (past.isNotEmpty()) {
            item { Text("History", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 12.dp)) }
            items(past, key = { it.id }) { j ->
                JobCard(j, targetsText(j, accounts),
                    onPostNow = { Scheduler.runNow(ctx, j.id) },
                    onDelete = { toDelete = j })
            }
        }
    }

    toDelete?.let { j ->
        AlertDialog(
            onDismissRequest = { toDelete = null },
            title = { Text("Delete this post?") },
            text = {
                Text(
                    if (j.status == JobStatus.SCHEDULED) "It won't be posted, and its file is removed from the phone."
                    else "This removes it from the list and deletes its file from the phone. Anything already posted stays online.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    Scheduler.cancel(ctx, j.id)
                    File(j.mediaPath).delete()
                    Store.deleteJob(j.id)
                    toDelete = null
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { toDelete = null }) { Text("Keep") } },
        )
    }
}

private fun targetsText(j: PostJob, accounts: List<Account>): String =
    j.platforms.joinToString("  +  ") { p ->
        val a = accounts.firstOrNull { it.id == j.accountFor(p) }
        when {
            a == null -> "${p.label} (removed account)"
            p == Platform.INSTAGRAM -> "Instagram ${igLabel(a)}"
            else -> "Facebook ${a.name}"
        }
    }

@Composable
private fun JobCard(job: PostJob, accountName: String, onPostNow: () -> Unit, onDelete: () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            AsyncImage(
                model = File(job.mediaPath), contentDescription = null, contentScale = ContentScale.Crop,
                modifier = Modifier.size(76.dp).clip(RoundedCornerShape(8.dp)),
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatusChip(job.status)
                    Text(formatTime(job.scheduledAt), style = MaterialTheme.typography.labelLarge)
                }
                Text(
                    accountName,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(job.caption, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                job.platforms.forEach { p ->
                    val r = job.results[p]
                    if (r != null) {
                        Text(
                            if (r.ok) "${p.label}: posted" else "${p.label}: ${r.error}",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (r.ok) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), horizontalArrangement = Arrangement.End) {
            when (job.status) {
                JobStatus.SCHEDULED -> TextButton(onClick = onPostNow) { Text("Post now") }
                JobStatus.FAILED, JobStatus.PARTIAL, JobStatus.POSTING -> TextButton(onClick = onPostNow) {
                    Text(if (job.status == JobStatus.POSTING) "Restart" else "Retry")
                }
                JobStatus.DONE -> Unit
            }
            TextButton(onClick = onDelete) { Text("Delete") }
        }
    }
}
