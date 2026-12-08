import AVFoundation
import CoreImage
import CoreLocation
import Foundation
import ImageIO
import MapboxMaps
import PhotosUI
import Security
import Shared
import UIKit
import UniformTypeIdentifiers
import VisionKit

final class NativeAppServices: NSObject, CLLocationManagerDelegate, URLSessionTaskDelegate, PHPickerViewControllerDelegate, DataScannerViewControllerDelegate {
    private let locationManager = CLLocationManager()
    private let endpoint: String
    private var installedBuild: Int32 {
        Int32(Bundle.main.object(forInfoDictionaryKey: "CFBundleVersion") as? String ?? "") ?? 1
    }
    private var mapLocationPermission: ((String?) -> Void)?
    private var completion: ((String?) -> Void)?
    private var qrCompletion: ((QrScanResult) -> Void)?
    private weak var dataScanner: DataScannerViewController?
    private var photoCompletion: ((String?, String?) -> Void)?
    private var pendingToken: String?
    private var requestingFullAccuracy = false
    private var trackingToken: String?
    private let uploader = LocationUploader()
    private var preferenceKey: String { "togetha-live-location:" + endpoint }
    private var trackingEnabled: Bool { UserDefaults.standard.bool(forKey: preferenceKey) }
    private lazy var session = URLSession(configuration: .ephemeral)

    override init() {
        let configured = Bundle.main.object(forInfoDictionaryKey: "TogethaAPIURL") as? String ?? ""
        #if DEBUG && targetEnvironment(simulator)
        let allowsLocalAPI = configured == "http://localhost:8766"
        #else
        let allowsLocalAPI = false
        #endif
        if let url = URLComponents(string: configured), url.scheme == "https",
           url.host != nil, url.user == nil, url.password == nil, url.query == nil, url.fragment == nil {
            endpoint = configured
        } else {
            endpoint = allowsLocalAPI ? configured : ""
        }
        super.init()
        locationManager.delegate = self
        locationManager.desiredAccuracy = kCLLocationAccuracyBest
        locationManager.pausesLocationUpdatesAutomatically = false
    }

    var bridge: AppServices {
        AppServices(
            request: { [self] method, path, token, body, done in
                request(method, path, token, body) { _ = done($0) }
            },
            requestMapLocationPermission: { [self] done in requestMapLocationPermission { _ = done($0) } },
            startTracking: { [self] token, done in startTracking(token: token) { _ = done($0) } },
            stopTracking: { [self] in stopTracking() },
            trackingEnabled: { [self] in KotlinBoolean(bool: trackingEnabled) },
            isForeground: { KotlinBoolean(bool: UIApplication.shared.applicationState == .active) },
            updatePlatform: "ios",
            installedBuild: installedBuild,
            installUpdate: { [self] offer, done in installUpdate(offer) { _ = done($0) } },
            loadToken: { [self] in loadToken() },
            saveToken: { [self] token in saveToken(token) },
            pickProfilePhoto: { [self] done in pickProfilePhoto { _ = done($0, $1) } },
            makeQrImage: { [self] in makeQrImage($0) },
            scanQr: { [self] done in scanQr { _ = done($0) } },
            requestDirections: { [self] path, done in requestDirections(path) { _ = done($0) } }
        )
    }

    private func frontController() -> UIViewController? {
        let window = UIApplication.shared.connectedScenes
            .compactMap { $0 as? UIWindowScene }
            .first { $0.activationState == .foregroundActive }?.keyWindow
        var presenter = window?.rootViewController
        while let presented = presenter?.presentedViewController {
            presenter = presented
        }
        return presenter
    }

    private func makeQrImage(_ payload: String) -> String? {
        guard let filter = CIFilter(name: "CIQRCodeGenerator") else { return nil }
        filter.setValue(Data(payload.utf8), forKey: "inputMessage")
        guard let qr = filter.outputImage?.transformed(by: CGAffineTransform(scaleX: 8, y: 8)),
              let image = CIContext().createCGImage(qr, from: qr.extent) else { return nil }
        return UIImage(cgImage: image).pngData()?.base64EncodedString()
    }

