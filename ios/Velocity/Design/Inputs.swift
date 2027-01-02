import SwiftUI

extension View {
    /// The look of everything the rider types into.
    func field() -> some View {
        text(.strong)
            .padding(.horizontal, 20)
            .padding(.vertical, 10)
            .frame(maxWidth: .infinity, minHeight: 60, alignment: .leading)
            .background(Theme.box, in: .rect(cornerRadius: 26))
    }

    /// Says what a field or a choice is for. It stays when the rider has typed something.
    func named(_ name: String) -> some View {
        VStack(alignment: .leading, spacing: 7) {
            Text(name).note().padding(.leading, 4)
            self
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}

/// Choices that wrap to the next line when they don't fit.
struct Flow: Layout {
    var spacing: CGFloat = 8

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let places = arrange(subviews, width: proposal.width ?? .infinity)
        return CGSize(
            width: places.map(\.maxX).max() ?? 0, height: places.map(\.maxY).max() ?? 0)
    }

    func placeSubviews(
        in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()
    ) {
        for (subview, place) in zip(subviews, arrange(subviews, width: bounds.width)) {
            subview.place(
                at: CGPoint(x: bounds.minX + place.minX, y: bounds.minY + place.minY),
                proposal: ProposedViewSize(place.size))
        }
    }

    private func arrange(_ subviews: Subviews, width: CGFloat) -> [CGRect] {
        var places: [CGRect] = []
        var x: CGFloat = 0
        var y: CGFloat = 0
        var lineHeight: CGFloat = 0
        for subview in subviews {
            let size = subview.sizeThatFits(ProposedViewSize(width: width, height: nil))
            if x > 0, x + size.width > width {
                x = 0
                y += lineHeight + spacing
                lineHeight = 0
            }
            places.append(CGRect(origin: CGPoint(x: x, y: y), size: size))
            x += size.width + spacing
            lineHeight = max(lineHeight, size.height)
        }
        return places
    }
}

/// Choose one of a few things.
struct ChipPicker<Value: Hashable>: View {
    @Binding var selection: Value
    let choices: [Value]
    let name: (Value) -> String

    var body: some View {
        Flow {
            ForEach(choices, id: \.self) { choice in
                let isOn = choice == selection
                Button(name(choice)) { selection = choice }
                    .buttonStyle(.chip(isOn: isOn))
                    .accessibilityAddTraits(isOn ? .isSelected : [])
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}

/// The same without boxes, for what is below another choice.
struct WordPicker<Value: Hashable>: View {
    @Binding var selection: Value
    let choices: [Value]
    let name: (Value) -> String

    var body: some View {
        HStack(spacing: 20) {
            ForEach(choices, id: \.self) { choice in
                let isOn = choice == selection
                Button { selection = choice } label: {
                    Text(name(choice))
                        .font(.hanken(isOn ? "SemiBold" : "Medium", 16.5, .headline))
                        .foregroundStyle(isOn ? Theme.ink : Theme.dim)
                        .frame(minHeight: 44)
                }
                .buttonStyle(.press)
                .accessibilityAddTraits(isOn ? .isSelected : [])
            }
        }
        .padding(.horizontal, 6)
    }
}

/// On or off.
struct SwitchStyle: ToggleStyle {
    func makeBody(configuration: Configuration) -> some View {
        Button {
            configuration.isOn.toggle()
        } label: {
            HStack(spacing: 12) {
                configuration.label
                    .text(.strong)
                    .multilineTextAlignment(.leading)
                    .frame(maxWidth: .infinity, alignment: .leading)
                Circle()
                    .fill(configuration.isOn ? AnyShapeStyle(Theme.onMain) : AnyShapeStyle(.white))
                    .padding(4)
                    .frame(width: 56, height: 34, alignment: configuration.isOn ? .trailing : .leading)
                    .background(
                        configuration.isOn
                            ? AnyShapeStyle(Theme.main) : AnyShapeStyle(Theme.dim.opacity(0.4)),
                        in: .capsule)
            }
        }
        .buttonStyle(.press)
        .animation(.snappy(duration: 0.2), value: configuration.isOn)
        .accessibilityRepresentation {
            Toggle(isOn: configuration.$isOn) { configuration.label }
        }
    }
}

extension ToggleStyle where Self == SwitchStyle {
    static var velocity: SwitchStyle { SwitchStyle() }
}

/// Two buttons that change a number. Holding one keeps going.
struct MoreOrLess: View {
    /// What it counts, such as "riders".
    let what: String
    @Binding var value: Int
    let range: ClosedRange<Int>

    var body: some View {
        HStack(spacing: 7) {
            RoundButton(icon: .minus, name: "Fewer \(what)", size: 42) { change(by: -1) }
                .disabled(value <= range.lowerBound)
                .opacity(value <= range.lowerBound ? 0.4 : 1)
            RoundButton(icon: .plus, name: "More \(what)", size: 42) { change(by: 1) }
                .disabled(value >= range.upperBound)
                .opacity(value >= range.upperBound ? 0.4 : 1)
        }
        .buttonRepeatBehavior(.enabled)
    }

    private func change(by amount: Int) {
        value = min(range.upperBound, max(range.lowerBound, value + amount))
    }
}
