import SwiftUI

@main
struct DuckyPadApp: App {
    @StateObject private var client = ControllerClient()

    var body: some Scene {
        WindowGroup {
            Group {
                if client.isConnected {
                    GamepadView(client: client)
                } else {
                    ConnectView(client: client)
                }
            }
            .preferredColorScheme(.dark)
        }
    }
}
