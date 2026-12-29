import SwiftUI

struct LoginView: View {
    @Environment(Session.self) private var session

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            Spacer()
            Text("Velocity")
                .font(.system(size: 46, weight: .bold))
                .changesServerWhenHeld()
            Text("Plan rides, ride together and find your riding community.")
                .font(.title3)
                .padding(.bottom, 14)
            AsyncButton {
                try await session.logIn(googleIdToken: GoogleLogin.idToken())
            } label: {
                Text("Continue with Google")
            }
            .buttonStyle(.pill(.gradient))
            if AppleLogin.isSetUp { AppleLoginButton().clipShape(.capsule) }
        }
        .foregroundStyle(.white)
        .padding(24)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background {
            Color.black
                .overlay { Image("login").resizable().scaledToFill() }
                .overlay {
                    LinearGradient(
                        stops: [
                            .init(color: .clear, location: 0.45),
                            .init(color: Color(hex: 0x150B1C), location: 0.76),
                        ], startPoint: .top, endPoint: .bottom)
                }
                .clipped()
                .ignoresSafeArea()
                .accessibilityHidden(true)
        }
        // The picture is the same in light mode, so the buttons are too.
        .environment(\.colorScheme, .dark)
    }
}
