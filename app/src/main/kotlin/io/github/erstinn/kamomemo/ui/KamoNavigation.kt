package io.github.erstinn.kamomemo.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.activity.result.contract.ActivityResultContracts.TakePicture
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import io.github.erstinn.kamomemo.Services
import io.github.erstinn.kamomemo.copyToClipboard
import io.github.erstinn.kamomemo.data.ScanWithWords
import io.github.erstinn.kamomemo.data.Settings
import io.github.erstinn.kamomemo.ocr.Pictures
import io.github.erstinn.kamomemo.pc.PcResult
import io.github.erstinn.kamomemo.ui.history.HistoryScreen
import io.github.erstinn.kamomemo.ui.scan.EditScreen
import io.github.erstinn.kamomemo.ui.scan.Message
import io.github.erstinn.kamomemo.ui.scan.ScanActions
import io.github.erstinn.kamomemo.ui.scan.ScanScreen
import io.github.erstinn.kamomemo.ui.scan.ScanViewModel
import io.github.erstinn.kamomemo.ui.settings.AboutScreen
import io.github.erstinn.kamomemo.ui.settings.KnownWordsScreen
import io.github.erstinn.kamomemo.ui.settings.SettingsActions
import io.github.erstinn.kamomemo.ui.settings.SettingsScreen
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private object Routes {
    const val SCAN = "scan"
    const val EDIT = "edit"
    const val HISTORY = "history"
    const val SETTINGS = "settings"
    const val KNOWN = "known"
    const val ABOUT = "about"
}

@Composable
fun KamoNavigation(services: Services, scan: ScanViewModel, shares: StateFlow<Int>) {
    val navigation = rememberNavController()
    val snackbars = remember { SnackbarHostState() }
    val shared by shares.collectAsStateWithLifecycle()
    var shown by rememberSaveable { mutableStateOf(shared) }

    LaunchedEffect(shared) {
        if (shared != shown) navigation.popBackStack(Routes.SCAN, inclusive = false)
        shown = shared
    }
    LaunchedEffect(scan) {
        // A new message replaces the one on screen.
        scan.messages.collectLatest { message ->
            val visuals = PondSnackbarVisuals(message.text, message.action, message.kind == Message.Kind.SUCCESS)
            if (snackbars.showSnackbar(visuals) == SnackbarResult.ActionPerformed) {
                if (message.action == ScanViewModel.SETTINGS) navigation.open(Routes.SETTINGS) else message.onAction()
            }
        }
    }

    NavHost(navigation, startDestination = Routes.SCAN) {
        composable(Routes.SCAN) { ScanRoute(scan, navigation, snackbars) }
        composable(Routes.EDIT) {
            val state by scan.state.collectAsStateWithLifecycle()
            val image by scan.image.collectAsStateWithLifecycle()
            if (state.scanId != null) {
                EditScreen(
                    text = state.text,
                    image = image,
                    onDone = {
                        scan.setText(it)
                        navigation.popBackStack()
                    },
                    onCancel = { navigation.popBackStack() },
                )
            }
        }
        composable(Routes.HISTORY) { HistoryRoute(services, scan, navigation) }
        composable(Routes.SETTINGS) { SettingsRoute(services, scan, navigation, snackbars) }
        composable(Routes.KNOWN) {
            val words by services.scans.knownWords.collectAsStateWithLifecycle(emptyList())
            val scope = rememberCoroutineScope()
            KnownWordsScreen(words, { scope.launch { services.scans.forgetKnown(it.wordKey) } }, { navigation.popBackStack() })
        }
        composable(Routes.ABOUT) {
            val date by produceState<String?>(null) { value = runCatching { services.vocabulary.jmdictDate() }.getOrNull() }
            AboutScreen(date) { navigation.popBackStack() }
        }
    }

    val confirm by scan.confirm.collectAsStateWithLifecycle()
    confirm?.let { HostKeyDialog(it, scan::answerConfirmation) }
}

/** Ignores a second tap while the screen is still opening. */
private fun NavHostController.open(route: String) = navigate(route) { launchSingleTop = true }

