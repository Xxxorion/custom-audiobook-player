package com.example.audiobook

import android.Manifest
import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.media.audiofx.AudioEffect
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.util.Log
import android.view.KeyEvent
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Label
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.round

private const val TAG = "Fablewood"

data class ExtractedCoverPalette(
    val dominantHue: Float,
    val dominantSat: Float,
    val accentHue: Float,
    val accentSat: Float
)

fun extractCoverPaletteFromBitmap(bitmap: Bitmap?): ExtractedCoverPalette? {
    if (bitmap == null || bitmap.width <= 0 || bitmap.height <= 0) return null
    return try {
        val scaled = Bitmap.createScaledBitmap(bitmap, 24, 24, true)
        val pixels = IntArray(24 * 24)
        scaled.getPixels(pixels, 0, 24, 0, 0, 24, 24)

        val bucketCount = 36
        val bucketWeights = FloatArray(bucketCount)
        val bucketHueSum = FloatArray(bucketCount)
        val bucketSatSum = FloatArray(bucketCount)
        val bucketVibrancy = FloatArray(bucketCount)

        val hsv = FloatArray(3)
        for (px in pixels) {
            val alpha = (px ushr 24) and 0xFF
            if (alpha < 128) continue
            AndroidColor.colorToHSV(px, hsv)
            val h = hsv[0]
            val s = hsv[1]
            val v = hsv[2]

            if (v < 0.14f || (v > 0.94f && s < 0.18f) || s < 0.14f) continue

            val bucket = ((h / 10f).toInt()).coerceIn(0, bucketCount - 1)
            val weight = s * v
            bucketWeights[bucket] += weight
            bucketHueSum[bucket] += h * weight
            bucketSatSum[bucket] += s * weight
            bucketVibrancy[bucket] += (s * s * v)
        }

        var domBucket = -1
        var maxWeight = 0f
        for (i in 0 until bucketCount) {
            if (bucketWeights[i] > maxWeight) {
                maxWeight = bucketWeights[i]
                domBucket = i
            }
        }

        if (domBucket == -1 || maxWeight <= 0f) return null

        val domHue = (bucketHueSum[domBucket] / maxWeight).coerceIn(0f, 360f)
        val domSat = (bucketSatSum[domBucket] / maxWeight).coerceIn(0.2f, 1f)

        var accentBucket = domBucket
        var maxVib = 0f
        for (i in 0 until bucketCount) {
            if (bucketWeights[i] <= 0f) continue
            val avgH = bucketHueSum[i] / bucketWeights[i]
            val hueDiff = kotlin.math.abs(avgH - domHue).let { if (it > 180f) 360f - it else it }
            val distinctBonus = if (hueDiff > 25f) 1.35f else 1.0f
            val score = bucketVibrancy[i] * distinctBonus
            if (score > maxVib) {
                maxVib = score
                accentBucket = i
            }
        }

        val accWeight = bucketWeights[accentBucket].coerceAtLeast(0.001f)
        val accHue = (bucketHueSum[accentBucket] / accWeight).coerceIn(0f, 360f)
        val accSat = (bucketSatSum[accentBucket] / accWeight).coerceIn(0.35f, 1f)

        ExtractedCoverPalette(
            dominantHue = domHue,
            dominantSat = domSat,
            accentHue = accHue,
            accentSat = accSat
        )
    } catch (t: Throwable) {
        Log.w(TAG, "Failed extracting palette from cover art", t)
        null
    }
}

private fun hsvColor(hue: Float, sat: Float, value: Float): Color {
    val cleanHue = ((hue % 360f) + 360f) % 360f
    val argb = AndroidColor.HSVToColor(
        floatArrayOf(
            cleanHue,
            sat.coerceIn(0f, 1f),
            value.coerceIn(0f, 1f)
        )
    )
    return Color(argb)
}

fun buildDynamicColorScheme(palette: ExtractedCoverPalette?, isDarkTheme: Boolean): ColorScheme {
    val defaultDark = darkColorScheme(
        background = Color(0xFF0C1A14),
        surface = Color(0xFF142B20),
        surfaceVariant = Color(0xFF1E3F30),
        onSurfaceVariant = Color(0xFFB5C7BD),
        primary = Color(0xFFD4AF37),
        onPrimary = Color.Black,
        secondary = Color(0xFF2D5A27),
        tertiary = Color(0xFF8B5A2B)
    )
    val defaultLight = lightColorScheme(
        background = Color(0xFFF0F4F1),
        surface = Color(0xFFFFFFFF),
        surfaceVariant = Color(0xFFDCE6E0),
        onSurfaceVariant = Color(0xFF44564C),
        primary = Color(0xFFB58500),
        onPrimary = Color.White,
        secondary = Color(0xFF3E7A45),
        tertiary = Color(0xFF8B5A2B)
    )

    if (palette == null) {
        return if (isDarkTheme) defaultDark else defaultLight
    }

    return if (isDarkTheme) {
        val bg = hsvColor(palette.dominantHue, (palette.dominantSat * 0.58f).coerceIn(0.22f, 0.52f), 0.12f)
        val surf = hsvColor(palette.dominantHue, (palette.dominantSat * 0.52f).coerceIn(0.22f, 0.48f), 0.19f)
        val surfVar = hsvColor(palette.dominantHue, (palette.dominantSat * 0.48f).coerceIn(0.24f, 0.50f), 0.28f)
        val onSurfVar = hsvColor(palette.dominantHue, 0.14f, 0.82f)
        val prim = hsvColor(palette.accentHue, palette.accentSat.coerceIn(0.50f, 0.82f), 0.92f)
        val sec = hsvColor(palette.dominantHue, 0.45f, 0.42f)
        val tert = hsvColor(palette.accentHue, 0.65f, 0.72f)

        defaultDark.copy(
            background = bg,
            surface = surf,
            surfaceVariant = surfVar,
            onSurfaceVariant = onSurfVar,
            primary = prim,
            onPrimary = Color.Black,
            secondary = sec,
            tertiary = tert
        )
    } else {
        val bg = hsvColor(palette.dominantHue, 0.09f, 0.96f)
        val surf = Color(0xFFFFFFFF)
        val surfVar = hsvColor(palette.dominantHue, 0.18f, 0.90f)
        val onSurfVar = hsvColor(palette.dominantHue, 0.30f, 0.32f)
        val prim = hsvColor(palette.accentHue, palette.accentSat.coerceIn(0.65f, 0.90f), 0.62f)
        val sec = hsvColor(palette.dominantHue, 0.50f, 0.48f)
        val tert = hsvColor(palette.accentHue, 0.60f, 0.55f)

        defaultLight.copy(
            background = bg,
            surface = surf,
            surfaceVariant = surfVar,
            onSurfaceVariant = onSurfVar,
            primary = prim,
            onPrimary = Color.White,
            secondary = sec,
            tertiary = tert
        )
    }
}

@Composable
fun rememberAnimatedColorScheme(target: ColorScheme): ColorScheme {
    val spec = tween<Color>(durationMillis = 550)
    val background by animateColorAsState(target.background, spec, label = "bg")
    val surface by animateColorAsState(target.surface, spec, label = "surf")
    val surfaceVariant by animateColorAsState(target.surfaceVariant, spec, label = "surfVar")
    val onSurfaceVariant by animateColorAsState(target.onSurfaceVariant, spec, label = "onSurfVar")
    val primary by animateColorAsState(target.primary, spec, label = "prim")
    val secondary by animateColorAsState(target.secondary, spec, label = "sec")
    val tertiary by animateColorAsState(target.tertiary, spec, label = "tert")

    return target.copy(
        background = background,
        surface = surface,
        surfaceVariant = surfaceVariant,
        onSurfaceVariant = onSurfaceVariant,
        primary = primary,
        secondary = secondary,
        tertiary = tertiary
    )
}

class LibraryViewModelFactory(private val repository: AudiobookRepository) : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(LibraryViewModel::class.java)) {
            @Suppress("UNCHECKED_CAST")
            return LibraryViewModel(repository) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class")
    }
}

