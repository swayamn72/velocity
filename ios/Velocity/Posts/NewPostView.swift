import PhotosUI
import SwiftUI

struct NewPostView: View {
    @Environment(Session.self) private var session
    let onPosted: (Post) -> Void

    @State private var text = ""
    @State private var item: PhotosPickerItem?
    @State private var photo: JPEG?
    /// Kept, so that trying again after a bad connection doesn't upload it twice.
    @State private var uploaded: UUID?
    @State private var isLoadingPhoto = false
    @State private var rides: [RideSummary] = []
    @State private var rideId: UUID?
    @State private var error: (any Error)?

    var body: some View {
        FormSheet(title: "New post", canSave: canPost, saveLabel: "Post") {
            if let photo, uploaded == nil { uploaded = try await session.api.upload(photo) }
            let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
            onPosted(
                try await session.api.create(
                    NewPost(text: trimmed.isEmpty ? nil : trimmed, photoId: uploaded, rideId: rideId)))
        } fields: {
            Section {
                TextField("How was the ride?", text: $text, axis: .vertical).lineLimit(4...10)
            }
            Section {
                if let photo, let image = UIImage(data: photo.data) {
                    Image(uiImage: image)
                        .resizable()
                        .scaledToFit()
                        .clipShape(.rect(cornerRadius: 14))
                        .accessibilityLabel("Your photo")
                }
                PhotosPicker(
                    photo == nil ? "Add a photo" : "Change photo", selection: $item,
                    matching: .images)
                if isLoadingPhoto { ProgressView() }
                if photo != nil {
                    Button("Remove photo", role: .destructive) { item = nil }
                }
                if !rides.isEmpty {
                    Picker("Ride", selection: $rideId) {
                        Text("None").tag(UUID?.none)
                        ForEach(rides) { Text($0.title).tag(Optional($0.id)) }
                    }
                }
            } footer: {
                Text("All riders on Velocity can see your post. The hidden details in a photo, "
                    + "such as where it was taken, are removed.")
            }
        }
        .task(id: item) { await loadPhoto() }
        .task {
            let mine = (try? await session.api.myRides()) ?? []
            rides = Array(
                mine.filter { $0.status == .ended && $0.myStatus == .approved }.prefix(20))
        }
        .errorAlert($error)
    }

    private var canPost: Bool {
        (!text.isBlank || photo != nil) && text.count <= 1000 && !isLoadingPhoto
    }

    private func loadPhoto() async {
        photo = nil
        uploaded = nil
        guard let item else { return }
        isLoadingPhoto = true
        defer { isLoadingPhoto = false }
        do {
            guard let new = try await JPEG.from(item) else { throw APIError.unexpected }
            if !Task.isCancelled { photo = new }
        } catch {
            if !Task.isCancelled { self.error = error }
        }
    }
}
