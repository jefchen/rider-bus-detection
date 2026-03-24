package com.busrider.detection

import com.busrider.models.BeaconReading
import com.busrider.models.BusSignalSummary
import com.busrider.models.RideState

/**
 * Four-state machine that determines whether a rider is on a bus.
 *
 * State transitions:
 *   OUTSIDE → POSSIBLE_ENTER  (strong signal detected)
 *   POSSIBLE_ENTER → INSIDE   (signal sustained for [ENTER_DWELL_MS])
 *   POSSIBLE_ENTER → OUTSIDE  (signal lost before dwell elapsed)
 *   INSIDE → POSSIBLE_EXIT    (signal drops below threshold)
 *   POSSIBLE_EXIT → OUTSIDE   (weak signal sustained for [EXIT_DWELL_MS])
 *   POSSIBLE_EXIT → INSIDE    (signal recovers before dwell elapsed)
 *
 * Enter criteria : ≥ 2 beacons AND average RSSI > -80 dBm, sustained 4 s.
 * Exit criteria  : < 2 beacons OR  average RSSI < -85 dBm, sustained 7 s.
 */
class RideStateMachine(
    private val onEnter: (busId: String) -> Unit,
    private val onExit: (busId: String) -> Unit
) {

    companion object {
        // Minimum beacons from one bus to consider the rider "near" it.
        private const val MIN_BEACON_COUNT = 2
        // RSSI thresholds (dBm). Enter requires stronger signal than exit to
        // create a hysteresis band and avoid flapping at the boundary.
        private const val ENTER_RSSI_THRESHOLD = -80
        private const val EXIT_RSSI_THRESHOLD = -85
        // How long the signal must remain above/below threshold before we
        // commit to the state change (milliseconds).
        private const val ENTER_DWELL_MS = 4_000L
        private const val EXIT_DWELL_MS = 7_000L
    }

    /** Current ride state visible to callers. */
    var state: RideState = RideState.OUTSIDE
        private set

    /** The bus the rider is currently on (or transitioning to/from). */
    var currentBusId: String? = null
        private set

    // Timestamp when the transitional state (POSSIBLE_ENTER / POSSIBLE_EXIT) began.
    private var transitionStartMs: Long = 0L

    /**
     * Feed a batch of beacon readings from one scan cycle into the state machine.
     *
     * Readings are grouped by major (bus ID), scored, and the best candidate
     * bus is selected. The state machine then transitions based on whether the
     * best candidate meets the enter/exit thresholds.
     */
    fun process(readings: List<BeaconReading>) {
        val now = if (readings.isNotEmpty()) readings.maxOf { it.timestamp } else System.currentTimeMillis()
        val bestBus = scoreBuses(readings)

        when (state) {
            RideState.OUTSIDE -> handleOutside(bestBus, now)
            RideState.POSSIBLE_ENTER -> handlePossibleEnter(bestBus, now)
            RideState.INSIDE -> handleInside(bestBus, now)
            RideState.POSSIBLE_EXIT -> handlePossibleExit(bestBus, now)
        }
    }

    // ---- State handlers ----

    private fun handleOutside(best: BusSignalSummary?, now: Long) {
        if (best != null && meetsEnterCriteria(best)) {
            state = RideState.POSSIBLE_ENTER
            currentBusId = best.busId
            transitionStartMs = now
        }
    }

    private fun handlePossibleEnter(best: BusSignalSummary?, now: Long) {
        // If signal dropped or switched to a different bus, reset.
        if (best == null || !meetsEnterCriteria(best) || best.busId != currentBusId) {
            state = RideState.OUTSIDE
            currentBusId = null
            return
        }
        // Signal still strong — check if dwell time has elapsed.
        if (now - transitionStartMs >= ENTER_DWELL_MS) {
            state = RideState.INSIDE
            onEnter(currentBusId!!)
        }
    }

    private fun handleInside(best: BusSignalSummary?, now: Long) {
        if (best == null || meetsExitCriteria(best)) {
            state = RideState.POSSIBLE_EXIT
            transitionStartMs = now
        }
    }

    private fun handlePossibleExit(best: BusSignalSummary?, now: Long) {
        // Signal recovered — go back to INSIDE.
        if (best != null && !meetsExitCriteria(best) && best.busId == currentBusId) {
            state = RideState.INSIDE
            return
        }
        // Still weak — check if dwell time has elapsed.
        if (now - transitionStartMs >= EXIT_DWELL_MS) {
            state = RideState.OUTSIDE
            val busId = currentBusId!!
            currentBusId = null
            onExit(busId)
        }
    }

    // ---- Criteria helpers ----

    private fun meetsEnterCriteria(summary: BusSignalSummary): Boolean =
        summary.beaconCount >= MIN_BEACON_COUNT && summary.avgRssi > ENTER_RSSI_THRESHOLD

    private fun meetsExitCriteria(summary: BusSignalSummary): Boolean =
        summary.beaconCount < MIN_BEACON_COUNT || summary.avgRssi < EXIT_RSSI_THRESHOLD

    // ---- Scoring ----

    /**
     * Group readings by bus (major value), compute a [BusSignalSummary] for
     * each, and return the one with the highest composite score — or null if
     * there are no readings.
     */
    private fun scoreBuses(readings: List<BeaconReading>): BusSignalSummary? {
        if (readings.isEmpty()) return null

        return readings
            .groupBy { it.major }
            .map { (major, group) ->
                BusSignalSummary(
                    busId = major.toString(),
                    beaconCount = group.map { it.minor }.distinct().size,
                    avgRssi = group.map { it.rssi }.average()
                )
            }
            .maxByOrNull { it.score }
    }
}
