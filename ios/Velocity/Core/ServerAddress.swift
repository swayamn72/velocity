import SwiftUI

/// Lets a test version of the app use another server, without a new build. Hold the title of
/// the login page, or of the "Can't connect" page. It is not part of the released app.
enum ServerAddress {
    #if DEBUG
    /// Not "serverAddress" any more, so that phones forget the temporary addresses we used
    /// before there was a live server.
    private static let key = "testServerAddress"

    static var saved: URL? {
        UserDefaults.standard.string(forKey: key).flatMap(parse)
    }

    static func save(_ url: URL) {
        UserDefaults.standard.set(url.absoluteString, forKey: key)
    }

    /// Accepts "name.example.com" too. Only https, because logins are sent there.
    static func parse(_ text: String) -> URL? {
        var text = text.trimmingCharacters(in: .whitespacesAndNewlines)
        if !text.contains("://") { text = "https://" + text }
        guard let parts = URLComponents(string: text), parts.scheme?.lowercased() == "https",
            let host = parts.host, host.contains(".")
        else { return nil }
        var clean = URLComponents()
        clean.scheme = "https"
        clean.host = host
        clean.port = parts.port
        return clean.url
    }
    #endif
}

extension View {
    /// Does nothing in the released app.
    func changesServerWhenHeld() -> some View {
        #if DEBUG
        modifier(ServerAddressEditor())
        #else
        self
        #endif
    }
}

#if DEBUG
private struct ServerAddressEditor: ViewModifier {
    @Environment(Session.self) private var session
    @State private var isAsking = false
    @State private var text = ""

    private struct BadAddress: LocalizedError {
        var errorDescription: String? { "That isn't an https address." }
    }

    func body(content: Content) -> some View {
        content
            .contentShape(.rect)
            .onLongPressGesture(minimumDuration: 1) {
                text = session.api.baseURL.absoluteString
                isAsking = true
            }
            .sheet(isPresented: $isAsking) {
                FormSheet(title: "Test server", canSave: !text.isBlank) {
                    guard let url = ServerAddress.parse(text) else { throw BadAddress() }
                    ServerAddress.save(url)
                    session.api.baseURL = url
                    Task { await session.start() }
                } fields: {
                    TextField("https://…", text: $text)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                        .keyboardType(.URL)
                        .field()
                }
            }
    }
}
#endif
