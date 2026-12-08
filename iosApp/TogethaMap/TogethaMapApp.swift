import MapboxMaps
import Shared
import SwiftUI

@main
struct TogethaMapApp: App {
    @Environment(\.scenePhase) private var scenePhase
    private let services = NativeAppServices()

    init() {
        if let url = Bundle.main.url(forResource: "MapboxAccessToken", withExtension: nil),
           let token = try? String(contentsOf: url, encoding: .utf8) {
            MapboxOptions.accessToken = token.trimmingCharacters(in: .whitespacesAndNewlines)
        }
        services.resumeTracking(allowWhenInUse: false)
    }

    var body: some Scene {
        WindowGroup {
            MapScreen(services: services)
                .ignoresSafeArea()
                .onChange(of: scenePhase, initial: true) { _, phase in
                    if phase == .active { services.resumeTracking(allowWhenInUse: true) }
                }
        }
    }
}

private struct MapScreen: UIViewControllerRepresentable {
    let services: NativeAppServices

    func makeUIViewController(context: Context) -> UIViewController {
        return MapControllerKt.mapController(
            services: services.bridge,
            createMap: { NativeMapController(settings: $0) },
            updateMap: { controller, settings in
                (controller as? NativeMapController)?.update(settings: settings)
            }
        )
    }

    func updateUIViewController(_ controller: UIViewController, context: Context) {}
}
