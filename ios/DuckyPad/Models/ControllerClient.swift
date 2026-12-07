import Foundation
import UIKit

@MainActor
final class ControllerClient: ObservableObject {
    @Published var isConnected = false
    @Published var statusText = "Ready to connect"
    @Published var errorMessage: String?
    @Published var playerSlot: Int = 1
    @Published var rumbleLeft: Double = 0
    @Published var rumbleRight: Double = 0

    private var webSocketTask: URLSessionWebSocketTask?
    private var urlSession: URLSession?
    private var pingTimer: Timer?
    private let lightHaptic = UIImpactFeedbackGenerator(style: .light)
    private let mediumHaptic = UIImpactFeedbackGenerator(style: .medium)
    private let heavyHaptic = UIImpactFeedbackGenerator(style: .heavy)

    func connect(host: String, port: String, pin: String, deviceName: String) {
        disconnect()
        errorMessage = nil

        let trimmedHost = host.trimmingCharacters(in: .whitespacesAndNewlines)
        let trimmedPort = port.trimmingCharacters(in: .whitespacesAndNewlines)
        let trimmedPin = pin.trimmingCharacters(in: .whitespacesAndNewlines)

        guard !trimmedHost.isEmpty else {
            errorMessage = "Enter your PC or TV IP address."
            return
        }

        var components = URLComponents()
        components.scheme = "ws"
        components.host = trimmedHost
        components.port = Int(trimmedPort) ?? 47821
        components.path = "/ws"
        var queryItems: [URLQueryItem] = [
            URLQueryItem(name: "name", value: deviceName.isEmpty ? UIDevice.current.name : deviceName)
        ]
        if !trimmedPin.isEmpty {
            queryItems.append(URLQueryItem(name: "pin", value: trimmedPin))
        }
        components.queryItems = queryItems

        guard let url = components.url else {
            errorMessage = "Invalid host or port."
            return
        }

        statusText = "Connecting to \(trimmedHost)..."
        let session = URLSession(configuration: .default)
        self.urlSession = session
        let task = session.webSocketTask(with: url)
        self.webSocketTask = task
        task.resume()

        isConnected = true
        statusText = "Connected to \(trimmedHost)"
        lightHaptic.prepare()
        mediumHaptic.prepare()
        heavyHaptic.prepare()

        startReceiveLoop()
        startPingLoop()
    }

    func disconnect() {
        pingTimer?.invalidate()
        pingTimer = nil
        webSocketTask?.cancel(with: .goingAway, reason: nil)
        webSocketTask = nil
        urlSession?.invalidateAndCancel()
        urlSession = nil
        isConnected = false
        rumbleLeft = 0
        rumbleRight = 0
        statusText = "Disconnected"
    }

    func sendButton(_ control: String, down: Bool) {
        if down {
            lightHaptic.impactOccurred(intensity: 0.65)
        }
        sendJSON(["type": "button", "control": control, "down": down])
    }

    func sendTrigger(_ control: String, value: Double) {
        sendJSON(["type": "trigger", "control": control, "value": value])
    }

    func sendStick(_ stick: String, x: Double, y: Double) {
        sendJSON(["type": "stick", "stick": stick, "x": x, "y": y])
    }

    func switchPlayer() {
        sendJSON(["type": "switch_player"])
    }

    func resetPad() {
        sendJSON(["type": "reset"])
    }

    private func sendJSON(_ payload: [String: Any]) {
        guard let task = webSocketTask,
              let data = try? JSONSerialization.data(withJSONObject: payload),
              let text = String(data: data, encoding: .utf8) else { return }
        task.send(.string(text)) { _ in }
    }

    private func startPingLoop() {
        pingTimer?.invalidate()
        pingTimer = Timer.scheduledTimer(withTimeInterval: 5.0, repeats: true) { [weak self] _ in
            Task { @MainActor in
                self?.sendJSON(["type": "ping"])
            }
        }
    }

    private func startReceiveLoop() {
        webSocketTask?.receive { [weak self] result in
            Task { @MainActor in
                guard let self else { return }
                switch result {
                case .success(let message):
                    if case .string(let text) = message {
                        self.handleServerMessage(text)
                    }
                    if self.isConnected {
                        self.startReceiveLoop()
                    }
                case .failure(let error):
                    if self.isConnected {
                        self.errorMessage = "Connection lost: \(error.localizedDescription)"
                        self.disconnect()
                    }
                }
            }
        }
    }

    private func handleServerMessage(_ text: String) {
        guard let data = text.data(using: .utf8),
              let json = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
              let type = json["type"] as? String else { return }

        switch type {
        case "slot":
            if let slot = json["slot"] as? Int {
                playerSlot = slot
            }
        case "rumble":
            let left = json["left"] as? Double ?? 0
            let right = json["right"] as? Double ?? 0
            rumbleLeft = left
            rumbleRight = right
            let intensity = max(left, right)
            if intensity > 0.6 {
                heavyHaptic.impactOccurred(intensity: min(1.0, intensity))
            } else if intensity > 0.15 {
                mediumHaptic.impactOccurred(intensity: min(1.0, intensity * 1.2))
            }
        default:
            break
        }
    }
}
