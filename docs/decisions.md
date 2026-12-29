# Decisions

1. **Native apps.** Kotlin on Android and Swift on iPhone. Each feature is built on iPhone first, then on Android.
2. **Rust backend.** Fast, light on memory and strict about mistakes. We accept slower feature work and a third language.
3. **Live locations are not saved.** The backend keeps only the latest position in memory and deletes it when the ride ends. A help signal does save its location.
4. **The host approves everyone,** on public and private rides. An invite link only lets someone see a private ride and ask to join.
5. **Exact start point is hidden** until a rider is approved. Others see only the general area, if there is one.
6. **Emergency contacts are private.** The host sees them only when that rider sends "help". Three contacts at most.
7. **Rides are found by distance** from the start point, not by city. The search uses a rough start point, moved to a grid of about 2 km, so nobody can work out the exact one.
8. **Google login, plus Apple login on iPhone.** There are no phone numbers or SMS codes. Apple usually requires its own login next to Google's. It stays off until there is a paid Apple Developer account.
9. **The iPhone app is built on GitHub's Macs,** because we have no Mac. Every push builds it, runs the tests and takes pictures of the screens. The repository is public, so this is free.
10. **Apple Maps on iPhone.** It is built in and free, and needs no account.
11. **Invites are codes, not links,** for now. Links that open the app need a website and a paid Apple Developer account.
12. **Locations are sent every 3 seconds when moving and every 30 when stopped.** It saves battery and data. Speed is never sent.
13. **Crash detection is off by default** until it is tested on real roads. It asks the group for help, never emergency services.
14. **The owner approves everyone in a club,** like the host of a ride. Club rides are visible to all members.
15. **The look is "glass":** soft glows, see-through cards, one bright gradient for the most important thing, and helmets for riders. The colours are in `ios/Velocity/Design/Theme.swift` and `AccentColor`. Red is only for asking for help. Lists and forms stay Apple's own underneath, so that VoiceOver, large text and swipes keep working. The pictures were made with Codex.
16. **No maximum speed,** not even in private. XP, if it is built, is for finished rides, distance, hosting and new places.
17. **Join forms may ask for a blood group, but not a licence number.** The blood group is health data: always optional, encrypted, asked with clear consent, seen only by the host, and deleted from the ride after it ends. A licence number can't be checked by us and would do harm if it leaked, so riders only confirm that they have a valid licence.
