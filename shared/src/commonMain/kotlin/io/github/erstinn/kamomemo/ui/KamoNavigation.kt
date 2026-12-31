package io.github.erstinn.kamomemo.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import androidx.savedstate.read
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import io.github.erstinn.kamomemo.Services
import io.github.erstinn.kamomemo.data.ScanWithWords
import io.github.erstinn.kamomemo.data.ComputerSystem
import io.github.erstinn.kamomemo.data.Settings
import io.github.erstinn.kamomemo.ocr.decodeThumbnail
import io.github.erstinn.kamomemo.pc.PcResult
import io.github.erstinn.kamomemo.rememberPicturePickers
import io.github.erstinn.kamomemo.rememberTextActions
import io.github.erstinn.kamomemo.ui.history.HistoryScreen
import io.github.erstinn.kamomemo.ui.scan.EditScreen
import io.github.erstinn.kamomemo.ui.scan.Message
import io.github.erstinn.kamomemo.ui.scan.ScanActions
import io.github.erstinn.kamomemo.ui.scan.ScanScreen
import io.github.erstinn.kamomemo.ui.scan.ScanViewModel
import io.github.erstinn.kamomemo.ui.settings.AboutScreen
import io.github.erstinn.kamomemo.ui.settings.ComputerActions
import io.github.erstinn.kamomemo.ui.settings.ComputerScreen
import io.github.erstinn.kamomemo.ui.settings.KnownWordsScreen
import io.github.erstinn.kamomemo.ui.settings.SettingsActions
import io.github.erstinn.kamomemo.ui.settings.SettingsScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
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
    const val COMPUTER = "computer/{id}"

    fun computer(id: Int) = "computer/$id"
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
                val opens = message.opens
                if (opens == null) message.onAction() else navigation.open(opens.computer?.let(Routes::computer) ?: Routes.SETTINGS)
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
                    found = state.corrections,
                    image = image,
                    onDone = { text, corrections ->
                        scan.setText(text, corrections)
                        navigation.popBackStack()
                    },
                    onCancel = { navigation.popBackStack() },
                )
            }
        }
        composable(Routes.HISTORY) { HistoryRoute(services, scan, navigation) }
        composable(Routes.SETTINGS) { SettingsRoute(services, navigation, snackbars) }
        composable(Routes.COMPUTER, listOf(navArgument("id") { type = NavType.IntType })) { entry ->
            val id = entry.arguments?.read { getInt("id") } ?: return@composable
            ComputerRoute(id, services, scan, navigation, snackbars)
        }
        composable(Routes.KNOWN) {
            val words by services.scans.knownWords.collectAsStateWithLifecycle(emptyList())
            val scope = rememberCoroutineScope()
            KnownWordsScreen(words, { scope.launch { services.scans.forgetKnown(it.wordKey) } }, { navigation.popBackStack() })
        }
        composable(Routes.ABOUT) {
            val date by produceState<String?>(null) { value = runCatching { services.vocabulary.jmdictDate() }.getOrNull() }
            AboutScreen(services.version, date) { navigation.popBackStack() }
        }
    }

    val confirm by scan.confirm.collectAsStateWithLifecycle()
    confirm?.let { HostKeyDialog(it, scan::answerConfirmation) }
}

/** Ignores a second tap while the screen is still opening. */
private fun NavHostController.open(route: String) = navigate(route) { launchSingleTop = true }

@Composable
private fun ScanRoute(scan: ScanViewModel, navigation: NavHostController, snackbars: SnackbarHostState) {
    val text = rememberTextActions()
    val pictures = rememberPicturePickers(scan::read)
    val state by scan.state.collectAsStateWithLifecycle()

    NavigationBackHandler(
        rememberNavigationEventState(NavigationEventInfo.None),
        isBackEnabled = state.scanId != null || state.reading,
        onBackCompleted = scan::back,
    )

    ScanScreen(
        state,
        ScanActions(
            takePhoto = pictures.takePhoto,
            pickImage = pictures.choosePicture,
            stop = scan::back,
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
                text.copy(it)
                scan.copied()
            },
            copyTo = scan::copyTo,
        ),
        snackbars,
    )
}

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
            withContext(Dispatchers.IO) { services.scans.image(id)?.let { decodeThumbnail(it, width = 240) } }
        },
    )
}

@Composable
private fun SettingsRoute(services: Services, navigation: NavHostController, snackbars: SnackbarHostState) {
    val scope = rememberCoroutineScope()
    val settings by services.settings.settings.collectAsStateWithLifecycle<Settings?>(null)
    val known by services.scans.knownWords.collectAsStateWithLifecycle(emptyList())
    val current = settings ?: return
    SettingsScreen(
        current,
        known.size,
        SettingsActions(
            back = { navigation.popBackStack() },
            setLevel = { scope.launch { services.settings.setLevel(it) } },
            setShowUnlisted = { scope.launch { services.settings.setShowUnlisted(it) } },
            setOrientation = { scope.launch { services.settings.setOrientation(it) } },
            openKnownWords = { navigation.open(Routes.KNOWN) },
            openComputer = { navigation.open(Routes.computer(it)) },
            addComputer = { scope.launch { navigation.open(Routes.computer(services.settings.addComputer(it))) } },
            createKey = { scope.launch { services.pc.createKey() } },
            openAbout = { navigation.open(Routes.ABOUT) },
        ),
        snackbars,
    )
}

@Composable
private fun ComputerRoute(id: Int, services: Services, scan: ScanViewModel, navigation: NavHostController, snackbars: SnackbarHostState) {
    val text = rememberTextActions()
    val scope = rememberCoroutineScope()
    val settings by services.settings.settings.collectAsStateWithLifecycle<Settings?>(null)
    val state by scan.state.collectAsStateWithLifecycle()
    // The text fields take their first value from the settings, so wait for them.
    val current = settings ?: return
    ComputerScreen(
        current.computers.find { it.id == id } ?: return,
        current.publicKey,
        state.sending,
        ComputerActions(
            back = { navigation.popBackStack() },
            change = { scope.launch { services.settings.changeComputer(id, it) } },
            remove = {
                navigation.popBackStack()
                scan.removeComputer(id)
            },
            createKey = { scope.launch { services.pc.createKey() } },
            copy = text.copy,
            share = text.share,
            sendTest = { scan.sendTestText(id) },
        ),
        snackbars,
    )
}

@Composable
private fun HostKeyDialog(question: PcResult.ConfirmHostKey, onAnswer: (Boolean) -> Unit) {
    val file = when (question.hostKey.type) {
        "ssh-ed25519" -> "ssh_host_ed25519_key.pub"
        "ssh-rsa" -> "ssh_host_rsa_key.pub"
        else -> "ssh_host_ecdsa_key.pub"
    }
    val computer = question.computer
    val folder = if (computer.system == ComputerSystem.WINDOWS) "C:\\ProgramData\\ssh\\" else "/etc/ssh/"
    PondDialog("Is this really ${computer.name}?", "It matches", { onAnswer(true) }, { onAnswer(false) }) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val body = MaterialTheme.typography.bodyMedium
            val code = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)
            Text("This is the first connection to ${computer.target.host}. Its key has this fingerprint:", style = body)
            Text(question.hostKey.fingerprint, style = code)
            Text("Compare it with what this prints on the computer:", style = body)
            Text("ssh-keygen -lf $folder$file", style = code)
            Text("Nothing has been sent yet. The key is remembered, and any other key is refused from then on.", style = body)
        }
    }
}
