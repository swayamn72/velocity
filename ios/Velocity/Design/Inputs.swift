import SwiftUI

extension View {
    /// The look of everything the rider types into.
    func field() -> some View {
        text(.strong)
            .padding(.horizontal, 18)
            .padding(.vertical, 10)
            .frame(maxWidth: .infinity, minHeight: 58, alignment: .leading)
            .background(Theme.field, in: .rect(cornerRadius: 24))
    }

    /// Says what a field or a choice is for. It stays when the rider has typed something.
    func named(_ name: String) -> some View {
        VStack(alignment: .leading, spacing: 6) {
            Text(name).note()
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
                    .fill(configuration.isOn ? AnyShapeStyle(Theme.onGradient) : AnyShapeStyle(.white))
                    .padding(4)
                    .frame(width: 56, height: 34, alignment: configuration.isOn ? .trailing : .leading)
                    .background(
                        configuration.isOn
                            ? AnyShapeStyle(Theme.gradient) : AnyShapeStyle(Theme.dim.opacity(0.4)),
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

/// A number with a button to make it smaller and one to make it larger. Holding a button
/// keeps going.
struct Counter: View {
    let name: String
    @Binding var value: Int
    let range: ClosedRange<Int>
    var step = 1

    var body: some View {
        HStack(spacing: 10) {
            Text(name).text(.strong).frame(maxWidth: .infinity, alignment: .leading)
            RoundButton(icon: .minus, name: "Fewer") { change(by: -step) }
                .disabled(value <= range.lowerBound)
            RoundButton(icon: .plus, name: "More") { change(by: step) }
                .disabled(value >= range.upperBound)
        }
        .buttonRepeatBehavior(.enabled)
        .box(padding: 10)
    }

    private func change(by amount: Int) {
        value = min(range.upperBound, max(range.lowerBound, value + amount))
    }
}
