# API

Every request except login and refresh needs `Authorization: Bearer <access token>`.

## Login

| Request | What it does |
|---|---|
| `POST /auth/google` | Checks a Google login and returns an access token and a refresh token |
| `POST /auth/apple` | The same for an Apple login |
| `POST /auth/refresh` | Swaps a refresh token for two new tokens |
| `POST /auth/logout` | Ends the session on this phone |

| Request | JSON to send | Reply |
|---|---|---|
| `/auth/google` | `{"id_token": "...", "platform": "android"}` (or `"ios"`) | `{"access_token": "...", "refresh_token": "..."}` |
| `/auth/apple` | `{"id_token": "...", "platform": "ios", "nonce": "...", "name": "Asha"}`, `name` is optional | Same as login |
| `/auth/refresh` | `{"refresh_token": "..."}` | Same as login |
| `/auth/logout` | Nothing | 204, empty |

### Google login rules

- The app gets an ID token from Google and sends it to the backend. The backend never sees the Google password.
- The backend checks Google's signature, that the token was made for our app (`GOOGLE_CLIENT_ID`), and that it has not expired.
- An account is found by Google's permanent ID, never by email.
- The first login creates the account with the name and photo from Google. Later logins update only the email.

### Apple login rules

- The same checks as for Google, with the app's bundle ID (`APPLE_APP_ID`).
- For each login the app makes a random `nonce`. It gives Apple the SHA-256 hash, and the backend the nonce itself. The backend refuses a token with another hash.
- Apple tells the app the name only at the very first login, so the app sends it along.
- Logging in with Google and with Apple gives two separate accounts, even with the same email.

### Token rules

- The access token is a signed JWT that lasts 15 minutes. It is not stored on the server.
- The refresh token is a long random string. Only its SHA-256 hash is stored, in `sessions`.
- Each refresh replaces the refresh token and moves the expiry 60 days ahead.
- When the current token is used, it becomes the previous token and a new current token is issued.
- When the previous token is used, the phone missed the last reply. A new current token is issued and the previous token stays the same.
- Any older token for the same session means possible theft, so the session is deleted. The refresh token carries the session ID, so the session can be found.
- After logout, an access token that was already issued still works until its 15 minutes are over.

### Login limits

60 failed logins a minute from one internet address, then `too_many_requests` until the minute is over. Logins that work are not counted, because a mobile network puts many phones behind one address. When the server runs behind a hosting service, set `CLIENT_ADDRESS_HEADER` to the header in which that service passes on the rider's address, often `x-forwarded-for`. Otherwise all riders count as one address.

## Errors

A failed request replies with a short name, such as `{"error": "not_logged_in"}`. The apps choose the message to show.

| Name | Status | Meaning |
|---|---|---|
| `invalid_request` | 400 | The JSON is broken or incomplete |
| `invalid_phone` | 400 | Not a phone number with country code |
| `not_found` | 404 | It doesn't exist, or belongs to someone else |
| `too_many_bikes` | 409 | A rider can have 10 bikes |
| `too_many_rides` | 409 | A host can have 20 rides that are not over yet |
| `too_many_clubs` | 409 | A rider can own 5 clubs |
| `club_full` | 409 | A club can have 500 members |
| `too_many_expenses` | 409 | A ride can have 100 costs |
| `too_many_reports` | 429 | 20 reports a day |
| `too_many_signals` | 429 | 20 signals a minute |
| `too_many_requests` | 429 | 300 requests a minute, or 300 map credits a day. Wait and try again |
| `age_not_confirmed` | 403 | Confirm being 18 or older first |
| `cannot_join` | 403 | The host declined or removed this rider |
| `host_cannot_leave` | 409 | End or cancel the ride instead |
| `join_form_changed` | 409 | The answers don't fit the ride's join form. Load the ride again |
| `too_many_posts` | 429 | More than 30 posts, 60 photos or 300 comments in a day |
| `already_asked` | 409 | This rider is waiting for an answer already, so approve them |
| `too_many_invites` | 429 | More than 100 invitations in a day |
| `invalid_username` | 400 | Not 3 to 20 letters, numbers or `_` |
| `username_taken` | 409 | Another rider has it, or it is reserved |
| `ride_full` | 409 | No places left, or the new limit is below the number of riders |
| `wrong_ride_state` | 409 | Not possible now, such as editing a ride that has started |
| `not_logged_in` | 401 | The token is missing, wrong or expired |
| `suspended` | 403 | A moderator locked this account |
| `invalid_google_token` | 401 | The Google login is not valid for our app. Ask the rider to log in again |
| `google_unavailable` | 503 | The backend could not reach Google. Try again |
| `invalid_apple_token` | 401 | The same for an Apple login |
| `apple_unavailable` | 503 | The backend could not reach Apple. Try again |
| `no_route` | 404 | No road for motorcycles connects these places |
| `maps_unavailable` | 503 | The map service doesn't answer, or today's credits are used |
| `internal` | 500 | Our mistake. Details are in the server log |

