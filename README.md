# Velocity

Find a safe night ride near you, and stay together on the way.

## Folders

- `android/` – Android app (Kotlin, Jetpack Compose)
- `ios/` – iPhone app (Swift, SwiftUI)
- `backend/` – server and database (Kotlin, Ktor, PostgreSQL with PostGIS)
- `docs/` – product and technical decisions

## Status

The database design is done. The backend and apps are not built yet.

## Try the database

You need PostgreSQL 15 or newer with PostGIS.

```
createdb velocity
psql -v ON_ERROR_STOP=1 -d velocity -f backend/src/main/resources/db/migration/V1__init.sql
```
