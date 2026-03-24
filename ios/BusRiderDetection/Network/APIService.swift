import Foundation

// MARK: - APIService

/// Handles network communication with the ride-events backend.
/// Uses a background URLSession so that uploads can complete even when the app is suspended.
final class APIService: NSObject {

    // MARK: - Properties

    private static let backgroundSessionIdentifier = "com.busrider.background"
    private static let baseURL = "https://api.example.com/v1/ride-events"

    private lazy var backgroundSession: URLSession = {
        let config = URLSessionConfiguration.background(withIdentifier: APIService.backgroundSessionIdentifier)
        config.isDiscretionary = false
        config.sessionSendsLaunchEvents = true
        config.shouldUseExtendedBackgroundIdleMode = true
        return URLSession(configuration: config, delegate: self, delegateQueue: nil)
    }()

    /// Completion handler stashed by the AppDelegate when the system wakes the app
    /// for background URL session events.
    var backgroundCompletionHandler: (() -> Void)?

    private let encoder: JSONEncoder = {
        let encoder = JSONEncoder()
        encoder.outputFormatting = .sortedKeys
        return encoder
    }()

    // MARK: - Public

    /// Sends a ride event to the backend as a JSON POST request.
    /// Uses a background upload task so the request survives app suspension.
    func triggerEvent(_ event: RideEvent) async throws {
        guard let url = URL(string: APIService.baseURL) else {
            throw APIError.invalidURL
        }

        var request = URLRequest(url: url)
        request.httpMethod = "POST"
        request.setValue("application/json", forHTTPHeaderField: "Content-Type")

        let data = try encoder.encode(event)

        // Write the payload to a temporary file for background upload
        let tempDir = FileManager.default.temporaryDirectory
        let fileURL = tempDir.appendingPathComponent(UUID().uuidString + ".json")
        try data.write(to: fileURL)

        // Background upload task — survives app suspension
        backgroundSession.uploadTask(with: request, fromFile: fileURL).resume()
    }

    /// Called by the AppDelegate to reconnect to the existing background session
    /// when the system wakes the app for completed uploads.
    static func handleBackgroundSession(identifier: String, completionHandler: @escaping () -> Void) -> Bool {
        guard identifier == backgroundSessionIdentifier else { return false }
        // Accessing the shared instance's backgroundSession triggers reconnection
        let service = APIService.shared
        service.backgroundCompletionHandler = completionHandler
        // Touch the session to trigger delegate callbacks
        _ = service.backgroundSession
        return true
    }

    /// Shared instance used for background session reconnection.
    static let shared = APIService()
}

// MARK: - URLSessionDelegate

extension APIService: URLSessionDelegate {

    /// Called when all enqueued background events have been delivered.
    func urlSessionDidFinishEvents(forBackgroundURLSession session: URLSession) {
        DispatchQueue.main.async { [weak self] in
            self?.backgroundCompletionHandler?()
            self?.backgroundCompletionHandler = nil
        }
    }
}

// MARK: - URLSessionTaskDelegate

extension APIService: URLSessionTaskDelegate {

    /// Logs upload completion or failure.
    func urlSession(_ session: URLSession, task: URLSessionTask, didCompleteWithError error: Error?) {
        if let error = error {
            print("[APIService] Upload failed: \(error.localizedDescription)")
        } else if let httpResponse = task.response as? HTTPURLResponse {
            print("[APIService] Upload completed with status \(httpResponse.statusCode)")
        }
    }
}

// MARK: - Errors

enum APIError: Error, LocalizedError {
    case invalidURL
    case encodingFailed

    var errorDescription: String? {
        switch self {
        case .invalidURL: return "Invalid API endpoint URL."
        case .encodingFailed: return "Failed to encode ride event."
        }
    }
}
