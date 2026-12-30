import SwiftUI

/// The app starts here.
@main
struct VelocityApp: App {
    @UIApplicationDelegateAdaptor(AppDelegate.self) private var delegate
    @State private var session = Session.forApp()
    @AppStorage(Look.settingKey) private var look = Look.automatic

    var body: some Scene {
        WindowGroup {
            RootView()
                .environment(session)
                #if DEBUG
                .preferredColorScheme(Demo.colorScheme ?? look.scheme)
                #else
                .preferredColorScheme(look.scheme)
                #endif
                .task {
                    delegate.session = session
                    await session.start()
                }
                .onOpenURL { link in
                    if let code = InviteCode(link: link) {
                        session.inviteToOpen = code
                    } else {
                        GoogleLogin.handle(link)
                    }
                }
        }
    }
}
