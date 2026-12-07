package com.hiktv.viewer.ui.screensaver

import android.service.dreams.DreamService
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner

/**
 * Bridges Jetpack Compose into a [DreamService]. DreamService is a plain
 * Service/Window.Callback, not a ComponentActivity, so it supplies none of the
 * three tree owners ComposeView needs (LifecycleOwner - via
 * SavedStateRegistryOwner below -, ViewModelStoreOwner, SavedStateRegistryOwner);
 * without them, setContent throws "ViewTreeLifecycleOwner not found from <view>"
 * the moment Compose tries to recompose. The actual ViewTreeLifecycleOwner.set
 * etc. calls live in the plain-Java [ViewTreeOwners] shim in this package -
 * they're public at the bytecode level but the Kotlin compiler could not
 * resolve them as symbols from this Kotlin module at the AndroidX versions
 * pinned here, a known cross-module visibility quirk with these specific
 * compat objects.
 *
 * Based on nielsvanvelzen's DreamServiceCompat gist (the Jellyfin Android TV
 * maintainer), with two corrections that matter for this app:
 *
 * 1. [onDestroy] raises DESTROYED and clears the ViewModelStore - the original
 *    gist omits this, so ComposeView's DisposeOnViewTreeLifecycleDestroyed
 *    strategy never fires and the composition leaks. Here that composition
 *    holds a VlcPlayer, so a leaked composition means a leaked native
 *    MediaPlayer. DESTROYED is set only in onDestroy, never
 *    onDetachedFromWindow: a LifecycleRegistry cannot be raised again once
 *    DESTROYED, and onDetachedFromWindow also fires on a plain
 *    configuration-change re-attach.
 * 2. The active state is RESUMED, not the STARTED minimum recomposition
 *    needs - costs nothing and keeps focus/LocalLifecycleOwner-driven code
 *    behaving the same way it does under MainActivity.
 */
abstract class DreamServiceCompat : DreamService(), SavedStateRegistryOwner, ViewModelStoreOwner {

    @Suppress("LeakingThis")
    private val lifecycleRegistry = LifecycleRegistry(this)

    @Suppress("LeakingThis")
    private val savedStateRegistryController = SavedStateRegistryController.create(this).apply { performAttach() }

    override val lifecycle: Lifecycle get() = lifecycleRegistry
    override val viewModelStore: ViewModelStore = ViewModelStore()
    override val savedStateRegistry: SavedStateRegistry get() = savedStateRegistryController.savedStateRegistry

    override fun onCreate() {
        super.onCreate()
        savedStateRegistryController.performRestore(null)
        lifecycleRegistry.currentState = Lifecycle.State.CREATED
    }

    override fun onDreamingStarted() {
        super.onDreamingStarted()
        lifecycleRegistry.currentState = Lifecycle.State.RESUMED
    }

    override fun onDreamingStopped() {
        lifecycleRegistry.currentState = Lifecycle.State.CREATED
        super.onDreamingStopped()
    }

    override fun onDestroy() {
        lifecycleRegistry.currentState = Lifecycle.State.DESTROYED
        viewModelStore.clear()
        super.onDestroy()
    }

    /** Hosts [content] in a ComposeView with all three tree owners wired up. */
    fun setContent(content: @Composable () -> Unit) {
        val view = ComposeView(this).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
        }
        ViewTreeOwners.set(view, this, this, this)
        view.setContent(content)
        setContentView(view)
    }
}
