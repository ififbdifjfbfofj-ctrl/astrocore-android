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
import com.astrocore.camera.CameraRepository
import com.astrocore.processing.NativeBridge
import com.astrocore.ui.screens.AboutScreen
import com.astrocore.ui.screens.CameraScreen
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

    private var cameraRepository: CameraRepository? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val repository = CameraRepository(this)
        cameraRepository = repository
        setContent {
            AstroCoreTheme {
                AstroCoreApp(engineStatus = engineStatus, cameraRepository = repository)
            }
        }
    }

    override fun onDestroy() {
        cameraRepository?.close()
        cameraRepository = null
        super.onDestroy()
    }
}

private enum class Screen { Home, Camera, About }

@Composable
private fun AstroCoreApp(engineStatus: EngineStatus, cameraRepository: CameraRepository) {
    var screen by rememberSaveable { mutableStateOf(Screen.Home) }

    when (screen) {
        Screen.Home -> HomeScreen(
            engineStatus = engineStatus,
            onCameraClick = { screen = Screen.Camera },
            onAboutClick = { screen = Screen.About }
        )
        Screen.Camera -> CameraScreen(
            repository = cameraRepository,
            onBackClick = { screen = Screen.Home }
        )
        Screen.About -> AboutScreen(
            engineStatus = engineStatus,
            onBackClick = { screen = Screen.Home }
        )
    }
}
