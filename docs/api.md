# API

Every request except login and refresh needs `Authorization: Bearer <access token>`.

## Login

| Request | What it does |
|---|---|
| `POST /auth/google` | Checks a Google login and returns an access token and a refresh token |
| `POST /auth/refresh` | Swaps a refresh token for two new tokens |
| `POST /auth/logout` | Ends the session on this phone |

| Request | JSON to send | Reply |
|---|---|---|
| `/auth/google` | `{"id_token": "...", "platform": "android"}` (or `"ios"`) | `{"access_token": "...", "refresh_token": "..."}` |
| `/auth/refresh` | `{"refresh_token": "..."}` | Same as login |
| `/auth/logout` | Nothing | 204, empty |

### Google login rules

- The app gets an ID token from Google and sends it to the backend. The backend never sees the Google password.
- The backend checks Google's signature, that the token was made for our app (`GOOGLE_CLIENT_ID`), and that it has not expired.
- An account is found by Google's permanent ID, never by email.
- The first login creates the account with the name and photo from Google. Later logins update only the email.

### Token rules

- The access token is a signed JWT that lasts 15 minutes. It is not stored on the server.
- The refresh token is a long random string. Only its SHA-256 hash is stored, in `sessions`.
- Each refresh replaces the refresh token and moves the expiry 60 days ahead.
- When the current token is used, it becomes the previous token and a new current token is issued.
- When the previous token is used, the phone missed the last reply. A new current token is issued and the previous token stays the same.
- Any older token for the same session means possible theft, so the session is deleted. The refresh token carries the session ID, so the session can be found.
- After logout, an access token that was already issued still works until its 15 minutes are over.

## Errors

A failed request replies with a short name, such as `{"error": "not_logged_in"}`. The apps choose the message to show.

| Name | Status | Meaning |
|---|---|---|
| `invalid_request` | 400 | The JSON is broken or incomplete |
| `invalid_phone` | 400 | Not a phone number with country code |
| `not_found` | 404 | It doesn't exist, or belongs to someone else |
| `too_many_bikes` | 409 | A rider can have 10 bikes |
| `not_logged_in` | 401 | The token is missing, wrong or expired |
| `invalid_google_token` | 401 | The Google login is not valid for our app. Ask the rider to log in again |
| `google_unavailable` | 503 | The backend could not reach Google. Try again |
| `internal` | 500 | Our mistake. Details are in the server log |

## Profile

| Request | What it does |
|---|---|
| `GET`, `PATCH`, `DELETE /me` | View, edit or delete the account |
| `POST /me/bikes`, `DELETE /me/bikes/{id}` | Add or remove a bike |
| `PUT`, `DELETE /me/contacts/{slot}` | Set or remove emergency contact 1, 2 or 3 |
| `PUT /me/push-token` | Not built yet. Update the notification address of this phone |
| `GET /me/rides` | Not built yet. Past and upcoming rides |

| Request | JSON to send | Reply |
|---|---|---|
| `GET /me` | Nothing | The profile, with `bikes` and `emergency_contacts` |
| `PATCH /me` | `{"name": "Asha", "age_confirmed": true}`, both optional | The profile |
| `DELETE /me` | Nothing | 204, empty |
| `POST /me/bikes` | `{"make": "Royal Enfield", "model": "Himalayan", "engine_cc": 452}` | 201 and the bike with its `id` |
| `PUT /me/contacts/{slot}` | `{"name": "Mother", "phone": "+919876543210"}` | The contact |

### Profile rules

- Names, makes and models have 1 to 50 characters.
- `engine_cc` is left out for electric bikes.
- `age_confirmed` can only be set to `true`. Its first time is kept.
- Deleting an account wipes personal details, bikes, contacts and sessions at once. The empty row stays, because past rides and reports point to it.
- **When rides are built:** deleting an account must also cancel the rides this rider hosts, take them out of upcoming rides, and remove the locations of their help signals.

## Rides

| Request | What it does |
|---|---|
| `POST /rides/search` | Find rides near a point. The location is in the body, not the URL |
| `POST /rides` | Create a ride |
| `GET`, `PATCH /rides/{id}` | View or edit a ride |
| `POST /rides/{id}/join` | Ask to join |
| `POST /invites/{code}/join` | Join through an invite link |
| `PATCH /rides/{id}/members/{userId}` | Host approves, declines, removes or sets a role |
| `POST /rides/{id}/leave` | Leave the ride |
| `POST /rides/{id}/start`, `/end`, `/cancel` | Host controls the ride |
| `POST /rides/{id}/signals` | Send fuel, stop or help |
| `PUT /rides/{id}/my-distance` | Save the rider's distance for the summary |

A ride ends by itself after 12 hours.

## Safety

| Request | What it does |
|---|---|
| `POST /blocks`, `DELETE /blocks/{userId}` | Block or unblock a rider |
| `POST /reports` | Report a rider |

## Live map

`/rides/{id}/live` is a WebSocket. The token is checked when it connects.

- The app sends its location every 3 seconds when moving and every 30 seconds when stopped.
- The backend sends group locations, signals and "ride ended".
- After reconnecting, the app fetches any signals it missed.
