import AuthenticationServices
import CryptoKit
import SwiftUI

/// What the backend needs to check an Apple login.
struct AppleLogin: Encodable {
    let idToken: String
    /// Apple signs a hash of this, which proves that the login was made for this attempt.
    let nonce: String
    /// Apple only tells it at the very first login.
    let name: String?
    let platform = "ios"

    /// Needs a paid Apple Developer account, so it is off until `project.yml` turns it on.
    static var isSetUp: Bool {
        #if DEBUG
        if Demo.isOn { return true }
        #endif
        return Bundle.main.object(forInfoDictionaryKey: "AppleLogin") as? String == "YES"
    }

    static func newNonce() -> String {
        SymmetricKey(size: .bits256).withUnsafeBytes { hex($0) }
    }

    static func hash(_ nonce: String) -> String {
        hex(SHA256.hash(data: Data(nonce.utf8)))
    }

    private static func hex(_ bytes: some Sequence<UInt8>) -> String {
        bytes.map { String(format: "%02x", $0) }.joined()
    }
}

/// Apple's own button. Apple decides how it looks.
struct AppleLoginButton: View {
    @Environment(Session.self) private var session
    @Environment(\.colorScheme) private var colorScheme
    @State private var nonce = ""
    @State private var isWorking = false
    @State private var error: (any Error)?

    var body: some View {
        SignInWithAppleButton(.continue) { request in
            nonce = AppleLogin.newNonce()
            request.requestedScopes = [.fullName, .email]
            request.nonce = AppleLogin.hash(nonce)
        } onCompletion: { result in
            isWorking = true
            Task {
                do { try await finish(result) } catch { self.error = error }
                isWorking = false
            }
        }
        .signInWithAppleButtonStyle(colorScheme == .dark ? .white : .black)
        // The button keeps its first style, so it is made again when the mode changes.
        .id(colorScheme)
        .frame(height: 50)
        .disabled(isWorking)
        .errorAlert($error)
    }

    private func finish(_ result: Result<ASAuthorization, any Error>) async throws {
        let authorization: ASAuthorization
        do {
            authorization = try result.get()
        } catch let error as ASAuthorizationError where error.code == .canceled {
            return
        }
        guard let apple = authorization.credential as? ASAuthorizationAppleIDCredential,
            let token = apple.identityToken
        else { throw APIError.unexpected }
        let name = apple.fullName?.formatted() ?? ""
        try await session.logIn(
            AppleLogin(
                idToken: String(decoding: token, as: UTF8.self), nonce: nonce,
                name: name.isEmpty ? nil : name))
    }
}
