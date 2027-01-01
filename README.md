# Velocity

Plan rides, ride together and find your riding community.

## Folders

- `android/` – Android app (Kotlin, Jetpack Compose)
- `ios/` – iPhone app (Swift, SwiftUI)
- `backend/` – server and database (Rust, Axum, PostgreSQL with PostGIS)
- `map-style/` – makes the dark and the light map for both apps
- `docs/` – product and technical decisions

## Status

- **Backend:** Google and Apple login, profiles, rides, search, blocking, reporting, the live map, signals, clubs, following, notifications, and finding places and roads work. Sending notifications needs a key from a paid Apple Developer account.
- **iPhone app:** everything the backend can do, plus ride recaps, bike reminders and nearby fuel and repair. Google login works on a real iPhone. The live map, the spoken directions and the walkie-talkie still need testing on a real ride.
- **Android app:** the same pages and features as on the iPhone, with a pretend server in the tests. It hasn't run on a real phone yet. Google login needs its own Android ID in Google Cloud first, and notifications while the app is closed need a Firebase project.

## Run the backend

You need Rust 1.101 or newer and Docker. From the `backend/` folder:

```
docker compose up -d
cargo run
```

On first start the server creates the tables. Then open http://localhost:8080/health, which should say `ok`.

For hosting, build `backend/Dockerfile` and set `DATABASE_URL`, `AUTH_SECRET`, `GOOGLE_CLIENT_ID` and `APPLE_APP_ID`. `docs/api.md` lists the settings for maps and notifications.

The live test server runs on Amazon. `docs/deploy.md` explains it, and `backend/deploy/update.sh` puts a new version online.

Run the tests with `cargo test`. The database must be running. Each test gets its own temporary database, so your data is not touched.

## Build the iPhone app

Pushing a tag such as `iphone-1` builds and tests the app on GitHub, once a batch of features is ready. Open the run under **Actions** and download **screens** to see pictures of the app.

On a Mac with Xcode 26:

```
brew install xcodegen
cd ios
xcodegen
open Velocity.xcodeproj
```

## Build the Android app

Open the `android/` folder in Android Studio, or use Git Bash in that folder. It needs Java 21.

```
./gradlew :app:testDebugUnitTest   # runs the tests and draws the screens into app/build/screens
./gradlew :app:assembleDebug       # makes app/build/outputs/apk/debug/app-debug.apk
```

The folders have the same names as in the iPhone app, so the same feature is easy to find in both. In the emulator the app talks to the server on the PC. On a real phone, hold the "Velocity" title and enter the address from `backend/online-test.sh`.

## Testing on a real iPhone

1. Run `backend/online-test.sh` in Git Bash. It shows a temporary `https://….trycloudflare.com` address. Ctrl+C takes the server offline again.
2. Download `iphone-app` from the newest "iPhone app" run on GitHub Actions, and install `Velocity.ipa` with Sideloadly. With a free Apple ID it works for 7 days.
3. In the app, hold the "Velocity" title for a second and enter the address.
