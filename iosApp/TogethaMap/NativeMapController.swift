import CoreText
import MapboxMaps
import OSLog
import Shared
import UIKit

final class NativeMapController: UIViewController {
    private let logger = Logger(subsystem: "com.togetha.map", category: "MapAppearance")
    private var settings: MapSettings
    private var styleLoaded: AnyCancelable?
    private var appliedDark: Bool?
    private var appliedThreeDimensional: Bool?

    private var locationObservation: AnyCancelable?
    private var ownCoordinate: CLLocationCoordinate2D?
    private let ownMarker = PersonMapMarker(role: "я", symbol: "person.fill")
    private let partnerMarker = PersonMapMarker(role: "половинка", symbol: "heart.fill")
    private var centeredOnOwn = false
    private var hadPartnerPosition = false
    private var handledCenterRequest: Int32 = 0
    private var routeManager: PolylineAnnotationManager?
    private var renderedRoute: MapRoute?
    private var routeDark: Bool?
    private var lastFollowedCoordinate: CLLocationCoordinate2D?

    init(settings: MapSettings) {
        self.settings = settings
        super.init(nibName: nil, bundle: nil)
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) { fatalError("Use init(settings:)") }

    private static let registerManrope: Void = {
        for weight in ["Regular", "Medium", "SemiBold", "Bold"] {
            if let url = Bundle.main.url(forResource: "Manrope-\(weight)", withExtension: "ttf") {
                CTFontManagerRegisterFontsForURL(url as CFURL, .process, nil)
            }
        }
    }()

    override func loadView() {
        _ = Self.registerManrope
        let styleJSON = Bundle.main.url(forResource: "MapStyle", withExtension: "json")
            .flatMap { try? String(contentsOf: $0, encoding: .utf8) }
        let options = MapInitOptions(
            mapOptions: MapOptions(
                glyphsRasterizationOptions: GlyphsRasterizationOptions(
                    rasterizationMode: .allGlyphsRasterizedLocally,
                    fontFamilies: ["Manrope Regular", "Manrope"]
                )
            ),
            cameraOptions: CameraOptions(
                center: CLLocationCoordinate2D(latitude: settings.centerLatitude, longitude: settings.centerLongitude),
                zoom: settings.zoom,
                pitch: settings.pitch
            ),
            styleJSON: styleJSON
        )
        let map = MapView(frame: .zero, mapInitOptions: options)
        map.gestures.options.pitchEnabled = false
        map.gestures.options.rotateEnabled = false
        map.ornaments.options.compass.visibility = .hidden
        map.ornaments.options.scaleBar.visibility = .hidden
        map.ornaments.options.logo.position = .topLeading
        map.ornaments.options.attributionButton.position = .topTrailing
        // The SDK bottom-aligns the info glyph inside its 44-point hit area.
        let infoButton = map.ornaments.attributionButton.subviews.compactMap { $0 as? UIButton }.first
        infoButton?.contentVerticalAlignment = .top
        // The system glyph has additional top padding even when top-aligned.
        map.ornaments.options.attributionButton.margins.y = LogoViewOptions().margins.y - 2.5

        styleLoaded = map.mapboxMap.onStyleLoaded.observe { [weak self, weak map] _ in
            guard let self, let map else { return }
            self.appliedDark = nil
            self.appliedThreeDimensional = nil
            self.updateAppearance(of: map.mapboxMap)
        }
        view = map
        updateInteractivity(of: map)
        updateAppearance(of: map.mapboxMap)
        updateMarkers(on: map)
        updateRoute(on: map)
    }

    func update(settings: MapSettings) {
        let modeChanged = self.settings.isThreeDimensional != settings.isThreeDimensional
        self.settings = settings
        if let map = viewIfLoaded as? MapView {
            if modeChanged {
                let zoom = map.mapboxMap.cameraState.zoom
                map.mapboxMap.setCamera(to: CameraOptions(
                    zoom: settings.isThreeDimensional ? max(zoom, settings.focusZoom) : nil,
                    pitch: settings.pitch
                ))
            }
            updateInteractivity(of: map)
            updateAppearance(of: map.mapboxMap)
            updateMarkers(on: map)
            updateRoute(on: map)
        }
    }

