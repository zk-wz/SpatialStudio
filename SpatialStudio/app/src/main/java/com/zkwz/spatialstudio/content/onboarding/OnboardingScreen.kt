package com.zkwz.spatialstudio.content.onboarding

import android.content.Intent
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.ButtonDefaults
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.platform.LocalAudioEffectPlayer
import com.pico.spatial.ui.platform.SpatialSoundEffect
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator
import com.zkwz.spatialstudio.R
import com.zkwz.spatialstudio.content.rememberMicrophoneRequest
import com.zkwz.spatialstudio.content.tools.RootfsInstallPhase
import com.zkwz.spatialstudio.platform.AppGraph
import com.zkwz.spatialstudio.rootfs.RootfsState
import com.zkwz.spatialstudio.storage.permissionActivityResults
import com.zkwz.spatialstudio.storage.openFileAccessSettings
import java.util.UUID
import kotlinx.coroutines.delay

private const val WELCOME = 0
private const val ACCOUNT = 1
private const val FIRST_EXPLANATION = 2
private const val PAGE_COUNT = 3
private const val FINAL = FIRST_EXPLANATION + PAGE_COUNT

private val OnboardingSuccess = Color(0xFF35C76B) // design-style: fixed-figma-color onboarding-success

/** First-run tour in a material-free WindowContainer: text overlays the environment. */
@Composable
fun OnboardingPage(graph: AppGraph, store: OnboardingStore) {
    val rootfs by graph.rootfsManager.snapshot.collectAsStateWithLifecycle()
    val install by graph.tools.rootfsInstall.snapshot.collectAsStateWithLifecycle()
    val ready = rootfs.state == RootfsState.READY && install.canContinue
    var step by rememberSaveable { mutableIntStateOf(WELCOME) }
    var started by remember { mutableStateOf(install.phase !in setOf(RootfsInstallPhase.IDLE, RootfsInstallPhase.CONFIRMATION, RootfsInstallPhase.SUCCEEDED)) }
    val audio = LocalAudioEffectPlayer.current
    val navigator = LocalSpatialNavigator.current
    var sounded by remember { mutableStateOf(false) }
    var progressExpanded by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(install.request, install.phase) {
        if (install.phase == RootfsInstallPhase.UPDATE_DEFERRED) {
            if (ready) {
                store.markCompleted()
                navigator.openWindowContainer("launcher", tag = "management")
                navigator.closeWindowContainer("onboarding-ui", tag = "tour")
            } else {
                started = false
                step = WELCOME
            }
        } else if (install.update != null && install.running) started = true
    }

    var createAccount by rememberSaveable { mutableStateOf(false) }
    var requestingFileAccess by rememberSaveable { mutableStateOf(false) }

    fun begin() {
        if (started) return
        step = FIRST_EXPLANATION
        started = true
        if (ready) return
        val workflow = graph.tools.rootfsInstall
        if (rootfs.state == RootfsState.READY) {
            workflow.prepareExisting()
            return
        }
        when (workflow.snapshot.value.phase) {
            RootfsInstallPhase.CONFIRMATION -> workflow.confirm(workflow.snapshot.value.request)
            RootfsInstallPhase.PREPARE_FAILED -> workflow.prepareExisting()
            RootfsInstallPhase.IDLE, RootfsInstallPhase.FAILED,
            RootfsInstallPhase.CANCELLED, RootfsInstallPhase.SUCCEEDED -> {
                workflow.request()
                workflow.confirm(workflow.snapshot.value.request)
            }
            else -> Unit
        }
    }

    fun continueFromWelcome() {
        if (started || createAccount) return
        if (rootfs.state == RootfsState.READY) begin() else createAccount = true
    }

    val context = LocalContext.current
    var requestingMicrophone by rememberSaveable { mutableStateOf(false) }
    val requestMicrophone = rememberMicrophoneRequest(graph.microphone) {
        requestingMicrophone = false
        continueFromWelcome()
    }

    fun afterFiles() {
        graph.microphone.refresh()
        if (!graph.microphone.granted.value) {
            requestingMicrophone = true
            if (requestMicrophone()) return
            requestingMicrophone = false
        }
        continueFromWelcome()
    }

    val fileAccessRegistry = remember(context) { context.permissionActivityResults() }
    val fileAccessRequestKey = rememberSaveable { "onboarding-file-access:${UUID.randomUUID()}" }
    var fileAccessLauncher by remember { mutableStateOf<ActivityResultLauncher<Intent>?>(null) }
    val onFileAccessReturn by rememberUpdatedState<() -> Unit> {
        if (requestingFileAccess) {
            requestingFileAccess = false
            graph.fileAccess.refresh()
            afterFiles()
        }
    }
    DisposableEffect(fileAccessRegistry, fileAccessRequestKey) {
        val launcher = fileAccessRegistry?.register(fileAccessRequestKey, ActivityResultContracts.StartActivityForResult()) {
            onFileAccessReturn()
        }
        fileAccessLauncher = launcher
        onDispose {
            launcher?.unregister()
            fileAccessLauncher = null
        }
    }

    fun startWelcome() {
        if (started || createAccount || requestingFileAccess || requestingMicrophone) return
        if (rootfs.state == RootfsState.ABSENT) {
            graph.fileAccess.refresh()
            if (!graph.fileAccess.snapshot.value.granted) {
                val launcher = fileAccessLauncher
                if (launcher == null) {
                    graph.fileAccess.requestAccess()
                } else {
                    requestingFileAccess = true
                    if (openFileAccessSettings(context.packageName) { launcher.launch(it) }) return
                    requestingFileAccess = false
                }
            }
            afterFiles()
        } else continueFromWelcome()
    }

    fun retry() {
        val workflow = graph.tools.rootfsInstall
        when (workflow.snapshot.value.phase) {
            RootfsInstallPhase.PREPARE_FAILED -> workflow.prepareExisting()
            RootfsInstallPhase.REFRESH_FAILED -> workflow.retryRefresh()
            RootfsInstallPhase.FAILED, RootfsInstallPhase.CANCELLED -> {
                workflow.request()
                workflow.confirm(workflow.snapshot.value.request)
            }
            else -> Unit
        }
    }

    LaunchedEffect(started, step) {
        if (!started || step != WELCOME) return@LaunchedEffect
        delay(1020)
        step = FIRST_EXPLANATION
    }

    LaunchedEffect(step, ready) {
        if (step == FINAL && ready && !sounded) {
            sounded = true
            audio.playSystem(SpatialSoundEffect.StateSuccess)
        }
    }

    val failed = started && !ready && (
        install.phase == RootfsInstallPhase.FAILED ||
            install.phase == RootfsInstallPhase.CANCELLED ||
            install.phase == RootfsInstallPhase.PREPARE_FAILED ||
            install.phase == RootfsInstallPhase.REFRESH_FAILED
        )

    val density = LocalDensity.current
    var panelHeight by remember { mutableStateOf(0.dp) }
    val showingProgress = !createAccount && started && !ready && !failed && install.running && install.phase != RootfsInstallPhase.RESETTING
    val progressInset = if (showingProgress) panelHeight + 48.dp else 72.dp
    val currentPage = if (createAccount) ACCOUNT else if (!started) WELCOME else step
    PicoTheme {
        Box(Modifier.fillMaxSize()) {
            AnimatedContent(
                targetState = currentPage,
                transitionSpec = {
                    val direction = if (targetState > initialState) 1 else -1
                    (slideInHorizontally(tween(420, easing = FastOutSlowInEasing)) { direction * it } + fadeIn(tween(220)))
                        .togetherWith(slideOutHorizontally(tween(420, easing = FastOutSlowInEasing)) { -direction * it } + fadeOut(tween(180)))
                },
                label = "onboarding-page-slide",
            ) { page ->
                when (page) {
                    WELCOME -> WelcomeScreen(startEnabled = !requestingFileAccess && !requestingMicrophone, onStart = ::startWelcome)
                    ACCOUNT -> GuestAccountPage(onBack = { createAccount = false }, onConfirm = { account ->
                        graph.rootfsManager.prepareNewAccount(account)
                        createAccount = false
                        if (started) retry() else begin()
                    })
                    in FIRST_EXPLANATION until FINAL -> ExplanationPage(
                        page = page - FIRST_EXPLANATION + 1,
                        onNext = { step = page + 1 },
                        modifier = Modifier.padding(bottom = progressInset),
                    )
                    FINAL -> FinalScreen(
                        ready = ready,
                        failed = failed,
                        modifier = Modifier.padding(bottom = if (showingProgress) progressInset else 0.dp),
                        onRetry = { if (rootfs.state != RootfsState.READY) createAccount = true else retry() },
                        onRecovery = if (install.cacheUnavailable) null else ({ graph.tools.environmentRecovery.request(install.request) }),
                        failureMessage = if (install.cacheUnavailable) stringResource(R.string.environment_cache_unavailable) else "",
                        onStartUsing = {
                            store.markCompleted()
                            navigator.openWindowContainer("launcher", tag = "management")
                            navigator.closeWindowContainer("onboarding-ui", tag = "tour")
                        },
                    )
                }
            }
            // One stable owner outside page branches: page transitions never recreate the panel.
            AnimatedVisibility(
                visible = showingProgress,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 24.dp, start = 48.dp, end = 48.dp),
                enter = fadeIn(tween(INITIALIZATION_PANEL_MOTION_MS)) + scaleIn(tween(INITIALIZATION_PANEL_MOTION_MS), initialScale = 0.96f),
                exit = fadeOut(tween(INITIALIZATION_PANEL_MOTION_MS)) + scaleOut(tween(INITIALIZATION_PANEL_MOTION_MS), targetScale = 0.96f),
            ) {
                InitializationProgressPanel(
                    progress = install.progress,
                    expanded = progressExpanded,
                    onExpandedChange = { progressExpanded = it },
                    modifier = Modifier.onSizeChanged { panelHeight = with(density) { it.height.toDp() } },
                    compact = true,
                )
            }
            if (!createAccount && started && step != FINAL && (ready || failed)) {
                StatusRow(ready, failed,
                    onRetry = { if (rootfs.state != RootfsState.READY) createAccount = true else retry() },
                    onRecovery = if (install.cacheUnavailable) null else ({ graph.tools.environmentRecovery.request(install.request) }),
                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 24.dp))
            }
        }
        EnvironmentFailureRecovery(graph)
        EnvironmentUpdatePrompt(graph, showProgress = false)
    }
}

