@preconcurrency import CoreLocation

/// One reading of the phone's GPS.
struct Fix: Equatable {
    var point: Point
    /// Metres. Negative when the reading is useless.
    var accuracy: Double
    /// Metres per second. Only used on this phone, and never sent.
    var speed: Double
    /// Degrees from north. Negative when unknown.
    var course: Double
    var time: Date
}

/// Decides which readings to send: every 3 seconds when moving, every 30 when stopped.
/// This saves battery and mobile data.
struct SharingRule {
    private var last: Fix?

    mutating func shouldSend(_ fix: Fix, now: Date = .now) -> Bool {
        guard (0...100).contains(fix.accuracy), now.timeIntervalSince(fix.time) < 10 else {
            return false
        }
        if let last {
            // GPS drifts a little while standing still. That isn't movement.
            let hasMoved = fix.speed > 1
                || last.point.meters(to: fix.point) > max(15, fix.accuracy)
            // Readings come about once a second, and not exactly on time.
            let wait = hasMoved ? 2.8 : 30
            guard fix.time.timeIntervalSince(last.time) >= wait else { return false }
        }
        last = fix
        return true
    }

    /// The next good reading is sent at once, such as after reconnecting.
    mutating func reset() { last = nil }
}

/// Follows the phone during a live ride, also with the screen off.
final class LocationSharer: NSObject, CLLocationManagerDelegate {
    var onFix: (Fix) -> Void = { _ in }
    /// False when the rider doesn't allow location.
    var onPermission: (Bool) -> Void = { _ in }

    private let manager = CLLocationManager()
    private var isRunning = false

    func start() {
        isRunning = true
        manager.delegate = self
        manager.activityType = .automotiveNavigation
        manager.desiredAccuracy = kCLLocationAccuracyBest
        // Otherwise iOS may stop at a long break and not start again.
        manager.pausesLocationUpdatesAutomatically = false
        manager.allowsBackgroundLocationUpdates = true
        manager.showsBackgroundLocationIndicator = true
        begin()
    }

    func stop() {
        isRunning = false
        manager.stopUpdatingLocation()
    }

    private func begin() {
        switch manager.authorizationStatus {
        case .notDetermined:
            manager.requestWhenInUseAuthorization()
        case .authorizedAlways, .authorizedWhenInUse:
            onPermission(true)
            manager.startUpdatingLocation()
        default:
            onPermission(false)
        }
    }

    func locationManagerDidChangeAuthorization(_ manager: CLLocationManager) {
        if isRunning, manager.authorizationStatus != .notDetermined { begin() }
    }

    func locationManager(_ manager: CLLocationManager, didUpdateLocations all: [CLLocation]) {
        guard isRunning, let latest = all.last else { return }
        onFix(
            Fix(
                point: Point(lat: latest.coordinate.latitude, lng: latest.coordinate.longitude),
                accuracy: latest.horizontalAccuracy, speed: latest.speed,
                course: latest.course, time: latest.timestamp))
    }

    /// iOS keeps trying by itself, so there is nothing to do.
    func locationManager(_ manager: CLLocationManager, didFailWithError error: any Error) {}
}
