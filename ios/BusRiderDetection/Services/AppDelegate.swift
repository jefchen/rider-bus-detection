import UIKit
import CoreLocation

// MARK: - AppDelegate

@UIApplicationMain
class AppDelegate: UIResponder, UIApplicationDelegate {

    var window: UIWindow?
    private var beaconManager: BeaconManager?

    // MARK: - Application Lifecycle

    func application(
        _ application: UIApplication,
        didFinishLaunchingWithOptions launchOptions: [UIApplication.LaunchOptionsKey: Any]?
    ) -> Bool {
        // Initialize and start beacon detection
        beaconManager = BeaconManager()
        beaconManager?.startDetection()

        // Check if the app was launched due to a location event (background wake)
        if let _ = launchOptions?[.location] {
            print("[AppDelegate] Launched from location event — beacon manager initialized.")
        }

        return true
    }

    // MARK: - Background URL Session

    /// Called by the system when a background URLSession has events waiting.
    /// Stashes the completion handler so it can be called after all events are delivered.
    func application(
        _ application: UIApplication,
        handleEventsForBackgroundURLSession identifier: String,
        completionHandler: @escaping () -> Void
    ) {
        let handled = APIService.handleBackgroundSession(
            identifier: identifier,
            completionHandler: completionHandler
        )
        if !handled {
            print("[AppDelegate] Unrecognized background session: \(identifier)")
            completionHandler()
        }
    }
}
