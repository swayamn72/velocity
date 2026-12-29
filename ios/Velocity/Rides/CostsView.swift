import SwiftUI

/// What the ride cost. All amounts are in paise, so they are exact.
struct Costs: Decodable, Equatable {
    let total: Int
    let expenses: [Expense]
    /// What still has to be paid so that everyone is even.
    let payments: [Payment]

    /// What this rider still gets, or has to pay when it is below zero.
    func balance(of rider: UUID?) -> Int {
        payments.reduce(0) {
            $0 + ($1.to == rider ? $1.amount : 0) - ($1.from == rider ? $1.amount : 0)
        }
    }

    struct Expense: Decodable, Equatable, Identifiable {
        let id: UUID
        let title: String
        let amount: Int
        let paidBy: UUID
        let paidByName: String?
        let splitBetween: [UUID]
    }

    struct Payment: Decodable, Equatable {
        let from: UUID
        let fromName: String?
        let to: UUID
        let toName: String?
        let amount: Int
    }
}

struct NewCost: Encodable {
    let title: String
    let amount: Int
    let splitBetween: [UUID]
}

enum Rupees {
    static func text(_ paise: Int) -> String {
        (Decimal(paise) / 100).formatted(.currency(code: "INR"))
    }

    /// Paise from what the rider typed. Empty if it isn't an amount we can use.
    static func paise(from text: String) -> Int? {
        let digits = text.replacing(",", with: "").trimmingCharacters(in: .whitespaces)
        guard digits.wholeMatch(of: /[0-9]{1,7}(\.[0-9]{1,2})?/) != nil,
            let rupees = Decimal(string: digits, locale: Locale(identifier: "en_US_POSIX"))
        else { return nil }
        let paise = NSDecimalNumber(decimal: rupees * 100).intValue
        return (1...100_000_000).contains(paise) ? paise : nil
    }
}

extension APIClient {
    func costs(_ ride: UUID) async throws -> Costs { try await get("/rides/\(ride)/expenses") }

    func add(_ cost: NewCost, to ride: UUID) async throws -> Costs {
        try await send("POST", "/rides/\(ride)/expenses", cost)
    }

    func removeCost(_ id: UUID, from ride: UUID) async throws -> Costs {
        try await send("DELETE", "/rides/\(ride)/expenses/\(id)")
    }
}

/// Who paid what, and who owes whom. Velocity doesn't move any money.
struct CostsView: View {
    @Environment(Session.self) private var session
    let ride: RideSummary
    let members: [Member]

    @State private var costs: Costs?
    @State private var isAdding = false
    @State private var error: (any Error)?

    var body: some View {
        GlassList {
            if let costs {
                Section {
                    VStack(alignment: .leading, spacing: 4) {
                        let mine = costs.balance(of: session.profile?.id)
                        DottedLabel(mine > 0 ? "You get back" : mine < 0 ? "You pay" : "You're even")
                        Text(Rupees.text(abs(mine)))
                            .font(.system(size: 46, weight: .bold))
                            .minimumScaleFactor(0.5)
                            .lineLimit(1)
                        Text("\(Rupees.text(costs.total)) spent in total").font(.subheadline)
                    }
                    .gradientCard()
                    .accessibilityElement(children: .combine)
                    .cardRow()
                }
                if !costs.payments.isEmpty {
                    Section {
                        ForEach(Array(costs.payments.enumerated()), id: \.offset) { _, payment in
                            HStack(spacing: 14) {
                                Helmet(rider: payment.from, size: 40)
                                LabeledContent(
                                    sentence(payment), value: Rupees.text(payment.amount))
                            }
                        }
                    } header: {
                        Text("To get even")
                    } footer: {
                        Text("Pay each other the way you like, such as with UPI. "
                            + "Velocity only does the maths.")
                    }
                }
                if !costs.expenses.isEmpty {
                    Section("Costs") { ForEach(costs.expenses) { row($0) } }
                }
                Section {
                    Button("Add what you paid") { isAdding = true }
                        .buttonStyle(.pill(.solid))
                        .cardRow()
                }
            }
        }
        .overlay { if costs == nil, error == nil { ProgressView() } }
        .navigationTitle("Split costs")
        .sheet(isPresented: $isAdding) {
            CostForm(rideId: ride.id, members: members) { costs = $0 }
        }
        .task { await load() }
        .refreshable { await load() }
        .errorAlert($error)
    }

    private func row(_ cost: Costs.Expense) -> some View {
        LabeledContent {
            Text(Rupees.text(cost.amount))
        } label: {
            Text(cost.title)
            Text("\(name(cost.paidBy, cost.paidByName)) paid, "
                + "split between \(cost.splitBetween.count)")
        }
        .swipeActions {
            if cost.paidBy == session.profile?.id || ride.hostId == session.profile?.id {
                Button("Remove", role: .destructive) { Task { await remove(cost) } }
            }
        }
    }

    private func sentence(_ payment: Costs.Payment) -> String {
        let to = payment.to == session.profile?.id ? "you" : payment.toName ?? "Deleted rider"
        let from = name(payment.from, payment.fromName)
        return payment.from == session.profile?.id ? "You pay \(to)" : "\(from) pays \(to)"
    }

    private func name(_ id: UUID, _ name: String?) -> String {
        id == session.profile?.id ? "You" : name ?? "Deleted rider"
    }

    private func load() async {
        do { costs = try await session.api.costs(ride.id) } catch { self.error = error }
    }

    private func remove(_ cost: Costs.Expense) async {
        do {
            costs = try await session.api.removeCost(cost.id, from: ride.id)
        } catch {
            self.error = error
        }
    }
}

private struct CostForm: View {
    @Environment(Session.self) private var session
    let rideId: UUID
    let members: [Member]
    let onSaved: (Costs) -> Void

    @State private var title = ""
    @State private var amount = ""
    /// Everyone shares the cost at first.
    @State private var leftOut: Set<UUID> = []

    var body: some View {
        FormSheet(title: "Add a cost", canSave: canSave) {
            guard let paise = Rupees.paise(from: amount) else { return }
            onSaved(
                try await session.api.add(
                    NewCost(title: title, amount: paise, splitBetween: sharing), to: rideId))
        } fields: {
            TextField("What for, such as breakfast", text: $title)
            TextField("Amount in ₹", text: $amount).keyboardType(.decimalPad)
            Section("Split between") {
                ForEach(members) { member in
                    Toggle(
                        member.displayName,
                        isOn: Binding(
                            get: { !leftOut.contains(member.userId) },
                            set: { isIn in
                                if isIn {
                                    leftOut.remove(member.userId)
                                } else {
                                    leftOut.insert(member.userId)
                                }
                            }))
                }
            }
        }
    }

    private var sharing: [UUID] { members.map(\.userId).filter { !leftOut.contains($0) } }

    private var canSave: Bool {
        !title.isBlank && title.count <= 100 && Rupees.paise(from: amount) != nil
            && !sharing.isEmpty
    }
}
