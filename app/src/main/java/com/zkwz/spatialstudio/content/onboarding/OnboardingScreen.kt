package com.zkwz.spatialstudio.content.onboarding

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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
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
import com.zkwz.spatialstudio.content.tools.RootfsInstallPhase
import com.zkwz.spatialstudio.content.tools.canRecover
import com.zkwz.spatialstudio.platform.AppGraph
import com.zkwz.spatialstudio.rootfs.RootfsState
import kotlinx.coroutines.delay

private const val WELCOME = 0
private const val FOREGROUND_NOTICE = 1
private const val ACCOUNT = 2
private const val FIRST_EXPLANATION = 3
private const val PAGE_COUNT = 3
private const val FINAL = FIRST_EXPLANATION + PAGE_COUNT

private val OnboardingSuccess = Color(0xFF35C76B) // design-style: fixed-figma-color onboarding-success

/** First-run tour in a material-free WindowContainer: text overlays the environment. */
@Composable
fun OnboardingPage(graph: AppGraph, store: OnboardingStore) {
    val rootfs by graph.rootfsManager.snapshot.collectAsStateWithLifecycle()
    val install by graph.tools.rootfsInstall.snapshot.collectAsStateWithLifecycle()
    val ready = rootfs.state == RootfsState.READY && install.canContinue
    val workflow = graph.tools.rootfsInstall
    var step by rememberSaveable {
        mutableIntStateOf(when {
            install.awaitingAccount -> ACCOUNT
            install.running || install.progress.failed -> FIRST_EXPLANATION
            else -> WELCOME
        })
    }
    var firstInstall by rememberSaveable { mutableStateOf(install.awaitingAccount) }
    val audio = LocalAudioEffectPlayer.current
    val navigator = LocalSpatialNavigator.current
    var sounded by remember { mutableStateOf(false) }

    LaunchedEffect(install.request, install.phase) {
        if (install.phase == RootfsInstallPhase.UPDATE_DEFERRED) {
            if (ready) {
                store.markCompleted()
                navigator.openWindowContainer("launcher", tag = "management")
                navigator.closeWindowContainer("onboarding-ui", tag = "tour")
            } else {
                step = WELCOME
            }
        } else if (install.update != null && install.running && step == WELCOME) {
            step = FIRST_EXPLANATION
        }
    }

    fun startDownload(awaitingAccount: Boolean) {
        workflow.request()
        workflow.confirm(workflow.snapshot.value.request, awaitingAccount)
    }

    fun continueFromWelcome() {
        firstInstall = rootfs.state == RootfsState.ABSENT
        if (rootfs.state == RootfsState.READY) {
            step = FIRST_EXPLANATION
            if (!ready) workflow.prepareExisting()
        } else step = FOREGROUND_NOTICE
    }

    fun retry() {
        when (workflow.snapshot.value.phase) {
            RootfsInstallPhase.PREPARE_FAILED -> workflow.prepareExisting()
            RootfsInstallPhase.REFRESH_FAILED -> workflow.retryRefresh()
            RootfsInstallPhase.FAILED, RootfsInstallPhase.CANCELLED -> startDownload(step == ACCOUNT)
            else -> Unit
        }
    }

    LaunchedEffect(step, ready) {
        if (step == FINAL && ready && !sounded) {
            sounded = true
            audio.playSystem(SpatialSoundEffect.StateSuccess)
        }
    }

    // A restored page number is not consent to replay a lost process's download or credentials.
    val currentPage = if (install.phase == RootfsInstallPhase.IDLE && step >= ACCOUNT) WELCOME else step
    val failed = currentPage >= ACCOUNT && !ready && (
        install.phase == RootfsInstallPhase.FAILED ||
            install.phase == RootfsInstallPhase.CANCELLED ||
            install.phase == RootfsInstallPhase.PREPARE_FAILED ||
            install.phase == RootfsInstallPhase.REFRESH_FAILED
        )

    val showingProgress = currentPage >= ACCOUNT && !failed && (install.running || ready && firstInstall) &&
        install.phase != RootfsInstallPhase.RESETTING
    val waiting = currentPage == FINAL && showingProgress && !ready
    val failureMessage = install.issue?.let { stringResource(it.messageResource) }.orEmpty()
    fun retryInstallation() {
        if (rootfs.state != RootfsState.READY && install.issue == null) step = ACCOUNT
        retry()
    }
    PicoTheme {
        Column(
            Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            AnimatedContent(
                targetState = currentPage,
                modifier = Modifier.weight(1f, fill = false),
                contentAlignment = Alignment.Center,
                transitionSpec = {
                    val direction = if (targetState > initialState) 1 else -1
                    (slideInHorizontally(tween(420, easing = FastOutSlowInEasing)) { direction * it } + fadeIn(tween(220)))
                        .togetherWith(slideOutHorizontally(tween(420, easing = FastOutSlowInEasing)) { -direction * it } + fadeOut(tween(180)))
                },
                label = "onboarding-page-slide",
            ) { page ->
                when (page) {
                    WELCOME -> WelcomeScreen(onStart = ::continueFromWelcome)
                    FOREGROUND_NOTICE -> ForegroundNotice {
                        if (!workflow.snapshot.value.awaitingAccount) startDownload(awaitingAccount = true)
                        step = ACCOUNT
                    }
                    ACCOUNT -> GuestAccountPage(
                        onBack = { step = FOREGROUND_NOTICE },
                        onConfirm = { account ->
                            graph.rootfsManager.prepareNewAccount(account)
                            val request = workflow.snapshot.value
                            step = FIRST_EXPLANATION
                            workflow.accountPrepared(request.request)
                        },
                    )
                    in FIRST_EXPLANATION until FINAL -> ExplanationPage(
                        page = page - FIRST_EXPLANATION + 1,
                        onNext = { step = page + 1 },
                    )
                    FINAL -> FinalScreen(
                        ready = ready,
                        failed = failed,
                        modifier = if (waiting) Modifier.fillMaxWidth() else Modifier.fillMaxSize(),
                        onRetry = ::retryInstallation,
                        onRecovery = if (!install.canRecover(install.request)) null else ({ graph.tools.environmentRecovery.request(install.request) }),
                        failureMessage = failureMessage,
                        onStartUsing = {
                            store.markCompleted(firstInstall)
                            navigator.openWindowContainer("launcher", tag = "management")
                            navigator.closeWindowContainer("onboarding-ui", tag = "tour")
                        },
                    )
                }
            }
            // One stable owner outside page branches: page transitions never recreate the panel.
            AnimatedVisibility(
                visible = showingProgress,
                modifier = Modifier.padding(horizontal = 48.dp).then(
                    if (waiting) Modifier.padding(top = 48.dp) else Modifier.padding(vertical = 24.dp)
                ),
                enter = fadeIn(tween(INITIALIZATION_PANEL_MOTION_MS)) + scaleIn(tween(INITIALIZATION_PANEL_MOTION_MS), initialScale = 0.96f),
                exit = fadeOut(tween(INITIALIZATION_PANEL_MOTION_MS)) + scaleOut(tween(INITIALIZATION_PANEL_MOTION_MS), targetScale = 0.96f),
            ) {
                OnboardingProgressTrack(
                    progress = install.progress,
                    awaitingAccount = install.awaitingAccount,
                    ready = ready,
                    prominent = waiting,
                )
            }
            if (!showingProgress && currentPage in ACCOUNT until FINAL && (ready || failed)) {
                StatusRow(ready, failed, failureMessage,
                    onRetry = ::retryInstallation,
                    onRecovery = if (!install.canRecover(install.request)) null else ({ graph.tools.environmentRecovery.request(install.request) }),
                    modifier = Modifier.padding(vertical = 24.dp))
            }
        }
        EnvironmentFailureRecovery(graph)
        EnvironmentUpdatePrompt(workflow, install, showProgress = false)
    }
}

