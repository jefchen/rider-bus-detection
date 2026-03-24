package com.busrider.beacon

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.os.RemoteException
import android.util.Log
import androidx.work.Data
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.busrider.R
import com.busrider.detection.RideStateMachine
import com.busrider.models.BeaconReading
import com.busrider.network.RideEventWorker
import org.altbeacon.beacon.Beacon
import org.altbeacon.beacon.BeaconConsumer
import org.altbeacon.beacon.BeaconManager
import org.altbeacon.beacon.BeaconParser
import org.altbeacon.beacon.MonitorNotifier
import org.altbeacon.beacon.RangeNotifier
import org.altbeacon.beacon.Region
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Foreground service that continuously scans for BLE beacons deployed on buses.
 *
 * Uses the AltBeacon Android Beacon Library for region monitoring (coarse
 * presence detection) and ranging (per-beacon RSSI readings). Beacon readings
 * are fed into [RideStateMachine]; on enter/exit state changes a [RideEventWorker]
 * is enqueued via WorkManager to report the event to the backend.
 */
class BeaconScanService : Service(), BeaconConsumer {

    companion object {
        private const val TAG = "BeaconScanService"
        // Fleet-wide beacon UUID — all buses share this UUID.
        private const val FLEET_UUID = "B9407F30-F5F8-466E-AFF9-25556B57FE6D"
        private const val NOTIFICATION_CHANNEL_ID = "bus_rider_scan"
        private const val NOTIFICATION_ID = 1001
    }

    private lateinit var beaconManager: BeaconManager
    private lateinit var stateMachine: RideStateMachine

    // Region covering the entire fleet (wildcard major/minor).
    private val fleetRegion = Region("fleet-region", org.altbeacon.beacon.Identifier.parse(FLEET_UUID), null, null)

    // ISO-8601 formatter for event timestamps.
    private val isoFormat = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
        timeZone = TimeZone.getTimeZone("UTC")
    }

    override fun onCreate() {
        super.onCreate()
        startForegroundWithNotification()
        initStateMachine()
        initBeaconManager()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        super.onDestroy()
        try {
            beaconManager.stopMonitoring(fleetRegion)
            beaconManager.stopRangingBeacons(fleetRegion)
        } catch (e: RemoteException) {
            Log.e(TAG, "Error stopping beacon monitoring", e)
        }
        beaconManager.unbind(this)
    }

    // ---- BeaconConsumer ----

    override fun onBeaconServiceConnect() {
        // Monitor: coarse enter/exit region events.
        beaconManager.addMonitorNotifier(object : MonitorNotifier {
            override fun didEnterRegion(region: Region) {
                Log.d(TAG, "Entered fleet region — starting ranging")
                try {
                    beaconManager.startRangingBeacons(fleetRegion)
                } catch (e: RemoteException) {
                    Log.e(TAG, "Failed to start ranging", e)
                }
            }

            override fun didExitRegion(region: Region) {
                Log.d(TAG, "Exited fleet region — stopping ranging")
                try {
                    beaconManager.stopRangingBeacons(fleetRegion)
                } catch (e: RemoteException) {
                    Log.e(TAG, "Failed to stop ranging", e)
                }
                // Feed an empty list so the state machine can transition to exit.
                stateMachine.process(emptyList())
            }

            override fun didDetermineStateForRegion(state: Int, region: Region) {
                Log.d(TAG, "Region state determined: $state for ${region.uniqueId}")
            }
        })

        // Range: per-beacon RSSI readings fed into the state machine.
        beaconManager.addRangeNotifier(RangeNotifier { beacons, _ ->
            if (beacons.isNotEmpty()) {
                val readings = beacons.map { it.toBeaconReading() }
                stateMachine.process(readings)
            }
        })

        try {
            beaconManager.startMonitoring(fleetRegion)
        } catch (e: RemoteException) {
            Log.e(TAG, "Failed to start monitoring", e)
        }
    }

    // ---- Initialisation helpers ----

    private fun initStateMachine() {
        stateMachine = RideStateMachine(
            onEnter = { busId -> dispatchRideEvent(busId, "enter", confidence = 0.9f) },
            onExit = { busId -> dispatchRideEvent(busId, "exit", confidence = 0.85f) }
        )
    }

    private fun initBeaconManager() {
        beaconManager = BeaconManager.getInstanceForApplication(this)
        // iBeacon layout.
        beaconManager.beaconParsers.add(
            BeaconParser().setBeaconLayout("m:2-3=0215,i:4-19,i:20-21,i:22-23,p:24-24")
        )
        beaconManager.bind(this)
    }

    /**
     * Creates the mandatory notification channel (Android O+) and promotes the
     * service to the foreground with a persistent notification.
     */
    private fun startForegroundWithNotification() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                NOTIFICATION_CHANNEL_ID,
                "Bus Rider Detection",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Continuous beacon scanning for ride detection"
            }
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(channel)
        }

        val notification = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, NOTIFICATION_CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
            .setContentTitle("Bus Rider Detection")
            .setContentText("Scanning for nearby buses…")
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setOngoing(true)
            .build()

        startForeground(NOTIFICATION_ID, notification)
    }

    // ---- Event dispatch ----

    /**
     * Enqueue a [RideEventWorker] via WorkManager to POST the ride event.
     * WorkManager handles retries and respects network constraints.
     */
    private fun dispatchRideEvent(busId: String, event: String, confidence: Float) {
        Log.i(TAG, "Dispatching ride event: bus=$busId event=$event confidence=$confidence")

        val data = Data.Builder()
            .putString(RideEventWorker.KEY_BUS_ID, busId)
            .putString(RideEventWorker.KEY_EVENT, event)
            .putString(RideEventWorker.KEY_TIMESTAMP, isoFormat.format(Date()))
            .putFloat(RideEventWorker.KEY_CONFIDENCE, confidence)
            .build()

        val request = OneTimeWorkRequestBuilder<RideEventWorker>()
            .setInputData(data)
            .build()

        WorkManager.getInstance(this).enqueue(request)
    }

    // ---- Extension ----

    /** Convert an AltBeacon [Beacon] to our domain [BeaconReading]. */
    private fun Beacon.toBeaconReading(): BeaconReading = BeaconReading(
        uuid = id1.toString(),
        major = id2.toInt(),
        minor = id3.toInt(),
        rssi = rssi
    )
}