## Profile

| Request | What it does |
|---|---|
| `GET`, `PATCH`, `DELETE /me` | View, edit or delete the account |
| `POST /me/bikes`, `DELETE /me/bikes/{id}` | Add or remove a bike |
| `PUT`, `DELETE /me/contacts/{slot}` | Set or remove emergency contact 1, 2 or 3 |
| `PUT /me/push-token` | Save where this phone gets notifications. Send `{"push_token": "..."}`, or `null` to turn them off |

| Request | JSON to send | Reply |
|---|---|---|
| `GET /me` | Nothing | The profile, with `bikes` and `emergency_contacts` |
| `PATCH /me` | `{"name": "Asha", "username": "asharides", "age_confirmed": true}`, all optional | The profile |
| `DELETE /me` | Nothing | 204, empty |
| `POST /me/bikes` | `{"make": "Royal Enfield", "model": "Himalayan", "engine_cc": 452}` | 201 and the bike with its `id` |
| `PUT /me/contacts/{slot}` | `{"name": "Mother", "phone": "+919876543210"}` | The contact |

### Profile rules

- Names, makes and models have 1 to 50 characters.
- A username has 3 to 20 small letters, numbers or `_`. Capital letters are made small. It can be changed, but not removed.
- `engine_cc` is left out for electric bikes.
- `age_confirmed` can only be set to `true`. Its first time is kept.
- Deleting an account wipes personal details, bikes, contacts and sessions at once. The empty row stays, because past rides and reports point to it.

## Rides

| Request | What it does |
|---|---|
| `POST /rides` | Create a ride |
| `GET`, `PATCH /rides/{id}` | View a ride, or edit it before it starts (host) |
| `GET /me/rides` | Rides I'm in or asked to join, latest first, 100 at most |
| `GET /me/invites` | Rides the host invited me to, soonest first |
| `DELETE /me/invites/{rideId}` | Say no to an invitation |
| `GET /me/totals` | My finished rides: `{"rides", "hosted", "distance_m", "longest_m"}` |
| `GET /invites/{code}` | See the ride behind an invite link |
| `POST /invites/{code}/join` | Ask to join through an invite link |
| `POST /rides/{id}/join` | Ask to join a public ride, or say yes to an invitation |
| `GET`, `POST /rides/{id}/invites` | Host sees who is invited, or invites someone with `{"user_id": "..."}` |
| `DELETE /rides/{id}/invites/{userId}` | Host takes an invitation back |
| `GET /rides/{id}/requests` | Host sees who is waiting, first 100, longest wait first |
| `PATCH /rides/{id}/members/{userId}` | Host approves, declines or removes someone, sets a role, or sends `{"closed_channel": true}` for the walkie-talkie |
| `POST /rides/search` | Find upcoming public rides near a point. The location is in the body, not the URL |
| `POST /rides/{id}/leave` | Leave the ride, or take back a request |
| `POST /rides/{id}/start`, `/end`, `/cancel` | Host controls the ride |
| `POST`, `GET /rides/{id}/signals` | Send fuel, stop or help, or see the last 100, newest first |
| `DELETE /rides/{id}/signals/{signalId}` | Take back my own signal, such as "I'm OK now" after help |
| `GET /rides/{id}/members/{userId}/contacts` | Host sees the emergency contacts of a rider who sent help |
| `GET /rides/{id}/route` | The road through all places, for approved riders. See Maps |
| `PUT`, `DELETE /rides/{id}/regroup` | Host or lead sets where the group meets, or clears it |
| `PUT /rides/{id}/my-distance` | Save how far this rider rode. Send `{"distance_m": 84200}` |

To create a ride, send:

