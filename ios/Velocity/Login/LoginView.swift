import SwiftUI

struct LoginView: View {
    @Environment(Session.self) private var session

    var body: some View {
        VStack(spacing: 12) {
            Spacer()
            Text("Velocity")
                .font(.largeTitle.bold())
                .changesServerWhenHeld()
            Text("Plan rides, ride together and find your riding community.")
                .multilineTextAlignment(.center)
                .foregroundStyle(.secondary)
            Spacer()
            AsyncButton {
                try await session.logIn(googleIdToken: GoogleLogin.idToken())
            } label: {
                Text("Continue with Google")
                    .frame(maxWidth: .infinity)
            }
            .buttonStyle(.borderedProminent)
            .controlSize(.large)
            if AppleLogin.isSetUp { AppleLoginButton() }
        }
        .padding(24)
    }
}
