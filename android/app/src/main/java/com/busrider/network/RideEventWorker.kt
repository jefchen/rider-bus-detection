package com.busrider.network

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.busrider.models.RideEvent

/**
 * WorkManager worker that POSTs a [RideEvent] to the backend.
 *
 * Input data keys are defined in [KEY_BUS_ID], [KEY_EVENT], [KEY_TIMESTAMP],
 * and [KEY_CONFIDENCE]. On transient failures the worker signals [Result.retry()]
 * so WorkManager can re-enqueue it with exponential back-off. After
 * [MAX_RETRIES] consecutive failures the worker gives up with [Result.failure()].
 */
class RideEventWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {

    companion object {
        private const val TAG = "RideEventWorker"
        const val KEY_BUS_ID = "bus_id"
        const val KEY_EVENT = "event"
        const val KEY_TIMESTAMP = "timestamp"
        const val KEY_CONFIDENCE = "confidence"
        private const val MAX_RETRIES = 3
    }

    override suspend fun doWork(): Result {
        val busId = inputData.getString(KEY_BUS_ID) ?: return Result.failure()
        val event = inputData.getString(KEY_EVENT) ?: return Result.failure()
        val timestamp = inputData.getString(KEY_TIMESTAMP) ?: return Result.failure()
        val confidence = inputData.getFloat(KEY_CONFIDENCE, 0f)

        val rideEvent = RideEvent(
            bus_id = busId,
            event = event,
            timestamp = timestamp,
            confidence = confidence
        )

        // Retry up to MAX_RETRIES times before giving up.
        if (runAttemptCount >= MAX_RETRIES) {
            Log.e(TAG, "Max retries ($MAX_RETRIES) reached for event: $rideEvent")
            return Result.failure()
        }

        return try {
            val response = APIService.instance.postRideEvent(rideEvent)
            if (response.isSuccessful) {
                Log.i(TAG, "Successfully posted ride event: $rideEvent")
                Result.success()
            } else {
                Log.w(TAG, "Server returned ${response.code()} — will retry")
                Result.retry()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Network error posting ride event — will retry", e)
            Result.retry()
        }
    }
}
