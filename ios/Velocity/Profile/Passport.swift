import SwiftUI

/// A rider on a dark card, like the first page of a passport.
struct Passport<Middle: View>: View {
    nonisolated static var edge: CGFloat { 22 }
    nonisolated static var faceSize: CGFloat { 84 }

    let rider: UUID
    let photo: UUID?
    let name: String
    let details: [String]
    /// Each number with its name.
    let numbers: [(value: String, name: String)]
    @ViewBuilder let middle: Middle

    var body: some View {
        VStack(alignment: .leading, spacing: 18) {
            HStack(alignment: .top, spacing: 16) {
                RiderPicture(rider: rider, photo: photo, size: Self.faceSize)
                    .overlay { Circle().strokeBorder(.white, lineWidth: 3) }
                VStack(alignment: .leading, spacing: 2) {
                    Text(name).text(.photo).lineLimit(1).minimumScaleFactor(0.5)
                    ForEach(details, id: \.self) { Text($0).note() }
                }
                .frame(maxWidth: .infinity, minHeight: Self.faceSize, alignment: .leading)
            }
            middle
            HStack(alignment: .top, spacing: 12) {
                ForEach(Array(numbers.enumerated()), id: \.offset) { index, number in
                    VStack(alignment: .leading, spacing: 0) {
                        Text(number.value).font(.hanken("SemiBold", 25, .title2)).tracking(-0.5)
                            .lineLimit(1)
                            .minimumScaleFactor(0.6)
                        Text(number.name).note()
                    }
                    // The first one can be long, such as "12,840 km".
                    .frame(
                        minWidth: index == 0 ? 126 : 0, maxWidth: .infinity, alignment: .leading)
                    .accessibilityElement(children: .combine)
                }
            }
        }
        .multilineTextAlignment(.leading)
        .darkCard(padding: Self.edge)
    }
}

extension Passport where Middle == EmptyView {
    init(
        rider: UUID, photo: UUID?, name: String, details: [String],
        numbers: [(value: String, name: String)]
    ) {
        self.init(rider: rider, photo: photo, name: name, details: details, numbers: numbers) {
            EmptyView()
        }
    }
}
