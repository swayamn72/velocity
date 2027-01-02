import PhotosUI
import SwiftUI

/// A photo, made small on the phone and ready to upload. `APIClient` sends it as it is and
/// not as JSON.
struct JPEG: Encodable, Equatable {
    let data: Data

    nonisolated static let maxBytes = 1_400_000

    init(data: Data) { self.data = data }

    /// Empty if this isn't a picture.
    static func from(_ item: PhotosPickerItem, longestSide: CGFloat = 1600) async throws -> JPEG? {
        guard let original = try await item.loadTransferable(type: Data.self) else { return nil }
        // This takes a moment, so it must not stop the screen.
        let small = await Task.detached { JPEG.shrink(original, longestSide: longestSide) }.value
        return small.map(JPEG.init)
    }

    /// Drawing the photo again also leaves out where and when it was taken.
    nonisolated static func shrink(_ original: Data, longestSide: CGFloat = 1600) -> Data? {
        guard let photo = UIImage(data: original), photo.size.width > 0, photo.size.height > 0
        else { return nil }
        let scale = min(1, longestSide / max(photo.size.width, photo.size.height))
        let size = CGSize(
            width: max(1, (photo.size.width * scale).rounded()),
            height: max(1, (photo.size.height * scale).rounded()))
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        format.opaque = true
        let small = UIGraphicsImageRenderer(size: size, format: format).image { _ in
            photo.draw(in: CGRect(origin: .zero, size: size))
        }
        for quality in [0.8, 0.6, 0.4] {
            if let data = small.jpegData(compressionQuality: quality), data.count <= maxBytes {
                return data
            }
        }
        return nil
    }
}

/// Keeps the photos that were shown last, so scrolling back doesn't load them again.
enum PhotoCache {
    private static let photos: NSCache<NSUUID, UIImage> = {
        let cache = NSCache<NSUUID, UIImage>()
        cache.countLimit = 60
        return cache
    }()

    static func saved(_ id: UUID) -> UIImage? { photos.object(forKey: id as NSUUID) }

    static func load(_ id: UUID, using api: APIClient) async -> UIImage? {
        if let photo = saved(id) { return photo }
        guard let data = try? await api.data("/photos/\(id)"), let photo = UIImage(data: data)
        else { return nil }
        // As sharp as the widest iPhone can show it, which needs much less memory.
        let scale = min(1, 1320 / max(photo.size.width, photo.size.height))
        let size = CGSize(width: photo.size.width * scale, height: photo.size.height * scale)
        let ready = await photo.byPreparingThumbnail(ofSize: size) ?? photo
        photos.setObject(ready, forKey: id as NSUUID)
        return ready
    }
}

/// A photo from the backend. It fills the space it gets.
struct RemotePhoto: View {
    @Environment(Session.self) private var session
    let id: UUID
    @State private var photo: UIImage?
    /// Photos far down the page wait until the rider scrolls closer, to save mobile data.
    @State private var isNear = false

    var body: some View {
        Color.clear
            .overlay {
                if let photo = photo ?? PhotoCache.saved(id) {
                    Image(uiImage: photo).filling()
                } else {
                    Rectangle().fill(Theme.soft)
                }
            }
            .clipped()
            .contentShape(.rect)
            .onGeometryChange(for: Bool.self) { $0.frame(in: .scrollView).minY < 1800 } action: {
                if $0 { isNear = true }
            }
            .task(id: isNear ? id : nil) {
                guard isNear else { return }
                photo = await PhotoCache.load(id, using: session.api)
            }
    }
}

/// The rider's own photo, or else their helmet.
struct RiderPicture: View {
    let rider: UUID
    let photo: UUID?
    var size: CGFloat = 44

    var body: some View {
        if let photo {
            RemotePhoto(id: photo)
                .frame(width: size, height: size)
                .clipShape(.circle)
                .accessibilityHidden(true)
        } else {
            Helmet(rider: rider, size: size)
        }
    }
}