@Composable
internal fun OnboardingActionButton(label: String, enabled: Boolean = true, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        enabled = enabled,
        size = ButtonDefaults.Regular,
        modifier = Modifier.height(56.dp).widthIn(min = 180.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = Color(0xF2FFFFFF), // design-style: fixed-figma-color onboarding-button-surface
            contentColor = Color(0xFF202124), // design-style: fixed-figma-color onboarding-button-ink
        ),
    ) {
        Text(label, fontSize = 24.sp)
    }
}

@Composable
private fun WelcomeScreen(startEnabled: Boolean, onStart: () -> Unit) {
    val ink = PicoTheme.colorScheme.labelPrimaryLight
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = stringResource(R.string.onboarding_welcome_title),
            fontSize = 64.sp,
            fontWeight = FontWeight.SemiBold,
            color = ink,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(14.dp))
        Text(
            text = stringResource(R.string.onboarding_welcome_subtitle),
            fontSize = 34.sp,
            color = ink.copy(alpha = 0.82f),
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(28.dp))
        Text(
            text = stringResource(R.string.onboarding_welcome_note),
            modifier = Modifier.widthIn(max = 1200.dp),
            fontSize = 22.sp,
            lineHeight = 32.sp,
            color = ink.copy(alpha = 0.68f),
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(30.dp))
        OnboardingActionButton(stringResource(R.string.onboarding_start), enabled = startEnabled, onClick = onStart)
    }
}

