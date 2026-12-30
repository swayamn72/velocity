import AVFoundation
import CoreImage.CIFilterBuiltins
import SwiftUI
import VisionKit

extension InviteCode {
    /// What the QR code contains. The iPhone's own camera opens Velocity with it. The host
    /// still approves everyone, so it doesn't matter if a stranger takes a picture of it.
    var link: URL { URL(string: "velocity://join/\(text)")! }

    /// Reads a scanned code. Other links and QR codes give nothing.
    init?(link: URL) {
        guard link.scheme?.lowercased() == "velocity", link.host()?.lowercased() == "join",
            link.pathComponents.count == 2
        else { return nil }
        self.init(link.lastPathComponent)
    }

    /// Black on white, because cameras read that best.
    var picture: UIImage? {
        let filter = CIFilter.qrCodeGenerator()
        filter.message = Data(link.absoluteString.utf8)
        filter.correctionLevel = "M"
        guard let small = filter.outputImage else { return nil }
        let large = small.transformed(by: CGAffineTransform(scaleX: 12, y: 12))
        return CIContext().createCGImage(large, from: large.extent).map { UIImage(cgImage: $0) }
    }
}

/// The host holds this up, and the others scan it. It can also be sent as a message.
struct InviteQR: View {
    let ride: RideSummary
    let code: InviteCode
    @State private var picture: UIImage?

    var body: some View {
        Page("Invite", leave: .close) {
            VStack(spacing: 16) {
                Text(ride.title).text(.big).multilineTextAlignment(.center)
                Color.white
                    .aspectRatio(1, contentMode: .fit)
                    .overlay {
                        if let picture {
                            Image(uiImage: picture)
                                .interpolation(.none).resizable().scaledToFit().padding(18)
                        }
                    }
                    .clipShape(.rect(cornerRadius: 26))
                    .frame(maxWidth: 300)
                    .accessibilityElement()
                    .accessibilityLabel("QR code for this ride")
                Text(code.text).text(.heading).textSelection(.enabled)
                Text("Scan it with the iPhone's camera or in Velocity. You still approve everyone.")
                    .foregroundStyle(Theme.dim)
                    .multilineTextAlignment(.center)
            }
            .frame(maxWidth: .infinity)
        } footer: {
            ShareLink(item: message) {
                HStack {
                    Symbol(.share)
                    Text("Send the code")
                }
            }
            .buttonStyle(.go())
        }
        .task { picture = code.picture }
    }

    private var message: String {
        let time = ride.startsAt.formatted(.dateTime.weekday().day().month().hour().minute())
        return "Join my ride \"\(ride.title)\" on \(time). "
            + "Open Velocity, tap +, then \"I have a code\", and enter \(code.text)."
    }
}

/// Joining a ride that a friend told you about: type its code, or scan it.
struct JoinWithCode: View {
    @Environment(\.dismiss) private var dismiss
    let onFound: (InviteCode) -> Void
    @State private var text = ""
    @State private var isScanning = false
    @State private var error: (any Error)?

    private struct BadCode: LocalizedError {
        var errorDescription: String? { "An invite code has 10 letters and numbers." }
    }

    var body: some View {
        Page("Join with a code", leave: .close) {
            TextField("Invite code", text: $text)
                .textInputAutocapitalization(.characters)
                .autocorrectionDisabled()
                .submitLabel(.go)
                .onSubmit { open() }
                .field()
                .named("The host of the ride has the code")
            Button("Find ride") { open() }.buttonStyle(.go()).disabled(text.isBlank)
            Button { isScanning = true } label: {
                Symbol(.scan)
                Text("Scan a QR code")
            }
            .buttonStyle(.go(.quiet))
        }
        .sheet(isPresented: $isScanning) { InviteScanner { use($0) } }
        .errorAlert($error)
    }

    private func open() {
        if let code = InviteCode(text) { use(code) } else { error = BadCode() }
    }

    private func use(_ code: InviteCode) {
        dismiss()
        onFound(code)
    }
}

/// Reads the QR code of a ride with the camera.
struct InviteScanner: View {
    @Environment(\.dismiss) private var dismiss
    let onFound: (InviteCode) -> Void
    @State private var isAllowed: Bool?

    var body: some View {
        VStack(spacing: 14) {
            PageHeader(title: "Scan a code", leave: .close)
            if !DataScannerViewController.isSupported || isAllowed == false {
                Nothing(
                    .camera, "Can't use the camera",
                    "Allow the camera in Settings, or type the invite code instead.")
                Spacer()
            } else if isAllowed == true {
                CameraScanner { code in
                    dismiss()
                    onFound(code)
                }
                .clipShape(.rect(cornerRadius: 32))
            } else {
                Waiting()
                Spacer()
            }
        }
        .padding(16)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background { Backdrop() }
        .velocityLook()
        .task {
            guard DataScannerViewController.isSupported else { return }
            isAllowed = await AVCaptureDevice.requestAccess(for: .video)
        }
    }
}

private struct CameraScanner: UIViewControllerRepresentable {
    let onFound: (InviteCode) -> Void

    func makeUIViewController(context: Context) -> DataScannerViewController {
        let scanner = DataScannerViewController(
            recognizedDataTypes: [.barcode(symbologies: [.qr])], isHighlightingEnabled: true)
        scanner.delegate = context.coordinator
        try? scanner.startScanning()
        return scanner
    }

    func updateUIViewController(_ scanner: DataScannerViewController, context: Context) {
        if !scanner.isScanning { try? scanner.startScanning() }
    }

    static func dismantleUIViewController(
        _ scanner: DataScannerViewController, coordinator: Coordinator
    ) {
        scanner.stopScanning()
    }

    func makeCoordinator() -> Coordinator { Coordinator(onFound: onFound) }

    final class Coordinator: NSObject, DataScannerViewControllerDelegate {
        private let onFound: (InviteCode) -> Void
        private var isDone = false

        init(onFound: @escaping (InviteCode) -> Void) { self.onFound = onFound }

        func dataScanner(
            _ scanner: DataScannerViewController, didAdd added: [RecognizedItem],
            allItems: [RecognizedItem]
        ) {
            for case .barcode(let barcode) in added where !isDone {
                guard let text = barcode.payloadStringValue, let link = URL(string: text),
                    let code = InviteCode(link: link)
                else { continue }
                isDone = true
                onFound(code)
            }
        }
    }
}