```json
{
  "title": "Coffee run",
  "start": { "lat": 19.0596, "lng": 72.8295, "name": "12 Hill Road", "area": "Bandra" },
  "end": { "lat": 18.7546, "lng": 73.4062, "name": "Tiger Point Cafe", "area": "Lonavala" },
  "stops": [{ "lat": 18.7866, "lng": 73.3458, "name": "Fuel station" }],
  "starts_at": "2027-01-10T01:00:00Z",
  "max_riders": 8,
  "visibility": "invite_only",
  "bike_id": null
}
```

`visibility` is `public`, `followers` (riders who follow the host) or `invite_only`. `area`, `stops` and `bike_id` are optional. A ride can have 10 stops, in order. Sending `stops` in an edit replaces all of them. To edit, send only what changes. To ask to join, send `{"bike_id": null}` or the ID of one of your bikes.

So that riders find a ride that suits them, a ride can also have `pace` (`relaxed` or `steady`, which is about breaks and never speed), `experience` (`anyone`, `some` or `experienced`) and `min_engine_cc` (0 means any bike). It is only advice, and the host still decides. A search can send `pace`, the rider's own `experience` and the `engine_cc` of their bike, all optional. Rides that ask for more are left out.

To decide about someone, the host sends one of:

- `{"status": "approved"}`, `"declined"` or `"removed"`
- `{"role": "lead"}`, `"sweep"` or `"rider"`

### Join form

The host can ask riders something first. `join_form` is part of a new ride, of an edit and of every ride people may see:

```json
{ "phone": true, "licence": true, "questions": ["Where will you meet us?"] }
```

- There are 3 questions at most, of 1 to 120 characters. An edit replaces the whole form, and `{}` turns it off.
- To join such a ride, also send `"answers": {"phone": "+919876543210", "has_licence": true, "questions": [{"question": "Where will you meet us?", "answer": "Panvel"}]}`, with the same questions in the same order.
- `has_licence` is only a yes. Velocity never asks for the licence number.
- Only the host gets `answers`, in the requests and in `members`.
- They are deleted when the rider leaves, is declined, removed or blocked, or deletes their account, and 30 days after the ride.

### Search

Send `{"lat": 19.06, "lng": 72.83, "radius_km": 50}`. The radius is 1 to 200. Optional:

- `from` and `to`: only rides that start in this period
- `after`: for the next page, send back `next` from the last reply

The reply is `{"rides": [...], "next": ...}` with 20 rides a page, soonest first. `next` is `null` on the last page. Each ride also has `distance_km`, which can be off by a kilometre or two on purpose, to keep the exact start private, and `end_lat` and `end_lng` for the map, which can be off by a few kilometres.

Every ride people may see has `road_km`, the length of the road. It is `null` until someone in the ride has opened the route.

### Who sees what

- Everyone who may see a ride gets the title, times, general areas, host and number of riders.
- Only the host and approved riders also get `details`: exact places, stops and the list of riders. For everyone else `details` is `null`.
- Only the host gets `invite_code` and `request_count`, the number of people waiting.
- An invite-only ride is `not_found` for people who are not in it, unless they have the link.

### Ride rules

- Creating or joining a ride needs `age_confirmed`.
- A ride goes from `scheduled` to `live` to `ended`. Only a scheduled ride can be cancelled.
- The host approves everyone, including people with an invite link. A link only lets them see a private ride and ask to join.
- Asking twice to start, end, cancel or join is safe. The second time changes nothing.
- People can still ask to join while the ride is live.
- Someone the host declined or removed can't ask again, but the host can still approve them.
- Someone who left can ask again.
- A ride has one lead and one sweep. Choosing a new one replaces the old one.
- A host can have 20 rides that are not over yet.
- The host can't leave. They end or cancel the ride instead.
- A live ride ends by itself after 12 hours. A ride that never started is cancelled 12 hours after its planned start.
- The regroup point is `{"lat", "lng", "name"}`. It can be set only while the ride is live, and disappears from `details` when it ends.
- The phone measures the distance itself, because the backend keeps no locations. It can be sent while the ride is live and for 7 days after, and sending it again replaces it. Riders in the ride see each other's distance in `members`.
- Deleting an account cancels or ends the rides it hosts and leaves the others.

## Maps

The backend asks Geoapify, so that the key stays secret. Set `GEOAPIFY_KEY`, and `GEOAPIFY_CREDITS_PER_DAY` if the plan has more than 3,000 credits. Without a key these requests reply `maps_unavailable`. The apps must show "Powered by Geoapify" and "© OpenStreetMap contributors".

