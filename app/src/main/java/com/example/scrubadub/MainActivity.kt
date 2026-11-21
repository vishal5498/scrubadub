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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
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
import com.example.scrubadub.ui.theme.ScrubadubTheme

enum class PhotoPermissionState {
    GRANTED,
    PARTIALLY_GRANTED,
    DENIED,
}

private fun resolvePhotoPermissionState(context: Context): PhotoPermissionState {
    val fullAccessGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        ContextCompat.checkSelfPermission(context, android.Manifest.permission.READ_MEDIA_IMAGES) ==
            PackageManager.PERMISSION_GRANTED &&
            ContextCompat.checkSelfPermission(context, android.Manifest.permission.READ_MEDIA_VIDEO) ==
            PackageManager.PERMISSION_GRANTED
    } else {
        ContextCompat.checkSelfPermission(context, android.Manifest.permission.READ_EXTERNAL_STORAGE) ==
            PackageManager.PERMISSION_GRANTED
    }
    val userSelectedMediaGranted = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
        ContextCompat.checkSelfPermission(context, android.Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) ==
        PackageManager.PERMISSION_GRANTED
    return when {
        fullAccessGranted -> PhotoPermissionState.GRANTED
        userSelectedMediaGranted -> PhotoPermissionState.PARTIALLY_GRANTED
        else -> PhotoPermissionState.DENIED
    }
}

private fun permissionsForCurrentVersion(): Array<String> =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        arrayOf(
            android.Manifest.permission.READ_MEDIA_IMAGES,
            android.Manifest.permission.READ_MEDIA_VIDEO,
        )
    } else {
        arrayOf(android.Manifest.permission.READ_EXTERNAL_STORAGE)
    }

private fun openAppSettings(context: Context) {
    context.startActivity(
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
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
    ) { results ->
        permissionState = resolvePhotoPermissionState(context)
    }

    LaunchedEffect(Unit) {
        if (permissionState == PhotoPermissionState.DENIED) {
            permissionLauncher.launch(permissionsForCurrentVersion())
        }
    }

    when (permissionState) {
        PhotoPermissionState.GRANTED -> PhotoGridScreen(modifier = modifier)
        PhotoPermissionState.PARTIALLY_GRANTED -> PartialAccessScreen(
            onGrantMore = { permissionLauncher.launch(permissionsForCurrentVersion()) },
            modifier = modifier,
        )
        PhotoPermissionState.DENIED -> DeniedAccessScreen(
            onOpenAppSettings = { openAppSettings(context) },
            modifier = modifier,
        )
    }
}

@Composable
private fun PartialAccessScreen(
    onGrantMore: () -> Unit,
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
                    text = "You've granted access to a selection of photos. Grant full access to see all your photos.",
                )
                Button(onClick = onGrantMore) {
                    Text(text = "Grant more")
                }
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
