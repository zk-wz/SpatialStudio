package com.zkwz.spatialstudio.windowhost

import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.view.View
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.platform.stub.delegate.spatialActivityDelegate

/** Shared-only physical layout scale; Full keeps its accepted scene dimensions. */
internal object SharedKeyboardSizing {
    const val SCALE=.8f
    fun widthDp(full: Boolean)=bodyWidth(full)*SCALE+DEFAULT_CHILD_WINDOW_TRANSPARENT_EDGE_DP*2
    fun heightDp(full: Boolean)=bodyHeight(full)*SCALE+DEFAULT_CHILD_WINDOW_TRANSPARENT_EDGE_DP*2
    private fun bodyWidth(full: Boolean)=if(full)ModelFullKeyboardLayout.WIDTH else KeyboardPalette.WIDTH
    private fun bodyHeight(full: Boolean)=if(full)ModelFullKeyboardLayout.HEIGHT else KeyboardPalette.HEIGHT
}

/** Independent Shared input-device window; it never registers as a business editor. */
class SharedKeyboardActivity: ComponentActivity() {
    private val spatialDelegate by spatialActivityDelegate()
    private val keyboard get()=(applicationContext as SpatialWindowHostProvider).windowHost.sharedKeyboard
    private var generation=0L
    private var retiring=false
    private var recreating=false
    private var backDownTime: Long?=null
    private val attachment=object: View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(view: View) = Unit
        override fun onViewDetachedFromWindow(view: View) {
            if(retiring) {
                view.removeOnAttachStateChangeListener(this)
                keyboard.retired(this@SharedKeyboardActivity,generation,recreating)
            }
        }
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        generation=(intent.getBundleExtra(EXTRA_DATA_BUNDLE_KEY)?:intent.extras)?.getLong("keyboard-generation")?:0L
        // This independent window must participate in PICO's normal focus / moveToFront path.
        // Its editor target remains the source application's leased endpoint.
        window.clearFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN or WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING)
        window.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        if(!keyboard.bind(this,generation)) {finish();return}
        window.decorView.addOnAttachStateChangeListener(attachment)
        onBackPressedDispatcher.addCallback(this,object: OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if((applicationContext as SpatialWindowHostProvider).windowHost.backInputCoordinator
                    .claimPlatformDelivery(android.os.SystemClock.uptimeMillis()))keyboard.close()
            }
        })
        spatialDelegate.setSpatialContent()
    }
    override fun onStart() {super.onStart();keyboard.started(this,generation)}
    override fun onStop() {keyboard.stopped(this,generation);super.onStop()}
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if(event.keyCode==KeyEvent.KEYCODE_BACK) {
            if(event.action==KeyEvent.ACTION_DOWN && event.repeatCount==0 &&
                (applicationContext as SpatialWindowHostProvider).windowHost.backInputCoordinator
                    .claimKeyDelivery(event.eventTime,android.os.SystemClock.uptimeMillis()))backDownTime=event.downTime
            if(event.action==KeyEvent.ACTION_UP && backDownTime==event.downTime) {backDownTime=null;keyboard.close()}
            return true
        }
        return if(keyboard.hardware(event))true else super.dispatchKeyEvent(event)
    }
    override fun onDestroy() {
        retiring=true;recreating=isChangingConfigurations
        super.onDestroy()
        if(!window.decorView.isAttachedToWindow) {
            window.decorView.removeOnAttachStateChangeListener(attachment)
            keyboard.retired(this,generation,recreating)
        }
    }
    internal fun releaseRetirementObserver() {window.decorView.removeOnAttachStateChangeListener(attachment)}
    @Composable
    internal fun KeyboardContent(constraints: (Modifier,Dp,Dp)->Modifier) {
        val route by keyboard.window.inputOverride.collectAsStateWithLifecycle()
        val input=keyboard.input
        val full=input.full
        val width=SharedKeyboardSizing.widthDp(full).dp
        val height=SharedKeyboardSizing.heightDp(full).dp
        val density=LocalDensity.current
        val root=LocalView.current
        val requestedSize=with(density) {IntSize(width.roundToPx(),height.roundToPx())}
        var presentedSize by remember(root) {mutableStateOf<IntSize?>(null)}
        LaunchedEffect(root,requestedSize,route.active) {
            presentedSize=null
            if(route.active) {
                // The size-only composition is already applied. Wait for the real resized buffer,
                // then mount the key face; never draw full keys into the previous narrow window.
                awaitSidePanelFrame(root,requestedSize,awaitVisualState=false,atLeastSize=true)
                presentedSize=requestedSize
            }
        }
        PicoTheme {
            // Standard Shared transparent edge protects the accepted key-face corners from OS clipping.
            if(route.active)Box(constraints(Modifier,width,height).requiredSize(width,height).padding(DEFAULT_CHILD_WINDOW_TRANSPARENT_EDGE_DP.dp)) {
                if(presentedSize==requestedSize)CompositionLocalProvider(LocalDensity provides Density(density.density*SharedKeyboardSizing.SCALE,density.fontScale)) {
                    SpatialKeyboardBody(input)
                }
            }
        }
    }
}
