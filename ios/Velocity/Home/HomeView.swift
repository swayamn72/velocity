import SwiftUI

/// The rides this rider is in or has asked to join.
struct HomeView: View {
    @Environment(Session.self) private var session
    @State private var rides: [RideSummary]?
    @State private var error: (any Error)?

    var body: some View {
        NavigationStack {
            List(rides ?? []) { RideRow(ride: $0) }
                .overlay {
                    if let rides, rides.isEmpty {
                        ContentUnavailableView(
                            "No rides yet", systemImage: "map",
                            description: Text("Rides you create or join will show up here."))
                    } else if rides == nil, error == nil {
                        ProgressView()
                    }
                }
                .navigationTitle("My rides")
                .refreshable { await load() }
                .task { await load() }
                .errorAlert($error)
        }
    }

    private func load() async {
        do {
            rides = try await session.api.get("/me/rides")
        } catch {
            self.error = error
        }
    }
}

struct RideRow: View {
    let ride: RideSummary

    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            HStack {
                Text(ride.title).font(.headline)
                Spacer()
                if let badge {
                    Text(badge).font(.caption.bold()).foregroundStyle(.secondary)
                }
            }
            Text(ride.startsAt, format: .dateTime.weekday().day().month().hour().minute())
            if let start = ride.startArea, let end = ride.endArea {
                Text("\(start) to \(end)").foregroundStyle(.secondary)
            }
            Text("\(ride.riderCount) of \(ride.maxRiders) riders").foregroundStyle(.secondary)
        }
        .font(.subheadline)
        .padding(.vertical, 4)
        .accessibilityElement(children: .combine)
    }

    private var badge: String? {
        switch (ride.status, ride.myStatus) {
        case ("live", _): "Live now"
        case ("ended", _): "Ended"
        case ("cancelled", _): "Cancelled"
        case (_, "requested"): "Waiting for host"
        default: nil
        }
    }
}
