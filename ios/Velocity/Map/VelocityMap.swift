@preconcurrency import MapLibre
import SwiftUI

/// Something at a place on the map, drawn with SwiftUI.
struct MapMarker: Identifiable {
    let id: String
    var point: Point
    /// The part of the picture that is exactly on the place.
    var anchor = UnitPoint.center
    /// What riders who can't see the map hear.
    let name: String
    /// Higher ones are on top.
    var order = 0
    var action: (() -> Void)?
    let view: AnyView

    init(
        id: String, point: Point, anchor: UnitPoint = .center, name: String, order: Int = 0,
        action: (() -> Void)? = nil, @ViewBuilder view: () -> some View
    ) {
        self.id = id
        self.point = point
        self.anchor = anchor
        self.name = name
        self.order = order
        self.action = action
        self.view = AnyView(view())
    }
}

/// Which part of the world the map shows. When it changes, the map moves there. In between,
/// the rider can move the map.
enum MapFocus: Equatable {
    /// All of India.
    case country
    /// All of these places.
    case places([Point])
    case place(Point, zoom: Double)
    /// From behind a rider who is on the way.
    case follow(Point, heading: Double)
}

/// The map of the app. MapLibre draws it with free map data from OpenFreeMap, in our own
/// colours, see `map-style/`.
struct VelocityMap: UIViewRepresentable {
    var focus: MapFocus
    /// Raise it to go back to `focus` after the rider moved the map.
    var focusCount = 0
    var markers: [MapMarker] = []
    /// The road of the ride.
    var line: [Point] = []
    /// The rider moved the map with their fingers.
    var onDrag: (() -> Void)?
    /// The map stopped here. The zoom is about 4 for a country and 16 for a street.
    var onStop: ((Point, _ zoom: Double) -> Void)?

    private var top: CGFloat = 0
    private var bottom: CGFloat = 0
    private var left: CGFloat = 0

    @Environment(\.colorScheme) private var scheme
    @Environment(Session.self) private var session

    init(
        focus: MapFocus, focusCount: Int = 0, markers: [MapMarker] = [], line: [Point] = [],
        onDrag: (() -> Void)? = nil, onStop: ((Point, _ zoom: Double) -> Void)? = nil
    ) {
        self.focus = focus
        self.focusCount = focusCount
        self.markers = markers
        self.line = line
        self.onDrag = onDrag
        self.onStop = onStop
    }

    /// How much of the map is behind other things. What it shows stays between them.
    /// On the left, only a small button is in the way.
    func covered(top: CGFloat, bottom: CGFloat, left: CGFloat = 0) -> VelocityMap {
        var copy = self
        copy.top = top
        copy.bottom = bottom
        copy.left = left
        return copy
    }

    func makeCoordinator() -> MapDriver { MapDriver() }

    func makeUIView(context: Context) -> MapView {
        let view = MapView(frame: .zero, styleURL: Self.style(context.environment.colorScheme))
        view.delegate = context.coordinator
        view.automaticallyAdjustsContentInset = false
        view.showsLogoView = false
        view.showsCompassView = false
        view.isPitchEnabled = false
        view.maximumZoomLevel = 18
        // Who made the map must stay visible.
        view.attributionButtonPosition = .bottomLeft
        view.attributionButtonMargins = CGPoint(x: 14 + left, y: 8)
        view.accessibilityIdentifier = "map"
        view.onNewSize = { [weak driver = context.coordinator, weak view] in
            if let driver, let view { driver.showFocus(on: view, isAnimated: false) }
        }
        return view
    }

    func updateUIView(_ view: MapView, context: Context) {
        let driver = context.coordinator
        driver.onDrag = onDrag
        driver.onStop = onStop

        if driver.scheme != scheme {
            if driver.scheme != nil { view.styleURL = Self.style(scheme) }
            driver.scheme = scheme
        }
        view.attributionButton.tintColor = UIColor(scheme == .dark ? .white : .black)

        let covered = UIEdgeInsets(top: top, left: 0, bottom: bottom, right: 0)
        let isCoveredNow = view.contentInset != covered
        if isCoveredNow { view.contentInset = covered }

        driver.show(markers, on: view) { marker in
            AnyView(marker.view.velocityLook().environment(session))
        }
        driver.show(line: line, on: view)
        let isFirst = driver.focus == nil
        let isNew = driver.focus != focus || driver.focusCount != focusCount
        if isNew || (isCoveredNow && !driver.isMovedByRider) {
            driver.focus = focus
            driver.focusCount = focusCount
            driver.showFocus(on: view, isAnimated: !isFirst)
        }
    }

