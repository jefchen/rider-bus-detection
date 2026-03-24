import Foundation
import CoreLocation

// MARK: - BeaconManager

/// Manages iBeacon monitoring and ranging using CoreLocation.
/// Detects nearby bus beacons and feeds readings into the RideStateMachine.
final class BeaconManager: NSObject {

    // MARK: - Properties

    private let locationManager = CLLocationManager()
    private let stateMachine = RideStateMachine()
    private let apiService = APIService()
    private let beaconRegion: CLBeaconRegion

    // MARK: - Init

    override init() {
        // Create a beacon region for the entire fleet UUID
        beaconRegion = CLBeaconRegion(
            uuid: BusBeaconConfig.fleetUUID,
            identifier: "com.busrider.fleet"
        )
        beaconRegion.notifyOnEntry = true
        beaconRegion.notifyOnExit = true
        beaconRegion.notifyEntryStateOnDisplay = true

        super.init()

        locationManager.delegate = self
        locationManager.allowsBackgroundLocationUpdates = true
        locationManager.pausesLocationUpdatesAutomatically = false

        // Wire up state machine callbacks to send API events
        stateMachine.onEnter = { [weak self] busId in
            self?.handleRideEvent(busId: busId, event: "enter")
        }
        stateMachine.onExit = { [weak self] busId in
            self?.handleRideEvent(busId: busId, event: "exit")
        }
    }

    // MARK: - Public

    /// Requests Always authorization and begins monitoring the fleet beacon region.
    func startDetection() {
        locationManager.requestAlwaysAuthorization()
        locationManager.startMonitoring(for: beaconRegion)
    }

    /// Stops all monitoring and ranging.
    func stopDetection() {
        locationManager.stopMonitoring(for: beaconRegion)
        let constraint = CLBeaconIdentityConstraint(uuid: BusBeaconConfig.fleetUUID)
        locationManager.stopRangingBeacons(satisfying: constraint)
    }

    // MARK: - Private

    /// Begins ranging beacons within the fleet region.
    private func startRanging() {
        let constraint = CLBeaconIdentityConstraint(uuid: BusBeaconConfig.fleetUUID)
        locationManager.startRangingBeacons(satisfying: constraint)
    }

    /// Stops ranging beacons.
    private func stopRanging() {
        let constraint = CLBeaconIdentityConstraint(uuid: BusBeaconConfig.fleetUUID)
        locationManager.stopRangingBeacons(satisfying: constraint)
    }

    /// Sends a ride event to the backend via APIService.
    private func handleRideEvent(busId: String, event: String) {
        let formatter = ISO8601DateFormatter()
        let rideEvent = RideEvent(
            bus_id: busId,
            event: event,
            timestamp: formatter.string(from: Date()),
            confidence: 0.95
        )
        Task {
            do {
                try await apiService.triggerEvent(rideEvent)
            } catch {
                print("[BeaconManager] Failed to send \(event) event for bus \(busId): \(error)")
            }
        }
    }
}

// MARK: - CLLocationManagerDelegate

extension BeaconManager: CLLocationManagerDelegate {

    /// Called when the device enters the monitored beacon region.
    func locationManager(_ manager: CLLocationManager, didEnterRegion region: CLRegion) {
        guard region.identifier == beaconRegion.identifier else { return }
        startRanging()
    }

    /// Called when the device exits the monitored beacon region.
    func locationManager(_ manager: CLLocationManager, didExitRegion region: CLRegion) {
        guard region.identifier == beaconRegion.identifier else { return }
        stopRanging()
    }

    /// Called when the monitoring state is determined for a region.
    func locationManager(_ manager: CLLocationManager, didDetermineState state: CLRegionState, for region: CLRegion) {
        guard region.identifier == beaconRegion.identifier else { return }
        switch state {
        case .inside:
            startRanging()
        case .outside, .unknown:
            stopRanging()
        @unknown default:
            break
        }
    }

    /// Called each time beacons are ranged — converts to BeaconReading and feeds the state machine.
    func locationManager(_ manager: CLLocationManager, didRange beacons: [CLBeacon], satisfying constraint: CLBeaconIdentityConstraint) {
        let now = Date()
        let readings: [BeaconReading] = beacons.compactMap { beacon in
            // Skip beacons with unknown RSSI
            guard beacon.rssi != 0 else { return nil }
            return BeaconReading(
                uuid: beacon.uuid,
                major: beacon.major.uint16Value,
                minor: beacon.minor.uint16Value,
                rssi: Double(beacon.rssi),
                timestamp: now
            )
        }
        guard !readings.isEmpty else { return }
        stateMachine.process(readings: readings)
    }

    /// Handles monitoring failures.
    func locationManager(_ manager: CLLocationManager, monitoringDidFailFor region: CLRegion?, withError error: Error) {
        print("[BeaconManager] Monitoring failed for region \(region?.identifier ?? "unknown"): \(error)")
    }

    /// Handles ranging failures.
    func locationManager(_ manager: CLLocationManager, didFailRangingFor constraint: CLBeaconIdentityConstraint, error: Error) {
        print("[BeaconManager] Ranging failed: \(error)")
    }

    /// Handles authorization changes.
    func locationManagerDidChangeAuthorization(_ manager: CLLocationManager) {
        switch manager.authorizationStatus {
        case .authorizedAlways:
            startDetection()
        case .authorizedWhenInUse:
            // Prompt user to upgrade to Always
            print("[BeaconManager] Only WhenInUse granted — background detection will not work.")
        case .denied, .restricted:
            print("[BeaconManager] Location access denied or restricted.")
        case .notDetermined:
            break
        @unknown default:
            break
        }
    }
}
