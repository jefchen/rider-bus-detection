import Foundation
import CoreLocation

// MARK: - Ride State

/// Represents the four states of the rider detection lifecycle.
enum RideState {
    case outside        // Rider is not on any bus
    case possibleEnter  // Beacons detected; waiting for dwell confirmation
    case inside         // Rider confirmed aboard a bus
    case possibleExit   // Signal lost; waiting for dwell confirmation before declaring exit
}

// MARK: - Ride State Machine

/// Processes beacon readings and determines when a rider boards or exits a bus.
/// Uses a dwell-time approach to avoid false triggers from brief proximity.
final class RideStateMachine {

    // MARK: - Callbacks

    /// Called when the rider is confirmed aboard a bus.
    var onEnter: ((_ busId: String) -> Void)?

    /// Called when the rider is confirmed to have exited a bus.
    var onExit: ((_ busId: String) -> Void)?

    // MARK: - State

    private(set) var state: RideState = .outside
    private var candidateBusId: String?
    private var dwellStart: Date?
    private var currentBusId: String?

    // MARK: - Processing

    /// Accepts a batch of beacon readings (typically from one ranging cycle),
    /// groups them by bus, scores each bus, and advances the state machine.
    func process(readings: [BeaconReading]) {
        let now = Date()

        // Group readings by major (bus ID) and filter by enter RSSI threshold
        let grouped = Dictionary(grouping: readings) { String($0.major) }

        // Build a signal summary for each bus
        let summaries: [BusSignalSummary] = grouped.compactMap { busId, busReadings in
            // Only count beacons whose RSSI is strong enough
            let strong = busReadings.filter { $0.rssi > BusBeaconConfig.enterRSSIThreshold }
            guard !strong.isEmpty else { return nil }

            let avgRSSI = strong.map(\.rssi).reduce(0, +) / Double(strong.count)
            // Count distinct beacon positions (minor values)
            let distinctMinors = Set(strong.map { $0.minor }).count
            return BusSignalSummary(busId: busId, beaconCount: distinctMinors, avgRSSI: avgRSSI)
        }

        // Pick the best candidate bus: must meet minimum beacon count, then highest score
        let bestCandidate = summaries
            .filter { $0.beaconCount >= BusBeaconConfig.minBeaconsForInside }
            .max(by: { $0.score < $1.score })

        switch state {
        case .outside:
            handleOutside(candidate: bestCandidate, now: now)

        case .possibleEnter:
            handlePossibleEnter(candidate: bestCandidate, now: now)

        case .inside:
            handleInside(readings: readings, now: now)

        case .possibleExit:
            handlePossibleExit(readings: readings, now: now)
        }
    }

    // MARK: - State Handlers

    /// Outside: if a strong candidate appears, transition to possibleEnter.
    private func handleOutside(candidate: BusSignalSummary?, now: Date) {
        guard let candidate = candidate else { return }
        state = .possibleEnter
        candidateBusId = candidate.busId
        dwellStart = now
    }

    /// PossibleEnter: if the same candidate persists past the dwell time, confirm entry.
    /// If the candidate disappears, revert to outside.
    private func handlePossibleEnter(candidate: BusSignalSummary?, now: Date) {
        guard let candidate = candidate, candidate.busId == candidateBusId else {
            // Lost the candidate — reset
            state = .outside
            candidateBusId = nil
            dwellStart = nil
            return
        }

        guard let start = dwellStart else { return }
        if now.timeIntervalSince(start) >= BusBeaconConfig.enterDwellSeconds {
            // Dwell time met — rider is aboard
            state = .inside
            currentBusId = candidateBusId
            candidateBusId = nil
            dwellStart = nil
            if let busId = currentBusId {
                onEnter?(busId)
            }
        }
    }

    /// Inside: check whether the current bus's beacons have dropped below exit RSSI.
    /// If so, transition to possibleExit.
    private func handleInside(readings: [BeaconReading], now: Date) {
        guard let busId = currentBusId else { return }
        let busKey = UInt16(busId) ?? 0

        // Find readings for the current bus
        let busReadings = readings.filter { $0.major == busKey }

        // Check if any beacon is still strong enough to keep the rider "inside"
        let strongCount = busReadings.filter { $0.rssi > BusBeaconConfig.exitRSSIThreshold }.count
        let distinctStrong = Set(busReadings.filter { $0.rssi > BusBeaconConfig.exitRSSIThreshold }.map { $0.minor }).count

        if distinctStrong < BusBeaconConfig.minBeaconsForInside || strongCount == 0 {
            // Signal degraded — start exit dwell timer
            state = .possibleExit
            dwellStart = now
        }
    }

    /// PossibleExit: if signal stays weak past the dwell time, confirm exit.
    /// If signal recovers, go back to inside.
    private func handlePossibleExit(readings: [BeaconReading], now: Date) {
        guard let busId = currentBusId else { return }
        let busKey = UInt16(busId) ?? 0

        let busReadings = readings.filter { $0.major == busKey }
        let distinctStrong = Set(busReadings.filter { $0.rssi > BusBeaconConfig.exitRSSIThreshold }.map { $0.minor }).count

        if distinctStrong >= BusBeaconConfig.minBeaconsForInside {
            // Signal recovered — rider is still inside
            state = .inside
            dwellStart = nil
            return
        }

        guard let start = dwellStart else { return }
        if now.timeIntervalSince(start) >= BusBeaconConfig.exitDwellSeconds {
            // Dwell time met — rider has exited
            state = .outside
            dwellStart = nil
            let exitedBusId = currentBusId
            currentBusId = nil
            if let exitedBusId = exitedBusId {
                onExit?(exitedBusId)
            }
        }
    }
}
