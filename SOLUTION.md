# SOLUTION.md

## Planning approach

The three tasks map directly onto the package structure: `recording` (Task 1),
`location` (Task 2), `speech` (Task 3), plus `security` and `messaging` shared
across all of them. Before writing any service code, the database schema was
designed first (`V1__schema.sql`), on the view that correctness guarantees -
no duplicate sessions, no overlapping recordings, valid state transitions -
are safer enforced by the database than reconstructed in application logic.
Spring Boot services then wrap that schema rather than replace its guarantees.

RabbitMQ topology (durable queue, retry queue with TTL, dead-letter queue) was
designed alongside the consistency rules, since "repeated or out-of-order
events must not create duplicate or inconsistent sessions" is really one
requirement spanning both the message layer and the schema.

## Design and trade-offs

**Idempotency.** `processed_event(event_id)` is a primary key inserted in the
same transaction as the state change it guards, so a re-delivered message will not apply. A `recording_session.call_id` UNIQUE constraint stops a *resent* start
(new event_id, same call) from creating a second row. A Stop that arrives
before its Start is parked as `STOP_PENDING` rather than rejected, and
completed once the late Start shows up - trading a slightly more complex state
machine (`STARTED` / `STOPPED` / `STOP_PENDING`) for not losing legitimate
out-of-order data. An exclusion constraint blocks two active sessions
overlapping on the same device, which is treated as a *transient* conflict
(retry, then DLQ) rather than a hard rejection, since the real explanation is
usually "the earlier stop hasn't arrived yet."

**Geospatial modelling.** `geography(Point, 4326)` was chosen over `geometry`
so distance/range math is accurate in metres without a manual projection step,
at the cost of being slightly slower than planar `geometry` operations - a
reasonable trade for a brief with no high-volume spatial analytics requirement.
SRID 4326 is enforced by the column type itself, not by convention. A single
`UNIQUE(device_id, recorded_at)` constraint does double duty: it makes ping
ingestion idempotent *and*, combined with its index, directly serves both
"last known location" and "ordered range" queries without a separate index.
The brief explicitly says an ordered list of points is enough, so no polyline
construction (`ST_MakeLine`) was built - deliberately out of scope.

**TLS trust.** `TlsRestClientFactory` builds an `SSLContext` whose trust store
contains *only* the CA certificate named in configuration, constructed via the
standard `TrustManagerFactory`/`KeyStore` APIs - not a custom trust-all
`TrustManager`, and no custom `HostnameVerifier`. The JDK `HttpClient`'s
default hostname verification is left in place, so a certificate without a
matching SAN fails even if the CA is trusted. The trade-off: this requires the
speech service's certificate to carry the exact hostname used in the URL
(`localhost`), which is more rigid than disabling verification but is the
whole point of the requirement.

## Checks applied to AI-generated code

- **Schema validated against a real database**, not just read for plausibility:
  the migration was run against an actual PostgreSQL 16 + PostGIS 3.4 instance,
  and the overlap, duplicate, and out-of-order scenarios were exercised with
  real INSERT/UPDATE statements to confirm the constraints actually fire.
- **TLS trust logic was tested against a second, independently generated CA**
  and a local HTTPS server, confirming the call succeeds only with the correct
  CA and fails (via `SSLException`) with a wrong CA, no CA, and a hostname
  mismatch - before trusting that the "fails closed" requirement was really met.
- **All Java sources were syntax-checked with `javac`** during generation.
  Full compilation and the test suite could not be run in the generation
  sandbox (no Maven Central access there), so this was flagged explicitly as
  unverified rather than assumed to work - and was confirmed only once run on
  the target machine with real Maven access.
- **A genuine interop bug was only found by actually running the system**
  end-to-end (see below) - a reminder that static review and isolated unit
  checks don't substitute for running the real integration.
- **Git was introduced mid-build** specifically so every further change could
  be reviewed as a diff and reverted if wrong, rather than trusting edits made
  directly on disk.

## Where we got stuck

1. **TLS transcription call returned 502 with "Speech service answered HTTP 422"**,
   even though the file existed and permissions were fine. Diagnosis: added
   logging to the stub and found the Java client was sending the JSON body
   with `Transfer-Encoding: chunked` and `Content-Length: 0`. Python's
   `http.server` doesn't decode chunked bodies, so the stub read an empty
   body and `media_path` came through as `None`.
   **Fix:** rewrote `speech-stub/stub.py` to decode chunked bodies itself
   (standard chunk-size-prefixed reading), since a real production speech
   service would handle chunked encoding natively - this is a limitation of
   the stdlib-only dev stub, not of the actual client/TLS code.

2. **First attempted fix was wrong.** Before finding the real cause, we tried
   `factory.setBufferRequestBody(true)` on Spring's `JdkClientHttpRequestFactory`,
   assuming it would force a known Content-Length. That method doesn't exist
   on this Spring version - caught immediately by a compile error, reverted,
   and the correct fix was applied at the stub layer instead.

3. **No version control while actively editing files on disk.** Several file
   edits were made directly on the laptop via terminal heredocs and VS Code,
   which made "what actually changed" hard to reason about and caused some
   justified concern about being able to undo a bad edit.
   **Fix:** initialized git mid-session and committed a baseline, so every
   subsequent change is a reviewable, revertible diff.

4. **Terminal heredoc edits were hard to follow interactively** compared to
   editing in an IDE. Switched to making file edits directly in VS Code's
   editor for anything that needed to be inspected or trusted by eye, keeping
   the terminal strictly for running commands (`docker`, `mvn`, `curl`,
   process control).