    private func updateRoute(on map: MapView) {
        guard settings.isVisible else { return }
        let routeChanged = renderedRoute !== settings.route
        guard routeChanged || routeDark != settings.dark else { return }
        renderedRoute = settings.route
        routeDark = settings.dark
        guard let route = settings.route else {
            routeManager?.annotations = []
            return
        }

        let points = route.points.map {
            CLLocationCoordinate2D(latitude: $0.latitude, longitude: $0.longitude)
        }
        let manager = routeManager ?? map.annotations.makePolylineAnnotationManager()
        routeManager = manager
        var line = PolylineAnnotation(lineCoordinates: points)
        line.lineWidth = 6
        line.lineColor = StyleColor(settings.dark
            ? UIColor(red: 0.48, green: 0.78, blue: 1, alpha: 1)
            : UIColor(red: 0.06, green: 0.33, blue: 0.72, alpha: 1))
        line.lineSortKey = 0
        let trafficLines = route.trafficSegments.map { segment in
            var trafficLine = PolylineAnnotation(lineCoordinates: segment.points.map {
                CLLocationCoordinate2D(latitude: $0.latitude, longitude: $0.longitude)
            })
            let rgb = segment.colorRgb
            trafficLine.lineColor = StyleColor(UIColor(
                red: CGFloat((rgb >> 16) & 255) / 255,
                green: CGFloat((rgb >> 8) & 255) / 255,
                blue: CGFloat(rgb & 255) / 255,
                alpha: 1
            ))
            trafficLine.lineWidth = 6
            trafficLine.lineSortKey = 1
            return trafficLine
        }
        manager.annotations = [line] + trafficLines
        guard routeChanged, let camera = try? map.mapboxMap.camera(
            for: points, camera: CameraOptions(pitch: settings.pitch),
            coordinatesPadding: UIEdgeInsets(
                top: min(96, map.bounds.height / 3), left: min(48, map.bounds.width / 3),
                bottom: min(92, map.bounds.height / 3), right: min(48, map.bounds.width / 3)
            ),
            maxZoom: settings.focusZoom, offset: nil
        ) else { return }
        map.mapboxMap.setCamera(to: camera)
    }

    private func updateInteractivity(of map: MapView) {
        map.isUserInteractionEnabled = settings.isVisible
        map.accessibilityElementsHidden = !settings.isVisible
    }

    private func updateMarkers(on map: MapView) {
        if settings.isVisible && locationObservation == nil {
            locationObservation = map.location.onLocationChange.observe { [weak self, weak map] locations in
                guard let self, let map else { return }
                self.ownCoordinate = locations.last?.coordinate
                _ = self.settings.reportOwnLocation(self.ownCoordinate.map {
                    MapCoordinate(latitude: $0.latitude, longitude: $0.longitude)
                })
                self.updatePositions(on: map)
            }
        } else if !settings.isVisible, let observation = locationObservation {
            observation.cancel()
            locationObservation = nil
            ownCoordinate = nil
            _ = settings.reportOwnLocation(nil)
        }
        updatePositions(on: map)
    }

