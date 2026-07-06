package com.nourtube.app.player

import android.view.SurfaceView
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.launch

@Composable
fun PlayerScreen(viewModel: PlayerViewModel = hiltViewModel()) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val frameCapture = remember { FrameCapture() }
    val screenshotSaver = remember { ScreenshotSaver(context.applicationContext) }
    var playerView by remember { mutableStateOf<PlayerView?>(null) }

    LaunchedEffect(Unit) {
        viewModel.events.collect { event ->
            when (event) {
                is PlayerUiEvent.Message -> snackbarHostState.showSnackbar(event.text)
            }
        }
    }

    Scaffold(snackbarHost = { SnackbarHost(snackbarHostState) }) { innerPadding ->
        Box(
            modifier = Modifier.fillMaxSize().padding(innerPadding),
            contentAlignment = Alignment.Center,
        ) {
            when (val state = uiState) {
                is PlayerUiState.Loading -> CircularProgressIndicator()

                is PlayerUiState.Error -> Text(state.message)

                is PlayerUiState.Ready -> {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { androidContext ->
                            PlayerView(androidContext).apply {
                                player = viewModel.playerConnection.player
                                playerView = this
                            }
                        },
                        update = { view ->
                            view.player = viewModel.playerConnection.player
                            playerView = view
                        },
                    )

                    IconButton(
                        onClick = {
                            val surfaceView = playerView?.videoSurfaceView as? SurfaceView
                            if (surfaceView != null) {
                                viewModel.captureScreenshot(
                                    frameCapture = frameCapture,
                                    screenshotSaver = screenshotSaver,
                                    surfaceView = surfaceView,
                                    width = surfaceView.width,
                                    height = surfaceView.height,
                                )
                            } else {
                                coroutineScope.launch {
                                    snackbarHostState.showSnackbar("Screenshot not available yet")
                                }
                            }
                        },
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(16.dp),
                    ) {
                        Icon(Icons.Filled.CameraAlt, contentDescription = "Take screenshot")
                    }
                }
            }
        }
    }
}
