import Foundation
import CoreLocation

// MARK: - Constants

/// Central configuration for BLE beacon detection thresholds and fleet identity.
enum BusBeaconConfig {
    /// The shared UUID broadcast by all beacons in the bus fleet.
    static let fleetUUID = UUID(uuidString: "YOUR-FLEET-UUID-HERE")!

    /// RSSI must be stronger (less negative) than this to consider a beacon "in range" for entry.
    static let enterRSSIThreshold: Double = -80

    /// RSSI must be weaker (more negative) than this for a beacon to be considered "out of range" for exit.
    static let exitRSSIThreshold: Double = -85

    /// Minimum number of distinct beacons that must be in range to classify rider as inside.
    static let minBeaconsForInside: Int = 2

    /// How long (seconds) the rider must remain in the enter zone before confirming boarding.
    static let enterDwellSeconds: TimeInterval = 4

    /// How long (seconds) the rider must remain in the exit zone before confirming alighting.
    static let exitDwellSeconds: TimeInterval = 7
}

// MARK: - Models

/// A single RSSI reading from one beacon at a point in time.
struct BeaconReading {
    let uuid: UUID
    let major: CLBeaconMajorValue   // Bus ID
    let minor: CLBeaconMinorValue   // Position (0=FL, 1=FR, 2=RL, 3=RR)
    let rssi: Double
    let timestamp: Date
}

/// Aggregated signal summary for one bus, used to rank candidate buses.
struct BusSignalSummary {
    let busId: String
    let beaconCount: Int
    let avgRSSI: Double

    /// Composite score: more beacons and stronger signal yield a higher score.
    var score: Double { Double(beaconCount) * 10.0 + (100.0 + avgRSSI) }
}

/// A ride event sent to the backend when the rider boards or exits a bus.
struct RideEvent: Codable {
    let bus_id: String
    let event: String           // "enter" or "exit"
    let timestamp: String
    let confidence: Double
}
