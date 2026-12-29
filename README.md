# Velocity

Plan rides, ride together and find your riding community.

## Folders

- `android/` – Android app (Kotlin, Jetpack Compose)
- `ios/` – iPhone app (Swift, SwiftUI)
- `backend/` – server and database (Rust, Axum, PostgreSQL with PostGIS)
- `docs/` – product and technical decisions

## Status

- **Backend:** Google and Apple login, profiles, rides, search, blocking, reporting, the live map, signals, clubs, following and notifications work. Sending notifications needs a key from a paid Apple Developer account.
- **iPhone app:** everything the backend can do, plus ride recaps, bike reminders and nearby fuel and repair. It has only run with made-up data in a simulator. Google login is set up but nobody has logged in for real yet, and the live map needs testing on a real iPhone.
- **Android app:** not started.

## Run the backend

You need Rust 1.101 or newer and Docker. From the `backend/` folder:

```
docker compose up -d
cargo run
```

On first start the server creates the tables. Then open http://localhost:8080/health, which should say `ok`.

For hosting, build `backend/Dockerfile` and set `DATABASE_URL`, `AUTH_SECRET`, `GOOGLE_CLIENT_ID` and `APPLE_APP_ID`. `docs/api.md` lists the settings for notifications.

Run the tests with `cargo test`. The database must be running. Each test gets its own temporary database, so your data is not touched.

## Build the iPhone app

Every push that changes `ios/` builds and tests the app on GitHub. Open the run under **Actions** and download **screens** to see pictures of the app.

On a Mac with Xcode 26:

```
brew install xcodegen
cd ios
xcodegen
open Velocity.xcodeproj
```
