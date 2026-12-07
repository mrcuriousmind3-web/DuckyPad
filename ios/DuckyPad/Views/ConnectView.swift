import SwiftUI

struct ConnectView: View {
    @ObservedObject var client: ControllerClient

    @AppStorage("duckypad_host") private var host = ""
    @AppStorage("duckypad_port") private var port = "47821"
    @AppStorage("duckypad_pin") private var pin = ""
    @AppStorage("duckypad_name") private var deviceName = ""

    var body: some View {
        ZStack {
            LinearGradient(
                colors: [Color(red: 0.05, green: 0.07, blue: 0.13), Color(red: 0.08, green: 0.11, blue: 0.20)],
                startPoint: .topLeading,
                endPoint: .bottomTrailing
            )
            .ignoresSafeArea()

            ScrollView {
                VStack(spacing: 20) {
                    VStack(spacing: 8) {
                        Image(systemName: "gamecontroller.fill")
                            .font(.system(size: 46))
                            .foregroundColor(Color(red: 1.0, green: 0.78, blue: 0.24))

                        Text("DuckyPad")
                            .font(.system(size: 32, weight: .bold, design: .rounded))
                            .foregroundColor(.white)

                        Text("iOS Wireless Gamepad for PC & TV")
                            .font(.subheadline)
                            .foregroundColor(.white.opacity(0.68))
                    }
                    .padding(.top, 24)

                    VStack(spacing: 14) {
                        InputField(title: "Host IP Address", placeholder: "192.168.1.2", text: $host, keyboard: .numbersAndPunctuation)
                        HStack(spacing: 12) {
                            InputField(title: "Port", placeholder: "47821", text: $port, keyboard: .numberPad)
                            InputField(title: "6-Digit PIN", placeholder: "891866", text: $pin, keyboard: .numberPad)
                        }
                        InputField(title: "Controller Name (Optional)", placeholder: "iPhone", text: $deviceName, keyboard: .default)
                    }
                    .padding(18)
                    .background(Color.white.opacity(0.06))
                    .overlay(
                        RoundedRectangle(cornerRadius: 18)
                            .stroke(Color.white.opacity(0.12), lineWidth: 1)
                    )
                    .cornerRadius(18)

                    if let error = client.errorMessage {
                        Text(error)
                            .font(.footnote)
                            .foregroundColor(Color(red: 1.0, green: 0.45, blue: 0.45))
                            .multilineTextAlignment(.center)
                    }

                    Button {
                        client.connect(host: host, port: port, pin: pin, deviceName: deviceName)
                    } label: {
                        HStack(spacing: 10) {
                            Image(systemName: "bolt.horizontal.circle.fill")
                            Text("Connect Controller")
                                .fontWeight(.semibold)
                        }
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 15)
                        .background(Color(red: 1.0, green: 0.78, blue: 0.24))
                        .foregroundColor(.black)
                        .cornerRadius(14)
                    }

                    Text("Tip: Enter the Wi-Fi IP and 6-digit PIN shown in the DuckyPad PC or TV app.")
                        .font(.caption)
                        .foregroundColor(.white.opacity(0.55))
                        .multilineTextAlignment(.center)
                }
                .padding(.horizontal, 24)
                .frame(maxWidth: 520)
            }
        }
    }
}

private struct InputField: View {
    let title: String
    let placeholder: String
    @Binding var text: String
    let keyboard: UIKeyboardType

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            Text(title)
                .font(.caption)
                .fontWeight(.medium)
                .foregroundColor(.white.opacity(0.72))

            TextField(placeholder, text: $text)
                .keyboardType(keyboard)
                .autocorrectionDisabled()
                .textInputAutocapitalization(.never)
                .padding(12)
                .background(Color.black.opacity(0.32))
                .foregroundColor(.white)
                .cornerRadius(10)
                .overlay(
                    RoundedRectangle(cornerRadius: 10)
                        .stroke(Color.white.opacity(0.12), lineWidth: 1)
                )
        }
    }
}