@Composable
internal fun OnboardingActionButton(
    label: String,
    enabled: Boolean = true,
    containerColor: Color = Color(0xF2FFFFFF), // design-style: fixed-figma-color onboarding-button-surface
    onClick: () -> Unit,
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        size = ButtonDefaults.Regular,
        modifier = Modifier.height(56.dp).widthIn(min = 180.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = containerColor,
            contentColor = Color(0xFF202124), // design-style: fixed-figma-color onboarding-button-ink
        ),
    ) {
        Text(label, fontSize = 24.sp)
    }
}

@Composable
private fun WelcomeScreen(onStart: () -> Unit) {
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
        Spacer(Modifier.height(30.dp))
        OnboardingActionButton(stringResource(R.string.onboarding_start), onClick = onStart)
    }
}

@Composable
private fun ForegroundNotice(onContinue: () -> Unit) {
    var remaining by remember { mutableIntStateOf(3) }
    LaunchedEffect(Unit) {
        while (remaining > 0) {
            delay(1000)
            remaining--
        }
    }
    val ink = PicoTheme.colorScheme.labelPrimaryLight
    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            stringResource(R.string.onboarding_foreground_title),
            fontSize = 52.sp,
            fontWeight = FontWeight.SemiBold,
            color = ink,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(20.dp))
        Text(
            stringResource(R.string.onboarding_foreground_body),
            fontSize = 34.sp,
            color = ink,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(30.dp))
        OnboardingActionButton(
            label = if (remaining > 0) stringResource(R.string.onboarding_continue_countdown, remaining)
                else stringResource(R.string.onboarding_continue),
            enabled = remaining == 0,
            containerColor = if (remaining > 0) Color.LightGray else ink,
            onClick = onContinue,
        )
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
private fun FinalScreen(ready: Boolean, failed: Boolean, onRetry: () -> Unit, onRecovery: (() -> Unit)?, failureMessage: String, onStartUsing: () -> Unit, modifier: Modifier) {
    val ink = PicoTheme.colorScheme.labelPrimaryLight
    Column(
        modifier = modifier.padding(horizontal = 48.dp),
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
private fun StatusRow(ready: Boolean, failed: Boolean, failureMessage: String, onRetry: () -> Unit, onRecovery: (() -> Unit)?, modifier: Modifier = Modifier) {
    val ink = PicoTheme.colorScheme.labelPrimaryLight
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
        if (failed) {
            Text(failureMessage.ifEmpty { stringResource(R.string.onboarding_failed) }, fontSize = 22.sp, color = ink)
            Button(onClick = onRetry) { Text(stringResource(R.string.onboarding_retry)) }
            onRecovery?.let { action -> Button(onClick = action) { Text(stringResource(R.string.environment_reset_action)) } }
        } else if (ready) {
            SuccessMark(size = 28.dp, animated = true)
            Text(stringResource(R.string.onboarding_ready), fontSize = 22.sp, color = ink)
        }
    }
}

@Composable
internal fun SuccessMark(size: Dp, animated: Boolean) {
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
