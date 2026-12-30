import SwiftUI

/// Choose a place by searching, or by moving the map under the pin. Open it over the whole
/// screen: pulling down a sheet would close it instead of moving the map.
struct PlacePicker: View {
    @Environment(Session.self) private var session
    @Environment(\.dismiss) private var dismiss
    let title: String
    /// Where the map opens. Without it, the map opens where the rider is.
    let near: Point?
    let onPick: (Place) -> Void

    @State private var focus = MapFocus.country
    @State private var focusCount = 0
    /// Where the pin is. Empty while the map shows too much to choose a spot.
    @State private var center: Point?
    @State private var place: Place?
    /// A place the map was sent to. It keeps its name while the pin is on it.
    @State private var target: Place?
    @State private var query = ""
    @State private var results: [FoundPlace]?
    @State private var problem: String?
    @FocusState private var isTyping: Bool
    @State private var finder = LocationFinder()

    var body: some View {
        MapPage(map: map, freeMap: 160) {
            VStack(spacing: 8) {
                HStack(spacing: 10) {
                    RoundButton(icon: .close, name: "Close", size: 52) { dismiss() }
                    HStack(spacing: 10) {
                        Symbol(.search, size: 22)
                        TextField(title, text: $query)
                            .text(.strong)
                            .focused($isTyping)
                            .submitLabel(.search)
                            .autocorrectionDisabled()
                        if !query.isEmpty {
                            Button { query = "" } label: {
                                Symbol(.close, size: 20).frame(width: 34, height: 34)
                            }
                            .buttonStyle(.press)
                            .accessibilityLabel("Clear")
                        }
                    }
                    .padding(.horizontal, 16)
                    .frame(minHeight: 56)
                    .background(Theme.glass, in: .rect(cornerRadius: 26))
                    .overlay { RoundedRectangle(cornerRadius: 26).strokeBorder(Theme.line) }
                    .shadow(color: .black.opacity(0.2), radius: 12, y: 6)
                }
                if isTyping || problem != nil { found }
            }
            .padding(.top, 10)
        } content: {
            if let place {
                Row(.pin, place.name, place.area).accessibilityIdentifier("chosen")
            } else if center == nil {
                Text("Search, or zoom in on the map").foregroundStyle(Theme.dim)
            } else {
                ProgressView().frame(maxWidth: .infinity, minHeight: 44)
            }
            MapCredit()
        } footer: {
            Button("Use this place") {
                if let place { onPick(place) }
                dismiss()
            }
            .buttonStyle(.go())
            .disabled(place == nil)
        }
        .pinned { pin }
        .ignoresSafeArea(.keyboard)
        .task { await open() }
        .task(id: query) { await search() }
        .task(id: center) { await describeCenter() }
    }

    private var map: VelocityMap {
        // The dot is the exact spot that is saved.
        let spot = center.map { center in
            MapMarker(id: "spot", point: center, name: "Chosen spot") {
                Circle().fill(Theme.accent).frame(width: 12, height: 12)
                    .overlay { Circle().stroke(.white, lineWidth: 2) }
            }
        }
        return VelocityMap(
            focus: focus, focusCount: focusCount, markers: [spot].compactMap(\.self),
            onDrag: { isTyping = false },
            onStop: { point, zoom in
                // When zoomed far out, the pin isn't on a real choice.
                let new = zoom > 10 ? point : nil
                // The map reports tiny changes when it settles. They are the same spot.
                if let new, let center, new.meters(to: center) < 3 { return }
                center = new
            })
    }

    /// Its tip marks the spot.
    private var pin: some View {
        VStack(spacing: 0) {
            Symbol(.pin, size: 24)
                .foregroundStyle(Theme.onGradient)
                .frame(width: 50, height: 50)
                .background(Theme.gradient, in: .circle)
                .shadow(color: .black.opacity(0.35), radius: 8, y: 4)
            Rectangle().fill(Theme.ink).frame(width: 3, height: 16)
        }
        .alignmentGuide(VerticalAlignment.center) { $0[.bottom] }
        .opacity(center == nil ? 0 : 1)
        .accessibilityElement()
        .accessibilityIdentifier("pin")
    }

    @ViewBuilder
    private var found: some View {
        if let problem {
            Text(problem).frame(maxWidth: .infinity, alignment: .leading).floating()
        } else if let results, !results.isEmpty {
            FittingScroll {
                VStack(spacing: 14) {
                    ForEach(results, id: \.self) { result in
                        Button { show(result.place) } label: {
                            Row(.pin, result.name, result.address ?? result.area)
                        }
                        .buttonStyle(.press)
                    }
                }
            }
            .frame(maxHeight: 300)
            .floating()
        }
    }

    private func open() async {
        let start = if let near { near } else { await finder.current() }
        // The rider may already have chosen something while we waited.
        guard let start, center == nil, target == nil else { return }
        move(to: start)
    }

    private func move(to point: Point) {
        // Chosen right away, without waiting for the map to get there.
        center = point
        focus = .place(point, zoom: 14.5)
        focusCount += 1
    }

    private func show(_ result: Place) {
        query = ""
        results = nil
        isTyping = false
        target = result
        move(to: result.point)
    }

    /// Every search costs a little, so it waits until the rider stops typing.
    private func search() async {
        problem = nil
        let text = query.trimmingCharacters(in: .whitespaces)
        guard text.count >= 3 else {
            results = nil
            return
        }
        guard (try? await Task.sleep(for: .milliseconds(450))) != nil else { return }
        do {
            let new = try await session.api.places(named: text, near: center ?? near)
            guard !Task.isCancelled else { return }
            results = new
            if new.isEmpty { problem = "No places found. Try another name, or move the map." }
        } catch {
            if !Task.isCancelled { problem = (error as? APIError)?.message }
        }
    }

    /// Runs again each time the map stops. Moving it further cancels the earlier one.
    private func describeCenter() async {
        if let target, let center, target.point.meters(to: center) < 30 {
            place = target
            return
        }
        place = nil
        guard let center, (try? await Task.sleep(for: .milliseconds(500))) != nil else { return }
        let found = await session.api.place(at: center)
        if !Task.isCancelled { place = found }
    }
}