| Request | JSON to send | Reply |
|---|---|---|
| `POST /maps/search` | `{"text": "tiger", "near": {"lat": 19.06, "lng": 72.83}}`, `near` is optional | Up to 8 places: `[{"lat", "lng", "name", "address", "area"}]` |
| `POST /maps/name` | `{"lat": 19.06, "lng": 72.83}` | `{"name", "address", "area"}` for a pin on the map, or `null` |
| `POST /maps/nearby` | `{"kind": "fuel", "lat": 19.06, "lng": 72.83}`, or `food`, `repair`, `hospital` | Up to 20 places within about 30 km, closest first, also with `phone`, `opening_hours` and `distance_m` |
| `POST /maps/route` | `{"places": [{"lat": 19.06, "lng": 72.83}, ...]}`, 2 to 12 places | A route |
| `GET /rides/{id}/route` | Nothing | The saved route of the ride |

```json
{
  "meters": 83200, "seconds": 7380,
  "line": "_p~iF~ps|U_ulLnnqC",
  "legs": [{ "meters": 83200, "seconds": 7380, "ends_at": 2140 }],
  "turns": [{
    "at": 412, "kind": "left", "text": "Turn left onto Khopoli Road.",
    "road": "Khopoli Road", "exit": null, "meters": 9100, "seconds": 610
  }]
}
```

- `line` is Google's "encoded polyline" format with 5 decimals. `at` and `ends_at` count its points from 0.
- `legs` go from each place to the next.
- `kind` is `start`, `straight`, `slight_left`, `left`, `sharp_left`, the same for `right`, `turn_around`, `keep_left`, `keep_right`, `exit_left`, `exit_right`, `merge`, `roundabout` (`exit` says which one), `ferry` or `arrive`.
- `seconds` is for a normal day, without breaks. It doesn't know the traffic of the moment.
- Routes stay off ferries, and off roads where motorcycles are not allowed.
- The route of a ride is made when someone first asks for it, and again after the host changes a place.
- Answers are remembered for a day. A search waits until the rider stops typing for a moment, because each new one costs 1 or 2 credits.
- After a wrong turn, the app asks `/maps/route` for a way from the rider to the places that are left.

## After the ride

| Request | What it does |
|---|---|
| `GET /rides/{id}/expenses` | Costs of the ride, the total, and who should pay whom to get even |
| `POST /rides/{id}/expenses` | Add something I paid: `{"title": "Fuel", "amount": 120000, "split_between": ["..."]}`. Everyone shares it if `split_between` is left out. 201 |
| `DELETE /rides/{id}/expenses/{expenseId}` | Remove a cost. Only the rider who paid it, or the host |
| `GET /me/level` | My `level` and `xp`, where this level started (`from_xp`), where the next one starts (`next_xp`), and what the last ride gave |
| `GET /me/badges` | Every badge with its `goal` and my `progress` |

- Amounts are whole **paise**, so ₹1,200 is `120000`. No money moves through Velocity.
- Only approved riders of the ride can see or add costs. All three cost requests reply with the full, new list.
- Badges are counted from finished rides: distance, rides, hosted rides and different destinations. **Never speed.**
- XP comes from finished rides of at least 5 km: 1 for each kilometre up to 300 a ride, 40 for hosting someone else, and 25 for a new destination. Each level takes 100 XP more than the one before.

## Bike reminders

| Request | What it does |
|---|---|
| `GET /me/reminders` | Due dates of all my bikes |
| `PUT`, `DELETE /me/bikes/{id}/reminders/{kind}` | Set with `{"due_on": "2027-03-01"}`, or remove. `kind` is `service`, `insurance`, `pollution` or `registration` |

The phone shows the reminders itself, a week before and on the day.

## Posts and photos

| Request | What it does |
|---|---|
| `POST /photos` | Upload a JPEG. The body is the photo itself, 1.5 MB at most. 201 and its `id` |
| `GET /photos/{id}` | The JPEG. Needs a login like everything else |
| `PUT`, `DELETE /me/photo` | Set my profile photo with `{"photo_id": "..."}`, or go back to the helmet |
| `POST /posts` | `{"text": "...", "photo_id": "...", "ride_id": "..."}`. It needs a text or a photo. 201 and the post |
| `GET /posts` | Newest first, 20 at a time. Optional: `following=true`, `author={userId}` and `before={id of the last post}` for the next page |
| `GET`, `DELETE /posts/{id}` | See a post, or delete my own |
| `PUT`, `DELETE /posts/{id}/like` | Like it, or take that back |
| `GET`, `POST /posts/{id}/comments` | The latest 200, oldest first, or add one with `{"text": "..."}` |
| `DELETE /comments/{id}` | The writer, or the author of the post |

