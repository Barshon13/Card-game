package com.barshon.dak.network

import com.google.firebase.appcheck.AppCheckProviderFactory
import com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory

/**
 * Debug builds attest with the App Check debug provider (the debug token is
 * printed to Logcat on first run and must be registered in the Firebase
 * console). The release source set provides the same object backed by Play
 * Integrity instead.
 */
object AppCheckProvider {
    fun factory(): AppCheckProviderFactory =
        DebugAppCheckProviderFactory.getInstance()
}