    private func scanQr(done: @escaping (QrScanResult) -> Void) {
        guard DataScannerViewController.isSupported else {
            done(QrScanResult(payload: nil, error: "камера недоступна", manualEntry: true))
            return
        }
        AVCaptureDevice.requestAccess(for: .video) { [weak self] granted in
            DispatchQueue.main.async {
                guard let self, granted, DataScannerViewController.isAvailable,
                      let presenter = self.frontController() else {
                    done(QrScanResult(payload: nil, error: "камера недоступна", manualEntry: true))
                    return
                }
                let scanner = DataScannerViewController(
                    recognizedDataTypes: [.barcode(symbologies: [.qr])],
                    isHighlightingEnabled: true
                )
                scanner.delegate = self
                scanner.navigationItem.leftBarButtonItem = UIBarButtonItem(
                    title: "закрыть", style: .plain, target: self, action: #selector(self.cancelQrScan)
                )
                scanner.navigationItem.rightBarButtonItem = UIBarButtonItem(
                    title: "ввести код вручную", style: .plain, target: self, action: #selector(self.enterPairingCode)
                )
                let navigation = UINavigationController(rootViewController: scanner)
                navigation.modalPresentationStyle = .fullScreen
                self.qrCompletion = done
                self.dataScanner = scanner
                presenter.present(navigation, animated: true) {
                    do {
                        try scanner.startScanning()
                    } catch {
                        self.finishQrScan(error: "не удалось открыть камеру", manualEntry: true)
                    }
                }
            }
        }
    }

    @objc private func cancelQrScan() {
        finishQrScan()
    }

    @objc private func enterPairingCode() {
        finishQrScan(manualEntry: true)
    }

    private func finishQrScan(payload: String? = nil, error: String? = nil, manualEntry: Bool = false) {
        guard let done = qrCompletion else { return }
        qrCompletion = nil
        let result = QrScanResult(payload: payload, error: error, manualEntry: manualEntry)
        let scanner = dataScanner
        dataScanner = nil
        scanner?.stopScanning()
        if let navigation = scanner?.navigationController {
            navigation.dismiss(animated: true) { done(result) }
        } else {
            done(result)
        }
    }

    func dataScanner(
        _ dataScanner: DataScannerViewController,
        didAdd addedItems: [RecognizedItem],
        allItems: [RecognizedItem]
    ) {
        for item in addedItems {
            if case .barcode(let barcode) = item, let payload = barcode.payloadStringValue {
                finishQrScan(payload: payload)
                return
            }
        }
    }

    func dataScanner(_ dataScanner: DataScannerViewController, becameUnavailableWithError error: DataScannerViewController.ScanningUnavailable) {
        finishQrScan(error: "камера недоступна", manualEntry: true)
    }

    private func pickProfilePhoto(done: @escaping (String?, String?) -> Void) {
        guard let presenter = frontController() else {
            done(nil, "не удалось открыть галерею")
            return
        }

        var configuration = PHPickerConfiguration()
        configuration.filter = .images
        configuration.selectionLimit = 1
        let picker = PHPickerViewController(configuration: configuration)
        picker.delegate = self
        photoCompletion = done
        presenter.present(picker, animated: true)
    }

    func picker(_ picker: PHPickerViewController, didFinishPicking results: [PHPickerResult]) {
        picker.dismiss(animated: true)
        let done = photoCompletion
        photoCompletion = nil
        guard let item = results.first?.itemProvider else {
            done?(nil, nil)
            return
        }
        item.loadFileRepresentation(forTypeIdentifier: UTType.image.identifier) { url, _ in
            let options: [CFString: Any] = [
                kCGImageSourceCreateThumbnailFromImageAlways: true,
                kCGImageSourceCreateThumbnailWithTransform: true,
                kCGImageSourceThumbnailMaxPixelSize: 512,
            ]
            let image = url
                .flatMap { CGImageSourceCreateWithURL($0 as CFURL, nil) }
                .flatMap { CGImageSourceCreateThumbnailAtIndex($0, 0, options as CFDictionary) }
            let encoded = image.flatMap { UIImage(cgImage: $0).jpegData(compressionQuality: 0.82) }?
                .base64EncodedString()
            DispatchQueue.main.async {
                done?(encoded, encoded == nil ? "не удалось открыть фото" : nil)
            }
        }
    }