- Every logged-in rider can see posts, except between two riders of whom one blocked the other. Posts of suspended riders are hidden.
- `ride_id` must be a finished ride the author was in. The post shows its title and how far the author rode, and never the places.
- The server removes hidden details from photos, such as where they were taken.
- A photo is for one post. Photos that nothing uses are deleted after a day.
- To report a post, add `post_id` to `POST /reports`. A moderator can close that report with `{"suspend": false, "delete_post": true}`.

## Moderation

Only for accounts with `is_moderator` in the database. Everyone else gets `not_found`. To make someone a moderator, run this in the database: `UPDATE users SET is_moderator = true WHERE email = '...';`

| Request | What it does |
|---|---|
| `GET /moderation/reports` | The oldest 100 open reports |
| `POST /moderation/reports/{id}/close` | `{"suspend": true}` also locks the reported rider out |
| `GET /moderation/suspensions` | Suspended riders |
| `DELETE /moderation/suspensions/{userId}` | Let a rider back in |

A suspended rider is logged out everywhere and their coming rides are cancelled. An access token they already have runs out within 15 minutes.

## Notifications

Only iPhones get them for now. They contain `ride_id`, `post_id` or `rider_id`, so the app can open the right screen.

| When | Who | Can be turned off with |
|---|---|---|
| Someone sends help | Everyone else in the ride | Never |
| The ride starts or is cancelled | Everyone else in the ride | Never |
| Someone sends fuel or stop | Everyone else in the ride | `signals` |
| Someone asks to join, or says yes to an invitation | Host | `requests` |
| The host approves or invites someone | That rider | `requests` |
| Someone follows me | That rider | `followers` |
| Someone likes or comments on my post | Author | `posts`, off at first |

`GET /me/notifications` shows the choices, and `PUT` saves all of them: `{"signals": true, "requests": true, "followers": true, "posts": false}`. The same follower, and likes on the same post, are told at most once an hour.

The server needs these settings to send them. Without `APNS_KEY` it sends nothing.

| Setting | Value |
|---|---|
| `APNS_KEY` | The text of the key file from Apple. **Secret** |
| `APNS_KEY_ID`, `APNS_TEAM_ID` | From the Apple Developer account |
| `APNS_SANDBOX` | `true` for apps installed from Xcode |

## Community

| Request | What it does |
|---|---|
| `GET /riders/{id}` | Another rider's name, photo, bikes, number of rides and followers |
| `POST /riders/search` | Find riders by a part of their name or username. Send `{"text": "..."}`, at least 2 letters. 30 at most |
| `PUT`, `DELETE /riders/{id}/follow` | Follow or unfollow a rider |
| `GET /me/following`, `/me/followers` | Riders I follow, or who follow me, latest first |
| `GET /me/following/rides` | Upcoming rides of riders I follow, public or for followers |
| `POST /clubs` | Create a club. Send `{"name", "about", "area"}`; the last two are optional |
| `GET`, `PUT`, `DELETE /clubs/{id}` | View a club, or edit or delete it (owner) |
| `GET /me/clubs` | Clubs I'm in or asked to join |
| `POST /clubs/search` | Find clubs by a part of the name. Send `{"name": "..."}` |
| `POST /clubs/{id}/join`, `/leave` | Ask to join, leave, or take back a request |
| `GET /clubs/{id}/members` | Members. The owner also sees who is waiting |
| `PATCH /clubs/{id}/members/{userId}` | Owner sends `{"status": "approved"}` or `"removed"` |
| `GET /clubs/{id}/rides` | Rides of the club that aren't over |

- Anyone can find a club, but only members see its members and rides.
- The owner approves everyone. Someone the owner removed or declined can't ask again.
- To make a club ride, send `club_id` with `POST /rides`. Members of the club can then see it and ask to join, even if it is invite-only. The host still approves everyone.
- A rider can own 5 clubs, and a club can have 500 members.
- If the owner deletes their account, the longest member becomes the owner. A club with nobody else in it is deleted.
- Blocking ends following in both directions, and takes the two riders out of each other's clubs.

