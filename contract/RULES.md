# Executable rule conventions (rules version 1.0)

The browser engine (`web/src/engine`) and the Android engine (`app/.../story/CaseEngine.kt`) must agree on
these rules. The golden traces in `contract/traces/` are the shared check: both engines replay the same
actions and must reach the same canonical state digests.

## Units and arithmetic
- Distance is an integer number of **millimetres**. The UI shows metres or miles; game logic never uses
  rounded display values. 1 statute mile = 1,609,344 mm exactly.
- Kit conditions written in metres (`atLeastM`) are converted to mm with `round(m * 1000)` and compared
  with `>=` (the boundary is inclusive).
- Distance sovereigns: `entitlement = floor(lifetimeMm * 100 / 1,609,344)` with exact integer maths
  (BigInt). Each credit pays `entitlement - previous entitlement`. Spending never changes the entitlement.
- Time is a virtual ISO-8601 UTC instant plus the profile's IANA zone. "Today" and "this week" are
  calendar dates in that zone (weeks start on Monday), never 24-hour blocks.
- `chance` is rolled once per (condition, total visit count) with
  `SHA-256(caseVersion + ":" + seed + ":" + key)`. The first 4 bytes are read as a big-endian uint32,
  divided by 2^32 and compared `< p`.

## Engine pattern
action → validate guards → reducer on a draft copy → events → commit, or discard the draft.
- A failed action changes nothing and does not bump the revision.
- A successful action bumps `revision` by exactly 1, including clock changes.
- `expectedRevision` mismatch gives `E_STALE_STATE`.
- A successful action ID is kept for the life of the save. Sending it again returns `duplicate: true` and
  re-applies nothing, even after export and import.
- The state digest is SHA-256 (first 16 hex) of canonical JSON (sorted keys) of the state, minus the
  action-ID ledger.
- The tick loop runs exactly like Android: chapters, beats, proofs, rival stages, conclusion, then ambient
  lines, in package order, repeated until nothing changes (at most 200 passes).

## Movement (simulation only)
- Every credit is tagged `SIMULATED_WEB`. The web build has no code path that produces verified distance.
- Only activities `walk`, `run` and `hike` qualify. Anything else fails with `E_ACTIVITY_REJECTED` and
  credits nothing. Speed is never an input.
- `walk N` moves along the current route in samples of 5 m or less. After each sample the engine
  credits distance, updates proximity, then ticks the case. Events carry `atMm` (distance into the
  action) and are therefore ordered by distance.
- A walk never credits past the end of the route. The `ROUTE_END` event reports what was requested and
  what was actually travelled.
- `teleport` moves without credit.
- After any movement the walker is stopped, and **safe goes back to unknown** until it is confirmed again.

## Places and safety
- Entry radius is the place's `arrivalRadiusM`, default 40 m, inclusive. A place stops being nearby only
  beyond 1.5 times that radius (60 m by default).
- Arriving at a non-private place during a case records a visit.
- The "something may be nearby" alert fires on entering 120 m (it re-arms beyond 140 m), only for places
  with an eligible encounter, at most once every 5 minutes per place.
- A usable fix is: not lost, permission not denied, age 30 s or less, accuracy 25 m or less.
- A live scene needs all of these: the place is not restricted (it isn't private, has a binding, and is
  allowed and reviewed), the player is nearby, the fix is usable, the player is stationary and safe, and
  it is daylight if the place is `daylightOnly`.
- The fallback scene needs stationary and safe, plus either being nearby or the place being unusable
  (restricted, or daylight-only at night).
- Remote needs stationary plus the authored `remote.when`.
- Unknown counts as unsafe. Moving or marking a stop unsafe suspends an open scene. Nothing is lost.

## Rewards
- Each first-time reward has a reward ID; a reward ID pays once per save.
- Case closure: staged case `currency` is paid, then +50 (`case-close:<caseId>`).
- First completion of an optional encounter (`channel: optional`, not essential) pays +20.
- Relationship values are clamped to -3..+3 (world + case combined).
- Dialogue node effects and choice effects apply only the first time that node or choice is ever taken.

## Known differences from Android today (to align in a later Android PR)
- Android measures distance as Double metres and uses 1,609 m per mile in some text. The web uses
  integer mm.
- Android `chance` uses an unseeded `Random`.
- Android does not clamp relationships, and re-applies dialogue node effects on replay.
- Android does not yet have revision numbers, action IDs or the safety adapter.
