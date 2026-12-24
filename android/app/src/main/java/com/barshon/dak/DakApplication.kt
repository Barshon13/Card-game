package com.barshon.dak

import android.app.Application
import android.util.Log
import com.barshon.dak.network.AppCheckProvider
import com.barshon.dak.network.StatsReporter
import com.google.firebase.appcheck.FirebaseAppCheck

/**
 * Process entry point (audit platform P1): installs the crash handler
 * exactly once and App Check before ANY component runs — including the
 * FCM service process path, where MainActivity never starts. Both are
 * guarded: a failure here must never crash launch. App Check
 * Enforcement stays OFF in the Firebase console until rollout.
 */
class DakApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        runCatching { CrashReportActivity.install(this) }
            .onFailure { Log.w("DakApp", "crash handler install failed: ${it.message}") }
        runCatching {
            FirebaseAppCheck.getInstance()
                .installAppCheckProviderFactory(AppCheckProvider.factory())
        }.onFailure { Log.w("DakApp", "App Check install failed: ${it.message}") }
        // Anonymous daily counters + queued crash upload (Admin stats).
        runCatching { StatsReporter.reportOpen(this) }
            .onFailure { Log.w("DakApp", "stats report failed: ${it.message}") }
    }
}
