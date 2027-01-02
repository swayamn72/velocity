import SwiftUI

struct LoginView: View {
    @Environment(Session.self) private var session

    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            Spacer()
            Text("Velocity").text(.number)
                .accessibilityAddTraits(.isHeader)
                .changesServerWhenHeld()
            TwoLines("Ride", "together").padding(.bottom, 12)
            AsyncButton {
                try await session.logIn(googleIdToken: GoogleLogin.idToken())
            } label: {
                Text("Continue with Google")
            }
            .buttonStyle(.go())
            if AppleLogin.isSetUp {
                AppleLoginButton().clipShape(.capsule)
            }
            Text("You must be 18 or older.").note().frame(maxWidth: .infinity)
        }
        .padding(.horizontal, 20)
        .padding(.bottom, 12)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background {
            Scenery(name: "ride-pine")
                .overlay { Shade(from: 0.25) }
                .background(.black)
                .ignoresSafeArea()
        }
        .onDark()
        .text(.body)
        .overlay {
            VStack {
                TopFade()
                Spacer()
            }
            .ignoresSafeArea()
        }
    }
}

/// Two short words in the largest letters, close to each other.
struct TwoLines: View {
    private let first: String
    private let second: String

    init(_ first: String, _ second: String) {
        self.first = first
        self.second = second
    }

    var body: some View {
        // One text with two lines would leave a gap between them.
        VStack(alignment: .leading, spacing: -20) {
            Text(first)
            Text(second)
        }
        .text(.huge)
        .lineLimit(1)
        .minimumScaleFactor(0.6)
        .padding(.vertical, -10)
        .dynamicTypeSize(...DynamicTypeSize.xLarge)
        .accessibilityElement(children: .combine)
        .accessibilityAddTraits(.isHeader)
    }
}