## Safety

| Request | What it does |
|---|---|
| `GET /blocks` | Riders I blocked |
| `POST /blocks` | Block a rider. Send `{"user_id": "..."}` |
| `DELETE /blocks/{userId}` | Unblock a rider |
| `POST /reports` | Report a rider. Send `{"user_id": "...", "ride_id": null, "reason": "..."}` |

- Two riders can't find, see or join each other's rides if either blocked the other. If one is in a ride the other hosts that isn't over, they are taken out of it.
- They can still end up in the same ride hosted by someone else.
- A rider can send 20 reports a day. Moderators review them, see Moderation below.

## Live map

`GET /rides/{id}/live` opens a WebSocket. It needs the same `Authorization` header as other requests, which is checked when it connects. Only approved riders can connect, and only while the ride is live.

### The app sends

```json
{ "type": "location", "lat": 19.05, "lng": 72.82, "heading": 90 }
```

- Every 3 seconds when moving and every 30 seconds when stopped. Locations less than half a second apart are ignored.
- `heading` is the direction in degrees, 0 to 359. It is optional. Speed is never sent.
- After losing signal, send only the current location, not the missed ones.

### The backend sends

| `type` | Meaning |
|---|---|
| `snapshot` | All known `locations`. Comes first, and again if the phone fell behind. Replace the whole map |
| `locations` | The `locations` that changed, at most once a second. This includes the rider's own |
| `signal` | Someone sent the `signal` |
| `signal_over` | The rider took back the signal with this `id`. Take it off the map |
| `members_changed` | The riders, their roles or the regroup point changed. Load the ride again, and take riders who are gone off the map |
| `ride_ended` | The ride is over. The connection closes |
| `removed` | This rider is no longer in the ride. The connection closes |
| `replaced` | This phone connected again. The older connection closes |

- A location is `{"user_id", "lat", "lng", "heading", "received_at"}`. Use `received_at` to show how old it is. A rider who loses signal keeps their last location.
- Ignore types you don't know, so the backend can add new ones.
- After `ride_ended`, `removed` or `replaced`, don't reconnect. After any other disconnect, wait a moment and connect again, then load the signals and the ride.

### Signals

Send `{"id": "...", "type": "help", "lat": 19.05, "lng": 72.82}`. The type is `fuel`, `stop` or `help`.

- The app makes a new UUID for `id`. If no reply comes, send the same signal with the same `id` until one does. The group is told only once.
- The location is saved only for help, and it is optional. It is hidden once the ride is over.
- The host can see the emergency contacts of a rider who sent help, during the ride and for 24 hours after it.
- A rider can take their own signal back. After help the group is told that they are OK now, and the host can no longer see the contacts.
- Everyone else in the ride also gets a notification, so it reaches phones without the live map open.

### Limits

- Locations are kept only in memory, so they are gone when the ride ends or the server restarts. Phones send them again after reconnecting.
- All phones must be connected to the same server. Using several servers needs a way to pass messages between them.

## Walkie-talkie

It uses the live map's WebSocket. Voice is passed on and never stored. The phone sends:

| Message | Meaning |
|---|---|
| `{"type": "listen", "on": true}` | Turns it on. Until then this phone gets no voice |
| `{"type": "talk", "channel": "group"}` | Asks for a turn, in `group` or `closed` |
| a binary message, at most 800 bytes | Sound. It counts only during this phone's turn |
| `{"type": "talk_end"}` | Ends the turn |

The backend sends:

| Message | Meaning |
|---|---|
| `talk_allowed` with `channel` | This phone may talk |
| `talk_refused` with `channel` and `by` | `by` is talking now. If it is empty, this rider isn't in the channel |
| `talk_over` | This phone's turn ended, such as after a minute |
| `talking` and `talk_ended` with `channel` and `user_id` | Someone else starts or stops |
| a binary message | 1 byte for the channel (0 group, 1 closed), 16 bytes for the rider's ID, then the sound |

- A turn also ends when the connection is lost, or for whoever asks next after 3 seconds without sound.
- Sound is about 10 messages a second. Each has five frames of 20 ms (Opus, 16 kHz, mono), with one byte for the length before every frame. The backend doesn't look inside.
- The host is always in the closed channel. `in_closed_channel` of each member is empty for riders who aren't in it.
- Leaving or being removed also ends being in the closed channel.
