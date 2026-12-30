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
    @State private var question: Question?
    @State private var error: (any Error)?

    var body: some View {
        Page("Split the costs", leave: .close) {
            if let costs {
                balance(costs)
                if !costs.payments.isEmpty {
                    SectionTitle("To get even")
                    ForEach(Array(costs.payments.enumerated()), id: \.offset) { _, payment in
                        Row(sentence(payment)) {
                            Helmet(rider: payment.from, size: 40)
                        } end: {
                            Text(Rupees.text(payment.amount)).text(.strong)
                        }
                        .box()
                        .accessibilityElement(children: .combine)
                    }
                    Text("Pay each other the way you like, such as with UPI. "
                        + "Velocity only does the maths.").note()
                }
                if !costs.expenses.isEmpty {
                    SectionTitle("Costs")
                    ForEach(costs.expenses) { row($0) }
                }
            } else if error == nil {
                Waiting()
            }
        } footer: {
            Button("Add what you paid") { isAdding = true }.buttonStyle(.go())
        }
        .sheet(isPresented: $isAdding) {
            CostForm(rideId: ride.id, members: members) { costs = $0 }
        }
        .ask($question)
        .task { await load() }
        .refreshable { await load() }
        .errorAlert($error)
    }

    private func balance(_ costs: Costs) -> some View {
        let mine = costs.balance(of: session.profile?.id)
        return VStack(alignment: .leading, spacing: 0) {
            Text(mine > 0 ? "You get back" : mine < 0 ? "You pay" : "You're even").text(.strong)
            Text(Rupees.text(abs(mine)))
                // Sora has no ₹, and two fonts in one number look wrong.
                .font(.system(size: 46, weight: .heavy))
                .minimumScaleFactor(0.5)
                .lineLimit(1)
            Text("\(Rupees.text(costs.total)) spent in total").text(.small)
        }
        .foregroundStyle(Theme.onGradient)
        .padding(18)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(Theme.gradient, in: .rect(cornerRadius: 30))
        .accessibilityElement(children: .combine)
    }

    private func row(_ cost: Costs.Expense) -> some View {
        Row(
            cost.title,
            "\(name(cost.paidBy, cost.paidByName)) paid, split between \(cost.splitBetween.count)"
        ) {
            EmptyView()
        } end: {
            Text(Rupees.text(cost.amount)).text(.strong)
            if cost.paidBy == session.profile?.id || ride.hostId == session.profile?.id {
                RoundButton(icon: .trash, name: "Remove \(cost.title)", size: 40) {
                    question = remove(cost)
                }
            }
        }
        .box()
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

    private func remove(_ cost: Costs.Expense) -> Question {
        Question(
            title: "Remove \(cost.title)?", text: Rupees.text(cost.amount),
            choices: [
                .work("Remove") {
                    costs = try await session.api.removeCost(cost.id, from: ride.id)
                }
            ])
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
            TextField("Such as breakfast", text: $title).field().named("What for")
            TextField("0", text: $amount).keyboardType(.decimalPad).field().named("Rupees")
            SectionTitle("Split between")
            ForEach(members) { member in
                Toggle(
                    isOn: Binding(
                        get: { !leftOut.contains(member.userId) },
                        set: { isIn in
                            if isIn {
                                leftOut.remove(member.userId)
                            } else {
                                leftOut.insert(member.userId)
                            }
                        })
                ) {
                    Row(member.displayName) {
                        RiderPicture(rider: member.userId, photo: member.photoId, size: 40)
                    }
                }
                .toggleStyle(.velocity)
                .box(padding: 10)
            }
        }
    }

    private var sharing: [UUID] { members.map(\.userId).filter { !leftOut.contains($0) } }

    private var canSave: Bool {
        !title.isBlank && title.count <= 100 && Rupees.paise(from: amount) != nil
            && !sharing.isEmpty
    }
}
