package com.itos.coui.dialog

import android.os.Build
import android.view.Window
import android.window.BackEvent
import android.window.OnBackAnimationCallback
import android.window.OnBackInvokedDispatcher
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.runtime.*
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Dialog windows have their own dispatcher. Register only while the window owns Back. */
val LocalWindowBackMotion = staticCompositionLocalOf { true }

@Composable
internal fun windowBack(window: Window, enabled: Boolean, onDismiss: () -> Unit): State<Float> {
    val progress = remember(window) { mutableFloatStateOf(0f) }
    if (Build.VERSION.SDK_INT >= 34 && LocalWindowBackMotion.current) {
        DispatcherBack34(window.onBackInvokedDispatcher, enabled, progress, onDismiss)
    }
    return progress
}

@RequiresApi(34)
@Composable
private fun DispatcherBack34(dispatcher: OnBackInvokedDispatcher, enabled: Boolean, progress: MutableFloatState, onDismiss: () -> Unit,
                             priority: Int = OnBackInvokedDispatcher.PRIORITY_DEFAULT) {
    val dismiss by rememberUpdatedState(onDismiss)
    val scope = rememberCoroutineScope()
    DisposableEffect(dispatcher, enabled, priority) {
        if (!enabled) return@DisposableEffect onDispose {}
        progress.floatValue = 0f
        var settle: Job? = null
        val callback = object : OnBackAnimationCallback {
            override fun onBackStarted(event: BackEvent) {
                settle?.cancel()
                progress.floatValue = event.progress.coerceIn(0f,1f)
            }
            override fun onBackProgressed(event: BackEvent) {
                progress.floatValue = event.progress.coerceIn(0f,1f)
            }
            override fun onBackCancelled() {
                settle?.cancel()
                settle = scope.launch {
                    animate(progress.floatValue, 0f, animationSpec = spring(.92f, 480f)) { p,_ ->
                        progress.floatValue = p.coerceIn(0f,1f)
                    }
                }
            }
            override fun onBackInvoked() {
                settle?.cancel()
                dismiss()
            }
        }
        dispatcher.registerOnBackInvokedCallback(priority, callback)
        onDispose {
            settle?.cancel()
            dispatcher.unregisterOnBackInvokedCallback(callback)
        }
    }
}

// A Compose Popup attaches to a separate window after composition.
@Composable
internal fun popupBack(enabled: Boolean, dismiss: () -> Unit): State<Float> {
    val view = androidx.compose.ui.platform.LocalView.current
    val progress = remember(view) { mutableFloatStateOf(0f) }
    if (Build.VERSION.SDK_INT >= 34 && LocalWindowBackMotion.current) {
        AttachedPopupBack(view, enabled, progress, dismiss)
    }
    return progress
}

@RequiresApi(34)
@Composable
private fun AttachedPopupBack(view: android.view.View, enabled: Boolean, progress: MutableFloatState, dismiss: () -> Unit) {
    var owner by remember(view) { mutableStateOf<OnBackInvokedDispatcher?>(null) }
    DisposableEffect(view) {
        val listener=object: android.view.View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: android.view.View) { owner=v.findOnBackInvokedDispatcher() }
            override fun onViewDetachedFromWindow(v: android.view.View) { owner=null }
        }
        view.addOnAttachStateChangeListener(listener)
        if(view.isAttachedToWindow)listener.onViewAttachedToWindow(view)
        onDispose { view.removeOnAttachStateChangeListener(listener) }
    }
    // The focusable Compose popup owns a default key-back callback too. The overlay
    // callback handles its predictive progress and consumes exactly one dismiss.
    owner?.let { DispatcherBack34(it, enabled, progress, dismiss, OnBackInvokedDispatcher.PRIORITY_OVERLAY) }
}
