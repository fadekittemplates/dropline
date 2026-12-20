package com.haider.dropline.ui

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.haider.dropline.data.Account
import com.haider.dropline.data.JobStatus
import com.haider.dropline.data.Platform
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val timeFmt = DateTimeFormatter.ofPattern("EEE d MMM, h:mm a")

fun formatTime(millis: Long): String =
    LocalDateTime.ofInstant(Instant.ofEpochMilli(millis), ZoneId.systemDefault()).format(timeFmt)

class ScheduleState {
    var fbAsReel by mutableStateOf(true)
    var postNow by mutableStateOf(false)
    var at: LocalDateTime by mutableStateOf(
        LocalDateTime.now().plusHours(1).withMinute(0).withSecond(0).withNano(0),
    )

    fun millis(): Long =
        if (postNow) System.currentTimeMillis() else at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    /** Returns a problem to show, or null if it's fine to save. */
    fun problem(igId: String?, fbId: String?, caption: String): String? = when {
        igId == null && fbId == null -> "Pick an Instagram account, a Facebook Page, or both"
        caption.length > 2200 -> "Instagram captions can't be longer than 2,200 characters"
        !postNow && millis() < System.currentTimeMillis() + 30_000 -> "That time has already passed"
        else -> null
    }
}

fun platformsFor(igId: String?, fbId: String?): Set<Platform> = buildSet {
    if (igId != null) add(Platform.INSTAGRAM)
    if (fbId != null) add(Platform.FACEBOOK)
}

/** "Post to Instagram as: [account | Don't post]" */
@Composable
fun TargetPicker(label: String, options: List<Account>, selectedId: String?, describe: (Account) -> String, onSelect: (String?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val sel = options.firstOrNull { it.id == selectedId }
    Column {
        Text(label, style = MaterialTheme.typography.titleSmall)
        Box {
            OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) {
                Text(sel?.let(describe) ?: if (options.isEmpty()) "No accounts added" else "Don't post here", Modifier.weight(1f))
                Text("Change")
            }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                DropdownMenuItem(text = { Text("Don't post here") }, onClick = { onSelect(null); open = false })
                options.forEach { a ->
                    DropdownMenuItem(text = { Text(describe(a)) }, onClick = { onSelect(a.id); open = false })
                }
            }
        }
    }
}

fun igLabel(a: Account) = if (a.igUsername.isNotBlank()) "@${a.igUsername}" else a.name
fun fbLabel(a: Account) = a.name

@Composable
fun ScheduleSection(state: ScheduleState, showReelSwitch: Boolean) {
    val ctx = LocalContext.current
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (showReelSwitch) {
            LabeledSwitch("Post on Facebook as a Reel", state.fbAsReel) { state.fbAsReel = it }
        }
        Text("When", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))
        LabeledSwitch("Post right now", state.postNow) { state.postNow = it }
        if (!state.postNow) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    val d = DatePickerDialog(
                        ctx,
                        { _, y, m, day -> state.at = LocalDate.of(y, m + 1, day).atTime(state.at.toLocalTime()) },
                        state.at.year, state.at.monthValue - 1, state.at.dayOfMonth,
                    )
                    d.datePicker.minDate = System.currentTimeMillis() - 1000
                    d.show()
                }) { Text(state.at.format(DateTimeFormatter.ofPattern("EEE d MMM"))) }
                OutlinedButton(onClick = {
                    TimePickerDialog(
                        ctx,
                        { _, h, min -> state.at = state.at.withHour(h).withMinute(min) },
                        state.at.hour, state.at.minute, DateFormat.is24HourFormat(ctx),
                    ).show()
                }) { Text(state.at.format(DateTimeFormatter.ofPattern("h:mm a"))) }
            }
        }
    }
}

@Composable
fun LabeledSwitch(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
fun AccountPicker(accounts: List<Account>, selected: Account, onSelect: (Account) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) {
            Text("Account: ${selected.name}", Modifier.weight(1f))
            Text("Change")
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            accounts.forEach { a ->
                DropdownMenuItem(
                    text = { Text(a.name + if (a.igUsername.isNotBlank()) "  (@${a.igUsername})" else "") },
                    onClick = { onSelect(a); open = false },
                )
            }
        }
    }
}

@Composable
fun StatusChip(status: JobStatus) {
    val (bg, fg) = when (status) {
        JobStatus.SCHEDULED -> MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
        JobStatus.POSTING -> MaterialTheme.colorScheme.tertiaryContainer to MaterialTheme.colorScheme.onTertiaryContainer
        JobStatus.DONE -> Color(0xFFD7F0DD) to Color(0xFF1B5E2E)
        JobStatus.PARTIAL -> Color(0xFFFFE8C2) to Color(0xFF7A4A00)
        JobStatus.FAILED -> MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
    }
    Surface(color = bg, shape = RoundedCornerShape(50)) {
        Text(
            status.label, color = fg, fontWeight = FontWeight.SemiBold,
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
        )
    }
}

@Composable
fun ErrorText(msg: String) {
    Text(msg, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
}

@Composable
fun BusyRow(msg: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
        Text(msg)
    }
}

@Composable
fun EmptyHint(msg: String) {
    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Text(msg, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
