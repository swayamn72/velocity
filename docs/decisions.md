# Decisions

1. **Native apps.** Kotlin on Android and Swift on iPhone. Each feature is built on iPhone first, then on Android.
2. **Rust backend.** Fast, light on memory and strict about mistakes. We accept slower feature work and a third language.
3. **Live locations are not saved.** The backend keeps only the latest position in memory and deletes it when the ride ends. A help signal does save its location.
4. **The host approves everyone,** on public and private rides. An invite link only lets someone see a private ride and ask to join.
5. **Exact start point is hidden** until a rider is approved. Others see only the general area, if there is one.
6. **Emergency contacts are private.** The host sees them only when that rider sends "help". Three contacts at most.
7. **Rides are found by distance** from the start point, not by city. The search uses a rough start point, moved to a grid of about 2 km, so nobody can work out the exact one.
8. **Google login, plus Apple login on iPhone.** There are no phone numbers or SMS codes. Apple usually requires its own login next to Google's. It stays off until there is a paid Apple Developer account.
9. **The iPhone app is built on GitHub's Macs,** because we have no Mac. A build starts only when we push a tag such as `iphone-1`, after a batch of features. It runs the tests and takes pictures of the screens. The repository is public, so this is free.
10. **One map for both phones.** MapLibre draws the map of OpenFreeMap in our own colours. The backend asks Geoapify for places and roads, so the key stays secret and we can switch companies without a new app. Apple allows its search and routes only on Apple's own map and not in our database, and it has no map for Android. Apple has no directions for motorcycles, and those for cars would send riders onto the Mumbai–Pune Expressway, where motorcycles are not allowed.
11. **Invites are codes and QR codes, not web links,** for now. Links that open the app need a website and a paid Apple Developer account.
12. **Locations are sent every 3 seconds when moving and every 30 when stopped.** It saves battery and data. Speed is never sent.
13. **Crash detection is off by default** until it is tested on real roads. It asks the group for help, never emergency services.
14. **The owner approves everyone in a club,** like the host of a ride. Club rides are visible to all members.
15. **The look is "black and white":** large photos, round shapes, and only black, white and grey, so that the photos give the colour. The one thing on a page that matters most is on a dark card, and the main button is black, or white in dark mode. Riders without a photo are helmets. It must not look like an app by Apple, so the pages, buttons, icons and lists are our own. They have the same names on both phones, in `ios/Velocity/Design/` and in `design/` of the Android app. Every button has a name for VoiceOver, and text grows with the phone's text size. Red is only for asking for help. The font is Hanken Grotesk, the icons are Lucide, and the pictures were made with Codex.
16. **No maximum speed,** not even in private. XP, if it is built, is for finished rides, distance, hosting and new places.
17. **No sensitive details.** Velocity does not ask for a blood group or a licence number, in join forms or in profiles.
18. **QR codes contain `velocity://join/CODE`.** The iPhone's camera opens Velocity with it, without a website or a paid account. It only lets someone ask to join, so the host still decides.
19. **Ride reminders are made by the phone,** a day and an hour before. They work without the paid Apple account and without signal. If a host changes the time, a rider's phone knows it after they open Velocity.
20. **Each phone works out distances and arrival times itself,** from the planned route and the locations it already gets. The backend does nothing extra.
21. **The walkie-talkie uses the live map's connection.** It needs no other company or server, and works wherever the live map works. One rider talks at a time in a channel, for at most a minute. Voice is passed on and never stored. It uses about 2.5 kB a second. When the signal is bad, voice comes late rather than broken.
22. **The host chooses who is in the closed channel,** and is always in it. Only riders in it can see who else is.
23. **Payments and weather come later.** Weather waits for the paid Apple account.
24. **Join forms are small and private.** A host can ask for a phone number, a yes to "I have a valid licence" and three questions of their own. Only the host sees the answers, and they are deleted 30 days after the ride.
25. **Everyone earns XP equally fast.** Paying never makes it faster. A ride gives at most 300 XP for distance, so that nobody rides on when they are tired.
26. **Photos are kept in the database** for now. It costs nothing extra and one backup has everything. The phone makes them small first. If they fill the server, only `backend/src/community/photos.rs` has to change.
27. **All riders can see posts,** like public rides. A post never shows places, and hidden details in photos are removed on the phone and again on the server.
28. **A rider the host invites personally is in as soon as they say yes,** because the host already chose them. Codes, links and public rides still need the host's approval.
29. **Riders are found by name or username,** never by email or phone number. Blocked riders can't find each other.
30. **Help always makes a sound,** and so does a ride that starts or is cancelled. Riders choose the rest. Likes and comments are off at first.
31. **The planned road is saved once per ride,** so that everyone follows the same one and a big group costs no more than one rider. Only a wrong turn needs a new route.
32. **The map company never learns who asks.** For searches it gets a position rounded to about 10 km, and for nearby places about 1 km. A route needs the exact places.
33. **The directions on the ride are our own.** The app knows the planned road and its turns, and says each turn twice with the phone's own voice. It uses MapLibre itself and no navigation library, because those bring a whole screen of their own. It knows nothing about traffic, so a button opens the same way in Google Maps.
34. **Both map styles are made by `map-style/make.mjs`.** Run `node make.mjs` there after changing a colour. Both apps get the same files.
