@preconcurrency import CoreLocation

/// Finds out once where the phone is. The live map will need its own, because it keeps going.
final class LocationFinder: NSObject, CLLocationManagerDelegate {
    private let manager = CLLocationManager()
    private var waiting: [CheckedContinuation<Point?, Never>] = []

    /// Asks for permission if needed. Empty if the rider said no or there is no signal.
    func current() async -> Point? {
        #if DEBUG
        if Demo.isOn { return Point(lat: 19.05495, lng: 72.8294) }
        #endif
        return await withCheckedContinuation { continuation in
            waiting.append(continuation)
            if waiting.count == 1 {
                manager.delegate = self
                manager.desiredAccuracy = kCLLocationAccuracyHundredMeters
                ask()
            }
        }
    }

    private func ask() {
        switch manager.authorizationStatus {
        case .notDetermined: manager.requestWhenInUseAuthorization()
        case .authorizedAlways, .authorizedWhenInUse: manager.requestLocation()
        default: finish(nil)
        }
    }

    private func finish(_ point: Point?) {
        let all = waiting
        waiting = []
        for continuation in all { continuation.resume(returning: point) }
    }

    func locationManagerDidChangeAuthorization(_ manager: CLLocationManager) {
        if !waiting.isEmpty, manager.authorizationStatus != .notDetermined { ask() }
    }

    func locationManager(_ manager: CLLocationManager, didUpdateLocations all: [CLLocation]) {
        finish(all.last.map { Point(lat: $0.coordinate.latitude, lng: $0.coordinate.longitude) })
    }

    func locationManager(_ manager: CLLocationManager, didFailWithError error: any Error) {
        finish(nil)
    }
}
