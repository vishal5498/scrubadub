package com.example.scrubadub

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Button
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.example.scrubadub.ui.theme.ScrubadubTheme

enum class PhotoPermissionState {
    GRANTED,
    PARTIALLY_GRANTED,
    DENIED,
}

private fun isGranted(context: Context, permission: String): Boolean =
    ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

private fun resolvePhotoPermissionState(context: Context): PhotoPermissionState {
    // READ_MEDIA_IMAGES / READ_MEDIA_VIDEO exist from Android 13 (API 33).
    val fullAccessGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        isGranted(context, android.Manifest.permission.READ_MEDIA_IMAGES) &&
            isGranted(context, android.Manifest.permission.READ_MEDIA_VIDEO)
    } else {
        isGranted(context, android.Manifest.permission.READ_EXTERNAL_STORAGE)
    }
    // "Select photos" partial access exists from Android 14 (API 34).
    val userSelectedMediaGranted = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
        isGranted(context, android.Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
    return when {
        fullAccessGranted -> PhotoPermissionState.GRANTED
        userSelectedMediaGranted -> PhotoPermissionState.PARTIALLY_GRANTED
        else -> PhotoPermissionState.DENIED
    }
}

private fun permissionsForCurrentVersion(): Array<String> = when {
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE -> arrayOf(
        android.Manifest.permission.READ_MEDIA_IMAGES,
        android.Manifest.permission.READ_MEDIA_VIDEO,
        android.Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
    )
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> arrayOf(
        android.Manifest.permission.READ_MEDIA_IMAGES,
        android.Manifest.permission.READ_MEDIA_VIDEO,
    )
    else -> arrayOf(android.Manifest.permission.READ_EXTERNAL_STORAGE)
}

private fun openAppSettings(context: Context) {
    context.startActivity(
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = android.net.Uri.fromParts("package", context.packageName, null)
        },
    )
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            ScrubadubTheme {
                PhotoCleanerScreen(modifier = Modifier.fillMaxSize())
            }
        }
    }
}

@Composable
fun PhotoCleanerScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var permissionState by remember { mutableStateOf(resolvePhotoPermissionState(context)) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { _ ->
        permissionState = resolvePhotoPermissionState(context)
    }

    // Re-check when coming back from app settings or the system photo picker.
    LifecycleResumeEffect(Unit) {
        permissionState = resolvePhotoPermissionState(context)
        onPauseOrDispose { }
    }

    LaunchedEffect(Unit) {
        if (permissionState == PhotoPermissionState.DENIED) {
            permissionLauncher.launch(permissionsForCurrentVersion())
        }
    }

    when (permissionState) {
        PhotoPermissionState.DENIED -> DeniedAccessScreen(
            onOpenAppSettings = { openAppSettings(context) },
            modifier = modifier,
        )
        PhotoPermissionState.PARTIALLY_GRANTED -> Column(modifier = modifier.fillMaxSize().safeDrawingPadding()) {
            PartialAccessBanner(
                onGrantMore = { permissionLauncher.launch(permissionsForCurrentVersion()) },
            )
            // The parent's safeDrawingPadding consumes the insets, so ReviewScreen adds none twice.
            ReviewScreen(modifier = Modifier.weight(1f))
        }
        PhotoPermissionState.GRANTED -> ReviewScreen(modifier = modifier)
    }
}

@Composable
private fun PartialAccessBanner(
    onGrantMore: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "Only selected photos are shown.",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onGrantMore) {
                Text(text = "Allow more")
            }
        }
    }
}

@Composable
private fun DeniedAccessScreen(
    onOpenAppSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Scaffold(modifier = modifier.fillMaxSize()) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text(
                    text = "Scrubadub needs access to your photos to clean them up.",
                )
                Text(
                    text = "Allow access to your media so you can review and delete photos safely.",
                )
                Button(onClick = onOpenAppSettings) {
                    Text(text = "Open app settings")
                }
            }
        }
    }
}
