import SwiftUI

/// Asks once more, because a wrong tap would worry the whole group.
struct HelpSheet: View {
    @Environment(\.dismiss) private var dismiss
    let onSend: () -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 16) {
            HStack(spacing: 16) {
                Image(systemName: "exclamationmark.triangle")
                    .font(.largeTitle.bold())
                    .foregroundStyle(.white)
                    .frame(width: 68, height: 68)
                    .background(Theme.help, in: .rect(cornerRadius: 22))
                    .accessibilityHidden(true)
                Text("Ask the group for help?").font(.title.bold())
            }
            Text("Everyone in the ride is told where you are, "
                + "and the host can see your emergency contacts.")
                .foregroundStyle(.secondary)
            Spacer(minLength: 0)
            Button("Send help") {
                onSend()
                dismiss()
            }
            .buttonStyle(.pill(.help, height: 84))
            Button("Cancel") { dismiss() }.buttonStyle(.pill(.glass, height: 60))
        }
        .padding(24)
        .presentationDetents([.height(420), .large])
        .presentationBackground { Rectangle().fill(Theme.panel) }
    }
}