@Composable
private fun ExplanationPage(page: Int, onNext: () -> Unit, modifier: Modifier = Modifier) {
    val ink = PicoTheme.colorScheme.labelPrimaryLight
    val title = when (page) {
        1 -> R.string.onboarding_page_apps_title
        2 -> R.string.onboarding_page_files_title
        else -> R.string.onboarding_page_runtime_title
    }
    val body = when (page) {
        1 -> R.string.onboarding_page_apps_body
        2 -> R.string.onboarding_page_files_body
        else -> R.string.onboarding_page_runtime_body
    }
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = stringResource(R.string.onboarding_page_indicator, page, PAGE_COUNT),
            fontSize = 20.sp,
            color = ink.copy(alpha = 0.52f),
        )
        Spacer(Modifier.height(28.dp))
        Text(
            text = stringResource(title),
            modifier = Modifier.widthIn(max = 1000.dp),
            fontSize = 52.sp,
            fontWeight = FontWeight.SemiBold,
            color = ink,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(16.dp))
        Text(
            text = stringResource(body),
            modifier = Modifier.widthIn(max = 1000.dp),
            fontSize = 28.sp,
            lineHeight = 40.sp,
            color = ink.copy(alpha = 0.78f),
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(32.dp))
        OnboardingActionButton(
            stringResource(if (page == PAGE_COUNT) R.string.onboarding_finish else R.string.onboarding_continue),
            onClick = onNext,
        )
    }
}

