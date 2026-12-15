# DataVoice: event-driven recording + location

Spring Boot 3 / Java 17, PostgreSQL + PostGIS, RabbitMQ, local-disk media, TLS-trusted speech stub.

## Quick start

Prerequisites: JDK 17+, Maven 3.9+, Docker, Python 3, OpenSSL.

```bash
cp .env.example .env            # then change the passwords
docker compose up -d            # PostGIS + RabbitMQ in it's own terminal
scripts/gen-certs.sh            # dev CA + server cert (SAN=localhost) in ./certs
python3 speech-stub/stub.py &   # HTTPS stub on https://localhost:8443 in it's own terminal
mvn spring-boot:run             # Flyway creates the schema; admin/analyst users are bootstrapped from .env in it's own terminal
```

## VS Code

Install the "Extension Pack for Java" and "Spring Boot Extension Pack", open this folder, and make sure `java -version` is 17+ and `mvn -v` works. Run `DataVoiceApplication` from the Spring Boot Dashboard.

## Try it

```bash
# publish events (RabbitMQ management API) in it's own terminal
scripts/publish-event.sh RecordingStarted evt-001 call-abc-123 dev-42 2026-03-01T10:15:30Z
scripts/publish-event.sh RecordingStopped evt-002 call-abc-123 dev-42 2026-03-01T10:22:10Z
scripts/publish-event.sh RecordingStopped evt-002 call-abc-123 dev-42 2026-03-01T10:22:10Z   # duplicate: no-op

# search / download (analyst or admin) in a separate terminal
curl -u analyst:<pw> "localhost:8080/api/recordings?deviceId=dev-42&from=2026-03-01T00:00:00Z&to=2026-03-02T00:00:00Z"
curl -u analyst:<pw> -OJ localhost:8080/api/recordings/<id>/download

# transcription (admin only) -> stub over HTTPS, stored as one text field
curl -u admin:<pw> -X POST localhost:8080/api/recordings/<id>/transcribe
curl -u analyst:<pw> localhost:8080/api/recordings/<id>/transcript

# location
curl -u admin:<pw> -H 'content-type: application/json' -X POST localhost:8080/api/locations \
  -d '{"device_id":"dev-42","timestamp":"2026-03-01T10:16:05Z","lat":-33.9360,"lon":18.8610}'
curl -u analyst:<pw> localhost:8080/api/devices/dev-42/location/last
curl -u analyst:<pw> "localhost:8080/api/devices/dev-42/locations?from=2026-03-01T10:00:00Z&to=2026-03-01T11:00:00Z"
```

To see the TLS failure: unset/point `SPEECH_CA_CERT_PATH` at a different CA and call `/transcribe` -> `502` with a trust message.

## Endpoints

| Method | Path | Roles |
|---|---|---|
| GET | `/api/recordings?deviceId=&from=&to=&page=&size=` | admin, analyst |
| GET | `/api/recordings/{id}/download` | admin, analyst |
| GET | `/api/recordings/{id}/transcript` | admin, analyst |
| POST | `/api/recordings/{id}/transcribe` | admin |
| POST | `/api/locations` | admin |
| GET | `/api/devices/{id}/location/last` | admin, analyst |
| GET | `/api/devices/{id}/locations?from=&to=&limit=` | admin, analyst |

## Design notes

**Duplicate / out-of-order events** (`RecordingEventService`, one transaction per event)
- `processed_event.event_id` is a PK, inserted in the same transaction as the change: a redelivered event is a no-op.
- `recording_session.call_id` is UNIQUE; a *re-sent* start/stop with a new event id is ignored once the session has that state.
- Stop before start -> row with `STOP_PENDING`; the late start completes it (`STOPPED`, duration, file finalised).
- Stop earlier than start, unknown type, device mismatch -> `InvalidEventException` -> DLQ (no retry can fix it).
- A GiST exclusion constraint forbids overlapping sessions per device (an active session runs to infinity). A violation is
  treated as transient (the earlier session's stop may still be in flight): retry, then DLQ.
- A CHECK constraint pins each status to a valid column shape, so inconsistent rows cannot exist.

**RabbitMQ**: durable direct exchange + queue, persistent messages, manual acks after DB commit, JSON.
Failures go to `recording.events.retry` (TTL, dead-letters back to the main queue, attempt counter in `x-attempts`),
then `recording.events.dlq` after `datavoice.rabbit.max-attempts`. Unparseable messages go straight to the DLQ.
If republishing itself fails, the message is requeued untouched.

**Files**: `<uuid>.wav.part` while recording, atomic rename to `<uuid>.wav` on stop; DB holds the relative path only.
Files created in a rolled-back transaction are cleaned up. Downloads look up the path by id, normalise,
require it to stay under the base dir, and reject symlinks.

**PostGIS**: `geography(Point,4326)` (SRID enforced by the type), `UNIQUE(device_id, recorded_at)` (idempotent ingest, and its
index serves last-known and range queries), GiST index on `geom` for future spatial queries. Points are `ST_MakePoint(lon, lat)`.

**TLS**: `TlsRestClientFactory` builds an `SSLContext` whose trust store contains only the configured CA PEM.
No custom `HostnameVerifier`, no trust-all manager; the JDK HttpClient verifies the host name against the cert SAN.
`SSLException` anywhere in the cause chain maps to HTTP 502.

**Security**: Spring Security, stateless HTTP Basic, BCrypt hashes in `app_user`, roles enforced with `@PreAuthorize`.
No secrets in the repo: `.env` is git-ignored, `.env.example` is the template.

## Tests

```bash
mvn test                                              # all tests (the DB ones need Docker: Testcontainers + PostGIS)
mvn test -Dtest='TlsTrustTest,RecordingFilesTest'     # no Docker needed
```

## Known simplifications

- Single device/channel focus; placeholder audio is silence (WAV header + zeros).
- Basic auth over plain HTTP locally; put it behind TLS for anything real.
- No publisher confirms on retry/DLQ republish (failure falls back to requeue).
- Transcription is synchronous; a real service would be queued.
