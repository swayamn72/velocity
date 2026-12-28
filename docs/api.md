# API

Every request except login, refresh and OTP needs `Authorization: Bearer <access token>`.

## Login

| Request | What it does |
|---|---|
| `POST /auth/otp/request` | Sends an OTP to the phone |
| `POST /auth/otp/verify` | Checks the OTP and returns an access token and a refresh token |
| `POST /auth/refresh` | Swaps a refresh token for two new tokens |
| `POST /auth/logout` | Ends the session on this phone |

### Token rules

- The access token is a signed JWT that lasts 15 minutes. It is not stored on the server.
- The refresh token is a long random string. Only its SHA-256 hash is stored, in `sessions`.
- Each refresh replaces the refresh token and moves the expiry 60 days ahead.
- When the current token is used, it becomes the previous token and a new current token is issued.
- When the previous token is used, the phone missed the last reply. A new current token is issued and the previous token stays the same.
- Any older token for the same session means possible theft, so the session is deleted. The refresh token carries the session ID, so the session can be found.

## Profile

| Request | What it does |
|---|---|
| `GET`, `PATCH`, `DELETE /me` | View, edit or delete the account |
| `POST /me/bikes`, `DELETE /me/bikes/{id}` | Add or remove a bike |
| `PUT`, `DELETE /me/contacts/{slot}` | Set or remove emergency contact 1, 2 or 3 |
| `PUT /me/push-token` | Update the notification address of this phone |
| `GET /me/rides` | Past and upcoming rides |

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