@Composable
private fun ScanRoute(scan: ScanViewModel, navigation: NavHostController, snackbars: SnackbarHostState) {
    val context = LocalContext.current
    val state by scan.state.collectAsStateWithLifecycle()

    val camera = rememberLauncherForActivityResult(TakePicture()) { taken ->
        if (taken) {
            val photo = photoFile(context)
            scan.read(context.contentResolver, photoUri(context)) { photo.delete() }
        }
    }
    val gallery = rememberLauncherForActivityResult(PickVisualMedia()) { uri: Uri? ->
        if (uri != null) scan.read(context.contentResolver, uri)
    }
    BackHandler(state.scanId != null || state.reading) { scan.back() }

    ScanScreen(
        state,
        ScanActions(
            takePhoto = { camera.launch(photoUri(context)) },
            pickImage = { gallery.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) },
            openHistory = { navigation.open(Routes.HISTORY) },
            openSettings = { navigation.open(Routes.SETTINGS) },
            close = scan::close,
            edit = { navigation.open(Routes.EDIT) },
            setMode = scan::setMode,
            toggle = scan::toggle,
            split = scan::split,
            merge = scan::merge,
            markKnown = scan::markKnown,
            copy = {
                context.copyToClipboard(it)
                scan.copied()
            },
            copyToPc = scan::copyToPc,
        ),
        snackbars,
    )
}

private fun photoFile(context: Context) = File(context.cacheDir, "camera/photo.jpg").apply { parentFile?.mkdirs() }

private fun photoUri(context: Context): Uri =
    FileProvider.getUriForFile(context, "${context.packageName}.files", photoFile(context))

@Composable
private fun HistoryRoute(services: Services, scan: ScanViewModel, navigation: NavHostController) {
    val scope = rememberCoroutineScope()
    var query by rememberSaveable { mutableStateOf("") }
    val scans by remember(query) { services.scans.search(query) }
        .collectAsStateWithLifecycle<List<ScanWithWords>?>(null)
    // Keep the old results until the new ones are there, so that the list does not flicker.
    var latest by remember { mutableStateOf<List<ScanWithWords>?>(null) }
    LaunchedEffect(scans) { scans?.let { latest = it } }

    HistoryScreen(
        query = query,
        scans = scans ?: latest,
        onQuery = { query = it },
        onOpen = {
            scan.openScan(it)
            navigation.popBackStack()
        },
        onDelete = { scope.launch { services.scans.delete(it) } },
        onDeleteAll = { scope.launch { services.scans.deleteAll() } },
        onBack = { navigation.popBackStack() },
        thumbnail = { id ->
            withContext(Dispatchers.IO) { services.scans.image(id)?.let { Pictures.decode(it, width = 240) }?.asImageBitmap() }
        },
    )
}

@Composable
private fun SettingsRoute(services: Services, scan: ScanViewModel, navigation: NavHostController, snackbars: SnackbarHostState) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings by services.settings.settings.collectAsStateWithLifecycle<Settings?>(null)
    val known by services.scans.knownWords.collectAsStateWithLifecycle(emptyList())
    val state by scan.state.collectAsStateWithLifecycle()
    // The text fields take their first value from the settings, so wait for them.
    val current = settings ?: return
    SettingsScreen(
        current,
        known.size,
        state.sending,
        SettingsActions(
            back = { navigation.popBackStack() },
            setLevel = { scope.launch { services.settings.setLevel(it) } },
            setShowUnlisted = { scope.launch { services.settings.setShowUnlisted(it) } },
            openKnownWords = { navigation.open(Routes.KNOWN) },
            setTarget = { scope.launch { services.settings.setTarget(it) } },
            createKey = { scope.launch { services.pc.createKey() } },
            copy = context::copyToClipboard,
            share = { context.share(it) },
            sendTest = scan::sendTestText,
            forgetHostKey = { scope.launch { services.settings.unpin() } },
            openAbout = { navigation.open(Routes.ABOUT) },
        ),
        snackbars,
    )
}

private fun Context.share(text: String) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    startActivity(Intent.createChooser(send, null))
}

@Composable
private fun HostKeyDialog(question: PcResult.ConfirmHostKey, onAnswer: (Boolean) -> Unit) {
    val file = when (question.hostKey.type) {
        "ssh-ed25519" -> "ssh_host_ed25519_key.pub"
        "ssh-rsa" -> "ssh_host_rsa_key.pub"
        else -> "ssh_host_ecdsa_key.pub"
    }
    PondDialog("Is this your PC?", "It matches", { onAnswer(true) }, { onAnswer(false) }) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val body = MaterialTheme.typography.bodyMedium
            val code = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)
            Text("This is the first connection to ${question.target.host}. Its key has this fingerprint:", style = body)
            Text(question.hostKey.fingerprint, style = code)
            Text("Compare it with what this prints on the PC:", style = body)
            Text("ssh-keygen -lf /etc/ssh/$file", style = code)
            Text("Nothing has been sent yet. The key is remembered, and any other key is refused from then on.", style = body)
        }
    }
}