    static func dismantleUIView(_ view: MapView, coordinator: MapDriver) {
        view.delegate = nil
    }

    private static func style(_ scheme: ColorScheme) -> URL {
        let name = scheme == .dark ? "map-dark" : "map-light"
        guard let url = Bundle.main.url(forResource: name, withExtension: "json") else {
            fatalError("\(name).json is missing. Run map-style/make.mjs")
        }
        return url
    }
}

/// Tells when the map gets its size, because before that it can't fit anything.
final class MapView: MLNMapView {
    var onNewSize: (() -> Void)?
    private var lastSize = CGSize.zero

    override func layoutSubviews() {
        super.layoutSubviews()
        guard bounds.size != lastSize, bounds.width > 0, bounds.height > 0 else { return }
        lastSize = bounds.size
        onNewSize?()
    }
}

/// Keeps one map the way `VelocityMap` describes it.
final class MapDriver: NSObject, MLNMapViewDelegate {
    var focus: MapFocus?
    var focusCount = 0
    var scheme: ColorScheme?
    var onDrag: (() -> Void)?
    var onStop: ((Point, Double) -> Void)?
    private(set) var isMovedByRider = false

    private var shown: [String: (marker: MapMarker, spot: MLNPointAnnotation)] = [:]
    private var decorate: (MapMarker) -> AnyView = { $0.view }
    private var line: [Point] = []

    // MARK: - Markers

    func show(
        _ markers: [MapMarker], on map: MLNMapView, decorate: @escaping (MapMarker) -> AnyView
    ) {
        self.decorate = decorate
        let ids = Set(markers.map(\.id))
        let gone = shown.filter { !ids.contains($0.key) }
        if !gone.isEmpty {
            map.removeAnnotations(gone.map(\.value.spot))
            for id in gone.keys { shown[id] = nil }
        }
        for marker in markers {
            if let spot = shown[marker.id]?.spot {
                let hasMoved = shown[marker.id]?.marker.point != marker.point
                shown[marker.id] = (marker, spot)
                (map.view(for: spot) as? MarkerView)?.show(marker, decorate(marker))
                if hasMoved {
                    // Locations come every few seconds. This makes riders glide between them.
                    UIView.animate(withDuration: 0.9, delay: 0, options: .curveLinear) {
                        spot.coordinate = marker.point.coordinate
                    }
                }
            } else {
                let spot = MLNPointAnnotation()
                spot.coordinate = marker.point.coordinate
                spot.title = marker.id
                shown[marker.id] = (marker, spot)
                map.addAnnotation(spot)
            }
        }
    }

    func mapView(_ mapView: MLNMapView, viewFor annotation: any MLNAnnotation) -> MLNAnnotationView? {
        guard let id = annotation.title ?? nil, let marker = shown[id]?.marker else { return nil }
        let view = MarkerView(reuseIdentifier: nil)
        view.show(marker, decorate(marker))
        return view
    }

    func mapView(_ mapView: MLNMapView, didSelect annotation: any MLNAnnotation) {
        mapView.deselectAnnotation(annotation, animated: false)
        guard let id = annotation.title ?? nil else { return }
        shown[id]?.marker.action?()
    }

    // MARK: - The road

    func show(line: [Point], on map: MLNMapView) {
        guard line != self.line else { return }
        self.line = line
        drawLine(on: map.style)
    }

    func mapView(_ mapView: MLNMapView, didFinishLoading style: MLNStyle) {
        drawLine(on: style)
    }

    /// The style already has the line, but without a road.
    private func drawLine(on style: MLNStyle?) {
        guard let source = style?.source(withIdentifier: "route") as? MLNShapeSource else { return }
        var points = line.map(\.coordinate)
        source.shape = points.count < 2
            ? nil : MLNPolylineFeature(coordinates: &points, count: UInt(points.count))
    }