    private func installUpdate(_ offer: UpdateOffer, done: @escaping (String?) -> Void) {
        let origin = endpoint.hasSuffix("/") ? String(endpoint.dropLast()) : endpoint
        guard offer.build > installedBuild,
              offer.destination == "/updates/sidestore.json",
              let source = URL(string: origin + offer.destination),
              source.scheme == "https", source.host != nil else {
            done("источник обновлений sidestore недоступен")
            return
        }
        var link = URLComponents()
        link.scheme = "sidestore"
        link.host = "source"
        link.queryItems = [URLQueryItem(name: "url", value: source.absoluteString)]
        guard let url = link.url else {
            done("не удалось создать ссылку sidestore")
            return
        }
        UIApplication.shared.open(url) { opened in
            done(opened ? nil : "не удалось открыть sidestore. проверьте, что приложение установлено")
        }
    }

    private func request(
        _ method: String, _ path: String, _ token: String?, _ body: String?,
        _ done: @escaping (HttpResult) -> Void
    ) {
        let origin = endpoint.hasSuffix("/") ? String(endpoint.dropLast()) : endpoint
        guard !origin.isEmpty, let url = URL(string: origin + path) else {
            done(HttpResult(status: 0, body: ""))
            return
        }
        send(method, url, token, body, done)
    }

    private func requestDirections(_ path: String, _ done: @escaping (HttpResult) -> Void) {
        let token = MapboxOptions.accessToken
        var components = URLComponents()
        components.scheme = "https"
        components.host = "api.mapbox.com"
        components.path = path
        components.queryItems = [
            URLQueryItem(name: "geometries", value: "geojson"),
            URLQueryItem(name: "overview", value: "full"),
            URLQueryItem(name: "alternatives", value: "true"),
            URLQueryItem(name: "annotations", value: "congestion"),
            URLQueryItem(name: "access_token", value: token)
        ]
        guard !token.isEmpty, let url = components.url else {
            done(HttpResult(status: 0, body: ""))
            return
        }
        send("GET", url, nil, nil, done)
    }

