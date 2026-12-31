package com.hypershutter.camera

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import com.hypershutter.camera.ui.CameraMainScreen
import com.hypershutter.camera.ui.CameraPermissionScreen
import com.hypershutter.camera.ui.theme.HyperShutterTheme
import com.hypershutter.camera.viewmodel.CameraViewModel

class MainActivity : ComponentActivity() {

    private val viewModel: CameraViewModel by viewModels()
    private var hasCameraPermission by mutableStateOf(false)
    private var wakeLock: PowerManager.WakeLock? = null

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val camGranted = results[Manifest.permission.CAMERA] == true || checkCameraPermission()
        hasCameraPermission = camGranted
        if (camGranted) {
            viewModel.initializeCameras()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)

        hasCameraPermission = checkCameraPermission()
        if (!hasCameraPermission) {
            requestRequiredPermissions()
        } else {
            viewModel.initializeCameras()
        }

        setContent {
            HyperShutterTheme {
                val state by viewModel.uiState.collectAsState()

                // Keep screen & CPU awake during multi-minute exposures, and dim screen when Night Shield activates
                LaunchedEffect(state.isCapturingOrCountdown, state.isNightDimActive) {
                    applyCapturePowerState(
                        isCapturing = state.isCapturingOrCountdown,
                        isNightDim = state.isNightDimActive
                    )
                }

                if (hasCameraPermission) {
                    CameraMainScreen(state = state, viewModel = viewModel)
                } else {
                    CameraPermissionScreen(onRequestPermissions = ::requestRequiredPermissions)
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        hasCameraPermission = checkCameraPermission()
        viewModel.onHostResume(hasCameraPermission)
    }

    override fun onPause() {
        super.onPause()
        releaseWakeLock()
        viewModel.onHostPause()
    }

    /**
     * Hardware Volume Up / Volume Down shutter trigger — eliminates touchscreen shake on a tripod!
     */
    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (hasCameraPermission &&
            (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN || keyCode == KeyEvent.KEYCODE_VOLUME_UP) &&
            !viewModel.uiState.value.showGallery &&
            !viewModel.uiState.value.developSession.visible
        ) {
            if (event?.repeatCount == 0) {
                viewModel.onShutterPressed()
            }
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun applyCapturePowerState(isCapturing: Boolean, isNightDim: Boolean) {
        if (isCapturing) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            acquireWakeLock()
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            releaseWakeLock()
        }

        val lp = window.attributes
        val targetBrightness = if (isCapturing && isNightDim) 0.01f else WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        if (lp.screenBrightness != targetBrightness) {
            lp.screenBrightness = targetBrightness
            window.attributes = lp
        }
    }

    private fun acquireWakeLock() {
        try {
            if (wakeLock == null) {
                val pm = getSystemService(POWER_SERVICE) as PowerManager
                wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "HyperShutter::LongExposureLock")
            }
            if (wakeLock?.isHeld == false) {
                // Up to 45 minutes max timeout for extended astrophotography sessions
                wakeLock?.acquire(45 * 60 * 1000L)
            }
        } catch (_: Exception) {
        }
    }

    private fun releaseWakeLock() {
        try {
            if (wakeLock?.isHeld == true) {
                wakeLock?.release()
            }
        } catch (_: Exception) {
        }
    }

    private fun checkCameraPermission(): Boolean {
        return ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
    }

    private fun requestRequiredPermissions() {
        val perms = mutableListOf(Manifest.permission.CAMERA)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            perms.add(Manifest.permission.READ_MEDIA_IMAGES)
        } else {
            perms.add(Manifest.permission.READ_EXTERNAL_STORAGE)
            if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P) {
                perms.add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            }
        }
        permissionLauncher.launch(perms.toTypedArray())
    }
}
