# Decisions

1. **Native apps.** Kotlin on Android and Swift on iPhone. Each feature is finished on Android first, then built on iPhone.
2. **Kotlin backend.** It shares a language with the Android app.
3. **Live locations are not saved.** The backend keeps only the latest position in memory and deletes it when the ride ends. A help signal does save its location.
4. **Hosts approve join requests** on public rides. Invite links skip approval.
5. **Exact start point is hidden** until a rider is approved. Others see only the general area, if there is one.
6. **Emergency contacts are private.** The host sees them only when that rider sends "help". Three contacts at most.
7. **Rides are found by distance** from the start point, not by city.
