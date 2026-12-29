import PhotosUI
import SwiftUI

/// Makes a picture of a finished ride to share. It is made on the phone, and the photo is
/// never uploaded. It has no exact places, because anyone may see it.
struct RecapView: View {
    @Environment(\.dismiss) private var dismiss
    let ride: RideSummary
    let myDistance: Int?

    @State private var item: PhotosPickerItem?
    @State private var photo: UIImage?
    @State private var picture: Image?
    @State private var error: (any Error)?

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: 16) {
                    card.clipShape(.rect(cornerRadius: 16))
                    PhotosPicker(
                        photo == nil ? "Add a photo" : "Change photo", selection: $item,
                        matching: .images
                    )
                    .buttonStyle(.pill(.glass))
                    if photo != nil {
                        Button("Remove photo") {
                            item = nil
                            photo = nil
                        }
                    }
                    if let picture {
                        ShareLink(
                            item: picture, preview: SharePreview(ride.title, image: picture)
                        ) {
                            Label("Share", systemImage: "square.and.arrow.up")
                        }
                        .buttonStyle(.pill(.gradient))
                    }
                }
                .padding()
            }
            .background { Glow().ignoresSafeArea() }
            .navigationTitle("Ride recap")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { Button("Done") { dismiss() } }
        }
        .task(id: item) { await loadPhoto() }
        .onChange(of: photo, initial: true) { draw() }
        .errorAlert($error)
    }

    private var card: some View {
        RecapCard(ride: ride, myDistance: myDistance, photo: photo)
    }

    private func loadPhoto() async {
        guard let item else { return }
        do {
            guard let data = try await item.loadTransferable(type: Data.self),
                let full = UIImage(data: data)
            else { throw APIError.unexpected }
            // Photos can be huge. The card never needs more than this.
            let scale = min(1, 1600 / max(full.size.width, full.size.height))
            let size = CGSize(width: full.size.width * scale, height: full.size.height * scale)
            let small = await full.byPreparingThumbnail(ofSize: size)
            if !Task.isCancelled { photo = small ?? full }
        } catch {
            if !Task.isCancelled { self.error = error }
        }
    }

    private func draw() {
        let renderer = ImageRenderer(content: card)
        renderer.scale = 3
        picture = renderer.uiImage.map(Image.init(uiImage:))
    }
}

/// Always the same size and colours, so it looks the same for everyone.
struct RecapCard: View {
    let ride: RideSummary
    let myDistance: Int?
    let photo: UIImage?

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            Text("Velocity").font(.headline)
            Spacer()
            Text(ride.title).font(.title.bold()).lineLimit(3)
            if let areas = ride.areas { Text(areas).font(.headline).lineLimit(2) }
            Text(ride.startsAt, format: .dateTime.day().month(.wide).year())
            HStack(alignment: .top, spacing: 24) {
                ForEach(facts, id: \.label) { fact in
                    VStack(alignment: .leading) {
                        Text(fact.value).font(.title3.bold())
                        Text(fact.label).font(.caption)
                    }
                }
            }
            .padding(.top, 8)
        }
        .foregroundStyle(.white)
        .padding(20)
        .frame(width: 340, height: 425, alignment: .leading)
        .background {
            LinearGradient(
                colors: [.black.opacity(0.35), .black.opacity(0.1), .black.opacity(0.8)],
                startPoint: .top, endPoint: .bottom)
        }
        .background {
            if let photo {
                Image(uiImage: photo).resizable().scaledToFill()
            } else {
                Scenery(ride: ride)
            }
        }
        .clipped()
        .dynamicTypeSize(.large)
        .accessibilityElement(children: .combine)
    }

    struct Fact: Equatable {
        let label: String
        let value: String
    }

    /// Never the speed.
    var facts: [Fact] {
        var facts: [Fact] = []
        if let myDistance { facts.append(Fact(label: "Distance", value: myDistance.asDistance)) }
        if let duration = ride.duration {
            facts.append(Fact(label: "Time", value: duration.asRideTime))
        }
        facts.append(Fact(label: "Riders", value: "\(ride.riderCount)"))
        return facts
    }
}
