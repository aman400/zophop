import SwiftUI
import ZopHopShared

@main
struct ZopHopApp: App {
    private let container = IosAppContainer()

    var body: some Scene {
        WindowGroup {
            ContentView(container: container)
        }
    }
}