    // MARK: - What the map shows

    func showFocus(on map: MLNMapView, isAnimated: Bool) {
        guard let focus, map.bounds.width > 0 else { return }
        isMovedByRider = false
        switch focus {
        case .country:
            map.setCenter(
                CLLocationCoordinate2D(latitude: 21.5, longitude: 79), zoomLevel: 3.6,
                direction: 0, animated: isAnimated)
        case .place(let point, let zoom):
            map.setCenter(
                point.coordinate, zoomLevel: zoom, direction: 0, animated: isAnimated)
        case .places(let points):
            guard let first = points.first else { return }
            // The library can't fit places that are all the same.
            if points.allSatisfy({ $0.meters(to: first) < 400 }) {
                map.setCenter(first.coordinate, zoomLevel: 14, direction: 0, animated: isAnimated)
                return
            }
            var all = points.map(\.coordinate)
            map.setVisibleCoordinates(
                &all, count: UInt(all.count),
                // Names stand above their place, and reach to both sides of it.
                edgePadding: UIEdgeInsets(top: 58, left: 78, bottom: 26, right: 78),
                direction: 0, duration: isAnimated ? 0.6 : 0,
                animationTimingFunction: CAMediaTimingFunction(name: .easeInEaseOut),
                completionHandler: nil)
        case .follow(let point, let heading):
            let pitch: CGFloat = 50
            let camera = MLNMapCamera(
                lookingAtCenter: point.coordinate,
                altitude: MLNAltitudeForZoomLevel(15.6, pitch, point.lat, map.bounds.size),
                pitch: pitch, heading: heading)
            map.setCamera(
                camera, withDuration: isAnimated ? 0.9 : 0,
                animationTimingFunction: CAMediaTimingFunction(name: .linear))
        }
    }

    func mapView(
        _ mapView: MLNMapView, regionWillChangeWith reason: MLNCameraChangeReason, animated: Bool
    ) {
        let fingers: MLNCameraChangeReason = [
            .gesturePan, .gesturePinch, .gestureRotate, .gestureZoomIn, .gestureZoomOut,
            .gestureOneFingerZoom, .gestureTilt,
        ]
        guard !reason.isDisjoint(with: fingers) else { return }
        isMovedByRider = true
        onDrag?()
    }

    func mapView(
        _ mapView: MLNMapView, regionDidChangeWith reason: MLNCameraChangeReason, animated: Bool
    ) {
        let center = mapView.centerCoordinate
        onStop?(Point(lat: center.latitude, lng: center.longitude), mapView.zoomLevel)
    }
}

/// Puts a SwiftUI view on the map.
private final class MarkerView: MLNAnnotationView {
    private let host = UIHostingController(rootView: AnyView(EmptyView()))

    override init(reuseIdentifier: String?) {
        super.init(reuseIdentifier: reuseIdentifier)
        host.view.backgroundColor = .clear
        host.safeAreaRegions = []
        addSubview(host.view)
        isAccessibilityElement = true
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) { fatalError("not used") }

    func show(_ marker: MapMarker, _ view: AnyView) {
        host.rootView = view
        let size = host.sizeThatFits(in: CGSize(width: 320, height: 320))
        if size != bounds.size {
            bounds = CGRect(origin: .zero, size: size)
            host.view.frame = bounds
        }
        centerOffset = CGVector(
            dx: (0.5 - marker.anchor.x) * size.width, dy: (0.5 - marker.anchor.y) * size.height)
        layer.zPosition = CGFloat(marker.order)
        accessibilityLabel = marker.name
        accessibilityIdentifier = marker.id
        accessibilityTraits = marker.action == nil ? .image : .button
    }
}

extension Point {
    var coordinate: CLLocationCoordinate2D { .init(latitude: lat, longitude: lng) }

    func meters(to other: Point) -> Double {
        CLLocation(latitude: lat, longitude: lng)
            .distance(from: CLLocation(latitude: other.lat, longitude: other.lng))
    }
}
