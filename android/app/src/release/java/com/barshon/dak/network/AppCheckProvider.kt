package com.barshon.dak.network

import com.google.firebase.appcheck.AppCheckProviderFactory
import com.google.firebase.appcheck.playintegrity.PlayIntegrityAppCheckProviderFactory

/**
 * Release builds attest with Play Integrity. The debug source set provides
 * the same object backed by the App Check debug provider instead, so the
 * debug artifact is never referenced from release code.
 */
object AppCheckProvider {
    fun factory(): AppCheckProviderFactory =
        PlayIntegrityAppCheckProviderFactory.getInstance()
}