class PlayerBinder(
    val player: Player,
    private val viewModel: LibraryViewModel,
    private val appContext: Context
) {
    fun sendCustomCommand(action: String, enabled: Boolean) {
        (player as? MediaController)?.sendCustomCommand(
            SessionCommand(action, Bundle.EMPTY),
            Bundle().apply { putBoolean(AudiobookPlaybackService.KEY_ENABLED, enabled) }
        )
    }

    fun sendCustomBundleCommand(action: String, extras: Bundle) {
        (player as? MediaController)?.sendCustomCommand(
            SessionCommand(action, Bundle.EMPTY),
            extras
        )
    }

    fun playBook(book: Audiobook, trackIndex: Int, positionMs: Long, autoPlay: Boolean) {
        viewModel.repository.touchBookLastPlayed(book.id)
        player.playWhenReady = autoPlay
        player.stop()
        player.clearMediaItems()
        val artBytes = viewModel.repository.bitmapToJpegBytes(viewModel.currentCoverArt)
        val mediaItems = buildBookMediaItems(book, artBytes)
        player.setMediaItems(mediaItems)
        val validIndex = if (trackIndex in mediaItems.indices) trackIndex else 0
        viewModel.currentTrackIndex = validIndex
        viewModel.currentPosition = positionMs.coerceAtLeast(0L)
        player.seekTo(validIndex, positionMs.coerceAtLeast(0L))
        player.prepare()
    }

    fun updatePlayingArtwork(book: Audiobook, artworkBytes: ByteArray?) {
        if (artworkBytes == null || artworkBytes.isEmpty() || player.mediaItemCount != book.tracks.size) return
        try {
            for (i in book.tracks.indices) {
                val track = book.tracks[i]
                val existing = player.getMediaItemAt(i)
                if (existing.mediaMetadata.artworkData != null) continue
                val updatedMeta = existing.mediaMetadata.buildUpon()
                    .setTitle(book.title)
                    .setArtist(book.author)
                    .setAlbumTitle(book.series)
                    .setDisplayTitle(track.name)
                    .setExtras(Bundle().apply { putString("book_id", book.id) })
                    .setArtworkData(artworkBytes, MediaMetadata.PICTURE_TYPE_FRONT_COVER)
                    .build()
                val updatedItem = MediaItem.Builder()
                    .setUri(track.uri)
                    .setMediaId(track.uri.toString())
                    .setMediaMetadata(updatedMeta)
                    .build()
                player.replaceMediaItem(i, updatedItem)
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Failed updating MediaSession artwork", t)
        }
    }

    fun seekLive(positionMs: Long) {
        val safePos = positionMs.coerceAtLeast(0L)
        player.seekTo(safePos)
        viewModel.currentPosition = safePos
    }

    fun seekAndPersist(trackIndex: Int = player.currentMediaItemIndex, positionMs: Long) {
        val safePos = positionMs.coerceAtLeast(0L)
        val safeTrack = trackIndex.coerceAtLeast(0)
        player.seekTo(safeTrack, safePos)
        viewModel.currentTrackIndex = safeTrack
        viewModel.currentPosition = safePos
        viewModel.saveProgressNow(viewModel.currentBookId, safeTrack, safePos)
    }
}

class MainActivity : ComponentActivity() {
    private lateinit var repository: AudiobookRepository
    private lateinit var libraryViewModel: LibraryViewModel
    private var activeMediaController: Player? = null

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val keyCode = event.keyCode
        if (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN || keyCode == KeyEvent.KEYCODE_VOLUME_UP) {
            if (::libraryViewModel.isInitialized) {
                val audiobookPlaying = libraryViewModel.isPlaying || (activeMediaController?.isPlaying == true)
                val shouldIntercept = shouldInterceptVolumeKeyForEbook(
                    settingEnabled = libraryViewModel.volumeKeyPageTurnEnabled,
                    isEbookReaderActive = libraryViewModel.isEbookReaderActive,
                    isAudiobookPlaying = audiobookPlaying,
                    isEbookTtsPlaying = libraryViewModel.isEbookTtsPlaying,
                    isModalBlocking = libraryViewModel.isModalBlockingEbookReader
                )
                if (shouldIntercept) {
                    if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                        val direction = if (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) 1 else -1
                        libraryViewModel.emitVolumeKeyPageTurn(direction)
                    }
                    // Consume ACTION_DOWN (including repeats) and ACTION_UP so Android never adjusts volume or shows the volume bar.
                    return true
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        repository = AudiobookRepository(applicationContext)
        libraryViewModel = ViewModelProvider(this, LibraryViewModelFactory(repository))[LibraryViewModel::class.java]

        setContent {
            val context = LocalContext.current
            var controller by remember { mutableStateOf<Player?>(null) }

            DisposableEffect(context) {
                val appCtx = context.applicationContext
                val sessionToken = SessionToken(appCtx, ComponentName(appCtx, AudiobookPlaybackService::class.java))
                val controllerFuture = MediaController.Builder(appCtx, sessionToken).buildAsync()
                controllerFuture.addListener({
                    try {
                        val connected = controllerFuture.get()
                        controller = connected
                        activeMediaController = connected
                    } catch (t: Throwable) {
                        Log.e(TAG, "Failed connecting MediaController", t)
                    }
                }, ContextCompat.getMainExecutor(appCtx))
                onDispose {
                    activeMediaController = null
                    MediaController.releaseFuture(controllerFuture)
                }
            }

            var isDarkTheme by remember {
                mutableStateOf(repository.getPreferences().getBoolean("is_dark_theme", true))
            }
            var dynamicThemeEnabled by remember {
                mutableStateOf(repository.getPreferences().getBoolean("dynamic_cover_theme", true))
            }
            var extractedPalette by remember { mutableStateOf<ExtractedCoverPalette?>(null) }

            val activeThemeBitmap = if (libraryViewModel.shelfMode == "EBOOK" && libraryViewModel.currentEbookCoverArt != null) {
                libraryViewModel.currentEbookCoverArt
            } else {
                libraryViewModel.currentCoverArt
            }

            LaunchedEffect(activeThemeBitmap, dynamicThemeEnabled) {
                if (!dynamicThemeEnabled || activeThemeBitmap == null) {
                    extractedPalette = null
                } else {
                    extractedPalette = withContext(Dispatchers.Default) {
                        extractCoverPaletteFromBitmap(activeThemeBitmap)
                    }
                }
            }

            val targetColorScheme = remember(extractedPalette, isDarkTheme, dynamicThemeEnabled) {
                buildDynamicColorScheme(
                    palette = if (dynamicThemeEnabled) extractedPalette else null,
                    isDarkTheme = isDarkTheme
                )
            }
            val animatedColorScheme = rememberAnimatedColorScheme(targetColorScheme)

            MaterialTheme(colorScheme = animatedColorScheme) {
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    if (controller != null) {
                        val binder = remember(controller) {
                            PlayerBinder(controller!!, libraryViewModel, context.applicationContext)
                        }
                        FablewoodAudiobookApp(
                            binder = binder,
                            viewModel = libraryViewModel,
                            isDarkTheme = isDarkTheme,
                            dynamicThemeEnabled = dynamicThemeEnabled,
                            onToggleTheme = {
                                isDarkTheme = !isDarkTheme
                                repository.getPreferences().edit().putBoolean("is_dark_theme", isDarkTheme).apply()
                            },
                            onToggleDynamicTheme = { enabled ->
                                dynamicThemeEnabled = enabled
                                repository.getPreferences().edit().putBoolean("dynamic_cover_theme", enabled).apply()
                            }
                        )
                    } else {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }
        }
    }
}

private fun requiredAudioPermission(): String {
    return if (Build.VERSION.SDK_INT >= 33) {
        Manifest.permission.READ_MEDIA_AUDIO
    } else {
        Manifest.permission.READ_EXTERNAL_STORAGE
    }
}

private fun hasAudioReadPermission(context: Context): Boolean {
    return ContextCompat.checkSelfPermission(context, requiredAudioPermission()) == PackageManager.PERMISSION_GRANTED
}

private fun hasAllFilesAccess(): Boolean {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        Environment.isExternalStorageManager()
    } else {
        true
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FablewoodAudiobookApp(
    binder: PlayerBinder,
    viewModel: LibraryViewModel,
    isDarkTheme: Boolean,
    dynamicThemeEnabled: Boolean,
    onToggleTheme: () -> Unit,
    onToggleDynamicTheme: (Boolean) -> Unit
) {
    val player = binder.player
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val serviceAudioSessionId by AudiobookPlaybackService.audioSessionIdFlow.collectAsState()

    var targetCoverItemId by remember { mutableStateOf("") }
    var targetCoverBookTitle by remember { mutableStateOf("") }
    var targetCoverBookAuthor by remember { mutableStateOf("") }
    var targetCoverDetectedSeries by remember { mutableStateOf("") }
    var showCoverOptionsDialog by remember { mutableStateOf(false) }
    var showEditSeriesTagsDialog by remember { mutableStateOf(false) }
    var liveCoverSearchQuery by remember { mutableStateOf("") }
    var showAllFilesPermissionPrompt by remember { mutableStateOf(false) }

    var showDiscoveryDialog by remember { mutableStateOf(false) }
    var discoverySearchInput by remember { mutableStateOf("") }
    var selectedDiscoveryBookForDetail by remember { mutableStateOf<DiscoveryBook?>(null) }
    var showStoreLinksDialog by remember { mutableStateOf(false) }
    var storeLinksBookTitle by remember { mutableStateOf("") }
    var storeLinksBookAuthor by remember { mutableStateOf("") }

    var showViewDialog by remember { mutableStateOf(false) }
    var showSortDialog by remember { mutableStateOf(false) }
    var showSettingsDialog by remember { mutableStateOf(false) }
    var showAudioFXDialog by remember { mutableStateOf(false) }
    var showChaptersDialog by remember { mutableStateOf(false) }
    var showBookmarksDialog by remember { mutableStateOf(false) }
    var showSpeedDialog by remember { mutableStateOf(false) }
    var newBookmarkNoteText by remember { mutableStateOf("") }
    var showAddBookmarkPrompt by remember { mutableStateOf(false) }
    var showSleepMenu by remember { mutableStateOf(false) }
    var showAnalyticsDialog by remember { mutableStateOf(false) }
    var activeRecapSheetContext by remember { mutableStateOf<RecapSheetContext?>(null) }

    var hasRequestedNotificationPermission by remember {
        mutableStateOf(viewModel.repository.getPreferences().getBoolean("notif_perm_requested", false))
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        Log.i(TAG, "POST_NOTIFICATIONS permission result: $granted")
    }

    val exportBackupLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip")
    ) { destUri ->
        if (destUri != null) {
            coroutineScope.launch {
                val ok = viewModel.repository.exportLibraryBackupToUri(destUri)
                if (ok) {
                    Toast.makeText(context, "Library backup saved!", Toast.LENGTH_SHORT).show()
                    try {
                        val shareIntent = Intent(Intent.ACTION_SEND).apply {
                            type = "application/zip"
                            putExtra(Intent.EXTRA_STREAM, destUri)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        context.startActivity(Intent.createChooser(shareIntent, "Share Library Backup"))
                    } catch (_: Throwable) {}
                } else {
                    Toast.makeText(context, "Could not export backup zip.", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    val importBackupLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { srcUri ->
        if (srcUri != null) {
            coroutineScope.launch {
                val ok = viewModel.repository.importLibraryBackupFromUri(srcUri)
                if (ok) {
                    viewModel.books = viewModel.repository.loadBooksCache()
                    viewModel.ebooks = viewModel.repository.loadEbooksCache()
                    viewModel.completedBooksCount = viewModel.repository.loadCompletedBookIds().size
                    viewModel.totalListenMs = viewModel.repository.getPreferences().getLong("total_listen_ms", 0L)
                    viewModel.reloadCustomMeta()
                    viewModel.coverRevision++
                    viewModel.progressRevision++
                    Toast.makeText(context, "Library backup restored!", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(context, "Backup import failed; current library kept.", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    fun openExternalUrl(url: String) {
        try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
            context.startActivity(intent)
        } catch (t: Throwable) {
            Toast.makeText(context, "Could not open browser link", Toast.LENGTH_SHORT).show()
        }
    }

    fun openSystemEqualizer() {
        val sessionId = serviceAudioSessionId
        if (sessionId == C.AUDIO_SESSION_ID_UNSET || sessionId <= 0) {
            Toast.makeText(context, "Start playing an audiobook to open the equalizer.", Toast.LENGTH_SHORT).show()
            return
        }
        try {
            val intent = Intent(AudioEffect.ACTION_DISPLAY_AUDIO_EFFECT_CONTROL_PANEL).apply {
                putExtra(AudioEffect.EXTRA_AUDIO_SESSION, sessionId)
                putExtra(AudioEffect.EXTRA_PACKAGE_NAME, context.packageName)
                putExtra(AudioEffect.EXTRA_CONTENT_TYPE, AudioEffect.CONTENT_TYPE_MUSIC)
            }
            if (intent.resolveActivity(context.packageManager) != null) {
                context.startActivity(intent)
            } else {
                Toast.makeText(context, "No built-in equalizer found on this device.", Toast.LENGTH_SHORT).show()
            }
        } catch (_: Throwable) {
            Toast.makeText(context, "No built-in equalizer found on this device.", Toast.LENGTH_SHORT).show()
        }
    }

    fun openDiscoveryWithQuery(initialQuery: String = "") {
        val clean = initialQuery.trim()
        val defaultFormat = if (viewModel.shelfMode == "EBOOK") "EBOOK" else "AUDIOBOOK"
        discoverySearchInput = clean
        showDiscoveryDialog = true
        viewModel.searchDiscoveryCatalog(clean, defaultFormat)
    }

    fun openStoreSelectorForBook(title: String, author: String) {
        storeLinksBookTitle = title
        storeLinksBookAuthor = author
        showStoreLinksDialog = true
    }

    fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= 33 && !hasRequestedNotificationPermission) {
            hasRequestedNotificationPermission = true
            viewModel.repository.getPreferences().edit().putBoolean("notif_perm_requested", true).apply()
            val status = ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
            if (status != PackageManager.PERMISSION_GRANTED) {
                try {
                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                } catch (t: Throwable) {
                    Log.w(TAG, "Could not launch notification permission request", t)
                }
            }
        }
    }

    fun runEbookAutoScan(showToast: Boolean) {
        coroutineScope.launch {
            try {
                val scannedEbooks = viewModel.repository.scanDeviceForEbooks()
                viewModel.ebooks = scannedEbooks
                if (scannedEbooks.isNotEmpty()) {
                    val lastEbId = viewModel.repository.getLastEbookId()
                    if (viewModel.currentEbookId.isEmpty() || scannedEbooks.none { it.id == viewModel.currentEbookId }) {
                        val firstEb = scannedEbooks.find { it.id == lastEbId } ?: scannedEbooks.first()
                        viewModel.selectEbook(firstEb, openFullScreen = false)
                    } else {
                        val currEb = scannedEbooks.find { it.id == viewModel.currentEbookId }
                        if (currEb != null && viewModel.currentEbookChapters.size <= 1) {
                            viewModel.selectEbook(currEb, openFullScreen = false)
                        }
                    }
                }
                if (showToast) {
                    Toast.makeText(context, "Found ${scannedEbooks.size} eBook(s)", Toast.LENGTH_SHORT).show()
                }
            } catch (t: Throwable) {
                Log.e(TAG, "eBook auto scan failed", t)
            }
        }
    }

    val manageStorageLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        runEbookAutoScan(showToast = true)
    }

    fun launchAllFilesAccessSettings() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                val intent = Intent(
                    Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                    Uri.parse("package:${context.packageName}")
                )
                manageStorageLauncher.launch(intent)
            } catch (_: Throwable) {
                try {
                    manageStorageLauncher.launch(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
                } catch (_: Throwable) {}
            }
        }
    }

    fun runAutoDeviceScan(explicitUserAction: Boolean) {
        coroutineScope.launch {
            try {
                viewModel.repository.saveScanMode("AUTO")
                viewModel.selectedFolderUri = "AUTO_SCAN"
                val scannedBooks = viewModel.repository.scanDeviceForAudiobooks()
                if (scannedBooks.isNotEmpty()) {
                    viewModel.books = scannedBooks
                    viewModel.repository.saveBooksCache(scannedBooks)
                    val lastBookId = viewModel.repository.getLastBookId()
                    if (viewModel.currentBookId.isEmpty() || scannedBooks.none { it.id == viewModel.currentBookId }) {
                        val firstBook = scannedBooks.find { it.id == lastBookId } ?: scannedBooks.first()
                        viewModel.selectBookMetadata(firstBook, isDifferentBook = true)
                        val savedTrackIdx = viewModel.repository.getBookTrackIndex(firstBook.id)
                        val savedPos = viewModel.repository.getBookPosition(firstBook.id)
                        binder.playBook(firstBook, savedTrackIdx, savedPos, false)
                    }
                    FablewoodWidgetProvider.updateAllWidgets(context)
                }

                val scannedEbooks = viewModel.repository.scanDeviceForEbooks()
                viewModel.ebooks = scannedEbooks
                if (scannedEbooks.isNotEmpty()) {
                    val lastEbId = viewModel.repository.getLastEbookId()
                    if (viewModel.currentEbookId.isEmpty() || scannedEbooks.none { it.id == viewModel.currentEbookId }) {
                        val firstEb = scannedEbooks.find { it.id == lastEbId } ?: scannedEbooks.first()
                        viewModel.selectEbook(firstEb, openFullScreen = false)
                    }
                }

                if (explicitUserAction) {
                    Toast.makeText(
                        context,
                        "Found ${scannedBooks.size} audiobook(s) & ${scannedEbooks.size} eBook(s)",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            } catch (t: Throwable) {
                Log.e(TAG, "Auto device scan failed", t)
                if (explicitUserAction) {
                    Toast.makeText(context, context.getString(R.string.folder_scan_failed), Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    val audioPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            runAutoDeviceScan(explicitUserAction = true)
        } else {
            Toast.makeText(context, context.getString(R.string.audio_permission_denied), Toast.LENGTH_LONG).show()
        }
    }

    fun triggerAutoScanWithPermission() {
        if (hasAudioReadPermission(context)) {
            runAutoDeviceScan(explicitUserAction = true)
        } else {
            try {
                audioPermissionLauncher.launch(requiredAudioPermission())
            } catch (t: Throwable) {
                Log.w(TAG, "Could not launch audio permission request", t)
            }
        }
    }

    val epubFilePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            uris.forEach { uri ->
                try {
                    context.contentResolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                } catch (_: Throwable) {}
            }
            coroutineScope.launch {
                val updatedEbooks = viewModel.repository.importEpubUris(uris)
                viewModel.ebooks = updatedEbooks
                val newlyImported = updatedEbooks.find { it.uri == uris.first() } ?: updatedEbooks.firstOrNull()
                if (newlyImported != null) {
                    viewModel.updateShelfMode("EBOOK")
                    viewModel.selectEbook(newlyImported, openFullScreen = true)
                }
                Toast.makeText(context, "Imported ${uris.size} eBook(s)", Toast.LENGTH_SHORT).show()
            }
        }
    }

    val activeBook = remember(viewModel.books, viewModel.currentBookId) {
        viewModel.books.find { it.id == viewModel.currentBookId }
    }

    val activeEbook = remember(viewModel.ebooks, viewModel.currentEbookId) {
        viewModel.ebooks.find { it.id == viewModel.currentEbookId } ?: viewModel.ebooks.firstOrNull()
    }

    val nextInSeriesBook = remember(activeBook, viewModel.books, viewModel.customMetaRevision) {
        activeBook?.let { viewModel.findNextInSeries(it) }
    }

    val customCoverLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        uri?.let { selectedUri ->
            if (targetCoverItemId.isNotEmpty()) {
                viewModel.setCustomCover(targetCoverItemId, selectedUri) { success ->
                    if (success) {
                        Toast.makeText(context, "Custom cover saved!", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }

    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        uri?.let {
            val takeFlags = Intent.FLAG_GRANT_READ_URI_PERMISSION
            try {
                context.contentResolver.takePersistableUriPermission(it, takeFlags)
            } catch (t: Throwable) {
                Log.w(TAG, "Failed taking persistable read URI permission", t)
            }
            val uriStr = it.toString()
            viewModel.repository.saveSelectedFolderUri(uriStr)
            viewModel.repository.saveScanMode("FOLDER")
            viewModel.selectedFolderUri = uriStr

            coroutineScope.launch {
                try {
                    val scannedBooks = viewModel.repository.scanFolderForAudiobooks(it)
                    viewModel.books = scannedBooks
                    viewModel.repository.saveBooksCache(scannedBooks)

                    if (scannedBooks.isNotEmpty()) {
                        val selectedBook = scannedBooks[0]
                        viewModel.selectBookMetadata(selectedBook, isDifferentBook = true)
                        val savedTrackIdx = viewModel.repository.getBookTrackIndex(selectedBook.id)
                        val savedPos = viewModel.repository.getBookPosition(selectedBook.id)
                        binder.playBook(selectedBook, savedTrackIdx, savedPos, false)
                        FablewoodWidgetProvider.updateAllWidgets(context)
                    }

                    val folderEbooks = viewModel.repository.scanFolderForEbooks(it)
                    if (folderEbooks.isNotEmpty()) {
                        viewModel.ebooks = folderEbooks
                        viewModel.repository.saveEbooksCache(folderEbooks)
                    }
                } catch (t: Throwable) {
                    Log.e(TAG, "Explicit folder scan threw an error", t)
                    Toast.makeText(context, context.getString(R.string.folder_scan_failed), Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    BackHandler(enabled = viewModel.isCarModeActive || viewModel.isPlayerFullScreen || viewModel.isEbookReaderFullScreen) {
        when {
            viewModel.isCarModeActive -> viewModel.isCarModeActive = false
            viewModel.isEbookReaderFullScreen -> viewModel.isEbookReaderFullScreen = false
            else -> viewModel.isPlayerFullScreen = false
        }
    }

    LaunchedEffect(viewModel.playbackSpeed, viewModel.playbackPitch) {
        player.playbackParameters = PlaybackParameters(viewModel.playbackSpeed, viewModel.playbackPitch)
    }

    LaunchedEffect(viewModel.silenceTrimEnabled) {
        binder.sendCustomCommand(AudiobookPlaybackService.ACTION_SET_SILENCE_TRIM, viewModel.silenceTrimEnabled)
    }

    LaunchedEffect(viewModel.volumeBoostEnabled) {
        binder.sendCustomCommand(AudiobookPlaybackService.ACTION_SET_VOLUME_BOOST, viewModel.volumeBoostEnabled)
    }

    LaunchedEffect(viewModel.skipIntervalSeconds) {
        binder.sendCustomBundleCommand(
            AudiobookPlaybackService.ACTION_SET_SKIP_INTERVAL,
            Bundle().apply { putInt(AudiobookPlaybackService.KEY_SKIP_SECONDS, viewModel.skipIntervalSeconds) }
        )
    }

    LaunchedEffect(viewModel.currentCoverArt, activeBook?.id) {
        val book = activeBook ?: return@LaunchedEffect
        val bmp = viewModel.currentCoverArt ?: return@LaunchedEffect
        val jpegBytes = viewModel.repository.bitmapToJpegBytes(bmp)
        binder.updatePlayingArtwork(book, jpegBytes)
        FablewoodWidgetProvider.updateAllWidgets(
            context = context,
            isPlayingOverride = viewModel.isPlaying,
            titleOverride = book.title,
            authorOverride = book.author
        )
    }

    LaunchedEffect(Unit) {
        val lastBookId = viewModel.repository.getLastBookId()
        val initialBook = viewModel.books.find { b -> b.id == lastBookId } ?: viewModel.books.firstOrNull()

        if (initialBook != null && viewModel.currentBookId.isEmpty()) {
            viewModel.selectBookMetadata(initialBook, isDifferentBook = true)
            if (player.mediaItemCount > 0) {
                viewModel.isPlaying = player.isPlaying
                viewModel.currentTrackIndex = player.currentMediaItemIndex
                viewModel.currentPosition = player.currentPosition.coerceAtLeast(0L)
                viewModel.duration = player.duration.coerceAtLeast(0L)
            } else {
                val savedTrackIdx = viewModel.repository.getBookTrackIndex(initialBook.id)
                val savedPos = viewModel.repository.getBookPosition(initialBook.id)
                val lastPauseTime = viewModel.repository.getPreferences().getLong("last_pause_time", 0L)
                val rewindPos = calculateSmartRewindPos(savedPos, lastPauseTime)
                binder.playBook(initialBook, savedTrackIdx, rewindPos, false)
            }
        }

        val lastEbookId = viewModel.repository.getLastEbookId()
        val initialEbook = viewModel.ebooks.find { it.id == lastEbookId } ?: viewModel.ebooks.firstOrNull()
        if (initialEbook != null && viewModel.currentEbookChapters.isEmpty()) {
            viewModel.selectEbook(initialEbook, openFullScreen = false)
        }

        val scanMode = viewModel.repository.getScanMode()
        val savedUriStr = viewModel.repository.getSelectedFolderUri()

        if (scanMode == "FOLDER" && !savedUriStr.isNullOrEmpty()) {
            viewModel.selectedFolderUri = savedUriStr
            try {
                val folderUri = Uri.parse(savedUriStr)
                val scannedBooks = viewModel.repository.scanFolderForAudiobooks(folderUri)
                if (scannedBooks.isNotEmpty()) {
                    viewModel.books = scannedBooks
                    viewModel.repository.saveBooksCache(scannedBooks)
                    if (viewModel.currentBookId.isEmpty()) {
                        val firstBook = scannedBooks.find { b -> b.id == lastBookId } ?: scannedBooks.first()
                        viewModel.selectBookMetadata(firstBook, isDifferentBook = true)
                        val savedTrackIdx = viewModel.repository.getBookTrackIndex(firstBook.id)
                        val savedPos = viewModel.repository.getBookPosition(firstBook.id)
                        binder.playBook(firstBook, savedTrackIdx, savedPos, false)
                    }
                }
                val folderEbooks = viewModel.repository.scanFolderForEbooks(folderUri)
                if (folderEbooks.isNotEmpty()) {
                    viewModel.ebooks = folderEbooks
                    viewModel.repository.saveEbooksCache(folderEbooks)
                }
            } catch (t: Throwable) {
                Log.w(TAG, "Launch folder refresh failed; preserving cached library", t)
            }
        } else {
            if (hasAudioReadPermission(context)) {
                runAutoDeviceScan(explicitUserAction = false)
            } else if (viewModel.books.isEmpty()) {
                triggerAutoScanWithPermission()
            }
        }
    }

    // Activity mirrors player position + enforces session-only A-B Repeat loop
    LaunchedEffect(viewModel.isPlaying, viewModel.repeatABEnabled, viewModel.repeatPointAMs, viewModel.repeatPointBMs) {
        while (viewModel.isPlaying) {
            val trackIdx = player.currentMediaItemIndex.coerceAtLeast(0)
            val pos = player.currentPosition.coerceAtLeast(0L)
            viewModel.currentTrackIndex = trackIdx
            viewModel.currentPosition = pos
            if (player.duration > 0L) {
                viewModel.duration = player.duration.coerceAtLeast(0L)
            }

            val aMs = viewModel.repeatPointAMs
            val bMs = viewModel.repeatPointBMs
            if (viewModel.repeatABEnabled && aMs != null && bMs != null && trackIdx == viewModel.repeatPointATrackIndex) {
                if (pos >= bMs) {
                    player.seekTo(trackIdx, aMs)
                    viewModel.currentPosition = aMs
                }
            }

            val latestCompletedCount = viewModel.repository.loadCompletedBookIds().size
            if (latestCompletedCount != viewModel.completedBooksCount) {
                viewModel.completedBooksCount = latestCompletedCount
                viewModel.progressRevision++
            }
            delay(250L)
        }
    }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                viewModel.isPlaying = playing
                if (!playing && player.mediaItemCount > 0) {
                    viewModel.currentTrackIndex = player.currentMediaItemIndex
                    viewModel.currentPosition = player.currentPosition.coerceAtLeast(0L)
                    viewModel.progressRevision++
                }
            }

            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_READY) {
                    viewModel.duration = player.duration.coerceAtLeast(0L)
                }
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                viewModel.currentTrackIndex = player.currentMediaItemIndex
                viewModel.currentPosition = player.currentPosition.coerceAtLeast(0L)
                if (player.duration > 0L) {
                    viewModel.duration = player.duration.coerceAtLeast(0L)
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                Log.e(TAG, "ExoPlayer error", error)
                Toast.makeText(context, "Playback error: ${error.localizedMessage}", Toast.LENGTH_LONG).show()
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }

    val currentChapter = getCurrentChapter(viewModel.chaptersList, viewModel.currentPosition, viewModel.currentTrackIndex)
    val currentChapterIndex = getCurrentChapterIndex(viewModel.chaptersList, viewModel.currentPosition, viewModel.currentTrackIndex)

    val isMultiFileActive = activeBook != null && activeBook.tracks.size > 1
    val totalBookDurationMs = if (isMultiFileActive && viewModel.currentBookTrackDurations.isNotEmpty()) {
        val sum = bookDurationMs(viewModel.currentBookTrackDurations)
        if (sum > 0L) sum else viewModel.duration
    } else {
        viewModel.duration
    }
    val totalBookReadMs = if (isMultiFileActive && viewModel.currentBookTrackDurations.isNotEmpty()) {
        bookOffsetMs(viewModel.currentBookTrackDurations, viewModel.currentTrackIndex, viewModel.currentPosition)
    } else {
        viewModel.currentPosition
    }

    val togglePlayPause = {
        if (viewModel.isPlaying) {
            player.pause()
        } else {
            requestNotificationPermissionIfNeeded()
            activeBook?.let { viewModel.repository.touchBookLastPlayed(it.id) }
            player.play()
        }
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet(modifier = Modifier.width(280.dp)) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 24.dp)
                ) {
                    Text(
                        text = stringResource(R.string.app_header_title),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "${viewModel.books.size} Audiobooks  •  ${viewModel.ebooks.size} eBooks",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                Spacer(Modifier.height(12.dp))

                NavigationDrawerItem(
                    icon = { Icon(Icons.Default.Explore, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                    label = { Text("Discover New Content", fontWeight = FontWeight.SemiBold) },
                    selected = false,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp),
                    onClick = {
                        coroutineScope.launch { drawerState.close() }
                        openDiscoveryWithQuery("")
                    }
                )
                NavigationDrawerItem(
                    icon = { Icon(Icons.Default.GraphicEq, contentDescription = null) },
                    label = { Text(stringResource(R.string.audio_fx)) },
                    selected = false,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp),
                    onClick = {
                        coroutineScope.launch { drawerState.close() }
                        showAudioFXDialog = true
                    }
                )
                NavigationDrawerItem(
                    icon = { Icon(Icons.Default.Analytics, contentDescription = null) },
                    label = { Text(stringResource(R.string.listening_stats)) },
                    selected = false,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp),
                    onClick = {
                        coroutineScope.launch { drawerState.close() }
                        showAnalyticsDialog = true
                    }
                )

                Spacer(Modifier.height(8.dp))
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                Spacer(Modifier.height(8.dp))

                NavigationDrawerItem(
                    icon = { Icon(Icons.Default.Settings, contentDescription = null) },
                    label = { Text(stringResource(R.string.settings)) },
                    selected = false,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp),
                    onClick = {
                        coroutineScope.launch { drawerState.close() }
                        showSettingsDialog = true
                    }
                )
            }
        }
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val isFoldableUnfolded = maxWidth >= 600.dp

            val isEbookReaderVisible = viewModel.activeSeriesDetailKey == null && (
                (viewModel.isEbookReaderFullScreen && activeEbook != null) ||
                    (isFoldableUnfolded && !viewModel.isPlayerFullScreen && !viewModel.isCarModeActive && viewModel.shelfMode == "EBOOK" && activeEbook != null)
                )
            val hasBlockingModalForReader = drawerState.isOpen ||
                viewModel.activeSeriesDetailKey != null ||
                viewModel.isReaderInternalSheetOpen ||
                showCoverOptionsDialog ||
                showEditSeriesTagsDialog ||
                showAllFilesPermissionPrompt ||
                showDiscoveryDialog ||
                selectedDiscoveryBookForDetail != null ||
                showStoreLinksDialog ||
                showViewDialog ||
                showSortDialog ||
                showSettingsDialog ||
                showAudioFXDialog ||
                showChaptersDialog ||
                showBookmarksDialog ||
                showSpeedDialog ||
                showAddBookmarkPrompt ||
                showSleepMenu ||
                showAnalyticsDialog ||
                activeRecapSheetContext != null

            LaunchedEffect(isEbookReaderVisible) {
                viewModel.isEbookReaderActive = isEbookReaderVisible
            }
            LaunchedEffect(hasBlockingModalForReader) {
                viewModel.isModalBlockingEbookReader = hasBlockingModalForReader
            }

            val shouldKeepScreenOn = viewModel.keepScreenAwake &&
                ((viewModel.isCarModeActive && activeBook != null) || isEbookReaderVisible)

            DisposableEffect(shouldKeepScreenOn, context) {
                val window = (context as? Activity)?.window
                if (shouldKeepScreenOn) {
                    window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                } else {
                    window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
                onDispose {
                    window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
            }

            @Composable
            fun RenderNowPlaying(isEmbedded: Boolean) {
                if (activeBook == null) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("Select an audiobook on the left page to begin listening.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    return
                }
                NowPlayingScreen(
                    book = activeBook,
                    coverArt = viewModel.currentCoverArt?.asImageBitmap(),
                    chapterTitle = currentChapter?.title ?: getChapterTitle(viewModel.chaptersList, viewModel.currentPosition, viewModel.currentTrackIndex),
                    isPlaying = viewModel.isPlaying,
                    currentPosition = viewModel.currentPosition,
                    duration = viewModel.duration,
                    bookPositionMs = totalBookReadMs,
                    bookDurationMs = totalBookDurationMs,
                    skipIntervalSeconds = viewModel.skipIntervalSeconds,
                    silenceTrimEnabled = viewModel.silenceTrimEnabled,
                    sleepTimerActive = viewModel.sleepTimerActive,
                    sleepTimeRemaining = viewModel.sleepTimeRemaining,
                    sleepEndAtChapter = viewModel.sleepEndAtChapter,
                    isDarkTheme = isDarkTheme,
                    playerVolume = viewModel.playerVolume,
                    playbackSpeed = viewModel.playbackSpeed,
                    repeatPointAMs = viewModel.repeatPointAMs,
                    repeatPointBMs = viewModel.repeatPointBMs,
                    repeatABEnabled = viewModel.repeatABEnabled,
                    nextInSeriesBook = nextInSeriesBook,
                    isEmbeddedPane = isEmbedded,
                    onOpenDrawer = { coroutineScope.launch { drawerState.open() } },
                    onBackToBookshelf = {
                        viewModel.saveProgressNow(activeBook.id, player.currentMediaItemIndex, player.currentPosition)
                        viewModel.isPlayerFullScreen = !viewModel.isPlayerFullScreen
                    },
                    onPlayPause = togglePlayPause,
                    onSeekLive = { pos -> binder.seekLive(pos) },
                    onSeekFinished = { pos -> binder.seekAndPersist(player.currentMediaItemIndex, pos) },
                    onSkipPrevChapter = {
                        val chapters = viewModel.chaptersList
                        if (chapters.isNotEmpty()) {
                            val currChap = chapters.getOrNull(currentChapterIndex)
                            if (currChap != null && viewModel.currentPosition - currChap.startMs > 3000L) {
                                binder.seekAndPersist(currChap.trackIndex, currChap.startMs)
                            } else if (currentChapterIndex > 0) {
                                val prevChap = chapters[currentChapterIndex - 1]
                                binder.seekAndPersist(prevChap.trackIndex, prevChap.startMs)
                            } else {
                                binder.seekAndPersist(0, 0L)
                            }
                        } else {
                            player.seekToPreviousMediaItem()
                            viewModel.saveProgressNow(activeBook.id, player.currentMediaItemIndex, player.currentPosition)
                        }
                    },
                    onSkipNextChapter = {
                        val chapters = viewModel.chaptersList
                        if (chapters.isNotEmpty() && currentChapterIndex + 1 < chapters.size) {
                            val nextChap = chapters[currentChapterIndex + 1]
                            binder.seekAndPersist(nextChap.trackIndex, nextChap.startMs)
                        } else if (player.hasNextMediaItem()) {
                            player.seekToNextMediaItem()
                            viewModel.saveProgressNow(activeBook.id, player.currentMediaItemIndex, player.currentPosition)
                        }
                    },
                    onQuickRewind = {
                        val newPos = (player.currentPosition - (viewModel.skipIntervalSeconds * 1000L)).coerceAtLeast(0L)
                        binder.seekAndPersist(player.currentMediaItemIndex, newPos)
                    },
                    onQuickForward = {
                        val maxDur = if (viewModel.duration > 0L) viewModel.duration else Long.MAX_VALUE
                        val newPos = (player.currentPosition + (viewModel.skipIntervalSeconds * 1000L)).coerceAtMost(maxDur)
                        binder.seekAndPersist(player.currentMediaItemIndex, newPos)
                    },
                    onSetRepeatA = {
                        viewModel.setRepeatPointA(player.currentMediaItemIndex, player.currentPosition)
                        Toast.makeText(context, "Repeat A set", Toast.LENGTH_SHORT).show()
                    },
                    onSetRepeatB = {
                        viewModel.setRepeatPointB(player.currentMediaItemIndex, player.currentPosition)
                        if (viewModel.repeatABEnabled) {
                            Toast.makeText(context, "A–B loop active", Toast.LENGTH_SHORT).show()
                        } else {
                            Toast.makeText(context, "Set A first or pick a later spot in the same track", Toast.LENGTH_SHORT).show()
                        }
                    },
                    onClearRepeatAB = {
                        viewModel.clearRepeatAB()
                    },
                    onPlayNextInSeries = { nextBook ->
                        viewModel.saveProgressNow(activeBook.id, player.currentMediaItemIndex, player.currentPosition)
                        viewModel.selectBookMetadata(nextBook, isDifferentBook = true)
                        val savedTrack = viewModel.repository.getBookTrackIndex(nextBook.id)
                        val savedPos = viewModel.repository.getBookPosition(nextBook.id)
                        binder.playBook(nextBook, savedTrack, savedPos, true)
                    },
                    onToggleSilenceTrim = { viewModel.setSilenceTrim(!viewModel.silenceTrimEnabled) },
                    onOpenSleepMenu = { showSleepMenu = true },
                    onToggleTheme = onToggleTheme,
                    onOpenAudioFX = { showAudioFXDialog = true },
                    onOpenChapters = { showChaptersDialog = true },
                    onOpenBookmarks = { showBookmarksDialog = true },
                    onOpenSpeed = { showSpeedDialog = true },
                    onEnterCarMode = { viewModel.isCarModeActive = true },
                    onOpenRecapGlossary = {
                        activeRecapSheetContext = RecapSheetContext.AudiobookContext(
                            book = activeBook,
                            chapters = viewModel.chaptersList,
                            currentTrackIndex = viewModel.currentTrackIndex,
                            currentPositionMs = viewModel.currentPosition,
                            bookmarks = viewModel.currentBookBookmarks
                        )
                    },
                    onVolumeChange = { vol ->
                        viewModel.playerVolume = vol
                        player.volume = vol
                    },
                    chapterStartMs = currentChapter?.startMs ?: 0L,
                    chapterDurationMs = currentChapter?.durationMs ?: 0L
                )
            }

            @Composable
            fun RenderShelfScaffold(showBottomMiniPlayer: Boolean) {
                Scaffold(
                    topBar = {
                        CenterAlignedTopAppBar(
                            title = {
                                ShelfModeTogglePill(
                                    shelfMode = viewModel.shelfMode,
                                    onSelectMode = { mode ->
                                        viewModel.updateShelfMode(mode)
                                        if (mode == "EBOOK") {
                                            if (!hasAllFilesAccess()) {
                                                showAllFilesPermissionPrompt = true
                                            }
                                            runEbookAutoScan(showToast = false)
                                        } else {
                                            if (hasAudioReadPermission(context)) {
                                                runAutoDeviceScan(explicitUserAction = false)
                                            }
                                        }
                                    }
                                )
                            },
                            navigationIcon = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    IconButton(onClick = { coroutineScope.launch { drawerState.open() } }) {
                                        Icon(Icons.Default.Menu, contentDescription = "Menu")
                                    }
                                    IconButton(onClick = { openDiscoveryWithQuery("") }) {
                                        Icon(
                                            Icons.Default.Explore,
                                            contentDescription = "Discover New Content",
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                            },
                            actions = {
                                IconButton(onClick = {
                                    viewModel.isSearching = !viewModel.isSearching
                                    if (!viewModel.isSearching) viewModel.searchQuery = ""
                                }) {
                                    Icon(Icons.Default.Search, contentDescription = "Search")
                                }
                                IconButton(onClick = { showViewDialog = true }) {
                                    Icon(if (viewModel.viewMode == "GRID") Icons.Default.GridView else Icons.Default.ViewList, contentDescription = stringResource(R.string.view_mode))
                                }
                                IconButton(onClick = { showSortDialog = true }) {
                                    Icon(Icons.Default.Sort, contentDescription = stringResource(R.string.sort_library_by))
                                }
                            }
                        )
                    },
                    bottomBar = {
                        if (showBottomMiniPlayer && activeBook != null) {
                            MiniPlayerBar(
                                book = activeBook,
                                coverArt = viewModel.currentCoverArt?.asImageBitmap(),
                                chapterTitle = currentChapter?.title ?: getChapterTitle(viewModel.chaptersList, viewModel.currentPosition, viewModel.currentTrackIndex),
                                isPlaying = viewModel.isPlaying,
                                onPlayPause = togglePlayPause,
                                onOpenPlayer = { viewModel.isPlayerFullScreen = true }
                            )
                        }
                    }
                ) { innerPadding ->
                    Box(modifier = Modifier.padding(innerPadding).fillMaxSize()) {
                        val displayedBooks = remember(
                            viewModel.books,
                            viewModel.searchQuery,
                            viewModel.sortBy,
                            viewModel.currentBookId,
                            viewModel.progressRevision,
                            viewModel.customMetaRevision
                        ) {
                            val filtered = viewModel.books.filter { book ->
                                if (viewModel.searchQuery.isEmpty()) true
                                else {
                                    val meta = viewModel.getCustomMeta(book.id)
                                    book.title.contains(viewModel.searchQuery, ignoreCase = true) ||
                                        book.author.contains(viewModel.searchQuery, ignoreCase = true) ||
                                        book.series.contains(viewModel.searchQuery, ignoreCase = true) ||
                                        meta.customSeries.contains(viewModel.searchQuery, ignoreCase = true) ||
                                        meta.aiSeries.contains(viewModel.searchQuery, ignoreCase = true) ||
                                        meta.tags.any { it.contains(viewModel.searchQuery, ignoreCase = true) }
                                }
                            }
                            val activeId = viewModel.currentBookId.ifEmpty { viewModel.repository.getLastBookId() ?: "" }
                            val baseSorted = when (viewModel.sortBy) {
                                "TITLE" -> filtered.sortedWith { a, b -> compareNatural(a.title, b.title) }
                                "AUTHOR" -> filtered.sortedWith { a, b -> compareNatural(a.author, b.author) }
                                else -> filtered.sortedWith { a, b ->
                                    val timeA = viewModel.repository.getBookLastPlayedTime(a.id)
                                    val timeB = viewModel.repository.getBookLastPlayedTime(b.id)
                                    if (timeA != timeB) timeB.compareTo(timeA)
                                    else viewModel.repository.getBookPosition(b.id).compareTo(viewModel.repository.getBookPosition(a.id))
                                }
                            }
                            if (activeId.isNotEmpty()) {
                                val (pinned, rest) = baseSorted.partition { it.id == activeId }
                                pinned + rest
                            } else baseSorted
                        }

                        val displayedEbooks = remember(
                            viewModel.ebooks,
                            viewModel.searchQuery,
                            viewModel.sortBy,
                            viewModel.currentEbookId,
                            viewModel.progressRevision,
                            viewModel.customMetaRevision
                        ) {
                            val filtered = viewModel.ebooks.filter { eb ->
                                if (viewModel.searchQuery.isEmpty()) true
                                else {
                                    val meta = viewModel.getCustomMeta(eb.id)
                                    eb.title.contains(viewModel.searchQuery, ignoreCase = true) ||
                                        eb.author.contains(viewModel.searchQuery, ignoreCase = true) ||
                                        meta.customSeries.contains(viewModel.searchQuery, ignoreCase = true) ||
                                        meta.aiSeries.contains(viewModel.searchQuery, ignoreCase = true) ||
                                        meta.tags.any { it.contains(viewModel.searchQuery, ignoreCase = true) }
                                }
                            }
                            val activeEbId = viewModel.currentEbookId.ifEmpty { viewModel.repository.getLastEbookId() ?: "" }
                            val baseSorted = when (viewModel.sortBy) {
                                "TITLE" -> filtered.sortedWith { a, b -> compareNatural(a.title, b.title) }
                                "AUTHOR" -> filtered.sortedWith { a, b -> compareNatural(a.author, b.author) }
                                else -> filtered.sortedWith { a, b ->
                                    viewModel.repository.getEbookLastReadTime(b.id)
                                        .compareTo(viewModel.repository.getEbookLastReadTime(a.id))
                                }
                            }
                            if (activeEbId.isNotEmpty()) {
                                val (pinned, rest) = baseSorted.partition { it.id == activeEbId }
                                pinned + rest
                            } else baseSorted
                        }

                        val activeProgressFraction = if (totalBookDurationMs > 0L) {
                            (totalBookReadMs.toFloat() / totalBookDurationMs).coerceIn(0f, 1f)
                        } else 0f

                        val activeSubtitleText = when {
                            viewModel.chaptersList.size > 1 && totalBookDurationMs > 0L ->
                                "${viewModel.chaptersList.size} chapters • ${formatTime(totalBookDurationMs)}"
                            totalBookDurationMs > 0L -> formatTime(totalBookDurationMs)
                            else -> ""
                        }

                        Column(modifier = Modifier.fillMaxSize()) {
                            if (viewModel.isSearching || viewModel.searchQuery.isNotEmpty()) {
                                OutlinedTextField(
                                    value = viewModel.searchQuery,
                                    onValueChange = { viewModel.searchQuery = it },
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                                    placeholder = { Text(stringResource(R.string.search_books_hint)) },
                                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                                    trailingIcon = {
                                        IconButton(onClick = {
                                            viewModel.searchQuery = ""
                                            viewModel.isSearching = false
                                        }) {
                                            Icon(Icons.Default.Close, contentDescription = "Close Search")
                                        }
                                    },
                                    singleLine = true,
                                    shape = RoundedCornerShape(12.dp)
                                )
                            }

                            if (viewModel.shelfMode == "AUDIO") {
                                BookshelfContent(
                                    books = displayedBooks,
                                    activeBookId = viewModel.currentBookId,
                                    activeBookProgress = activeProgressFraction,
                                    activeBookSubtitle = activeSubtitleText,
                                    hasSelectedFolder = viewModel.selectedFolderUri.isNotEmpty(),
                                    viewMode = viewModel.viewMode,
                                    viewModel = viewModel,
                                    onAutoScanDevice = { triggerAutoScanWithPermission() },
                                    onChooseFolder = { folderPicker.launch(null) },
                                    onSelectBook = { book ->
                                        viewModel.repository.touchBookLastPlayed(book.id)
                                        viewModel.progressRevision++
                                        if (book.id == viewModel.currentBookId && player.mediaItemCount > 0) {
                                            if (!isFoldableUnfolded) viewModel.isPlayerFullScreen = true
                                        } else {
                                            val snapshotPos = player.currentPosition
                                            val snapshotIdx = player.currentMediaItemIndex
                                            activeBook?.let { curr ->
                                                viewModel.saveProgressNow(curr.id, snapshotIdx, snapshotPos)
                                            }
                                            player.playWhenReady = false
                                            player.pause()

                                            viewModel.selectBookMetadata(book, isDifferentBook = true)
                                            val savedTrackIdx = viewModel.repository.getBookTrackIndex(book.id)
                                            val savedPos = viewModel.repository.getBookPosition(book.id)
                                            binder.playBook(book, savedTrackIdx, savedPos, false)
                                            if (!isFoldableUnfolded) viewModel.isPlayerFullScreen = true
                                        }
                                    },
                                    onLongPressBook = { book ->
                                        targetCoverItemId = book.id
                                        targetCoverBookTitle = book.title
                                        targetCoverBookAuthor = book.author
                                        targetCoverDetectedSeries = inferFallbackSeriesName(book.series, book.title)
                                        val initialCleanQuery = cleanAudiobookSearchQuery(book.title, book.author)
                                        liveCoverSearchQuery = initialCleanQuery
                                        showCoverOptionsDialog = true
                                        viewModel.searchOnlineCoverCandidates(initialCleanQuery)
                                    },
                                    onOpenSeriesDetail = { seriesKey, seriesName ->
                                        viewModel.openSeriesDetail(seriesKey, seriesName, "AUDIO")
                                    },
                                    onOrganizeSeriesWithAi = {
                                        viewModel.organizeSeriesWithAi { message ->
                                            Toast.makeText(context, message, Toast.LENGTH_LONG).show()
                                        }
                                    }
                                )
                            } else {
                                EbookShelfContent(
                                    ebooks = displayedEbooks,
                                    activeEbookId = viewModel.currentEbookId,
                                    viewMode = viewModel.viewMode,
                                    viewModel = viewModel,
                                    onScanDeviceEbooks = {
                                        if (!hasAllFilesAccess()) {
                                            showAllFilesPermissionPrompt = true
                                        } else {
                                            runEbookAutoScan(showToast = true)
                                        }
                                    },
                                    onImportEpubFiles = {
                                        epubFilePicker.launch(arrayOf("*/*"))
                                    },
                                    onSelectEbook = { ebook ->
                                        viewModel.selectEbook(ebook, openFullScreen = !isFoldableUnfolded)
                                    },
                                    onLongPressEbook = { ebook ->
                                        targetCoverItemId = ebook.id
                                        targetCoverBookTitle = ebook.title
                                        targetCoverBookAuthor = ebook.author
                                        targetCoverDetectedSeries = inferFallbackSeriesName("", ebook.title)
                                        val initialCleanQuery = cleanAudiobookSearchQuery(ebook.title, ebook.author)
                                        liveCoverSearchQuery = initialCleanQuery
                                        showCoverOptionsDialog = true
                                        viewModel.searchOnlineCoverCandidates(initialCleanQuery)
                                    },
                                    onOpenSeriesDetail = { seriesKey, seriesName ->
                                        viewModel.openSeriesDetail(seriesKey, seriesName, "EBOOK")
                                    },
                                    onOrganizeSeriesWithAi = {
                                        viewModel.organizeSeriesWithAi { message ->
                                            Toast.makeText(context, message, Toast.LENGTH_LONG).show()
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
            }

            when {
                viewModel.activeSeriesDetailKey != null -> {
                    SeriesDetailScreen(
                        seriesKey = viewModel.activeSeriesDetailKey!!,
                        seriesName = viewModel.activeSeriesDetailName,
                        shelfMode = viewModel.activeSeriesDetailShelf,
                        viewModel = viewModel,
                        onBack = { viewModel.closeSeriesDetail() },
                        onOpenAudiobook = { book ->
                            viewModel.closeSeriesDetail()
                            viewModel.repository.touchBookLastPlayed(book.id)
                            viewModel.progressRevision++
                            if (book.id == viewModel.currentBookId && player.mediaItemCount > 0) {
                                if (!isFoldableUnfolded) viewModel.isPlayerFullScreen = true
                            } else {
                                val snapshotPos = player.currentPosition
                                val snapshotIdx = player.currentMediaItemIndex
                                activeBook?.let { curr ->
                                    viewModel.saveProgressNow(curr.id, snapshotIdx, snapshotPos)
                                }
                                player.playWhenReady = false
                                player.pause()

                                viewModel.selectBookMetadata(book, isDifferentBook = true)
                                val savedTrackIdx = viewModel.repository.getBookTrackIndex(book.id)
                                val savedPos = viewModel.repository.getBookPosition(book.id)
                                binder.playBook(book, savedTrackIdx, savedPos, false)
                                if (!isFoldableUnfolded) viewModel.isPlayerFullScreen = true
                            }
                        },
                        onOpenEbook = { ebook ->
                            viewModel.closeSeriesDetail()
                            viewModel.selectEbook(ebook, openFullScreen = !isFoldableUnfolded)
                        },
                        onLongPressOwnedBook = { itemId, title, author, detectedSeries ->
                            targetCoverItemId = itemId
                            targetCoverBookTitle = title
                            targetCoverBookAuthor = author
                            targetCoverDetectedSeries = detectedSeries
                            showEditSeriesTagsDialog = true
                        },
                        onOpenRecapGlossary = {
                            val key = viewModel.activeSeriesDetailKey
                            if (key != null) {
                                activeRecapSheetContext = RecapSheetContext.SeriesContext(
                                    seriesKey = key,
                                    seriesName = viewModel.activeSeriesDetailName,
                                    shelfMode = viewModel.activeSeriesDetailShelf
                                )
                            }
                        }
                    )
                }

                viewModel.isCarModeActive && activeBook != null -> {
                    CarModeScreen(
                        book = activeBook,
                        chapterTitle = currentChapter?.title ?: getChapterTitle(viewModel.chaptersList, viewModel.currentPosition, viewModel.currentTrackIndex),
                        isPlaying = viewModel.isPlaying,
                        skipIntervalSeconds = viewModel.skipIntervalSeconds,
                        onPlayPause = togglePlayPause,
                        onQuickRewind = {
                            val newPos = (player.currentPosition - (viewModel.skipIntervalSeconds * 1000L)).coerceAtLeast(0L)
                            binder.seekAndPersist(player.currentMediaItemIndex, newPos)
                        },
                        onQuickForward = {
                            val maxDur = if (viewModel.duration > 0L) viewModel.duration else Long.MAX_VALUE
                            val newPos = (player.currentPosition + (viewModel.skipIntervalSeconds * 1000L)).coerceAtMost(maxDur)
                            binder.seekAndPersist(player.currentMediaItemIndex, newPos)
                        },
                        onAddBookmark = { showAddBookmarkPrompt = true },
                        onExitCarMode = { viewModel.isCarModeActive = false }
                    )
                }

                viewModel.isEbookReaderFullScreen && activeEbook != null -> {
                    EpubReaderScreen(
                        ebook = activeEbook,
                        repository = viewModel.repository,
                        chapters = viewModel.currentEbookChapters,
                        currentChapterIndex = viewModel.currentEbookChapterIndex,
                        isLoading = viewModel.isLoadingEbook,
                        fontSizeSp = viewModel.ebookFontSizeSp,
                        readerTheme = viewModel.ebookReaderTheme,
                        isEmbeddedPane = false,
                        isFullScreen = true,
                        onToggleFullScreen = { viewModel.isEbookReaderFullScreen = false },
                        onBackToShelf = { viewModel.isEbookReaderFullScreen = false },
                        onSelectChapter = { idx -> viewModel.goToEbookChapter(idx) },
                        onUpdateFontSize = { sp -> viewModel.updateEbookFontSize(sp) },
                        onUpdateTheme = { th -> viewModel.updateEbookReaderTheme(th) },
                        onReloadEbook = { viewModel.selectEbook(activeEbook, openFullScreen = true) },
                        volumeKeyPageTurnEvents = viewModel.volumeKeyPageTurnEvents,
                        onTtsPlayingChanged = { playing -> viewModel.isEbookTtsPlaying = playing },
                        onModalOverlayChanged = { open -> viewModel.isReaderInternalSheetOpen = open },
                        onOpenRecapGlossary = {
                            activeRecapSheetContext = RecapSheetContext.EbookContext(
                                ebook = activeEbook,
                                chapters = viewModel.currentEbookChapters,
                                currentChapterIndex = viewModel.currentEbookChapterIndex
                            )
                        }
                    )
                }

                viewModel.isPlayerFullScreen && activeBook != null -> {
                    RenderNowPlaying(isEmbedded = false)
                }

                isFoldableUnfolded -> {
                    Row(modifier = Modifier.fillMaxSize()) {
                        Box(modifier = Modifier.weight(0.46f).fillMaxHeight()) {
                            RenderShelfScaffold(
                                showBottomMiniPlayer = viewModel.shelfMode == "EBOOK" && activeBook != null
                            )
                        }

                        FoldableSpineDivider()

                        Box(modifier = Modifier.weight(0.54f).fillMaxHeight()) {
                            if (viewModel.shelfMode == "EBOOK") {
                                if (activeEbook != null) {
                                    EpubReaderScreen(
                                        ebook = activeEbook,
                                        repository = viewModel.repository,
                                        chapters = viewModel.currentEbookChapters,
                                        currentChapterIndex = viewModel.currentEbookChapterIndex,
                                        isLoading = viewModel.isLoadingEbook,
                                        fontSizeSp = viewModel.ebookFontSizeSp,
                                        readerTheme = viewModel.ebookReaderTheme,
                                        isEmbeddedPane = true,
                                        isFullScreen = false,
                                        onToggleFullScreen = { viewModel.isEbookReaderFullScreen = true },
                                        onBackToShelf = { viewModel.isEbookReaderFullScreen = false },
                                        onSelectChapter = { idx -> viewModel.goToEbookChapter(idx) },
                                        onUpdateFontSize = { sp -> viewModel.updateEbookFontSize(sp) },
                                        onUpdateTheme = { th -> viewModel.updateEbookReaderTheme(th) },
                                        onReloadEbook = { viewModel.selectEbook(activeEbook, openFullScreen = false) },
                                        volumeKeyPageTurnEvents = viewModel.volumeKeyPageTurnEvents,
                                        onTtsPlayingChanged = { playing -> viewModel.isEbookTtsPlaying = playing },
                                        onModalOverlayChanged = { open -> viewModel.isReaderInternalSheetOpen = open },
                                        onOpenRecapGlossary = {
                                            activeRecapSheetContext = RecapSheetContext.EbookContext(
                                                ebook = activeEbook,
                                                chapters = viewModel.currentEbookChapters,
                                                currentChapterIndex = viewModel.currentEbookChapterIndex
                                            )
                                        }
                                    )
                                } else {
                                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                        Text(
                                            "Scan or select an eBook on the left page to start reading.",
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            } else {
                                RenderNowPlaying(isEmbedded = true)
                            }
                        }
                    }
                }

                else -> {
                    RenderShelfScaffold(showBottomMiniPlayer = true)
                }
            }
        }
    }

    if (activeRecapSheetContext != null) {
        RecapGlossaryBottomSheet(
            sheetContext = activeRecapSheetContext!!,
            viewModel = viewModel,
            onDismiss = { activeRecapSheetContext = null }
        )
    }

    if (showDiscoveryDialog) {
        ModalBottomSheet(
            onDismissRequest = { showDiscoveryDialog = false },
            containerColor = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 420.dp, max = 680.dp)
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Explore, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(8.dp))
                        Text("Discover New Content", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    }
                    TextButton(onClick = { showDiscoveryDialog = false }) {
                        Text("Done", fontWeight = FontWeight.Bold)
                    }
                }

                OutlinedTextField(
                    value = discoverySearchInput,
                    onValueChange = { discoverySearchInput = it },
                    placeholder = { Text("Search book title or author...") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    trailingIcon = {
                        IconButton(
                            onClick = {
                                viewModel.searchDiscoveryCatalog(discoverySearchInput, viewModel.discoveryFormatFilter)
                            }
                        ) {
                            Icon(Icons.Default.Search, contentDescription = "Search", tint = MaterialTheme.colorScheme.primary)
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    val isAudioFilter = viewModel.discoveryFormatFilter == "AUDIOBOOK"
                    FilterChip(
                        selected = isAudioFilter,
                        onClick = {
                            viewModel.searchDiscoveryCatalog(discoverySearchInput, "AUDIOBOOK")
                        },
                        leadingIcon = {
                            Icon(Icons.Default.Headphones, contentDescription = null, modifier = Modifier.size(16.dp))
                        },
                        label = {
                            Text(
                                text = "Audiobooks",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.fillMaxWidth(),
                                textAlign = TextAlign.Center
                            )
                        },
                        modifier = Modifier.weight(1f)
                    )

                    FilterChip(
                        selected = !isAudioFilter,
                        onClick = {
                            viewModel.searchDiscoveryCatalog(discoverySearchInput, "EBOOK")
                        },
                        leadingIcon = {
                            Icon(Icons.Default.MenuBook, contentDescription = null, modifier = Modifier.size(16.dp))
                        },
                        label = {
                            Text(
                                text = "eBooks",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.fillMaxWidth(),
                                textAlign = TextAlign.Center
                            )
                        },
                        modifier = Modifier.weight(1f)
                    )
                }

                HorizontalDivider()

                if (viewModel.isSearchingDiscovery) {
                    Box(
                        modifier = Modifier.fillMaxWidth().weight(1f),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.height(10.dp))
                            Text(
                                text = if (viewModel.discoveryFormatFilter == "AUDIOBOOK") "Searching Audiobooks..." else "Searching eBooks...",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else if (viewModel.discoveryBooks.isEmpty()) {
                    Box(
                        modifier = Modifier.fillMaxWidth().weight(1f),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Type a book title or author above and tap Search.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                } else {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        for (item in viewModel.discoveryBooks) {
                            val isFreeEpub = item.epubDownloadUrl.isNotBlank()
                            val hasDirectAudio = item.audioDownloadUrl.isNotBlank()
                            val isDownloadingThis = viewModel.downloadingBookId == item.id
                            val isAudioResult = item.formatLabel.contains("Audio", ignoreCase = true) && !isFreeEpub

                            Card(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { selectedDiscoveryBookForDetail = item },
                                shape = RoundedCornerShape(16.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                            ) {
                                Column(modifier = Modifier.padding(14.dp)) {
                                    Row(verticalAlignment = Alignment.Top) {
                                        TactileBookCover(
                                            coverArt = item.coverBitmap?.asImageBitmap(),
                                            fallbackIcon = if (isAudioResult) Icons.Default.Headphones else Icons.Default.MenuBook,
                                            progress = 0f,
                                            badgeText = item.formatLabel,
                                            cornerRadius = 10.dp,
                                            shadowElevation = 6.dp,
                                            modifier = if (isAudioResult) {
                                                Modifier.size(82.dp)
                                            } else {
                                                Modifier.width(74.dp).height(110.dp)
                                            }
                                        )

                                        Spacer(Modifier.width(14.dp))

                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = item.title,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 15.sp,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = item.author,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.primary,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            if (item.pageOrDownloadInfo.isNotBlank()) {
                                                Text(
                                                    text = item.pageOrDownloadInfo,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1
                                                )
                                            }
                                            Spacer(Modifier.height(4.dp))
                                            Text(
                                                text = item.description,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }

                                    Spacer(Modifier.height(10.dp))

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        if (isFreeEpub) {
                                            Button(
                                                onClick = {
                                                    viewModel.downloadAndOpenFreeEpub(item, openFullScreen = true) { ebook ->
                                                        if (ebook != null) {
                                                            showDiscoveryDialog = false
                                                            Toast.makeText(context, "Downloaded '${ebook.title}'!", Toast.LENGTH_SHORT).show()
                                                        } else {
                                                            Toast.makeText(context, "Download failed; try again.", Toast.LENGTH_SHORT).show()
                                                        }
                                                    }
                                                },
                                                enabled = viewModel.downloadingBookId == null,
                                                modifier = Modifier.weight(1.3f)
                                            ) {
                                                if (isDownloadingThis) {
                                                    CircularProgressIndicator(
                                                        color = MaterialTheme.colorScheme.onPrimary,
                                                        strokeWidth = 2.dp,
                                                        modifier = Modifier.size(16.dp)
                                                    )
                                                    Spacer(Modifier.width(8.dp))
                                                    Text("Downloading...", fontSize = 12.sp, maxLines = 1)
                                                } else {
                                                    Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                                    Spacer(Modifier.width(6.dp))
                                                    Text("Download Free EPUB", fontSize = 12.sp, maxLines = 1)
                                                }
                                            }
                                        } else if (hasDirectAudio) {
                                            Button(
                                                onClick = {
                                                    viewModel.downloadLibrivoxAudiobook(item) { book ->
                                                        if (book != null) {
                                                            showDiscoveryDialog = false
                                                            Toast.makeText(context, "Added '${book.title}' to Audiobooks!", Toast.LENGTH_SHORT).show()
                                                        } else {
                                                            Toast.makeText(context, "Direct audio download unavailable; opening LibriVox.", Toast.LENGTH_SHORT).show()
                                                            if (item.directStoreUrl.isNotBlank()) openExternalUrl(item.directStoreUrl)
                                                        }
                                                    }
                                                },
                                                enabled = viewModel.downloadingBookId == null,
                                                modifier = Modifier.weight(1.3f)
                                            ) {
                                                Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                                Spacer(Modifier.width(6.dp))
                                                Text(if (isDownloadingThis) "Saving..." else "Save LibriVox", fontSize = 12.sp, maxLines = 1)
                                            }
                                        } else {
                                            OutlinedButton(
                                                onClick = {
                                                    val libbyLink = AffiliateConfig.buildPartnerLinksForBook(item.title, item.author).first()
                                                    openExternalUrl(libbyLink.url)
                                                },
                                                modifier = Modifier.weight(1f)
                                            ) {
                                                Icon(Icons.Default.AccountBalance, contentDescription = null, modifier = Modifier.size(16.dp))
                                                Spacer(Modifier.width(5.dp))
                                                Text("Libby (Free)", fontSize = 12.sp, maxLines = 1)
                                            }
                                        }

                                        OutlinedButton(
                                            onClick = { selectedDiscoveryBookForDetail = item },
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Icon(Icons.Default.Info, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(5.dp))
                                            Text("Details & Stores", fontSize = 12.sp, maxLines = 1)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (selectedDiscoveryBookForDetail != null) {
        val book = selectedDiscoveryBookForDetail!!
        val isFreeEpub = book.epubDownloadUrl.isNotBlank()
        val hasDirectAudio = book.audioDownloadUrl.isNotBlank()
        val isDownloadingThis = viewModel.downloadingBookId == book.id
        val isAudioDetail = book.formatLabel.contains("Audio", ignoreCase = true) && !isFreeEpub
        val partnerLinks = remember(book.title, book.author) {
            AffiliateConfig.buildPartnerLinksForBook(book.title, book.author)
        }
        val libbyLink = partnerLinks.firstOrNull { it.storeName.contains("Libby", true) }
        val bnLink = partnerLinks.firstOrNull { it.storeName.contains("Barnes", true) }
        val amazonLink = partnerLinks.firstOrNull { it.storeName.contains("Amazon", true) }
        val libroLink = partnerLinks.firstOrNull { it.storeName.contains("Libro", true) }

        ModalBottomSheet(
            onDismissRequest = { selectedDiscoveryBookForDetail = null },
            containerColor = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 22.dp)
                    .padding(bottom = 36.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                TactileBookCover(
                    coverArt = book.coverBitmap?.asImageBitmap(),
                    fallbackIcon = if (isAudioDetail) Icons.Default.Headphones else Icons.Default.MenuBook,
                    progress = 0f,
                    badgeText = book.formatLabel,
                    cornerRadius = 16.dp,
                    shadowElevation = 14.dp,
                    modifier = if (isAudioDetail) {
                        Modifier.size(165.dp)
                    } else {
                        Modifier.width(142.dp).height(212.dp)
                    }
                )

                Spacer(Modifier.height(16.dp))

                Text(
                    text = book.title,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = book.author,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center
                )
                if (book.pageOrDownloadInfo.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = book.pageOrDownloadInfo,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Spacer(Modifier.height(18.dp))

                if (isFreeEpub) {
                    Button(
                        onClick = {
                            viewModel.downloadAndOpenFreeEpub(book, openFullScreen = true) { ebook ->
                                if (ebook != null) {
                                    selectedDiscoveryBookForDetail = null
                                    showDiscoveryDialog = false
                                    Toast.makeText(context, "Added '${ebook.title}' to your eBooks shelf!", Toast.LENGTH_SHORT).show()
                                } else {
                                    Toast.makeText(context, "Download failed; please try again.", Toast.LENGTH_SHORT).show()
                                }
                            }
                        },
                        enabled = viewModel.downloadingBookId == null,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth().height(52.dp)
                    ) {
                        if (isDownloadingThis) {
                            CircularProgressIndicator(
                                color = MaterialTheme.colorScheme.onPrimary,
                                strokeWidth = 2.5.dp,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(Modifier.width(10.dp))
                            Text("Downloading EPUB into Library...", fontWeight = FontWeight.Bold)
                        } else {
                            Icon(Icons.Default.Download, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("Download Free EPUB (1-Tap Read)", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                } else if (hasDirectAudio) {
                    Button(
                        onClick = {
                            viewModel.downloadLibrivoxAudiobook(book) { audioBook ->
                                if (audioBook != null) {
                                    selectedDiscoveryBookForDetail = null
                                    showDiscoveryDialog = false
                                    Toast.makeText(context, "Added '${audioBook.title}' to Audiobooks!", Toast.LENGTH_SHORT).show()
                                } else if (book.directStoreUrl.isNotBlank()) {
                                    openExternalUrl(book.directStoreUrl)
                                }
                            }
                        },
                        enabled = viewModel.downloadingBookId == null,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth().height(52.dp)
                    ) {
                        Icon(Icons.Default.Download, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(if (isDownloadingThis) "Downloading Audio..." else "Download LibriVox Audio", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    }
                    Spacer(Modifier.height(10.dp))
                } else if (book.directStoreUrl.contains("librivox", ignoreCase = true)) {
                    OutlinedButton(
                        onClick = { openExternalUrl(book.directStoreUrl) },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth().height(48.dp)
                    ) {
                        Icon(Icons.Default.OpenInNew, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Open LibriVox Page", fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.height(10.dp))
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (amazonLink != null) {
                        Button(
                            onClick = { openExternalUrl(amazonLink.url) },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f).height(46.dp)
                        ) {
                            Icon(Icons.Default.ShoppingBag, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Buy on Amazon", fontSize = 12.5.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                        }
                    }
                    if (bnLink != null) {
                        OutlinedButton(
                            onClick = { openExternalUrl(bnLink.url) },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f).height(46.dp)
                        ) {
                            Icon(Icons.Default.MenuBook, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Barnes & Noble", fontSize = 12.5.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (libroLink != null) {
                        OutlinedButton(
                            onClick = { openExternalUrl(libroLink.url) },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.Headphones, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(5.dp))
                            Text("Libro.fm (M4B)", fontSize = 12.sp, maxLines = 1)
                        }
                    }
                    if (libbyLink != null) {
                        OutlinedButton(
                            onClick = { openExternalUrl(libbyLink.url) },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.AccountBalance, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(5.dp))
                            Text("Borrow on Libby", fontSize = 12.sp, maxLines = 1)
                        }
                    }
                }

                Spacer(Modifier.height(16.dp))
                HorizontalDivider()
                Spacer(Modifier.height(14.dp))

                Text(
                    text = "SYNOPSIS",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.align(Alignment.Start)
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = book.description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    lineHeight = 22.sp,
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(Modifier.height(16.dp))

                TextButton(
                    onClick = {
                        val title = book.title
                        val author = book.author
                        selectedDiscoveryBookForDetail = null
                        openStoreSelectorForBook(title, author)
                    }
                ) {
                    Text("View All 9 Store & Library Options ->", fontWeight = FontWeight.Bold)
                }
            }
        }
    }

    if (showStoreLinksDialog && storeLinksBookTitle.isNotEmpty()) {
        val partnerLinks = remember(storeLinksBookTitle, storeLinksBookAuthor) {
            AffiliateConfig.buildPartnerLinksForBook(storeLinksBookTitle, storeLinksBookAuthor)
        }
        AlertDialog(
            onDismissRequest = { showStoreLinksDialog = false },
            title = {
                Column {
                    Text("Borrow or Buy Book", fontWeight = FontWeight.Bold)
                    Text(
                        text = "$storeLinksBookTitle • $storeLinksBookAuthor",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 440.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    for (option in partnerLinks) {
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    showStoreLinksDialog = false
                                    openExternalUrl(option.url)
                                },
                            shape = RoundedCornerShape(12.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = if (option.isLibraryOrFree) {
                                    MaterialTheme.colorScheme.surfaceVariant
                                } else {
                                    MaterialTheme.colorScheme.surface
                                }
                            )
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                    Text(
                                        text = option.storeName,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 14.sp
                                    )
                                    Text(
                                        text = option.subtitle,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Surface(
                                    color = MaterialTheme.colorScheme.primary,
                                    shape = RoundedCornerShape(6.dp)
                                ) {
                                    Text(
                                        text = option.badgeText,
                                        color = MaterialTheme.colorScheme.onPrimary,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showStoreLinksDialog = false }) {
                    Text(stringResource(R.string.close))
                }
            }
        )
    }

    if (showAllFilesPermissionPrompt) {
        AlertDialog(
            onDismissRequest = { showAllFilesPermissionPrompt = false },
            title = { Text("Enable Downloads eBook Auto-Scan") },
            text = {
                Text(
                    "Android requires 'All Files Access' to automatically scan and open eBooks inside your Downloads folder. Tap Allow to enable it once."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showAllFilesPermissionPrompt = false
                        launchAllFilesAccessSettings()
                    }
                ) {
                    Text("Allow")
                }
            },
            dismissButton = {
                TextButton(onClick = { showAllFilesPermissionPrompt = false }) {
                    Text("Not Now")
                }
            }
        )
    }

    if (showCoverOptionsDialog && targetCoverItemId.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { showCoverOptionsDialog = false },
            title = { Text(stringResource(R.string.cover_art_options)) },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 460.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                showCoverOptionsDialog = false
                                val authorQuery = if (targetCoverBookAuthor.isNotBlank() && !targetCoverBookAuthor.equals("Unknown Author", true)) {
                                    targetCoverBookAuthor
                                } else {
                                    targetCoverBookTitle
                                }
                                openDiscoveryWithQuery(authorQuery)
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.Explore, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(5.dp))
                            Text("More by Author", fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }

                        Button(
                            onClick = {
                                showCoverOptionsDialog = false
                                openStoreSelectorForBook(targetCoverBookTitle, targetCoverBookAuthor)
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.ShoppingBag, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(5.dp))
                            Text("Library / Buy", fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }

                    FilledTonalButton(
                        onClick = {
                            showCoverOptionsDialog = false
                            showEditSeriesTagsDialog = true
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("edit_series_tags_button")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Label, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Edit Series & Tags", fontWeight = FontWeight.SemiBold)
                    }

                    OutlinedButton(
                        onClick = {
                            val idToRemove = targetCoverItemId
                            showCoverOptionsDialog = false
                            viewModel.repository.hideBookOrEbookId(idToRemove)
                            viewModel.books = viewModel.books.filterNot { it.id == idToRemove }
                            viewModel.ebooks = viewModel.ebooks.filterNot { it.id == idToRemove }
                            Toast.makeText(context, "Removed from shelf", Toast.LENGTH_SHORT).show()
                        },
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.DeleteOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Remove Book from Shelf")
                    }

                    OutlinedTextField(
                        value = liveCoverSearchQuery,
                        onValueChange = { liveCoverSearchQuery = it },
                        label = { Text("Search book title or author") },
                        singleLine = true,
                        trailingIcon = {
                            IconButton(onClick = { viewModel.searchOnlineCoverCandidates(liveCoverSearchQuery) }) {
                                Icon(Icons.Default.Search, contentDescription = "Search Covers", tint = MaterialTheme.colorScheme.primary)
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                showCoverOptionsDialog = false
                                customCoverLauncher.launch("image/*")
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Device Image", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }

                        OutlinedButton(
                            onClick = {
                                try {
                                    val encoded = URLEncoder.encode("$liveCoverSearchQuery book cover", "UTF-8")
                                    val webIntent = Intent(
                                        Intent.ACTION_VIEW,
                                        Uri.parse("https://www.google.com/search?tbm=isch&q=$encoded")
                                    )
                                    context.startActivity(webIntent)
                                } catch (t: Throwable) {
                                    Log.w(TAG, "Failed launching web image search", t)
                                }
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.Public, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Web Search", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }

                    HorizontalDivider()

                    if (viewModel.isSearchingCovers) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 28.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                                Spacer(Modifier.height(10.dp))
                                Text(
                                    text = "Searching Apple Books, Google Books & Open Library...",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    } else if (viewModel.coverSearchCandidates.isEmpty()) {
                        Text(
                            text = "No covers found for \"$liveCoverSearchQuery\". Edit the title above and tap the search icon, or use Web Search.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp)
                        )
                    } else {
                        Text(
                            text = "Tap a cover to apply:",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )

                        viewModel.coverSearchCandidates.chunked(2).forEach { rowItems ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                rowItems.forEach { candidate ->
                                    Card(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clickable {
                                                showCoverOptionsDialog = false
                                                Toast.makeText(context, "Applying high-res cover...", Toast.LENGTH_SHORT).show()
                                                viewModel.selectOnlineCoverCandidate(targetCoverItemId, candidate) {
                                                    Toast.makeText(context, "Cover updated!", Toast.LENGTH_SHORT).show()
                                                }
                                            },
                                        shape = RoundedCornerShape(12.dp),
                                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(8.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally
                                        ) {
                                            Image(
                                                bitmap = candidate.previewBitmap.asImageBitmap(),
                                                contentDescription = candidate.title,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .aspectRatio(1f)
                                                    .clip(RoundedCornerShape(8.dp))
                                            )
                                            Spacer(Modifier.height(6.dp))
                                            Text(
                                                text = candidate.title,
                                                style = MaterialTheme.typography.bodySmall,
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = candidate.source,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.primary,
                                                maxLines = 1
                                            )
                                        }
                                    }
                                }
                                if (rowItems.size == 1) {
                                    Spacer(modifier = Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showCoverOptionsDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    if (showEditSeriesTagsDialog && targetCoverItemId.isNotEmpty()) {
        val currentMeta = remember(targetCoverItemId, viewModel.customMetaRevision) {
            viewModel.getCustomMeta(targetCoverItemId)
        }
        val knownSeries = remember(viewModel.books, viewModel.ebooks, viewModel.customMetaRevision) {
            viewModel.allKnownSeriesNames()
        }
        val knownTags = remember(viewModel.customMetaRevision) {
            viewModel.allKnownTags()
        }
        EditSeriesAndTagsDialog(
            bookTitle = targetCoverBookTitle,
            detectedSeriesHint = targetCoverDetectedSeries,
            initialMeta = currentMeta,
            existingSeriesNames = knownSeries,
            existingLibraryTags = knownTags,
            onSave = { updatedMeta ->
                viewModel.saveCustomMeta(targetCoverItemId, updatedMeta)
                showEditSeriesTagsDialog = false
                Toast.makeText(context, "Series & tags saved!", Toast.LENGTH_SHORT).show()
            },
            onClearOverrides = {
                viewModel.clearCustomMeta(targetCoverItemId)
                showEditSeriesTagsDialog = false
                Toast.makeText(context, "Series & tag overrides cleared", Toast.LENGTH_SHORT).show()
            },
            onRemoveFromSeries = {
                viewModel.removeBookFromSeries(targetCoverItemId)
                showEditSeriesTagsDialog = false
                Toast.makeText(context, "Removed book from series", Toast.LENGTH_SHORT).show()
            },
            onDismiss = { showEditSeriesTagsDialog = false }
        )
    }

    if (showAddBookmarkPrompt) {
        AlertDialog(
            onDismissRequest = { showAddBookmarkPrompt = false },
            title = { Text(stringResource(R.string.add_bookmark)) },
            text = {
                OutlinedTextField(
                    value = newBookmarkNoteText,
                    onValueChange = { newBookmarkNoteText = it },
                    label = { Text(stringResource(R.string.bookmark_note_label)) },
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val trackIdx = player.currentMediaItemIndex.coerceAtLeast(0)
                    val chapterName = getChapterTitle(viewModel.chaptersList, viewModel.currentPosition, trackIdx)
                    viewModel.addBookmark(trackIdx, viewModel.currentPosition, chapterName, newBookmarkNoteText)
                    showAddBookmarkPrompt = false
                    newBookmarkNoteText = ""
                    Toast.makeText(context, "Bookmark Saved", Toast.LENGTH_SHORT).show()
                }) { Text(stringResource(R.string.save)) }
            },
            dismissButton = {
                TextButton(onClick = { showAddBookmarkPrompt = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    if (showViewDialog) {
        AlertDialog(
            onDismissRequest = { showViewDialog = false },
            title = { Text(stringResource(R.string.view_mode)) },
            text = {
                Column {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().clickable {
                            viewModel.updateViewMode("GRID")
                            showViewDialog = false
                        }.padding(vertical = 12.dp)
                    ) {
                        RadioButton(selected = viewModel.viewMode == "GRID", onClick = null)
                        Spacer(Modifier.width(12.dp))
                        Text(stringResource(R.string.grid_view))
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().clickable {
                            viewModel.updateViewMode("LIST")
                            showViewDialog = false
                        }.padding(vertical = 12.dp)
                    ) {
                        RadioButton(selected = viewModel.viewMode == "LIST", onClick = null)
                        Spacer(Modifier.width(12.dp))
                        Text(stringResource(R.string.list_view))
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showViewDialog = false }) { Text(stringResource(R.string.close)) } }
        )
    }

    if (showSortDialog) {
        AlertDialog(
            onDismissRequest = { showSortDialog = false },
            title = { Text(stringResource(R.string.sort_library_by)) },
            text = {
                Column {
                    val sortOptions = listOf(
                        "RECENT" to stringResource(R.string.sort_recent),
                        "TITLE" to stringResource(R.string.sort_title),
                        "AUTHOR" to stringResource(R.string.sort_author)
                    )
                    sortOptions.forEach { (key, label) ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth().clickable {
                                viewModel.updateSortBy(key)
                                showSortDialog = false
                            }.padding(vertical = 12.dp)
                        ) {
                            RadioButton(selected = viewModel.sortBy == key, onClick = null)
                            Spacer(Modifier.width(12.dp))
                            Text(label)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showSortDialog = false }) { Text(stringResource(R.string.close)) } }
        )
    }

    if (showAudioFXDialog) {
        AlertDialog(
            onDismissRequest = { showAudioFXDialog = false },
            title = { Text(stringResource(R.string.audio_fx)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(stringResource(R.string.volume_boost_title), fontWeight = FontWeight.Bold)
                            Text(
                                text = "Amplify quiet recordings (+9 dB)",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = viewModel.volumeBoostEnabled,
                            onCheckedChange = { enabled -> viewModel.setVolumeBoost(enabled) }
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(stringResource(R.string.trim_silence_title), fontWeight = FontWeight.Bold)
                            Text(
                                stringResource(R.string.trim_silence_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = viewModel.silenceTrimEnabled,
                            onCheckedChange = { enabled -> viewModel.setSilenceTrim(enabled) }
                        )
                    }

                    OutlinedButton(
                        onClick = { openSystemEqualizer() },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.Equalizer, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("System Equalizer")
                    }

                    HorizontalDivider()

                    Column {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(stringResource(R.string.voice_pitch), fontWeight = FontWeight.Bold)
                            Text(String.format(Locale.US, "%.2fx", viewModel.playbackPitch), color = MaterialTheme.colorScheme.primary)
                        }
                        Slider(
                            value = viewModel.playbackPitch,
                            onValueChange = { viewModel.updatePitch(round(it * 20f) / 20f) },
                            valueRange = 0.75f..1.25f
                        )
                    }

                    Column {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(stringResource(R.string.app_volume), fontWeight = FontWeight.Bold)
                            Text("${(viewModel.playerVolume * 100).toInt()}%", color = MaterialTheme.colorScheme.primary)
                        }
                        Slider(
                            value = viewModel.playerVolume,
                            onValueChange = { vol ->
                                viewModel.playerVolume = vol
                                player.volume = vol
                            },
                            valueRange = 0.1f..1.0f
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.updatePitch(1.0f)
                    viewModel.playerVolume = 1.0f
                    player.volume = 1.0f
                }) { Text(stringResource(R.string.reset_pitch_vol)) }
            },
            dismissButton = { TextButton(onClick = { showAudioFXDialog = false }) { Text(stringResource(R.string.done)) } }
        )
    }

    if (showSettingsDialog) {
        AlertDialog(
            onDismissRequest = { showSettingsDialog = false },
            title = { Text(stringResource(R.string.settings)) },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Dynamic Cover Theme", fontWeight = FontWeight.Bold)
                            Text(
                                "Match UI colors to the active book's cover art",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = dynamicThemeEnabled,
                            onCheckedChange = { onToggleDynamicTheme(it) }
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Keep Screen Awake", fontWeight = FontWeight.Bold)
                            Text(
                                "Keep screen on while reading eBooks or in Car Mode",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = viewModel.keepScreenAwake,
                            onCheckedChange = { viewModel.setKeepScreenAwakeEnabled(it) }
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                            Text("Volume-key page turning", fontWeight = FontWeight.Bold)
                            Text(
                                "Use Volume Down for next page and Volume Up for previous page while reading eBooks",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = viewModel.volumeKeyPageTurnEnabled,
                            onCheckedChange = { viewModel.updateVolumeKeyPageTurnEnabled(it) },
                            modifier = Modifier.testTag("volume_key_page_turn_switch")
                        )
                    }

                    HorizontalDivider()

                    Column {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(stringResource(R.string.skip_interval_label), fontWeight = FontWeight.Bold)
                            Text("${viewModel.skipIntervalSeconds}s", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                        }
                        Slider(
                            value = viewModel.skipIntervalSeconds.toFloat(),
                            onValueChange = {
                                val newVal = round(it).toInt()
                                viewModel.updateSkipInterval(newVal)
                            },
                            valueRange = 5f..60f,
                            steps = 10
                        )
                    }

                    HorizontalDivider()

                    Text(
                        text = "Library & Cover Management",
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )

                    OutlinedButton(
                        onClick = {
                            showSettingsDialog = false
                            if (!hasAllFilesAccess()) {
                                showAllFilesPermissionPrompt = true
                            }
                            triggerAutoScanWithPermission()
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.LibraryMusic, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.scan_device_audiobooks))
                    }

                    OutlinedButton(
                        onClick = {
                            showSettingsDialog = false
                            epubFilePicker.launch(arrayOf("*/*"))
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.FileOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Import eBook File(s)")
                    }

                    OutlinedButton(
                        onClick = {
                            showSettingsDialog = false
                            folderPicker.launch(null)
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.select_audiobook_folder))
                    }

                    OutlinedButton(
                        onClick = {
                            showSettingsDialog = false
                            Toast.makeText(context, "Searching online for missing covers...", Toast.LENGTH_SHORT).show()
                            viewModel.autoFillMissingCovers { count ->
                                Toast.makeText(context, "Updated $count book cover(s)", Toast.LENGTH_SHORT).show()
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.ImageSearch, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            if (viewModel.isBatchFetchingCovers) "Finding Missing Covers..."
                            else "Auto-Find Missing Covers"
                        )
                    }

                    HorizontalDivider()

                    var geminiKeyDraft by remember(showSettingsDialog, viewModel.geminiApiKey) {
                        mutableStateOf(viewModel.geminiApiKey)
                    }
                    var showGeminiKeyPlain by remember(showSettingsDialog) { mutableStateOf(false) }

                    Text(
                        text = "Gemini AI (Optional)",
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )

                    Text(
                        text = "Stored only on this device (never included in backups). Used only to group book series and detect missing titles from titles & authors.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    OutlinedTextField(
                        value = geminiKeyDraft,
                        onValueChange = { next ->
                            geminiKeyDraft = next
                            viewModel.saveGeminiApiKey(next)
                        },
                        label = { Text("Gemini API Key") },
                        placeholder = { Text("Paste your free Gemini API key") },
                        singleLine = true,
                        visualTransformation = if (showGeminiKeyPlain) {
                            VisualTransformation.None
                        } else {
                            PasswordVisualTransformation()
                        },
                        trailingIcon = {
                            IconButton(onClick = { showGeminiKeyPlain = !showGeminiKeyPlain }) {
                                Icon(
                                    imageVector = if (showGeminiKeyPlain) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                    contentDescription = if (showGeminiKeyPlain) "Hide API key" else "Show API key"
                                )
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_gemini_api_key_input")
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (geminiKeyDraft.isNotBlank()) {
                            OutlinedButton(
                                onClick = {
                                    geminiKeyDraft = ""
                                    viewModel.clearGeminiApiKey()
                                    Toast.makeText(context, "Gemini API key cleared", Toast.LENGTH_SHORT).show()
                                },
                                modifier = Modifier.testTag("settings_gemini_api_key_clear")
                            ) {
                                Text("Clear")
                            }
                        }

                        Button(
                            onClick = {
                                viewModel.saveGeminiApiKey(geminiKeyDraft)
                                viewModel.organizeSeriesWithAi { msg ->
                                    Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                                }
                            },
                            enabled = !viewModel.isOrganizingSeriesWithAi,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("settings_organize_series_ai_button")
                        ) {
                            if (viewModel.isOrganizingSeriesWithAi) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                                Spacer(Modifier.width(8.dp))
                                Text("Organizing...")
                            } else {
                                Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Organize Series with AI")
                            }
                        }
                    }

                    HorizontalDivider()

                    Text(
                        text = "Backup & Restore",
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )

                    OutlinedButton(
                        onClick = {
                            showSettingsDialog = false
                            val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
                            exportBackupLauncher.launch("Fablewood_Backup_$stamp.zip")
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.Backup, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Export Library Backup (.zip)")
                    }

                    OutlinedButton(
                        onClick = {
                            showSettingsDialog = false
                            importBackupLauncher.launch(arrayOf("application/zip", "application/octet-stream", "*/*"))
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.Restore, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Import Library Backup (.zip)")
                    }

                    // Item 8: One sentence on DRM vs supported formats
                    Text(
                        text = "Audible AAX and Kindle KFX cannot be played because of DRM, whereas Libro.fm M4B, MP3, EPUB, PDF, and CBZ can.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = { TextButton(onClick = { showSettingsDialog = false }) { Text(stringResource(R.string.close)) } }
        )
    }

    if (showAnalyticsDialog) {
        AlertDialog(
            onDismissRequest = { showAnalyticsDialog = false },
            title = { Text(stringResource(R.string.listening_stats)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Total Listen Time: ${formatTime(viewModel.totalListenMs)}")
                    Text("Completed Audiobooks: ${viewModel.completedBooksCount}")
                    Text("Audiobooks in Library: ${viewModel.books.size}")
                    Text("eBooks in Library: ${viewModel.ebooks.size}")
                }
            },
            confirmButton = { TextButton(onClick = { showAnalyticsDialog = false }) { Text(stringResource(R.string.close)) } }
        )
    }

    if (showSpeedDialog) {
        AlertDialog(
            onDismissRequest = { showSpeedDialog = false },
            title = { Text(stringResource(R.string.playback_speed)) },
            text = {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = String.format(Locale.US, "%.2fx", viewModel.playbackSpeed),
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold
                    )
                    Slider(
                        value = viewModel.playbackSpeed,
                        onValueChange = {
                            val stepped = (round(it * 20f) / 20f).coerceIn(0.5f, 3.0f)
                            viewModel.updateSpeed(stepped)
                        },
                        valueRange = 0.5f..3.0f
                    )
                    val presets = listOf(1.0f, 1.25f, 1.5f, 2.0f, 2.5f, 3.0f)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        presets.take(3).forEach { preset ->
                            TextButton(onClick = { viewModel.updateSpeed(preset) }) {
                                Text(String.format(Locale.US, "%.2gx", preset))
                            }
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        presets.drop(3).forEach { preset ->
                            TextButton(onClick = { viewModel.updateSpeed(preset) }) {
                                Text(String.format(Locale.US, "%.2gx", preset))
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showSpeedDialog = false }) { Text(stringResource(R.string.close)) } }
        )
    }

    if (showChaptersDialog) {
        AlertDialog(
            onDismissRequest = { showChaptersDialog = false },
            title = { Text("Chapters (${viewModel.chaptersList.size})") },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    viewModel.chaptersList.forEachIndexed { idx, chap ->
                        val isCurrent = idx == currentChapterIndex
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth().clickable {
                                binder.seekAndPersist(chap.trackIndex, chap.startMs)
                                showChaptersDialog = false
                            }.padding(vertical = 12.dp)
                        ) {
                            if (isCurrent) {
                                Box(modifier = Modifier.size(8.dp).background(MaterialTheme.colorScheme.primary, shape = CircleShape))
                            } else {
                                Spacer(Modifier.width(8.dp))
                            }
                            Spacer(Modifier.width(16.dp))
                            Column {
                                Text(chap.title, fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal)
                                val timeSubtitle = if (chap.durationMs > 0L) {
                                    "${formatTime(chap.startMs)} • ${formatTime(chap.durationMs)}"
                                } else {
                                    formatTime(chap.startMs)
                                }
                                Text(
                                    text = timeSubtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                    if (viewModel.chaptersList.isEmpty()) {
                        Text(stringResource(R.string.no_chapters_found), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showChaptersDialog = false }) { Text(stringResource(R.string.close)) } }
        )
    }

    if (showBookmarksDialog) {
        AlertDialog(
            onDismissRequest = { showBookmarksDialog = false },
            title = { Text(stringResource(R.string.bookmarks)) },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    viewModel.currentBookBookmarks.forEach { bm ->
                        Row(
                            modifier = Modifier.fillMaxWidth().clickable {
                                binder.seekAndPersist(bm.trackIndex, bm.positionMs)
                                showBookmarksDialog = false
                            }.padding(vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(bm.chapterTitle, fontWeight = FontWeight.Bold)
                                Text(formatTime(bm.positionMs), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                                if (bm.note.isNotEmpty()) {
                                    Text(bm.note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            IconButton(onClick = { viewModel.deleteBookmark(bm.id) }) {
                                Icon(Icons.Default.Delete, contentDescription = "Delete Bookmark", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                    if (viewModel.currentBookBookmarks.isEmpty()) {
                        Text(stringResource(R.string.no_bookmarks_yet), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    showBookmarksDialog = false
                    showAddBookmarkPrompt = true
                }) { Text(stringResource(R.string.add_bookmark_btn)) }
            },
            dismissButton = { TextButton(onClick = { showBookmarksDialog = false }) { Text(stringResource(R.string.close)) } }
        )
    }

    if (showSleepMenu) {
        AlertDialog(
            onDismissRequest = { showSleepMenu = false },
            title = { Text(stringResource(R.string.sleep_timer)) },
            text = {
                Column {
                    listOf(15, 30, 45, 60).forEach { mins ->
                        TextButton(
                            onClick = {
                                viewModel.startTimedSleep(mins)
                                binder.sendCustomBundleCommand(
                                    AudiobookPlaybackService.ACTION_START_TIMED_SLEEP,
                                    Bundle().apply { putInt(AudiobookPlaybackService.KEY_SLEEP_MINUTES, mins) }
                                )
                                showSleepMenu = false
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("$mins Minutes") }
                    }
                    TextButton(
                        onClick = {
                            viewModel.startEndOfChapterSleep()
                            binder.sendCustomBundleCommand(AudiobookPlaybackService.ACTION_START_EOC_SLEEP, Bundle.EMPTY)
                            showSleepMenu = false
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(stringResource(R.string.end_of_chapter)) }
                    if (viewModel.sleepTimerActive) {
                        TextButton(
                            onClick = {
                                viewModel.cancelSleepTimer()
                                binder.sendCustomBundleCommand(AudiobookPlaybackService.ACTION_CANCEL_SLEEP, Bundle.EMPTY)
                                showSleepMenu = false
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text(stringResource(R.string.cancel_timer), color = MaterialTheme.colorScheme.error) }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showSleepMenu = false }) { Text(stringResource(R.string.close)) } }
        )
    }
}

fun calculateSmartRewindPos(
    savedPos: Long,
    lastPauseTime: Long,
    nowMs: Long = System.currentTimeMillis()
): Long {
    if (lastPauseTime <= 0L || savedPos <= 0L) return savedPos.coerceAtLeast(0L)
    val elapsedMs = (nowMs - lastPauseTime).coerceAtLeast(0L)
    val hoursSincePause = elapsedMs / (1000L * 60L * 60L)
    val rewindMs = when {
        hoursSincePause < 2L -> 0L
        hoursSincePause < 24L -> 15_000L
        else -> 30_000L
    }
    return (savedPos - rewindMs).coerceAtLeast(0L)
}

fun getCurrentChapterIndex(chapters: List<Chapter>, currentPosMs: Long, trackIndex: Int): Int {
    if (chapters.isEmpty()) return 0
    val idx = chapters.indexOfLast {
        it.trackIndex < trackIndex || (it.trackIndex == trackIndex && currentPosMs >= it.startMs)
    }
    return if (idx >= 0) idx else 0
}

fun getCurrentChapter(chapters: List<Chapter>, currentPosMs: Long, trackIndex: Int): Chapter? {
    if (chapters.isEmpty()) return null
    return chapters[getCurrentChapterIndex(chapters, currentPosMs, trackIndex)]
}

fun getChapterTitle(chapters: List<Chapter>, currentPosMs: Long, trackIndex: Int): String {
    return getCurrentChapter(chapters, currentPosMs, trackIndex)?.title ?: "Chapter 1"
}
// END OF FILE