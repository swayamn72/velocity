import SwiftUI

/// The app starts here.
@main
struct VelocityApp: App {
    @State private var session = Session.forApp()

    var body: some Scene {
        WindowGroup {
            RootView()
                .environment(session)
                #if DEBUG
                .preferredColorScheme(Demo.colorScheme)
                #endif
                .task { await session.start() }
                .onOpenURL { GoogleLogin.handle($0) }
        }
    }
}