@Composable
private fun FinalScreen(ready: Boolean, failed: Boolean, onRetry: () -> Unit, onRecovery: (() -> Unit)?, failureMessage: String, onStartUsing: () -> Unit, modifier: Modifier = Modifier) {
    val ink = PicoTheme.colorScheme.labelPrimaryLight
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        when {
            ready -> {
                SuccessMark(size = 68.dp, animated = true)
                Spacer(Modifier.height(22.dp))
                Text(
                    text = stringResource(R.string.onboarding_final_done_title),
                    fontSize = 52.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = ink,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    text = stringResource(R.string.onboarding_final_done_body),
                    modifier = Modifier.widthIn(max = 1000.dp),
                    fontSize = 28.sp,
                    lineHeight = 40.sp,
                    color = ink.copy(alpha = 0.76f),
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(30.dp))
                OnboardingActionButton(stringResource(R.string.onboarding_start_using), onClick = onStartUsing)
            }
            failed -> {
                Text(
                    text = stringResource(R.string.onboarding_failed),
                    fontSize = 38.sp,
                    color = ink,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(28.dp))
                if (failureMessage.isNotEmpty()) {
                    Text(failureMessage, fontSize = 20.sp, color = ink, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(16.dp))
                }
                OnboardingActionButton(stringResource(R.string.onboarding_retry), onClick = onRetry)
                Spacer(Modifier.height(16.dp))
                onRecovery?.let { action -> Button(onClick = action) { Text(stringResource(R.string.environment_reset_action)) } }
            }
            else -> {
                Text(
                    text = stringResource(R.string.onboarding_final_wait_title),
                    fontSize = 52.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = ink,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(16.dp))
                Text(
                    text = stringResource(R.string.onboarding_final_wait_body),
                    modifier = Modifier.widthIn(max = 1000.dp),
                    fontSize = 28.sp,
                    lineHeight = 40.sp,
                    color = ink.copy(alpha = 0.76f),
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
private fun StatusRow(ready: Boolean, failed: Boolean, onRetry: () -> Unit, onRecovery: (() -> Unit)?, modifier: Modifier = Modifier) {
    val ink = PicoTheme.colorScheme.labelPrimaryLight
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
        if (failed) {
            Text(stringResource(R.string.onboarding_failed), fontSize = 22.sp, color = ink)
            Button(onClick = onRetry) { Text(stringResource(R.string.onboarding_retry)) }
            onRecovery?.let { action -> Button(onClick = action) { Text(stringResource(R.string.environment_reset_action)) } }
        } else if (ready) {
            SuccessMark(size = 28.dp, animated = true)
            Text(stringResource(R.string.onboarding_ready), fontSize = 22.sp, color = ink)
        }
    }
}

@Composable
private fun SuccessMark(size: Dp, animated: Boolean) {
    val progress = remember { Animatable(if (animated) 0f else 1f) }
    LaunchedEffect(animated) {
        if (animated) progress.animateTo(1f, tween(durationMillis = 520, easing = FastOutSlowInEasing))
    }
    Canvas(Modifier.size(size)) {
        val width = this.size.width
        val height = this.size.height
        val stroke = width * 0.055f
        val reveal = progress.value
        drawCircle(
            color = OnboardingSuccess.copy(alpha = (reveal * 2.2f).coerceAtMost(1f)),
            radius = width / 2f - stroke,
            style = Stroke(width = stroke),
        )
        val start = Offset(width * 0.27f, height * 0.52f)
        val middle = Offset(width * 0.44f, height * 0.68f)
        val end = Offset(width * 0.74f, height * 0.35f)
        if (reveal < 0.45f) {
            val t = reveal / 0.45f
            drawLine(OnboardingSuccess, start, lerp(start, middle, t), stroke, StrokeCap.Round)
        } else {
            drawLine(OnboardingSuccess, start, middle, stroke, StrokeCap.Round)
            val t = ((reveal - 0.45f) / 0.55f).coerceIn(0f, 1f)
            drawLine(OnboardingSuccess, middle, lerp(middle, end, t), stroke, StrokeCap.Round)
        }
    }
}

private fun lerp(from: Offset, to: Offset, fraction: Float): Offset =
    Offset(from.x + (to.x - from.x) * fraction, from.y + (to.y - from.y) * fraction)
