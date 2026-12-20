package com.haider.dropline.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.haider.dropline.data.Media
import com.haider.dropline.data.MediaType
import com.haider.dropline.data.PostJob
import com.haider.dropline.data.Store
import com.haider.dropline.net.AiClient
import com.haider.dropline.work.Scheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

@Composable
fun NewPostScreen(onSaved: () -> Unit, onNeedAccount: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val accounts by Store.accounts.collectAsState()
    var igId by rememberSaveable { mutableStateOf<String?>(null) }
    var fbId by rememberSaveable { mutableStateOf<String?>(null) }
    var picked by rememberSaveable { mutableStateOf(false) }
    var uri by rememberSaveable { mutableStateOf<Uri?>(null) }
    var type by rememberSaveable { mutableStateOf(MediaType.VIDEO) }
    var caption by rememberSaveable { mutableStateOf("") }
    var hint by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val schedule = remember { ScheduleState() }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { u ->
        if (u != null) {
            uri = u
            type = Media.typeOf(ctx, u)
        }
    }

    if (accounts.isEmpty()) {
        Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center) {
            Text("Add an account first", style = MaterialTheme.typography.titleLarge)
            Text("Go to Settings and add a Facebook Page, an Instagram account, or both.")
            Button(onClick = onNeedAccount, modifier = Modifier.padding(top = 12.dp)) { Text("Open Settings") }
        }
        return
    }
    val igOptions = accounts.filter { it.hasInstagram }
    val fbOptions = accounts.filter { it.hasFacebook }
    if (!picked) {
        // sensible first choice: the first account, on whatever it supports
        igId = igOptions.firstOrNull()?.id
        fbId = fbOptions.firstOrNull()?.id
        picked = true
    }
    if (igId != null && igOptions.none { it.id == igId }) igId = null
    if (fbId != null && fbOptions.none { it.id == fbId }) fbId = null
    val notesAccount = accounts.firstOrNull { it.id == igId } ?: accounts.firstOrNull { it.id == fbId }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("New post", style = MaterialTheme.typography.headlineSmall)
        TargetPicker("Post to Instagram", igOptions, igId, ::igLabel) { igId = it }
        TargetPicker("Post to Facebook Page", fbOptions, fbId, ::fbLabel) { fbId = it }

        Box(
            Modifier.fillMaxWidth().height(300.dp).clip(RoundedCornerShape(14.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .clickable {
                    picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
                },
            contentAlignment = Alignment.Center,
        ) {
            val u = uri
            if (u == null) {
                Text("Tap to choose a video or photo", color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                AsyncImage(
                    model = u, contentDescription = "Chosen media",
                    contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
                )
                Surface(
                    color = MaterialTheme.colorScheme.primary, shape = RoundedCornerShape(50),
                    modifier = Modifier.align(Alignment.TopStart).padding(10.dp),
                ) {
                    Text(
                        if (type == MediaType.VIDEO) "Video  (tap to change)" else "Photo  (tap to change)",
                        color = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
            }
        }

        OutlinedTextField(
            value = caption, onValueChange = { caption = it },
            label = { Text("Caption") }, minLines = 4, modifier = Modifier.fillMaxWidth(),
            supportingText = { Text("${caption.length} / 2200") },
        )
        OutlinedTextField(
            value = hint, onValueChange = { hint = it },
            label = { Text("What's it about? (helps the AI, optional)") },
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedButton(
            enabled = busy == null && uri != null,
            onClick = {
                val u = uri
                if (u != null) scope.launch {
                    busy = "Writing caption…"
                    error = null
                    try {
                        val frame = withContext(Dispatchers.IO) { Media.previewJpeg(ctx, u, type) }
                        caption = withContext(Dispatchers.IO) {
                            AiClient().writeCaption(
                                Store.geminiKey, Store.geminiModel, notesAccount?.notes.orEmpty(), hint, frame, type == MediaType.VIDEO,
                            )
                        }
                    } catch (e: Exception) {
                        error = e.message ?: "AI caption failed"
                    } finally {
                        busy = null
                    }
                }
            },
            modifier = Modifier.fillMaxWidth(),
        ) { Text(if (caption.isBlank()) "Write caption with AI" else "Rewrite caption with AI") }

        ScheduleSection(schedule, showReelSwitch = type == MediaType.VIDEO && fbId != null)

        error?.let { ErrorText(it) }
        busy?.let { BusyRow(it) }

        Button(
            enabled = busy == null,
            modifier = Modifier.fillMaxWidth().height(52.dp),
            onClick = {
                val u = uri
                val problem = when {
                    u == null -> "Choose a video or photo first"
                    caption.isBlank() -> "Write a caption (or let the AI write one)"
                    else -> schedule.problem(igId, fbId, caption)
                }
                if (problem != null || u == null) {
                    error = problem
                } else {
                    scope.launch {
                        busy = "Saving…"
                        error = null
                        try {
                            val file = withContext(Dispatchers.IO) { Media.importToApp(ctx, u, type) }
                            val job = PostJob(
                                id = UUID.randomUUID().toString(),
                                igAccountId = igId,
                                fbAccountId = fbId,
                                mediaPath = file.absolutePath,
                                mediaType = type,
                                caption = caption.trim(),
                                platforms = platformsFor(igId, fbId),
                                fbAsReel = schedule.fbAsReel,
                                scheduledAt = schedule.millis(),
                            )
                            Store.upsertJob(job)
                            if (schedule.postNow) Scheduler.runNow(ctx, job.id) else Scheduler.schedule(ctx, job)
                            uri = null
                            caption = ""
                            hint = ""
                            onSaved()
                        } catch (e: Exception) {
                            error = e.message ?: "Couldn't save the post"
                        } finally {
                            busy = null
                        }
                    }
                }
            },
        ) { Text(if (schedule.postNow) "Post now" else "Schedule post") }
    }
}
