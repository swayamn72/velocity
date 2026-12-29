import SwiftUI

/// What the host asks riders before they join. Nothing sensitive, such as a licence number.
struct JoinForm: Codable, Equatable {
    var phone = false
    /// The rider confirms that they have a valid licence.
    var licence = false
    var questions: [String] = []

    static let maxQuestions = 3

    /// Without the questions that were left empty.
    var cleaned: JoinForm {
        var form = self
        form.questions = questions.map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
            .filter { !$0.isEmpty }
        return form
    }

    var isEmpty: Bool { cleaned == JoinForm() }

    /// Such as "Phone, licence, 2 questions".
    var label: String {
        let count = cleaned.questions.count
        let parts = [
            phone ? "phone" : nil, licence ? "licence" : nil,
            count == 0 ? nil : count == 1 ? "1 question" : "\(count) questions",
        ].compactMap(\.self).joined(separator: ", ")
        return parts.isEmpty ? "Off" : parts.prefix(1).uppercased() + parts.dropFirst()
    }

    subscript(question index: Int) -> String {
        get { index < questions.count ? questions[index] : "" }
        set {
            while questions.count <= index { questions.append("") }
            questions[index] = String(newValue.prefix(120))
        }
    }
}

/// What a rider filled in. Only the host sees it.
struct JoinAnswers: Codable, Equatable {
    var phone: String?
    var hasLicence = false
    var questions: [Answer] = []

    struct Answer: Codable, Equatable {
        let question: String
        var answer: String
    }

    /// Empty answers to everything the host asks.
    init(for form: JoinForm, phone: String) {
        self.phone = form.phone ? phone : nil
        questions = form.questions.map { Answer(question: $0, answer: "") }
    }

    func isComplete(for form: JoinForm) -> Bool {
        (!form.phone || (8...15).contains(phone?.count(where: \.isNumber) ?? 0))
            && (!form.licence || hasLicence)
            && questions.allSatisfy { !$0.answer.isBlank && $0.answer.count <= 300 }
    }

    /// People write numbers with spaces and dashes. The backend wants only + and digits.
    var forBackend: JoinAnswers {
        var answers = self
        answers.phone = phone?.filter { $0 == "+" || $0.isNumber }
        return answers
    }
}

/// The rider's own number, so they type it only once. It stays on this phone.
enum MyPhone {
    private static let key = "myPhone"

    static var saved: String {
        get { UserDefaults.standard.string(forKey: key) ?? "+91 " }
        set { UserDefaults.standard.set(newValue, forKey: key) }
    }

    /// Another rider may log in on this phone.
    static func clear() { UserDefaults.standard.removeObject(forKey: key) }
}

/// The host chooses what to ask.
struct JoinFormEditor: View {
    @Binding var form: JoinForm

    var body: some View {
        GlassList {
            Section {
                Toggle("Phone number", isOn: $form.phone)
                Toggle("Valid licence", isOn: $form.licence)
            } footer: {
                Text("Riders confirm that they have a valid licence. They don't enter its number.")
            }
            Section {
                ForEach(0..<JoinForm.maxQuestions, id: \.self) { index in
                    TextField(
                        "Question \(index + 1), if you like", text: $form[question: index],
                        axis: .vertical)
                }
            } header: {
                Text("Your own questions")
            } footer: {
                Text("Such as: Where will you meet us? Don't ask for health details, ID numbers "
                    + "or passwords.")
            }
            Section {
                Text("You see the answers before you approve someone. They are deleted 30 days "
                    + "after the ride.")
                    .font(.subheadline).foregroundStyle(.secondary)
            }
        }
        .navigationTitle("Join form")
        .navigationBarTitleDisplayMode(.inline)
    }
}

/// A rider answers the host's questions and asks to join.
struct JoinRequestForm: View {
    @Environment(Session.self) private var session
    let form: JoinForm
    let hostName: String
    let send: (JoinAnswers) async throws -> Void

    @State private var answers: JoinAnswers

    init(form: JoinForm, hostName: String, send: @escaping (JoinAnswers) async throws -> Void) {
        self.form = form
        self.hostName = hostName
        self.send = send
        _answers = State(initialValue: JoinAnswers(for: form, phone: MyPhone.saved))
    }

    var body: some View {
        FormSheet(
            title: "Ask to join", canSave: answers.isComplete(for: form), saveLabel: "Send"
        ) {
            try await send(answers.forBackend)
            if let phone = answers.phone { MyPhone.saved = phone }
        } fields: {
            Section {
                LabeledContent("Name", value: session.profile?.name ?? "")
                if form.phone {
                    TextField(
                        "Phone with country code",
                        text: Binding(get: { answers.phone ?? "" }, set: { answers.phone = $0 })
                    )
                    .keyboardType(.phonePad)
                    .textContentType(.telephoneNumber)
                }
                if form.licence {
                    Toggle("I have a valid licence", isOn: $answers.hasLicence)
                }
            } footer: {
                Text("Only \(hostName) sees your answers. They are deleted 30 days after the ride.")
            }
            ForEach(answers.questions.indices, id: \.self) { index in
                Section(answers.questions[index].question) {
                    TextField(
                        "Your answer", text: $answers.questions[index].answer, axis: .vertical)
                }
                .textCase(nil)
            }
        }
    }
}

/// The answers of one rider, for the host.
struct JoinAnswersView: View {
    let answers: JoinAnswers

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            if let phone = answers.phone, let url = URL(string: "tel:\(phone)") {
                Link(destination: url) { Label(phone, systemImage: "phone.fill") }
            }
            if answers.hasLicence {
                Label("Says they have a valid licence", systemImage: "checkmark.circle.fill")
            }
            ForEach(answers.questions, id: \.question) { item in
                VStack(alignment: .leading) {
                    Text(item.question).font(.subheadline).foregroundStyle(.secondary)
                    Text(item.answer)
                }
            }
        }
    }
}
