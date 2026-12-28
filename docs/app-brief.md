# Velocity: app brief

Context for anyone, human or AI, working on this app. Technical details are in `decisions.md` and `api.md`.

## What it is

Velocity is a phone app for motorcycle riders who ride together, on any kind of ride, day or night.

**Promise:** plan rides, ride together and find your riding community.

**Not the focus:** Velocity is not a night-riding app or a safety app. Night rides are one kind of ride, and safety tools are one group of features.

**The problem:** groups plan rides in chat apps, then lose each other on the road. Nobody knows who fell behind or who needs fuel. Riders without a group have no easy way to find one, and the memories and costs of a ride end up scattered across chats.

**First market:** India (assumed). Use km, ₹ and Indian names in examples.

## Who uses it

- **Host:** creates the ride, approves riders, and starts and ends it.
- **Lead:** rides at the front.
- **Sweep:** rides at the back so nobody is left behind.
- **Rider:** joins and follows.

They may be friends riding together, or solo riders looking for a group. Trust matters to anyone joining strangers, especially women riders.

## The main journey

1. Log in with Google. Check the name, then add a bike and emergency contacts. Riders must confirm they are 18 or older.
2. Create a ride, or find one nearby.
3. Join. The host approves everyone, including people who come through an invite link.
4. The host starts the ride. Everyone sees the group on a live map.
5. On the road, riders send one-tap signals and get alerts if someone falls behind.
6. The host ends the ride and location sharing stops.
7. Afterwards: recap, cost splitting and badges.

**Ride states:** scheduled, live, ended, cancelled.
**Member states:** requested, approved, declined, left, removed.

## Features

### Riding together
- **Ride groups:** create a ride and invite friends with a link.
- **Live group map:** see every rider in real time.
- **Separation alerts:** a warning when someone falls behind or stops unexpectedly.
- **Quick signals:** send "fuel", "stop" or "help" in one tap.
- **Group voice:** talk to the group.
- **Ride-only location:** only the group sees you, and only until the ride ends.
- **Crash detection:** spots a likely crash and alerts the group and emergency contact, unless the rider cancels.

### Navigation and trip
- **Shared route:** everyone follows one route with planned fuel and food stops.
- **Regroup pin:** drop a meeting point and everyone gets directions.
- **Offline route:** download it so navigation works without signal.
- **Cost splitting:** divide fuel, food and tolls after the ride.
- **Ride recap:** a shareable summary with route, photos and stats.

### Community
- **Night activities:** nearby night rides, cafes and meetups.
- **Open rides:** public rides that match your pace, bike and experience.
- **Profiles and clubs:** bikes, ride history and club pages.
- **Community:** not defined yet (feed, chat or forum).
- **Verified riders:** ID checks.
- **Women-only rides:** open only to verified women riders.
- **Badges and challenges:** for distance, new places and group rides.

### Bike and services
- **Bike rentals:** browse partner shops and book.
- **Gear rental:** helmets, jackets and luggage.
- **Bike reminders:** service, insurance and document renewals.
- **Roadside help:** nearby mechanics, puncture repair and towing.

## Rules that must not be broken

1. **Never reward or celebrate speed.** No top speed, speed leaderboards or speed badges.
2. **Location is private.** Only the ride's group sees it, and only while the ride is live. Always show when it is being shared.
3. **The exact start point is hidden** until a rider is approved. Others see only the general area, if there is one.
4. **Emergency contacts are private.** The host sees them only when that rider sends "help". Three at most.
5. **Help must work without GPS.**

## What the UI needs to handle

- **On the bike:** gloves, vibration, rain, sunlight, darkness and one-second glances. Use very large buttons, few words and strong contrast on live ride screens.
- **Off the bike:** planning and browsing can show more detail.
- **"Help" must look unlike everything else.** Keep its colour for emergencies only.
- **Light and dark mode** are both required and equally important.
- **Poor signal is normal.** Show old locations as old, and never pretend they are live.
- **Don't rely on colour alone** for warnings.
- **Every screen needs** empty, loading, error and offline states.

## Screens

1. **Start:** Google login, profile setup, permissions
2. **Home:** next ride, or create and join; nearby rides (a suggestion, not decided)
3. **Rides:** search, details, create, join requests
4. **Live ride:** map, signals, alerts, regroup, rider list, crash countdown
5. **After the ride:** recap, cost splitting
6. **Community:** clubs, meetups, rider profiles
7. **Garage:** bikes, reminders, documents, roadside help
8. **Account:** profile, emergency contacts, privacy, blocked riders

**First version:** groups 1 to 4, with only ride groups, the live map, ride-only location and quick signals.

## Technology

- **Android:** Kotlin, Jetpack Compose.
- **iPhone:** Swift, SwiftUI. Each feature is built here first.
- **Backend:** Rust, Axum, PostgreSQL with PostGIS.
- **Live map:** WebSocket.

## Not decided yet

Visual style (six early themes were all rejected), home screen focus, and the maps, push, voice and hosting providers.
