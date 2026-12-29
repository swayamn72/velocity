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

/// The host holds this up, and the others scan it.
struct InviteQR: View {
    @Environment(\.dismiss) private var dismiss
    let title: String
    let code: InviteCode
    @State private var picture: UIImage?

    var body: some View {
        NavigationStack {
            VStack(spacing: 20) {
                Text(title).font(.title.bold()).multilineTextAlignment(.center)
                Color.white
                    .aspectRatio(1, contentMode: .fit)
                    .overlay {
                        if let picture {
                            Image(uiImage: picture)
                                .interpolation(.none).resizable().scaledToFit().padding(18)
                        }
                    }
                    .clipShape(.rect(cornerRadius: 26))
                    .frame(maxWidth: 320)
                    .accessibilityElement()
                    .accessibilityLabel("QR code for this ride")
                Text(code.text).font(.title2.monospaced().bold())
                Text("Scan it with the iPhone's camera or in Velocity. You still approve everyone.")
                    .foregroundStyle(.secondary)
                    .multilineTextAlignment(.center)
                Spacer()
            }
            .padding(24)
            .frame(maxWidth: .infinity)
            .background { Glow().ignoresSafeArea() }
            .navigationTitle("Invite")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { Button("Done") { dismiss() } }
        }
        .task { picture = code.picture }
    }
}

/// Reads the QR code of a ride with the camera.
struct InviteScanner: View {
    @Environment(\.dismiss) private var dismiss
    let onFound: (InviteCode) -> Void
    @State private var isAllowed: Bool?

    var body: some View {
        NavigationStack {
            Group {
                if !DataScannerViewController.isSupported || isAllowed == false {
                    ContentUnavailableView(
                        "Can't use the camera", systemImage: "camera",
                        description: Text(
                            "Allow the camera in Settings, or type the invite code instead."))
                } else if isAllowed == true {
                    CameraScanner { code in
                        onFound(code)
                        dismiss()
                    }
                    .ignoresSafeArea(edges: .bottom)
                } else {
                    ProgressView()
                }
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .background { Glow().ignoresSafeArea() }
            .navigationTitle("Scan a code")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { Button("Cancel") { dismiss() } }
        }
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
