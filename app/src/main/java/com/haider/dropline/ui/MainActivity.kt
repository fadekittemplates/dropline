package com.haider.dropline.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import com.haider.dropline.work.TokenKeeper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { DroplineTheme { MainScreen() } }
    }
}

private val colors = lightColorScheme(
    primary = Color(0xFF233D6B),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDCE4F5),
    onPrimaryContainer = Color(0xFF0E1E3D),
    secondary = Color(0xFFB86E00),
    secondaryContainer = Color(0xFFFFE3B8),
    onSecondaryContainer = Color(0xFF4A2C00),
    tertiaryContainer = Color(0xFFD6EEF2),
    onTertiaryContainer = Color(0xFF0B4650),
    background = Color(0xFFF6F7FA),
    surface = Color(0xFFF6F7FA),
    surfaceVariant = Color(0xFFE6E9F0),
)

@Composable
fun DroplineTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = colors, content = content)
}

private data class Tab(val label: String, val icon: ImageVector)

private val tabs = listOf(
    Tab("Queue", Icons.Filled.DateRange),
    Tab("New post", Icons.Filled.Add),
    Tab("AI remake", Icons.Filled.Star),
    Tab("Settings", Icons.Filled.Settings),
)

@Composable
fun MainScreen() {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val ctx = LocalContext.current
    LaunchedEffect(Unit) {
        AppUpdate.check(ctx, manual = false)
        withContext(Dispatchers.IO) { TokenKeeper.refreshAll() }
    }
    UpdateDialog()
    Scaffold(
        bottomBar = {
            NavigationBar {
                tabs.forEachIndexed { i, t ->
                    NavigationBarItem(
                        selected = tab == i,
                        onClick = { tab = i },
                        icon = { Icon(t.icon, contentDescription = null) },
                        label = { Text(t.label) },
                    )
                }
            }
        },
    ) { padding ->
        Box(Modifier.padding(padding)) {
            when (tab) {
                0 -> QueueScreen(onNew = { tab = 1 })
                1 -> NewPostScreen(onSaved = { tab = 0 }, onNeedAccount = { tab = 3 })
                2 -> RemakeScreen(onSaved = { tab = 0 }, onNeedAccount = { tab = 3 })
                else -> SettingsScreen()
            }
        }
    }
}
