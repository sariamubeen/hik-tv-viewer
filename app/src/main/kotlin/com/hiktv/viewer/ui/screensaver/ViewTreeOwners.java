package com.hiktv.viewer.ui.screensaver;

import android.view.View;
import androidx.lifecycle.LifecycleOwner;
import androidx.lifecycle.ViewModelStoreOwner;
import androidx.lifecycle.ViewTreeLifecycleOwner;
import androidx.lifecycle.ViewTreeViewModelStoreOwner;
import androidx.savedstate.SavedStateRegistryOwner;
import androidx.savedstate.ViewTreeSavedStateRegistryOwner;

/**
 * Plain-Java bridge to AndroidX's ViewTree*Owner "compat" setters
 * (ViewTreeLifecycleOwner.set, ViewTreeViewModelStoreOwner.set,
 * ViewTreeSavedStateRegistryOwner.set). At the lifecycle-runtime/savedstate
 * versions pinned in this project, these are public at the JVM bytecode level
 * (confirmed via javap) but the Kotlin compiler cannot resolve them as
 * symbols from this module - a real, reported cross-module Kotlin visibility
 * quirk with these particular compat objects, not a classpath problem. Java
 * has no such restriction, so this tiny shim exists purely so
 * DreamServiceCompat.kt can wire Compose's three required tree owners onto
 * its ComposeView.
 */
final class ViewTreeOwners {
    private ViewTreeOwners() {}

    static void set(
            View view,
            LifecycleOwner lifecycleOwner,
            ViewModelStoreOwner viewModelStoreOwner,
            SavedStateRegistryOwner savedStateRegistryOwner) {
        ViewTreeLifecycleOwner.set(view, lifecycleOwner);
        ViewTreeViewModelStoreOwner.set(view, viewModelStoreOwner);
        ViewTreeSavedStateRegistryOwner.set(view, savedStateRegistryOwner);
    }
}