    private func updatePositions(on map: MapView) {
        let partner = settings.partnerPosition.map {
            CLLocationCoordinate2D(latitude: $0.latitude, longitude: $0.longitude)
        }
        let closeTogether = ownCoordinate.flatMap { own in
            partner.map {
                CLLocation(latitude: own.latitude, longitude: own.longitude)
                    .distance(from: CLLocation(latitude: $0.latitude, longitude: $0.longitude)) < 30
            }
        } ?? false
        ownMarker.update(on: map, coordinate: ownCoordinate, identity: settings.ownIdentity,
                         dark: settings.dark, offset: closeTogether ? -25 : 0)
        partnerMarker.update(on: map, coordinate: partner, identity: settings.partnerIdentity,
                             dark: settings.dark, offset: closeTogether ? 25 : 0)
        guard settings.isVisible else { return }
        if settings.routeActive {
            let start = settings.route?.points.first
            let target = settings.demo
                ? start.map { CLLocationCoordinate2D(latitude: $0.latitude, longitude: $0.longitude) }
                : ownCoordinate
            if let target, target.latitude != lastFollowedCoordinate?.latitude ||
                target.longitude != lastFollowedCoordinate?.longitude {
                lastFollowedCoordinate = target
                map.mapboxMap.setCamera(to: CameraOptions(center: target, zoom: max(16, settings.focusZoom), pitch: settings.pitch))
            }
            return
        }
        lastFollowedCoordinate = nil
        if handledCenterRequest != settings.centerRequest {
            guard let target = settings.centerOnOwn ? ownCoordinate : partner else { return }
            map.mapboxMap.setCamera(to: CameraOptions(center: target, zoom: settings.focusZoom, pitch: settings.pitch))
            handledCenterRequest = settings.centerRequest
        } else if handledCenterRequest != 0 || settings.route != nil {
            return
        } else if let ownCoordinate, let partner, !centeredOnOwn || !hadPartnerPosition {
            let camera = try? map.mapboxMap.camera(
                for: [ownCoordinate, partner], camera: CameraOptions(pitch: settings.pitch),
                coordinatesPadding: UIEdgeInsets(
                    top: min(96, map.bounds.height / 3), left: min(64, map.bounds.width / 3),
                    bottom: min(56, map.bounds.height / 3), right: min(64, map.bounds.width / 3)
                ),
                maxZoom: settings.focusZoom, offset: nil
            )
            map.mapboxMap.setCamera(to: camera ?? CameraOptions(center: ownCoordinate, zoom: settings.focusZoom, pitch: settings.pitch))
        } else if let ownCoordinate, !centeredOnOwn {
            map.mapboxMap.setCamera(to: CameraOptions(center: ownCoordinate, zoom: settings.focusZoom, pitch: settings.pitch))
        } else if let partner, !hadPartnerPosition {
            map.mapboxMap.setCamera(to: CameraOptions(center: partner, zoom: settings.focusZoom, pitch: settings.pitch))
        }
        if ownCoordinate != nil { centeredOnOwn = true }
        if partner != nil { hadPartnerPosition = true }
    }

    private func updateAppearance(of map: MapboxMap) {
        guard map.isStyleLoaded else { return }
        do {
            if appliedThreeDimensional != settings.isThreeDimensional {
                try map.setStyleImportConfigProperty(
                    for: "basemap", config: "show3dObjects", value: settings.isThreeDimensional
                )
                appliedThreeDimensional = settings.isThreeDimensional
            }
            guard appliedDark != settings.dark else { return }
            try map.setStyleImportConfigProperty(for: "basemap", config: "lightPreset", value: settings.lightPreset)
            for layer in settings.labelLayers {
                try map.setLayerProperty(for: layer, property: "text-color", value: settings.textColor(layer: layer))
                try map.setLayerProperty(for: layer, property: "text-halo-color", value: settings.textHaloColor)
            }
            appliedDark = settings.dark
        } catch {
            logger.error("Could not update map appearance: \(error.localizedDescription)")
        }
    }

}

private final class PersonMapMarker {
    private let role: String
    private let symbol: String
    private let view = UIView(frame: .zero)
    private let frame = UIView()
    private let photo = UIImageView()
    private let tip = UIView()
    private let badge = UIImageView()
    private var annotation: ViewAnnotation?
    private var encodedPhoto: String?

