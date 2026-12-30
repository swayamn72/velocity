import PhotosUI
import SwiftUI

/// Photo, name and username.
struct EditProfileForm: View {
    @Environment(Session.self) private var session
    let profile: Profile

    @State private var name: String
    @State private var username: String
    @State private var item: PhotosPickerItem?
    @State private var newPhoto: JPEG?
    @State private var removesPhoto = false
    @State private var isLoadingPhoto = false
    @State private var error: (any Error)?

    init(profile: Profile) {
        self.profile = profile
        _name = State(initialValue: profile.name ?? "")
        _username = State(initialValue: profile.username ?? "")
    }

    var body: some View {
        FormSheet(title: "Edit profile", canSave: canSave) {
            // First, because the username may be taken.
            try await session.save(
                name: name, username: cleanUsername.isEmpty ? nil : cleanUsername)
            if let newPhoto {
                try await session.setPhoto(try await session.api.upload(newPhoto))
            } else if removesPhoto {
                try await session.setPhoto(nil)
            }
        } fields: {
            VStack(spacing: 14) {
                picture
                if isLoadingPhoto { ProgressView() }
                HStack(spacing: 10) {
                    PhotosPicker(selection: $item, matching: .images) {
                        HStack {
                            Symbol(.photo)
                            Text(hasPhoto ? "Change photo" : "Add a photo")
                        }
                    }
                    .buttonStyle(.chip(isOn: false))
                    if hasPhoto {
                        RoundButton(icon: .trash, name: "Remove photo") {
                            item = nil
                            newPhoto = nil
                            removesPhoto = true
                        }
                    }
                }
            }
            .frame(maxWidth: .infinity)
            TextField("Name", text: $name).textContentType(.name).field().named("Name")
            TextField("Username", text: $username)
                .textContentType(.username)
                .textInputAutocapitalization(.never)
                .autocorrectionDisabled()
                .field()
                .named("Username")
            Text("Friends can find you by your name or username. A username has 3 to 20 "
                + "letters, numbers or _. All riders can see your photo.").note()
        }
        .task(id: item) { await loadPhoto() }
        .errorAlert($error)
    }

    @ViewBuilder
    private var picture: some View {
        if let newPhoto, let image = UIImage(data: newPhoto.data) {
            Image(uiImage: image)
                .resizable()
                .scaledToFill()
                .frame(width: 124, height: 124)
                .clipShape(.circle)
                .accessibilityLabel("Your new photo")
        } else {
            RiderPicture(
                rider: profile.id, photo: removesPhoto ? nil : profile.photoId, size: 124)
        }
    }

    private var hasPhoto: Bool {
        newPhoto != nil || (profile.photoId != nil && !removesPhoto)
    }

    private var cleanUsername: String {
        var text = username.trimmingCharacters(in: .whitespaces).lowercased()
        if text.hasPrefix("@") { text.removeFirst() }
        return text
    }

    private var canSave: Bool {
        // A username can be changed, but not given up.
        let isFine = Self.isUsername(cleanUsername)
            || (cleanUsername.isEmpty && profile.username == nil)
        return !name.isBlank && name.count <= 50 && isFine && !isLoadingPhoto
    }

    static func isUsername(_ text: String) -> Bool {
        text.wholeMatch(of: /[a-z0-9_]{3,20}/) != nil
    }

    private func loadPhoto() async {
        guard let item else { return }
        isLoadingPhoto = true
        defer { isLoadingPhoto = false }
        do {
            // It is only ever shown small.
            guard let photo = try await JPEG.from(item, longestSide: 800) else {
                throw APIError.unexpected
            }
            if !Task.isCancelled { newPhoto = photo }
        } catch {
            if !Task.isCancelled { self.error = error }
        }
    }
}

struct BikeForm: View {
    @Environment(Session.self) private var session
    @State private var make = ""
    @State private var model = ""
    @State private var engine = ""
    @State private var isElectric = false

    var body: some View {
        FormSheet(title: "Add a bike", canSave: canSave) {
            try await session.addBike(
                make: make, model: model, engineCc: isElectric ? nil : Int(engine))
        } fields: {
            TextField("Such as Royal Enfield", text: $make).field().named("Make")
            TextField("Such as Himalayan", text: $model).field().named("Model")
            if !isElectric {
                TextField("Such as 452", text: $engine).keyboardType(.numberPad).field()
                    .named("Engine size in cc")
            }
            Toggle("Electric", isOn: $isElectric).toggleStyle(.velocity).box()
        }
    }

    private var canSave: Bool {
        !make.isBlank && !model.isBlank && (isElectric || (1...10_000).contains(Int(engine) ?? 0))
    }
}

struct ContactForm: View {
    @Environment(Session.self) private var session
    let slot: Int
    @State private var name = ""
    @State private var phone = "+91 "

    var body: some View {
        FormSheet(title: "Emergency contact", canSave: !name.isBlank && phone.count > 8) {
            try await session.setContact(slot: slot, name: name, phone: phone)
        } fields: {
            TextField("Such as Mother", text: $name).field().named("Name")
            TextField("Phone", text: $phone).keyboardType(.phonePad).field()
                .named("Phone with country code")
        }
    }
}
