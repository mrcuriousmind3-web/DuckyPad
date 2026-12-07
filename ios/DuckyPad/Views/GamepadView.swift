import SwiftUI

struct GamepadView: View {
    @ObservedObject var client: ControllerClient

    var body: some View {
        ZStack {
            LinearGradient(
                colors: [Color(red: 0.05, green: 0.07, blue: 0.13), Color(red: 0.08, green: 0.11, blue: 0.19)],
                startPoint: .top,
                endPoint: .bottom
            )
            .ignoresSafeArea()

            VStack(spacing: 10) {
                HStack(spacing: 12) {
                    TriggerButton(label: "L2", control: "l2", client: client)
                    ShoulderButton(label: "L1", control: "l1", client: client)

                    Spacer()

                    HStack(spacing: 8) {
                        Button {
                            client.switchPlayer()
                        } label: {
                            Text("P\(client.playerSlot)")
                                .font(.caption.bold())
                                .padding(.horizontal, 10)
                                .padding(.vertical, 6)
                                .background(client.playerSlot == 2 ? Color.cyan.opacity(0.25) : Color.yellow.opacity(0.25))
                                .foregroundColor(client.playerSlot == 2 ? .cyan : .yellow)
                                .cornerRadius(999)
                        }

                        Button {
                            client.disconnect()
                        } label: {
                            Image(systemName: "xmark.circle.fill")
                                .font(.title3)
                                .foregroundColor(.white.opacity(0.7))
                        }
                    }

                    Spacer()

                    ShoulderButton(label: "R1", control: "r1", client: client)
                    TriggerButton(label: "R2", control: "r2", client: client)
                }
                .padding(.horizontal, 16)
                .padding(.top, 8)

                Spacer()

                HStack(alignment: .center) {
                    VStack(spacing: 16) {
                        ThumbStickView(stickName: "left", accent: .yellow, client: client)
                        DPadView(client: client)
                    }
                    .padding(.leading, 18)

                    Spacer()

                    HStack(spacing: 14) {
                        PillButton(label: "SEL", control: "select", client: client)
                        PillButton(label: "START", control: "start", client: client)
                    }

                    Spacer()

                    VStack(spacing: 16) {
                        ABXYView(client: client)
                        ThumbStickView(stickName: "right", accent: .cyan, client: client)
                    }
                    .padding(.trailing, 18)
                }

                Spacer()
            }
        }
        .statusBarHidden(true)
    }
}

private struct ShoulderButton: View {
    let label: String
    let control: String
    @ObservedObject var client: ControllerClient
    @State private var isPressed = false

    var body: some View {
        Text(label)
            .font(.subheadline.bold())
            .frame(width: 68, height: 34)
            .background(isPressed ? Color.white.opacity(0.3) : Color.white.opacity(0.1))
            .foregroundColor(.white)
            .cornerRadius(10)
            .gesture(
                DragGesture(minimumDistance: 0)
                    .onChanged { _ in
                        if !isPressed {
                            isPressed = true
                            client.sendButton(control, down: true)
                        }
                    }
                    .onEnded { _ in
                        isPressed = false
                        client.sendButton(control, down: false)
                    }
            )
    }
}

private struct TriggerButton: View {
    let label: String
    let control: String
    @ObservedObject var client: ControllerClient
    @State private var isPressed = false

    var body: some View {
        Text(label)
            .font(.subheadline.bold())
            .frame(width: 68, height: 34)
            .background(isPressed ? Color.orange.opacity(0.45) : Color.white.opacity(0.08))
            .foregroundColor(.white)
            .cornerRadius(10)
            .gesture(
                DragGesture(minimumDistance: 0)
                    .onChanged { _ in
                        if !isPressed {
                            isPressed = true
                            client.sendTrigger(control, value: 1.0)
                        }
                    }
                    .onEnded { _ in
                        isPressed = false
                        client.sendTrigger(control, value: 0.0)
                    }
            )
    }
}

private struct PillButton: View {
    let label: String
    let control: String
    @ObservedObject var client: ControllerClient
    @State private var isPressed = false

