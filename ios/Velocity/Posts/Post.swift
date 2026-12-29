import Foundation

struct Post: Decodable, Equatable, Identifiable {
    let id: UUID
    let authorId: UUID
    let authorName: String?
    var authorPhotoId: UUID?
    let text: String?
    let photoId: UUID?
    let rideTitle: String?
    /// How far the author rode.
    let rideDistanceM: Int?
    var likes: Int
    var comments: Int
    var iLike: Bool
    let createdAt: Date

    var displayName: String { authorName ?? "Rider" }

    /// Such as "Lavasa loop · 128 km".
    var ride: String? {
        guard let rideTitle else { return nil }
        return [rideTitle, rideDistanceM?.asDistance].compactMap(\.self).joined(separator: " · ")
    }

    /// What the rider sees at once, before the backend has answered.
    func withLike(_ on: Bool) -> Post {
        var post = self
        if on != iLike { post.likes += on ? 1 : -1 }
        post.iLike = on
        return post
    }
}

struct Comment: Decodable, Equatable, Identifiable {
    let id: UUID
    let authorId: UUID
    let authorName: String?
    var authorPhotoId: UUID?
    let text: String
    let createdAt: Date
}

struct NewPost: Encodable, Equatable {
    var text: String?
    var photoId: UUID?
    var rideId: UUID?
}

extension APIClient {
    /// The backend sends 20 at a time.
    static let postsPerPage = 20

    /// Newest first. To get the next page, send the last post of the page before.
    func posts(following: Bool = false, by author: UUID? = nil, before: UUID? = nil)
        async throws -> [Post]
    {
        var path = "/posts?following=\(following)"
        if let author { path += "&author=\(author)" }
        if let before { path += "&before=\(before)" }
        return try await get(path)
    }

    func post(_ id: UUID) async throws -> Post { try await get("/posts/\(id)") }
    func create(_ post: NewPost) async throws -> Post { try await send("POST", "/posts", post) }
    func deletePost(_ id: UUID) async throws { try await delete("/posts/\(id)") }

    func setLike(_ on: Bool, on post: UUID) async throws {
        try await run(on ? "PUT" : "DELETE", "/posts/\(post)/like")
    }

    func comments(on post: UUID) async throws -> [Comment] {
        try await get("/posts/\(post)/comments")
    }

    func comment(_ text: String, on post: UUID) async throws {
        try await run("POST", "/posts/\(post)/comments", body: ["text": text])
    }

    func deleteComment(_ id: UUID) async throws { try await delete("/comments/\(id)") }

    /// Returns the ID to use in a post or as profile photo.
    func upload(_ photo: JPEG) async throws -> UUID {
        struct Uploaded: Decodable { let id: UUID }
        let uploaded: Uploaded = try await send("POST", "/photos", photo)
        return uploaded.id
    }
}
