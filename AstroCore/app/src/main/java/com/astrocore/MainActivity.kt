package com.astrocore

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.astrocore.processing.NativeBridge
import com.astrocore.ui.screens.AboutScreen
import com.astrocore.ui.screens.EngineStatus
import com.astrocore.ui.screens.HomeScreen
import com.astrocore.ui.theme.AstroCoreTheme

class MainActivity : ComponentActivity() {

    private val engineStatus: EngineStatus by lazy {
        try {
            EngineStatus.Ready(NativeBridge.engineVersion())
        } catch (t: Throwable) {
            EngineStatus.Failed(t.message ?: t.javaClass.simpleName)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            AstroCoreTheme {
                AstroCoreApp(engineStatus = engineStatus)
            }
        }
    }
}

private enum class Screen { Home, About }

@Composable
private fun AstroCoreApp(engineStatus: EngineStatus) {
    var screen by rememberSaveable { mutableStateOf(Screen.Home) }

    when (screen) {
        Screen.Home -> HomeScreen(
            engineStatus = engineStatus,
            onAboutClick = { screen = Screen.About }
        )
        Screen.About -> AboutScreen(
            engineStatus = engineStatus,
            onBackClick = { screen = Screen.Home }
        )
    }
}
