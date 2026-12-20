package com.haider.dropline.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.haider.dropline.data.AccountKind
import com.haider.dropline.data.Media
import com.haider.dropline.data.MediaType
import com.haider.dropline.data.PostJob
import com.haider.dropline.data.Store
import com.haider.dropline.net.AiClient
import com.haider.dropline.net.MetaClient
import com.haider.dropline.work.Scheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import kotlin.random.Random

/** Pick one of your past Instagram posts, and AI makes a fresh image + caption in the same style. */
@Composable
fun RemakeScreen(onSaved: () -> Unit, onNeedAccount: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val accounts by Store.accounts.collectAsState()
    var accountId by rememberSaveable { mutableStateOf<String?>(null) }
    var igTarget by rememberSaveable { mutableStateOf<String?>(null) }
    var fbTarget by rememberSaveable { mutableStateOf<String?>(null) }
    var targetsFor by rememberSaveable { mutableStateOf<String?>(null) }
    var posts by remember { mutableStateOf<List<MetaClient.IgMedia>>(emptyList()) }
    var selected by remember { mutableStateOf<MetaClient.IgMedia?>(null) }
    var prompt by rememberSaveable { mutableStateOf("") }
    var caption by rememberSaveable { mutableStateOf("") }
    var imagePath by rememberSaveable { mutableStateOf<String?>(null) }
    var seed by rememberSaveable { mutableIntStateOf(Random.nextInt(1, 1_000_000)) }
    var busy by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val schedule = remember { ScheduleState() }

    val igOptions = accounts.filter { it.hasInstagram }
    val fbOptions = accounts.filter { it.hasFacebook }
    val account = igOptions.firstOrNull { it.id == accountId } ?: igOptions.firstOrNull()
    if (account == null) {
        Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center) {
            Text("Needs an Instagram account", style = MaterialTheme.typography.titleLarge)
            Text("AI remake reads your past Instagram posts. Add an Instagram account in Settings.")
            Button(onClick = onNeedAccount, modifier = Modifier.padding(top = 12.dp)) { Text("Open Settings") }
        }
        return
    }

    if (targetsFor != account.id) {
        igTarget = account.id
        fbTarget = if (account.hasFacebook) account.id else null
        targetsFor = account.id
    }

    fun drawImage() {
        scope.launch {
            busy = "Drawing the picture… (can take 30 seconds)"
            error = null
            try {
                val bytes = withContext(Dispatchers.IO) { AiClient().generateImage(prompt, Store.pollinationsKey, seed = seed) }
                val f = withContext(Dispatchers.IO) { Media.saveJpeg(bytes) }
                imagePath?.let { old -> withContext(Dispatchers.IO) { File(old).delete() } }
                imagePath = f.absolutePath
            } catch (e: Exception) {
                error = e.message ?: "Image generation failed"
            } finally {
                busy = null
            }
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("AI remake", style = MaterialTheme.typography.headlineSmall)
        Text(
            "Pick one of your past posts. AI makes a new picture in the same style, plus a fresh caption.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        AccountPicker(igOptions, account) {
            accountId = it.id
            posts = emptyList()
            selected = null
        }
        OutlinedButton(
            enabled = busy == null,
            modifier = Modifier.fillMaxWidth(),
            onClick = {
                scope.launch {
                    busy = "Loading your posts…"
                    error = null
                    try {
                        posts = withContext(Dispatchers.IO) { MetaClient().igRecentMedia(account.igUserId, account.token, account.kind == AccountKind.INSTAGRAM_ONLY) }
                        if (posts.isEmpty()) error = "No posts found on @${account.igUsername}"
                    } catch (e: Exception) {
                        error = e.message ?: "Couldn't load posts"
                    } finally {
                        busy = null
                    }
                }
            },
        ) { Text(if (posts.isEmpty()) "Load my recent posts" else "Reload posts") }

        if (posts.isNotEmpty()) {
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                modifier = Modifier.fillMaxWidth().height(330.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                items(posts, key = { it.id }) { p ->
                    val isSel = selected?.id == p.id
                    AsyncImage(
                        model = p.imageUrl, contentDescription = p.caption.take(40),
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.aspectRatio(0.8f).clip(RoundedCornerShape(6.dp))
                            .then(
                                if (isSel) Modifier.border(3.dp, MaterialTheme.colorScheme.secondary, RoundedCornerShape(6.dp))
                                else Modifier,
                            )
                            .clickable { selected = p },
                    )
                }
            }
        }

        val sel = selected
        Button(
            enabled = busy == null && sel != null,
            modifier = Modifier.fillMaxWidth(),
            onClick = {
                if (sel != null) scope.launch {
                    busy = "Studying that post…"
                    error = null
                    try {
                        val r = withContext(Dispatchers.IO) {
                            val img = Media.shrinkJpeg(MetaClient().download(sel.imageUrl))
                            AiClient().remake(Store.geminiKey, Store.geminiModel, account.notes, sel.caption, img)
                        }
                        prompt = r.imagePrompt
                        caption = r.caption
                        seed = Random.nextInt(1, 1_000_000)
                        busy = null
                        drawImage()
                    } catch (e: Exception) {
                        error = e.message ?: "AI remake failed"
                        busy = null
                    }
                }
            },
        ) { Text(if (sel == null) "Tap a post above" else "Remake this post with AI") }

        error?.let { ErrorText(it) }
        busy?.let { BusyRow(it) }

        val path = imagePath
        if (path != null) {
            AsyncImage(
                model = File(path), contentDescription = "AI image",
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxWidth().aspectRatio(0.8f).clip(RoundedCornerShape(12.dp)),
            )
        }
        if (prompt.isNotBlank()) {
            OutlinedTextField(
                value = prompt, onValueChange = { prompt = it },
                label = { Text("Picture description (edit, then draw again)") },
                minLines = 3, modifier = Modifier.fillMaxWidth(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(enabled = busy == null, onClick = { seed = Random.nextInt(1, 1_000_000); drawImage() }) {
                    Text("New picture")
                }
            }
            OutlinedTextField(
                value = caption, onValueChange = { caption = it },
                label = { Text("Caption") }, minLines = 4, modifier = Modifier.fillMaxWidth(),
                supportingText = { Text("${caption.length} / 2200") },
            )
        }

        if (path != null) {
            TargetPicker("Post to Instagram", igOptions, igTarget, ::igLabel) { igTarget = it }
            TargetPicker("Post to Facebook Page", fbOptions, fbTarget, ::fbLabel) { fbTarget = it }
            ScheduleSection(schedule, showReelSwitch = false)
            Button(
                enabled = busy == null,
                modifier = Modifier.fillMaxWidth().height(52.dp),
                onClick = {
                    val problem = if (caption.isBlank()) "Write a caption" else schedule.problem(igTarget, fbTarget, caption)
                    if (problem != null) {
                        error = problem
                    } else {
                        val job = PostJob(
                            id = UUID.randomUUID().toString(),
                            igAccountId = igTarget,
                            fbAccountId = fbTarget,
                            mediaPath = path,
                            mediaType = MediaType.IMAGE,
                            caption = caption.trim(),
                            platforms = platformsFor(igTarget, fbTarget),
                            fbAsReel = false,
                            scheduledAt = schedule.millis(),
                            source = "remake",
                        )
                        Store.upsertJob(job)
                        if (schedule.postNow) Scheduler.runNow(ctx, job.id) else Scheduler.schedule(ctx, job)
                        imagePath = null // the file now belongs to the job
                        prompt = ""
                        caption = ""
                        selected = null
                        onSaved()
                    }
                },
            ) { Text(if (schedule.postNow) "Post now" else "Schedule post") }
        }
    }
}
