import SwiftUI

struct LoginView: View {
    @Environment(Session.self) private var session

    var body: some View {
        VStack(spacing: 0) {
            VStack(spacing: 2) {
                Text("Velocity")
                    .font(.custom("Sora-ExtraBold", size: 58, relativeTo: .largeTitle))
                    .tracking(-3.6)
                    .accessibilityAddTraits(.isHeader)
                Text("Ride together").text(.number)
            }
            .foregroundStyle(Color(hex: 0x2A0F33))
            .padding(.top, 44)
            .changesServerWhenHeld()
            Spacer()
            VStack(spacing: 14) {
                Text("Your crew is waiting").text(.heading)
                AsyncButton {
                    try await session.logIn(googleIdToken: GoogleLogin.idToken())
                } label: {
                    Text("Continue with Google")
                }
                .buttonStyle(.go())
                if AppleLogin.isSetUp {
                    AppleLoginButton().clipShape(.rect(cornerRadius: 24))
                }
                Text("You must be 18 or older.").note()
            }
            .multilineTextAlignment(.center)
            .padding(20)
            .frame(maxWidth: .infinity)
            .cardSurface()
            .padding(10)
        }
        .ignoresSafeArea(.container, edges: .bottom)
        .frame(maxWidth: .infinity)
        .background {
            Color(hex: 0x150B1C)
                .overlay { Image("login").resizable().scaledToFill() }
                .clipped()
                .ignoresSafeArea()
                .accessibilityHidden(true)
        }
        .velocityLook()
    }
}
