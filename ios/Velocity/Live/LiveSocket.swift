import Foundation

enum SocketMessage: Equatable {
    case text(String)
    /// From the walkie-talkie.
    case sound(Data)
}

/// An open connection to the backend. Tests and the demo use a pretend one.
protocol LiveSocket: AnyObject {
    func send(_ message: SocketMessage) async throws
    /// Waits for the next message. Fails when the connection is lost.
    func receive() async throws -> SocketMessage
    func ping(onAnswer: @escaping @Sendable () -> Void)
    func close()
}

final class WebSocket: LiveSocket {
    private let task: URLSessionWebSocketTask

    init(_ request: URLRequest) {
        task = URLSession.shared.webSocketTask(with: request)
        task.resume()
    }

    func send(_ message: SocketMessage) async throws {
        switch message {
        case .text(let text): try await task.send(.string(text))
        case .sound(let data): try await task.send(.data(data))
        }
    }

    func receive() async throws -> SocketMessage {
        switch try await task.receive() {
        case .string(let text): .text(text)
        case .data(let data): .sound(data)
        @unknown default: .text("")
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