    private func send(
        _ method: String, _ url: URL, _ token: String?, _ body: String?,
        _ done: @escaping (HttpResult) -> Void
    ) {
        var request = URLRequest(url: url, timeoutInterval: 12)
        request.httpMethod = method
        if let token { request.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization") }
        if let body {
            request.httpBody = Data(body.utf8)
            request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        }
        let task = session.dataTask(with: request) { data, response, _ in
            let status = (response as? HTTPURLResponse)?.statusCode ?? 0
            let body = data.flatMap { String(data: $0, encoding: .utf8) } ?? ""
            done(HttpResult(status: Int32(status), body: body))
        }
        task.delegate = self
        task.resume()
    }

    func urlSession(
        _ session: URLSession, task: URLSessionTask, willPerformHTTPRedirection response: HTTPURLResponse,
        newRequest request: URLRequest, completionHandler: @escaping (URLRequest?) -> Void
    ) {
        completionHandler(nil)
    }

    func resumeTracking(allowWhenInUse: Bool) {
        guard trackingEnabled, trackingToken == nil, completion == nil, let token = loadToken(),
              locationManager.accuracyAuthorization == .fullAccuracy else { return }
        let status = locationManager.authorizationStatus
        if status == .authorizedAlways || (allowWhenInUse && status == .authorizedWhenInUse) {
            beginUpdates(token: token)
        }
    }

    private func requestMapLocationPermission(_ done: @escaping (String?) -> Void) {
        mapLocationPermission = done
        checkMapLocationPermission()
    }

    private func checkMapLocationPermission() {
        guard let done = mapLocationPermission else { return }
        switch locationManager.authorizationStatus {
        case .notDetermined:
            locationManager.requestWhenInUseAuthorization()
        case .authorizedWhenInUse, .authorizedAlways:
            mapLocationPermission = nil
            done(nil)
        default:
            mapLocationPermission = nil
            done("разрешите геопозицию в настройках приложения")
        }
    }

    private func startTracking(token: String, _ done: @escaping (String?) -> Void) {
        completion = done
        pendingToken = token
        checkPermission()
    }

    private func checkPermission() {
        guard let token = pendingToken, !requestingFullAccuracy else { return }
        switch locationManager.authorizationStatus {
        case .notDetermined:
            locationManager.requestWhenInUseAuthorization()
        case .authorizedWhenInUse, .authorizedAlways:
            if locationManager.accuracyAuthorization == .fullAccuracy {
                UserDefaults.standard.set(true, forKey: preferenceKey)
                beginUpdates(token: token)
                finishPermission()
                if locationManager.authorizationStatus == .authorizedWhenInUse {
                    locationManager.requestAlwaysAuthorization()
                }
            } else {
                requestingFullAccuracy = true
                locationManager.requestTemporaryFullAccuracyAuthorization(withPurposeKey: "SendLocation") { [weak self] _ in
                    DispatchQueue.main.async {
                        guard let self else { return }
                        self.requestingFullAccuracy = false
                        if self.locationManager.accuracyAuthorization == .fullAccuracy {
                            self.checkPermission()
                        } else {
                            self.finishPermission(error: "Разрешите точную геопозицию в настройках приложения.")
                        }
                    }
                }
            }
        default:
            finishPermission(error: "Разрешите геопозицию в настройках приложения.")
        }
    }

    private func finishPermission(error: String? = nil) {
        pendingToken = nil
        let callback = completion
        completion = nil
        callback?(error)
    }

    private func beginUpdates(token: String) {
        trackingToken = token
        uploader.reset()
        locationManager.allowsBackgroundLocationUpdates = true
        locationManager.showsBackgroundLocationIndicator = true
        locationManager.startUpdatingLocation()
        startRelaunchMonitoring()
    }

    private func startRelaunchMonitoring() {
        if locationManager.authorizationStatus == .authorizedAlways,
           CLLocationManager.significantLocationChangeMonitoringAvailable() {
            locationManager.startMonitoringSignificantLocationChanges()
        } else {
            locationManager.stopMonitoringSignificantLocationChanges()
        }
    }

    private func stopTracking() {
        let session = trackingToken ?? loadToken()
        if trackingEnabled, let session {
            request("POST", "/location/stop", session, nil) { _ in }
        }
        UserDefaults.standard.removeObject(forKey: preferenceKey)
        trackingToken = nil
        uploader.reset()
        locationManager.stopUpdatingLocation()
        locationManager.stopMonitoringSignificantLocationChanges()
        locationManager.allowsBackgroundLocationUpdates = false
        finishPermission()
    }

    func locationManagerDidChangeAuthorization(_ manager: CLLocationManager) {
        checkMapLocationPermission()
        if trackingToken != nil {
            switch manager.authorizationStatus {
            case .authorizedWhenInUse, .authorizedAlways:
                if manager.accuracyAuthorization == .fullAccuracy {
                    startRelaunchMonitoring()
                } else {
                    stopTracking()
                }
            default:
                stopTracking()
            }
        } else {
            checkPermission()
        }
    }

    func locationManager(_ manager: CLLocationManager, didUpdateLocations locations: [CLLocation]) {
        guard let token = trackingToken, let location = locations.last, location.horizontalAccuracy >= 0,
              abs(location.timestamp.timeIntervalSinceNow) <= 30, manager.accuracyAuthorization == .fullAccuracy else { return }
        let position = ExactLocation(
            latitude: location.coordinate.latitude,
            longitude: location.coordinate.longitude,
            accuracy: location.horizontalAccuracy
        )
        uploader.submit(location: position, send: { [self] body, done in
            request("PUT", "/location", token, body) { result in
                DispatchQueue.main.async { _ = done(result) }
            }
        }, unauthorized: { [weak self] in
            self?.saveToken(nil)
            self?.stopTracking()
        })
    }

    func locationManager(_ manager: CLLocationManager, didFailWithError error: Error) {
        if (error as? CLError)?.code == .denied { stopTracking() }
    }

    private var keychainQuery: [String: Any] {
        [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: "com.togetha.map.session",
            kSecAttrAccount as String: endpoint,
        ]
    }

    private func loadToken() -> String? {
        var query = keychainQuery
        query[kSecReturnData as String] = true
        var item: CFTypeRef?
        guard SecItemCopyMatching(query as CFDictionary, &item) == errSecSuccess, let bytes = item as? Data else {
            return nil
        }
        return String(data: bytes, encoding: .utf8)
    }

    private func saveToken(_ token: String?) {
        guard let token else {
            SecItemDelete(keychainQuery as CFDictionary)
            return
        }
        let data = Data(token.utf8)
        let attributes = [kSecValueData as String: data]
        if SecItemUpdate(keychainQuery as CFDictionary, attributes as CFDictionary) == errSecItemNotFound {
            var item = keychainQuery
            item[kSecValueData as String] = data
            item[kSecAttrAccessible as String] = kSecAttrAccessibleWhenUnlockedThisDeviceOnly
            SecItemAdd(item as CFDictionary, nil)
        }
    }
}
