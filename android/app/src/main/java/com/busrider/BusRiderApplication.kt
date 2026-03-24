package com.busrider

import android.app.Application
import android.util.Log
import androidx.work.Configuration
import androidx.work.WorkManager
import org.altbeacon.beacon.BeaconManager

/**
 * Application class that initialises the BeaconManager and WorkManager at
 * process start-up.
 *
 * Registered in AndroidManifest.xml via android:name=".BusRiderApplication".
 */
class BusRiderApplication : Application(), Configuration.Provider {

    companion object {
        private const val TAG = "BusRiderApplication"
    }

    override fun onCreate() {
        super.onCreate()
        initBeaconManager()
        initWorkManager()
        Log.i(TAG, "BusRiderApplication initialised")
    }

    /**
     * Configure the global BeaconManager for aggressive foreground scanning.
     *
     * - foregroundScanPeriod  = 1 100 ms  (duration of each scan cycle)
     * - foregroundBetweenScanPeriod = 0 ms (no gap between cycles)
     * - backgroundMode = false (we run a foreground service, so always scan
     *   at foreground rates)
     * - debug = false (suppress AltBeacon internal logging in production)
     */
    private fun initBeaconManager() {
        BeaconManager.getInstanceForApplication(this).apply {
            setDebug(false)
            backgroundMode = false
            foregroundScanPeriod = 1100L
            foregroundBetweenScanPeriod = 0L
        }
    }

    /**
     * Manually initialise WorkManager with a custom [Configuration].
     *
     * The default initializer is removed in AndroidManifest.xml so we can
     * control the executor thread count and log level.
     */
    private fun initWorkManager() {
        val config = workManagerConfiguration
        WorkManager.initialize(this, config)
    }

    /** Provide a custom WorkManager configuration with minimum logging. */
    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setMinimumLoggingLevel(Log.INFO)
            .build()
}
