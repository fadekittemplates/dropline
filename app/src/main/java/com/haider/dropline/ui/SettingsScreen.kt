package com.haider.dropline.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.haider.dropline.BuildConfig
import com.haider.dropline.data.Account
import com.haider.dropline.data.AccountKind
import com.haider.dropline.data.Store
import com.haider.dropline.net.MetaClient
import com.haider.dropline.work.Scheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

@Composable
fun SettingsScreen() {
    val ctx = LocalContext.current
    val accounts by Store.accounts.collectAsState()
    var tick by remember { mutableIntStateOf(0) }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) tick++ }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }
    val exact = remember(tick) { Scheduler.canExact(ctx) }
    val notifOk = remember(tick) {
        Build.VERSION.SDK_INT < 33 ||
            ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    }
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { tick++ }

    var gemini by remember { mutableStateOf(Store.geminiKey) }
    var model by remember { mutableStateOf(Store.geminiModel) }
    var pollen by remember { mutableStateOf(Store.pollinationsKey) }
    var saved by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Account?>(null) }
    var adding by remember { mutableStateOf(false) }
    var addingIg by remember { mutableStateOf(false) }
    val update by AppUpdate.state.collectAsState()

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Settings", style = MaterialTheme.typography.headlineSmall)

        Text("Accounts", style = MaterialTheme.typography.titleMedium)
        if (accounts.isEmpty()) {
            Text(
                "No accounts yet. Add a Facebook Page (its linked Instagram comes with it), or an Instagram account on its own.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        accounts.sortedBy { it.name.lowercase() }.forEach { a ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    Text(a.name, style = MaterialTheme.typography.titleSmall)
                    Text(
                        if (a.kind == AccountKind.INSTAGRAM_ONLY) "Instagram only: @${a.igUsername}"
                        else "Facebook Page ${a.pageId}\nInstagram: " + if (a.igUsername.isNotBlank()) "@${a.igUsername}" else "not linked",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    if (a.notes.isNotBlank()) Text("AI notes: ${a.notes}", style = MaterialTheme.typography.bodySmall)
                    Row {
                        TextButton(onClick = {
                            editing = a
                            addingIg = a.kind == AccountKind.INSTAGRAM_ONLY
                        }) { Text("Edit") }
                        TextButton(onClick = { Store.deleteAccount(a.id) }) { Text("Remove") }
                    }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { adding = true }) { Text("Add Facebook Page") }
            OutlinedButton(onClick = { addingIg = true }) { Text("Add Instagram only") }
        }

        HorizontalDivider()
        Text("Posting on time", style = MaterialTheme.typography.titleMedium)
        Text(
            if (exact) "Exact timing is on: posts go out at the minute you pick."
            else "Exact timing is off: Android may post a few minutes late.",
            style = MaterialTheme.typography.bodyMedium,
        )
        if (!exact && Build.VERSION.SDK_INT >= 31) {
            OutlinedButton(onClick = {
                ctx.startActivity(
                    Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${ctx.packageName}")),
                )
            }) { Text("Allow exact timing") }
        }
        if (!notifOk) {
            OutlinedButton(onClick = { notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) }) {
                Text("Allow notifications (to hear when a post goes out)")
            }
        }
        OutlinedButton(onClick = {
            ctx.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }) { Text("Battery settings (set Dropline to Unrestricted)") }
        Text(
            "The phone has to be on with internet at posting time. If it's off, the post goes out as soon as it's back.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        HorizontalDivider()
        Text("App updates", style = MaterialTheme.typography.titleMedium)
        Text("You have Dropline ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.bodyMedium)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(
                enabled = update !is UpdateState.Checking && update !is UpdateState.Downloading,
                onClick = { AppUpdate.check(ctx, manual = true) },
            ) { Text("Check for updates") }
            Text(
                when (val u = update) {
                    is UpdateState.Checking -> "Checking…"
                    is UpdateState.UpToDate -> "You're up to date"
                    is UpdateState.Available -> "Version ${u.release.tag.removePrefix("v")} is ready"
                    is UpdateState.Downloading -> "Downloading ${(u.progress * 100).toInt()}%"
                    is UpdateState.Failed -> u.message
                    else -> ""
                },
                style = MaterialTheme.typography.bodySmall,
            )
        }

        HorizontalDivider()
        Text("AI", style = MaterialTheme.typography.titleMedium)
        OutlinedTextField(
            value = gemini, onValueChange = { gemini = it; saved = false },
            label = { Text("Gemini API key (free at aistudio.google.com/apikey)") },
            visualTransformation = PasswordVisualTransformation(), singleLine = true, modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = model, onValueChange = { model = it; saved = false },
            label = { Text("Gemini model") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = pollen, onValueChange = { pollen = it; saved = false },
            label = { Text("Pollinations key (free at enter.pollinations.ai, optional)") },
            visualTransformation = PasswordVisualTransformation(), singleLine = true, modifier = Modifier.fillMaxWidth(),
        )
        Text(
            "Without a Pollinations key, pictures use the free public generator: slower, and it may add a watermark.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Button(onClick = {
                Store.geminiKey = gemini
                Store.geminiModel = model
                Store.pollinationsKey = pollen
                model = Store.geminiModel
                saved = true
            }) { Text("Save AI settings") }
            if (saved) Text("  Saved", color = MaterialTheme.colorScheme.primary)
        }
    }

    if (addingIg) {
        InstagramDialog(existing = editing, onDone = { addingIg = false; editing = null })
    } else if (adding || editing != null) {
        AccountDialog(existing = editing, onDone = { adding = false; editing = null })
    }
}