    init(role: String, symbol: String) {
        self.role = role
        self.symbol = symbol
        view.isAccessibilityElement = true
        frame.layer.cornerRadius = 17
        frame.layer.borderWidth = 2
        frame.layer.shadowColor = UIColor.black.cgColor
        frame.layer.shadowOpacity = 0.26
        frame.layer.shadowRadius = 4
        frame.layer.shadowOffset = CGSize(width: 0, height: 2)
        photo.layer.cornerRadius = 13
        photo.clipsToBounds = true
        tip.layer.cornerRadius = 2
        tip.transform = CGAffineTransform(rotationAngle: .pi / 4)

        view.addSubview(tip)
        view.addSubview(frame)
        frame.addSubview(photo)
        frame.addSubview(badge)
        badge.image = UIImage(systemName: symbol, withConfiguration: UIImage.SymbolConfiguration(pointSize: 8, weight: .semibold))
        badge.contentMode = .center
        badge.layer.cornerRadius = 8
        badge.layer.borderWidth = 1
        for child in [tip, frame, photo, badge] { child.translatesAutoresizingMaskIntoConstraints = false }
        NSLayoutConstraint.activate([
            view.widthAnchor.constraint(equalToConstant: 48),
            view.heightAnchor.constraint(equalToConstant: 54),
            frame.topAnchor.constraint(equalTo: view.topAnchor),
            frame.leadingAnchor.constraint(equalTo: view.leadingAnchor),
            frame.trailingAnchor.constraint(equalTo: view.trailingAnchor),
            frame.heightAnchor.constraint(equalToConstant: 48),
            tip.widthAnchor.constraint(equalToConstant: 10),
            tip.heightAnchor.constraint(equalToConstant: 10),
            tip.centerXAnchor.constraint(equalTo: view.centerXAnchor),
            tip.centerYAnchor.constraint(equalTo: view.bottomAnchor, constant: -7),
            photo.topAnchor.constraint(equalTo: frame.topAnchor, constant: 4),
            photo.bottomAnchor.constraint(equalTo: frame.bottomAnchor, constant: -4),
            photo.leadingAnchor.constraint(equalTo: frame.leadingAnchor, constant: 4),
            photo.trailingAnchor.constraint(equalTo: frame.trailingAnchor, constant: -4),
            badge.widthAnchor.constraint(equalToConstant: 16),
            badge.heightAnchor.constraint(equalToConstant: 16),
            badge.trailingAnchor.constraint(equalTo: frame.trailingAnchor, constant: -2),
            badge.bottomAnchor.constraint(equalTo: frame.bottomAnchor, constant: -2)
        ])
    }

    func update(on map: MapView, coordinate: CLLocationCoordinate2D?, identity: MapIdentity?, dark: Bool, offset: CGFloat) {
        guard let coordinate else {
            annotation?.remove()
            annotation = nil
            return
        }
        let fill = dark ? UIColor(red: 0.14, green: 0.19, blue: 0.26, alpha: 1)
                        : UIColor(red: 0.96, green: 0.97, blue: 0.99, alpha: 1)
        let accent = dark ? UIColor(red: 0.72, green: 0.82, blue: 0.97, alpha: 1)
                          : UIColor(red: 0.23, green: 0.33, blue: 0.49, alpha: 1)
        frame.backgroundColor = fill
        frame.layer.borderColor = accent.cgColor
        tip.backgroundColor = accent
        photo.tintColor = accent
        badge.tintColor = fill
        badge.backgroundColor = accent
        badge.layer.borderColor = fill.cgColor
        view.accessibilityLabel = [role, identity?.name].compactMap { $0 }.joined(separator: ", ")
        if encodedPhoto != identity?.photo || photo.image == nil {
            encodedPhoto = identity?.photo
            let avatar = encodedPhoto.flatMap { Data(base64Encoded: $0) }.flatMap { UIImage(data: $0) }
            badge.isHidden = avatar == nil
            photo.contentMode = avatar == nil ? .center : .scaleAspectFill
            photo.image = avatar ?? UIImage(systemName: symbol, withConfiguration: UIImage.SymbolConfiguration(pointSize: 17))
        }
        if let annotation {
            annotation.variableAnchors = [.init(anchor: .bottom, offsetX: offset)]
            annotation.annotatedFeature = .geometry(Point(coordinate))
        } else {
            let item = ViewAnnotation(coordinate: coordinate, view: view)
            item.variableAnchors = [.init(anchor: .bottom, offsetX: offset)]
            item.allowOverlap = true
            map.viewAnnotations.add(item)
            annotation = item
        }
    }
}
