import Foundation

/// An open connection to the backend. Tests and the demo use a pretend one.
protocol LiveSocket: AnyObject {
    func send(_ text: String) async throws
    /// Waits for the next message. Fails when the connection is lost.
    func receive() async throws -> String
    func ping(onAnswer: @escaping @Sendable () -> Void)
    func close()
}

final class WebSocket: LiveSocket {
    private let task: URLSessionWebSocketTask

    init(_ request: URLRequest) {
        task = URLSession.shared.webSocketTask(with: request)
        task.resume()
    }

    func send(_ text: String) async throws {
        try await task.send(.string(text))
    }

    func receive() async throws -> String {
        while true {
            if case .string(let text) = try await task.receive() { return text }
        }
    }

    func ping(onAnswer: @escaping @Sendable () -> Void) {
        task.sendPing { @Sendable error in
            if error == nil { onAnswer() }
        }
    }

    func close() {
        task.cancel(with: .goingAway, reason: nil)
    }
}