@Composable
private fun AccountDialog(existing: Account?, onDone: () -> Unit) {
    val scope = rememberCoroutineScope()
    var token by remember { mutableStateOf(existing?.token ?: "") }
    var notes by remember { mutableStateOf(existing?.notes ?: "") }
    var name by remember { mutableStateOf(existing?.name ?: "") }
    var pages by remember { mutableStateOf<List<MetaClient.PageInfo>>(emptyList()) }
    var chosen by remember { mutableStateOf<MetaClient.PageInfo?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDone,
        title = { Text(if (existing == null) "Add account" else "Edit account") },
        text = {
            Column(
                Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = token, onValueChange = { token = it; pages = emptyList(); chosen = null },
                    label = { Text("Facebook Page or user token") },
                    visualTransformation = PasswordVisualTransformation(), singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedButton(
                    enabled = !busy && token.isNotBlank(),
                    onClick = {
                        scope.launch {
                            busy = true
                            error = null
                            try {
                                pages = withContext(Dispatchers.IO) { MetaClient().lookupPages(token.trim()) }
                                chosen = pages.firstOrNull { it.pageId == existing?.pageId } ?: pages.firstOrNull()
                                if (name.isBlank()) name = chosen?.pageName ?: ""
                            } catch (e: Exception) {
                                error = e.message ?: "Lookup failed"
                            } finally {
                                busy = false
                            }
                        }
                    },
                ) { Text(if (busy) "Checking…" else "Find my Pages") }
                pages.forEach { p ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = chosen?.pageId == p.pageId, onClick = {
                            chosen = p
                            name = p.pageName
                        })
                        Text(p.pageName + if (p.igUsername.isNotBlank()) "  + @${p.igUsername}" else "  (no Instagram)")
                    }
                }
                OutlinedTextField(
                    value = name, onValueChange = { name = it },
                    label = { Text("Name in the app") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = notes, onValueChange = { notes = it },
                    label = { Text("Notes for the AI (what the account is, tone, link)") },
                    minLines = 3, modifier = Modifier.fillMaxWidth(),
                )
                error?.let { ErrorText(it) }
            }
        },
        confirmButton = {
            TextButton(
                enabled = name.isNotBlank() && (chosen != null || existing != null),
                onClick = {
                    val c = chosen
                    val acc = if (c != null) {
                        Account(
                            id = existing?.id ?: UUID.randomUUID().toString(),
                            name = name.trim(),
                            pageId = c.pageId,
                            igUserId = c.igUserId,
                            igUsername = c.igUsername,
                            token = c.pageToken,
                            notes = notes.trim(),
                        )
                    } else {
                        existing!!.copy(name = name.trim(), notes = notes.trim(), token = token.trim())
                    }
                    Store.saveAccount(acc)
                    onDone()
                },
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDone) { Text("Cancel") } },
    )
}

@Composable
private fun InstagramDialog(existing: Account?, onDone: () -> Unit) {
    val scope = rememberCoroutineScope()
    var token by remember { mutableStateOf(existing?.token ?: "") }
    var notes by remember { mutableStateOf(existing?.notes ?: "") }
    var found by remember { mutableStateOf<MetaClient.IgAccountInfo?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDone,
        title = { Text(if (existing == null) "Add Instagram account" else "Edit Instagram account") },
        text = {
            Column(
                Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    "For a professional Instagram account with no Facebook Page. Paste the token from your Meta app: " +
                        "Instagram, API setup with Instagram login, Generate token.",
                    style = MaterialTheme.typography.bodySmall,
                )
                OutlinedTextField(
                    value = token, onValueChange = { token = it; found = null },
                    label = { Text("Instagram access token") },
                    visualTransformation = PasswordVisualTransformation(), singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedButton(
                    enabled = !busy && token.isNotBlank(),
                    onClick = {
                        scope.launch {
                            busy = true
                            error = null
                            try {
                                found = withContext(Dispatchers.IO) { MetaClient().lookupInstagram(token.trim()) }
                            } catch (e: Exception) {
                                error = e.message ?: "Check failed"
                            } finally {
                                busy = false
                            }
                        }
                    },
                ) { Text(if (busy) "Checking…" else "Check token") }
                found?.let { Text("Found @${it.username} (${it.accountType.lowercase()})", color = MaterialTheme.colorScheme.primary) }
                OutlinedTextField(
                    value = notes, onValueChange = { notes = it },
                    label = { Text("Notes for the AI (what the account is, tone, link)") },
                    minLines = 3, modifier = Modifier.fillMaxWidth(),
                )
                error?.let { ErrorText(it) }
            }
        },
        confirmButton = {
            TextButton(
                enabled = found != null || (existing != null && token.trim() == existing.token),
                onClick = {
                    val f = found
                    val acc = if (f != null) {
                        Account(
                            id = existing?.id ?: UUID.randomUUID().toString(),
                            name = "@${f.username}",
                            pageId = "",
                            igUserId = f.igUserId,
                            igUsername = f.username,
                            token = token.trim(),
                            notes = notes.trim(),
                            kind = AccountKind.INSTAGRAM_ONLY,
                            tokenRefreshedAt = System.currentTimeMillis(),
                        )
                    } else {
                        existing!!.copy(notes = notes.trim())
                    }
                    Store.saveAccount(acc)
                    onDone()
                },
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDone) { Text("Cancel") } },
    )
}
