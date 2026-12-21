package com.example.scrubadub

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.scrubadub.ui.MutedText
import com.example.scrubadub.ui.RetroButton
import com.example.scrubadub.ui.RetroTextButton
import com.example.scrubadub.ui.retroFrame
import com.example.scrubadub.ui.theme.RetroTheme
import com.example.scrubadub.ui.theme.RetroType
import com.example.scrubadub.ui.theme.ScrubadubTheme
import com.example.scrubadub.ui.theme.ThemeChoice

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
            val viewModel: ReviewViewModel = viewModel()
            // null until the saved theme is read from Room (a few ms); render nothing until then
            // rather than flash the other theme.
            val savedTheme by viewModel.themeChoice.collectAsState()
            val themeChoice = savedTheme
            if (themeChoice != null) ScrubadubApp(themeChoice, viewModel)
        }
    }

    @Composable
    private fun ScrubadubApp(themeChoice: ThemeChoice, viewModel: ReviewViewModel) {
        // Status / navigation bar icons must contrast with the theme, not the system dark mode.
        LaunchedEffect(themeChoice) {
            val style = if (themeChoice.colors.isDark) {
                SystemBarStyle.dark(Color.TRANSPARENT)
            } else {
                SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
            }
            enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
        }

        ScrubadubTheme(themeChoice = themeChoice) {
            PhotoCleanerScreen(themeChoice = themeChoice, viewModel = viewModel, modifier = Modifier.fillMaxSize())
        }
    }
}

@Composable
fun PhotoCleanerScreen(
    themeChoice: ThemeChoice,
    viewModel: ReviewViewModel,
    modifier: Modifier = Modifier,
) {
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

    // Theme background behind the system bars; content stays inside the safe area.
    Box(modifier = modifier.background(RetroTheme.colors.background)) {
        Column(modifier = Modifier.fillMaxSize().safeDrawingPadding()) {
            when (permissionState) {
                PhotoPermissionState.DENIED -> DeniedAccessScreen(
                    onOpenAppSettings = { openAppSettings(context) },
                    modifier = Modifier.weight(1f),
                )
                PhotoPermissionState.PARTIALLY_GRANTED, PhotoPermissionState.GRANTED -> {
                    if (permissionState == PhotoPermissionState.PARTIALLY_GRANTED) {
                        PartialAccessBanner(onGrantMore = { permissionLauncher.launch(permissionsForCurrentVersion()) })
                    }
                    AppNavigation(
                        themeChoice = themeChoice,
                        viewModel = viewModel,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
        // Inspect mode sits over whichever screen opened it (R2.17).
        val inspecting by viewModel.inspecting.collectAsState()
        inspecting?.let { item ->
            InspectScreen(mediaItem = item, onClose = viewModel::closeInspect)
        }
    }
}

/** Screens of the app. Home is the root; everything else is opened from it (PRD 5.6). */
private enum class Screen {
    HOME,
    START_CLEANING,
    REVIEW,
    SUMMARY,
    WAITING_ROOM,
    DELETE,
    FAVORITES,
    KEPT,
}

/**
 * A small back stack of [Screen]s, saved across rotation and process death. System back pops it;
 * at Home, back leaves the app as usual.
 */
@Composable
private fun AppNavigation(
    themeChoice: ThemeChoice,
    viewModel: ReviewViewModel,
    modifier: Modifier = Modifier,
) {
    var backStack by rememberSaveable { mutableStateOf(listOf(Screen.HOME)) }
    val push: (Screen) -> Unit = { backStack = backStack + it }
    val pop: () -> Unit = { if (backStack.size > 1) backStack = backStack.dropLast(1) }
    /** Home, then [screen]: the summary's exits replace the finished session. */
    val fromHome: (Screen) -> Unit = { screen -> backStack = listOf(Screen.HOME, screen) }

    // Pick up trash / favorite changes made in other apps, and Android's 30-day trash expiry.
    LifecycleResumeEffect(viewModel) {
        viewModel.reconcile()
        onPauseOrDispose { }
    }

    BackHandler(enabled = backStack.size > 1, onBack = pop)

    when (backStack.last()) {
        Screen.HOME -> HomeScreen(
            themeChoice = themeChoice,
            onStartCleaning = { push(Screen.START_CLEANING) },
            onOpenFavorites = { push(Screen.FAVORITES) },
            onOpenKept = { push(Screen.KEPT) },
            onOpenDelete = { push(Screen.DELETE) },
            onOpenWaitingRoom = { push(Screen.WAITING_ROOM) },
            modifier = modifier,
            viewModel = viewModel,
        )
        Screen.START_CLEANING -> StartCleaningScreen(
            onBack = pop,
            onPick = { selection ->
                viewModel.setReviewSelection(selection)
                push(Screen.REVIEW)
            },
            modifier = modifier,
            viewModel = viewModel,
        )
        // Done replaces the review (and the picker) with its summary, so back from the summary goes home.
        Screen.REVIEW -> ReviewScreen(
            onDone = { backStack = listOf(Screen.HOME, Screen.SUMMARY) },
            modifier = modifier,
            viewModel = viewModel,
        )
        Screen.SUMMARY -> SummaryScreen(
            onGoToWaitingRoom = { fromHome(Screen.WAITING_ROOM) },
            onGoToDelete = { fromHome(Screen.DELETE) },
            onGoToHome = { backStack = listOf(Screen.HOME) },
            modifier = modifier,
            viewModel = viewModel,
        )
        Screen.WAITING_ROOM -> WaitingRoomScreen(onBack = pop, modifier = modifier, viewModel = viewModel)
        Screen.DELETE -> DeleteScreen(onBack = pop, modifier = modifier, viewModel = viewModel)
        Screen.FAVORITES -> FavoritesScreen(onBack = pop, modifier = modifier, viewModel = viewModel)
        Screen.KEPT -> KeptScreen(onBack = pop, modifier = modifier, viewModel = viewModel)
    }
}

@Composable
private fun PartialAccessBanner(
    onGrantMore: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 20.dp, top = 8.dp)
            .retroFrame(shadow = null)
            .padding(start = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        MutedText(text = "Only selected photos are shown.", modifier = Modifier.weight(1f))
        RetroTextButton(text = "Allow more", onClick = onGrantMore)
    }
}

@Composable
private fun DeniedAccessScreen(
    onOpenAppSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(text = "SCRUBADUB", style = RetroType.Heading)
            MutedText(
                text = "Scrubadub needs access to your photos to clean them up.",
                textAlign = TextAlign.Center,
            )
            MutedText(
                text = "Allow access to your media so you can review and delete photos safely.",
                textAlign = TextAlign.Center,
            )
            RetroButton(text = "Open app settings", onClick = onOpenAppSettings, modifier = Modifier.fillMaxWidth())
        }
    }
}
