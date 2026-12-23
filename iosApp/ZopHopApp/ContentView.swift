import SwiftUI
import ZopHopShared

struct ContentView: View {
    let container: IosAppContainer
    @State private var peerIdText: String = "Initializing..."
    @State private var pinText: String = ""

    var body: some View {
        TabView {
            NavigationStack {
                Text("Encrypted P2P Chats")
                    .navigationTitle("Chats")
            }
            .tabItem {
                Label("Chats", systemImage: "message")
            }

            NavigationStack {
                Text("Encrypted P2P Calls (CallKit)")
                    .navigationTitle("Calls")
            }
            .tabItem {
                Label("Calls", systemImage: "phone")
            }

            NavigationStack {
                Text("Workflows")
                    .navigationTitle("Workflows")
            }
            .tabItem {
                Label("Workflows", systemImage: "play.circle")
            }

            NavigationStack {
                Form {
                    Section("Local P2P Identity (Keychain)") {
                        Text("Peer ID: \(peerIdText)")
                        if !pinText.isEmpty {
                            Text("Cert PIN: \(pinText)")
                                .font(.footnote)
                        }
                    }
                }
                .navigationTitle("Settings")
                .task {
                    do {
                        let identity = try await container.ensureLocalIdentity()
                        peerIdText = identity.peerId
                        pinText = identity.pinSha256
                    } catch {
                        peerIdText = "Error: \(error.localizedDescription)"
                    }
                }
            }
            .tabItem {
                Label("Settings", systemImage: "gear")
            }
        }
    }
}
