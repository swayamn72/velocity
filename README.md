# Velocity

Plan rides, ride together and find your riding community.

## Folders

- `android/` – Android app (Kotlin, Jetpack Compose)
- `ios/` – iPhone app (Swift, SwiftUI)
- `backend/` – server and database (Rust, Axum, PostgreSQL with PostGIS)
- `docs/` – product and technical decisions

## Status

The database design is done and Google login, profiles and invite-only rides work. Finding public rides and the live map are next. The apps are not built yet.

## Run the backend

You need Rust 1.101 or newer and Docker. From the `backend/` folder:

```
docker compose up -d
cargo run
```

On first start the server creates the tables. Then open http://localhost:8080/health, which should say `ok`.

Run the tests with `cargo test`. The database must be running. Each test gets its own temporary database, so your data is not touched.
