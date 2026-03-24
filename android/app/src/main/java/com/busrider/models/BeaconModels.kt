package com.busrider.models

/**
 * Represents the current state of a rider relative to a bus.
 * Transitions: OUTSIDE → POSSIBLE_ENTER → INSIDE → POSSIBLE_EXIT → OUTSIDE
 */
enum class RideState { OUTSIDE, POSSIBLE_ENTER, INSIDE, POSSIBLE_EXIT }

/**
 * A single BLE beacon reading captured during a scan cycle.
 *
 * @param uuid    The fleet-wide beacon UUID.
 * @param major   Encodes the bus ID within the fleet.
 * @param minor   Encodes the beacon position on the bus (e.g., front/rear door).
 * @param rssi    Received signal strength in dBm (closer to 0 = stronger).
 * @param timestamp Epoch millis when the reading was captured.
 */
data class BeaconReading(
    val uuid: String,
    val major: Int,
    val minor: Int,
    val rssi: Int,
    val timestamp: Long = System.currentTimeMillis()
)

/**
 * Payload sent to the backend whenever a rider enters or exits a bus.
 */
data class RideEvent(
    val bus_id: String,
    val event: String,      // "enter" or "exit"
    val timestamp: String,
    val confidence: Float
)

/**
 * Aggregated signal summary for a single bus during one scan window.
 *
 * @param busId       The bus identifier (derived from beacon major value).
 * @param beaconCount How many distinct beacons were heard from this bus.
 * @param avgRssi     Mean RSSI across all readings from this bus.
 */
data class BusSignalSummary(
    val busId: String,
    val beaconCount: Int,
    val avgRssi: Double
) {
    /** Composite score: more beacons and stronger signal yield a higher value. */
    val score: Double get() = beaconCount * 10.0 + (100.0 + avgRssi)
}
