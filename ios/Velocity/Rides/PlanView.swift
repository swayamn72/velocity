import SwiftUI

/// Planning a ride on one page.
struct PlanView: View {
    @Environment(Session.self) private var session
    @Environment(\.dismiss) private var dismiss
    /// With a club, its members can see the ride.
    var club: Club?
    let onCreated: (Ride) -> Void
    let onCode: (InviteCode) -> Void

    @State private var draft = RideDraft()
    @State private var road = RoadFinder()
    @State private var isTypingCode = false
    @State private var isShowingMore = false
    @State private var finder = LocationFinder()

    var body: some View {
        VStack(spacing: 0) {
            PageScroll {
                BigHeader(title: club.map { "Ride with \($0.name)" } ?? "Plan a ride") {
                    RoundButton(icon: .close, name: "Close") { dismiss() }
                }
                MainFields(draft: $draft, road: road)
                Button { isShowingMore = true } label: {
                    Row(
                        opening: .users, "Who can join",
                        "\(draft.visibility.label), \(draft.pace.name.lowercased()) pace"
                    )
                    .box()
                }
                .buttonStyle(.press)
            }
            .padding(.top, 8)
            HStack(spacing: 9) { buttons }.padding(.horizontal, 16).padding(.vertical, 10)
        }
        .pageLook()
        .task { await findStart() }
        .task(id: draft.route) { await road.find(draft.route, using: session.api) }
        .sheet(isPresented: $isTypingCode) {
            JoinWithCode { code in
                dismiss()
                onCode(code)
            }
        }
        .sheet(isPresented: $isShowingMore) { WhoCanJoin(draft: $draft) }
    }

    @ViewBuilder
    private var buttons: some View {
        if club == nil, draft.end == nil {
            Button("I have a code") { isTypingCode = true }.buttonStyle(.go(.quiet))
        }
        AsyncButton {
            let ride = try await session.api.create(draft)
            dismiss()
            onCreated(ride)
            // So the host hears it when someone asks to join.
            Task { await Notifications.ask() }
        } label: {
            Text("Create ride")
        }
        .buttonStyle(.go())
        .disabled(!draft.isComplete)
    }

    /// Most rides start near home, so that is the first suggestion.
    private func findStart() async {
        draft.clubId = club?.id
        guard draft.start == nil, let here = await finder.current() else { return }
        let place = await session.api.place(at: here)
        if draft.start == nil { draft.start = place }
    }
}

private struct WhoCanJoin: View {
    @Environment(\.dismiss) private var dismiss
    @Binding var draft: RideDraft

    var body: some View {
        Page("Who can join?", leave: .close) {
            WhoFields(draft: $draft)
            Text("You approve everyone who isn't invited by you. Only riders who are in see "
                + "the exact places.").note().padding(.horizontal, 4)
            ExtraFields(draft: $draft, isNew: true)
        } footer: {
            Button("Done") { dismiss() }.buttonStyle(.go()).disabled(draft.title.count > 80)
        }
    }
}