    var body: some View {
        Text(label)
            .font(.caption.bold())
            .padding(.horizontal, 14)
            .padding(.vertical, 8)
            .background(isPressed ? Color.white.opacity(0.32) : Color.white.opacity(0.12))
            .foregroundColor(.white)
            .cornerRadius(999)
            .gesture(
                DragGesture(minimumDistance: 0)
                    .onChanged { _ in
                        if !isPressed {
                            isPressed = true
                            client.sendButton(control, down: true)
                        }
                    }
                    .onEnded { _ in
                        isPressed = false
                        client.sendButton(control, down: false)
                    }
            )
    }
}

private struct FaceButton: View {
    let label: String
    let control: String
    let color: Color
    @ObservedObject var client: ControllerClient
    @State private var isPressed = false

    var body: some View {
        Text(label)
            .font(.headline.bold())
            .frame(width: 48, height: 48)
            .background(isPressed ? color.opacity(0.55) : color.opacity(0.22))
            .foregroundColor(.white)
            .clipShape(Circle())
            .overlay(Circle().stroke(color.opacity(0.85), lineWidth: 1.5))
            .gesture(
                DragGesture(minimumDistance: 0)
                    .onChanged { _ in
                        if !isPressed {
                            isPressed = true
                            client.sendButton(control, down: true)
                        }
                    }
                    .onEnded { _ in
                        isPressed = false
                        client.sendButton(control, down: false)
                    }
            )
    }
}

private struct ABXYView: View {
    @ObservedObject var client: ControllerClient

    var body: some View {
        VStack(spacing: 6) {
            FaceButton(label: "Y", control: "y", color: .yellow, client: client)
            HStack(spacing: 28) {
                FaceButton(label: "X", control: "x", color: .blue, client: client)
                FaceButton(label: "B", control: "b", color: .red, client: client)
            }
            FaceButton(label: "A", control: "a", color: .green, client: client)
        }
    }
}

private struct DPadView: View {
    @ObservedObject var client: ControllerClient

    var body: some View {
        VStack(spacing: 4) {
            DPadCell(symbol: "chevron.up", control: "dpad_up", client: client)
            HStack(spacing: 26) {
                DPadCell(symbol: "chevron.left", control: "dpad_left", client: client)
                DPadCell(symbol: "chevron.right", control: "dpad_right", client: client)
            }
            DPadCell(symbol: "chevron.down", control: "dpad_down", client: client)
        }
    }
}

private struct DPadCell: View {
    let symbol: String
    let control: String
    @ObservedObject var client: ControllerClient
    @State private var isPressed = false

    var body: some View {
        Image(systemName: symbol)
            .font(.subheadline.bold())
            .frame(width: 40, height: 40)
            .background(isPressed ? Color.white.opacity(0.3) : Color.white.opacity(0.1))
            .foregroundColor(.white)
            .cornerRadius(10)
            .gesture(
                DragGesture(minimumDistance: 0)
                    .onChanged { _ in
                        if !isPressed {
                            isPressed = true
                            client.sendButton(control, down: true)
                        }
                    }
                    .onEnded { _ in
                        isPressed = false
                        client.sendButton(control, down: false)
                    }
            )
    }
}

private struct ThumbStickView: View {
    let stickName: String
    let accent: Color
    @ObservedObject var client: ControllerClient

    @State private var offset: CGSize = .zero
    private let radius: CGFloat = 46

    var body: some View {
        ZStack {
            Circle()
                .fill(Color.white.opacity(0.06))
                .frame(width: radius * 2, height: radius * 2)
                .overlay(Circle().stroke(Color.white.opacity(0.16), lineWidth: 1.5))

            Circle()
                .fill(accent.opacity(0.85))
                .frame(width: 42, height: 42)
                .offset(offset)
        }
        .gesture(
            DragGesture(minimumDistance: 0)
                .onChanged { value in
                    let dx = value.location.x - radius
                    let dy = value.location.y - radius
                    let dist = sqrt(dx * dx + dy * dy)
                    let clamped = min(dist, radius)
                    let angle = atan2(dy, dx)
                    let nx = cos(angle) * clamped
                    let ny = sin(angle) * clamped
                    offset = CGSize(width: nx, height: ny)
                    client.sendStick(stickName, x: Double(nx / radius), y: Double(-ny / radius))
                }
                .onEnded { _ in
                    offset = .zero
                    client.sendStick(stickName, x: 0, y: 0)
                }
        )
    }
}
