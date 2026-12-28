import GoogleSignIn
import UIKit

/// Opens Google's login window.
enum GoogleLogin {
    struct NotSetUp: LocalizedError {
        var errorDescription: String? { "Google login isn't set up in this version of the app." }
    }

    /// Returns Google's signed note about who this is. Our backend checks it.
    static func idToken() async throws -> String {
        let clientID = Bundle.main.object(forInfoDictionaryKey: "GIDClientID") as? String ?? ""
        // Without a real ID, Google's code would crash the app.
        guard clientID.hasSuffix(".apps.googleusercontent.com"), let window = topScreen() else {
            throw NotSetUp()
        }
        return try await withCheckedThrowingContinuation { continuation in
            GIDSignIn.sharedInstance.signIn(withPresenting: window) { result, error in
                if let token = result?.user.idToken?.tokenString {
                    continuation.resume(returning: token)
                } else if (error as? GIDSignInError)?.code == .canceled {
                    continuation.resume(throwing: CancellationError())
                } else {
                    continuation.resume(throwing: error ?? APIError.unexpected)
                }
            }
        }
    }

    /// Google's login returns to the app through a special address.
    static func handle(_ url: URL) {
        GIDSignIn.sharedInstance.handle(url)
    }

    private static func topScreen() -> UIViewController? {
        let scenes = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }
        return scenes.compactMap { $0.keyWindow?.rootViewController }.first
    }
}
