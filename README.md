# Lichess Stats Backend

Spring Boot application for importing a player's recent Lichess games and calculating statistics.
Requires Java 25 and Maven 3.9+. The Maven wrapper is also available.
The project uses Spring Boot 3.5.16. Mockito is attached explicitly as a test JVM agent for Java 25.

## Architecture

- Controllers adapt HTTP requests; services own application behavior.
- AuthService registers regular users and authenticates credentials. Public registration never accepts a role.
- PlayerService handles player queries and creation.
- PlayerSyncService fetches games before invoking PlayerGameImportService.
- Concurrent syncs for the same case-insensitive player share one in-flight fetch/import result. Followers have a bounded wait and never cancel the leader on timeout.
- LichessRequestGate permits one upstream request at a time in this process. Requests for other players fail fast with 503/Retry-After while it is busy; 429 applies a shared cooldown.
- PlayerGameImportService saves the fetched batch in one transaction. A failed batch rolls back entirely.
- LichessClient receives RestClient and Spring's ObjectMapper through its constructor. HTTP timeouts and the import limit are configurable.
- GameResult is a string-backed enum: WIN, LOSS, DRAW.
- A stored game represents one player's perspective. The pair (player_id, lichess_game_id) is unique, so both players can store the same Lichess game with their own results.
- Game and player HTTP responses are DTOs. Games expose playerId instead of a nested player; players expose storedGames and timestamps instead of nested games.
- Statistics use database result-count and top-five-opening projections in a repeatable-read snapshot; Game entities are not loaded. Null and Java-blank opening names share one group before the database applies the top-five limit.
- Imports fetch stored game IDs once per batch and deduplicate repeated IDs within the batch. Player lookups query the unique canonical username index.
- DTOs are materialized in service transactions; Open Session in View is disabled. Player list counts are aggregated in the database.
- The public players page reads server-rendered DTOs. Its forms call the authenticated REST API with the browser's JWT; the old MVC POST routes have been removed.
- List requests validate sortable fields and append the primary key for deterministic pagination. The players page exposes previous/next links.
- The logs page loads a protected `/api/admin/logs` endpoint using the browser's JWT. The page shell is public; log data requires ADMIN and is never cached. LogService uses `logging.file.name` and reads at most the final 256 KiB and 200 lines.
- MVC errors share one response shape: timestamp, status, error, message, and fieldErrors. Standard request errors retain their HTTP status (including 400, 404, 405, 406, and 415).

## Local development

The default profile is dev. It uses an in-memory H2 database; data disappears when the process exits.
Flyway creates the schema, and Hibernate validates it. Hibernate never creates or drops tables.

Run:

~~~powershell
mvn spring-boot:run
~~~

The dev profile enables the H2 console at /h2-console and supplies a development-only JWT key.
Do not expose this profile to the internet. To make your local account an administrator, register it,
then execute the following SQL in the local database:

~~~sql
UPDATE _user SET role = 'ADMIN' WHERE username = 'your-login';
~~~

Authorities are loaded from the database on subsequent requests. In-memory accounts need to be recreated after restart.

## Production configuration

Provision an empty PostgreSQL database and provide these environment variables:

- SPRING_PROFILES_ACTIVE=prod
- DB_URL=jdbc:postgresql://localhost:5432/lichess
- DB_USERNAME and DB_PASSWORD: database credentials
- JWT_SECRET: Base64-encoded random signing key of at least 32 bytes; keep it outside source control

Run with the same Maven command, or package with mvn package and run the resulting jar.
The prod profile has no fallback credentials or signing key. H2 console is disabled, and frame protection remains enabled.
Use persistent PostgreSQL storage and backups; application configuration does not provision a database server.
The database account must be allowed to apply Flyway migrations.

SQL migrations live in src/main/resources/db/migration; Java migrations live in src/main/java/db/migration.
V1 initializes a fresh database. V2 replaces the generated global game-ID constraint with per-player uniqueness, without rewriting existing records.
The Java migration discovers the generated constraint name through information_schema on H2/PostgreSQL, so V1 stays unchanged.
For an existing non-empty database, plan a reviewed baseline/data migration first; automatic baselining is intentionally disabled.
Do not modify migrations that have already been applied: add a new version instead.
Rotate any previously deployed signing key that was stored in source control.

## Tests

~~~powershell
mvn test
~~~

The test profile uses a separate H2 database with the same Flyway migration and Hibernate schema validation.
Tests cover authentication, registration privileges, request validation, result mapping, upstream failures,
idempotent imports, transaction rollback, shared games for two players, V1-to-V2 migration with existing data,
DTO serialization with Open Session in View disabled, and anonymous write rejection. Unit HTTP tests use a mock server and do not contact Lichess.
A run against H2 does not replace validation against a real PostgreSQL instance before deployment.

## Remaining limitations

- Synchronization imports only the latest 30 games by default (lichess.sync.max-games), not the complete history.
- Player writes use 64 database lock buckets keyed by case-insensitive username. This coordinates creation and imports across instances; unrelated names sharing a bucket serialize too. Network requests occur before acquiring these locks.
- Logging out removes the browser token; server-side JWT revocation is not implemented.
- Sync coalescing and upstream admission are process-local. Deploy a single sync instance for a shared outbound identity; multiple replicas need a shared coordinator or a dedicated sync worker before enabling synchronization on every replica. Database write locks already coordinate persistence across instances.

## Synchronization policy

The synchronous API response is preserved. Network requests finish before the short import transaction begins.
Only one Lichess request runs at a time, following the [official rate-limit guidance](https://github.com/lichess-org/api/blob/master/doc/specs/lichess-api.yaml).
The client sends the configurable `lichess.user-agent` header (default `lichess-stats-backend`).

- `lichess.sync.max-retries=1`: at most one automatic retry after a 429 (allowed range 0–3).
- `lichess.sync.max-retry-delay=2s`: only short Retry-After delays are waited out automatically. Longer cooldowns return 503 immediately with a Retry-After header, rather than holding a servlet thread for a minute.
- Retry-After accepts delta-seconds and HTTP dates; missing/invalid values use a one-minute cooldown. No other player can bypass that cooldown in this process.
- `lichess.sync.join-timeout=90s`: bounds how long a duplicate request waits for the running sync. A timed-out or interrupted follower does not cancel the leader.
- Both successes and failures remove the in-flight entry. A later request can start a new synchronization; no permanent result cache is introduced.
- Fetch/import ordering, concurrent coalescing, admission limits, cooldowns, bounded retries, interruption, Retry-After parsing and HTTP 503 responses are covered by tests. Unit retry tests advance a clock instead of sleeping.

Step 1 verification: 76 tests passed in both the H2 and isolated PostgreSQL 18 runs; executable JAR packaging and all 17 packaged-server HTTP smoke checks passed.

## Database read and import behavior

Statistics execute at most three statements: indexed player lookup, result totals, and a database-limited top-five opening query.
The two aggregates share a repeatable-read snapshot. Opening normalization happens before grouping/limiting, including tabs and Unicode whitespace; ties use the database's name ordering.
The normalized-opening derived table is supported by both H2 and PostgreSQL and avoids repeating bound expressions in GROUP BY.
Imports perform one existing-ID lookup for a non-empty batch, then skip both previously stored IDs and repeated IDs in that batch.
The uniqueness constraint and cross-instance write lock remain in force.

Step 2 verification: 78 tests passed on H2 and isolated PostgreSQL 18, plus JAR packaging and 17 HTTP checks.
Integration tests cover result totals, top-five tie ordering, blank-name grouping, player isolation, duplicates within one batch,
zero Game entity loads during statistics, and constant lookup-query counts for batches of 2 versus 300 games.

## Data integrity

Manual game creation requires ADMIN; regular users import through Lichess.
Player display names are preserved, with a separate unique canonical username.
V3 refuses to migrate case-colliding existing players; resolve those records explicitly before retrying.
All application player/game writers acquire the same database lock before checking or inserting.

Run PostgreSQL transaction and concurrency tests with Docker available:

~~~powershell
mvn test -Ppostgres
~~~

The default test run uses H2. The postgres profile additionally runs the import contract against PostgreSQL 17 using Testcontainers; it fails if Docker is unavailable.
GitHub Actions runs the postgres profile on pushes and pull requests.

## Review findings and changes (2026-11-28)

The review covered all application and test sources, database migrations, configuration, static pages,
templates, Maven configuration, and CI. Ten added regression checks first reproduced failures in the original implementation.

- Signed JWTs without a subject or expiration are rejected with 401. Signing keys and positive token lifetime are validated when JwtService is constructed; its parser and key are reused.
- Registration and login validate BCrypt's 72-byte UTF-8 limit. Character-count validation alone accepted passwords that caused a server error. Concurrent duplicate registrations now produce a conflict before a token is issued.
- Invalid numeric IDs, invalid method parameters, and unsupported sort properties return 400. Standard Spring MVC exceptions are handled by ResponseEntityExceptionHandler instead of becoming generic 500 responses. Optional game text fields respect database column limits.
- Servlet ERROR dispatch is permitted without exposing direct requests to `/error`. This preserves 403 responses for authenticated non-administrators on the real server; previously a second security check replaced them with 401. An embedded-server regression test covers this behavior.
- Player creation and synchronization validate Lichess usernames, including historical 2–30 character account names. The previous 3–20 limit excluded existing accounts; whitespace and path metacharacters are rejected.
- Lichess records require a game ID and an identifiable player side; unknown winner values are rejected. New imports skip created, ongoing, and aborted games. A missing Lichess account returns 404.
- Imported `playedAt` values now represent UTC, independent of the server time zone. Existing timestamps are left untouched: determine the original server time zone before planning a data conversion. Player creation/update timestamps still follow the existing local-time model.
- The logs page works with header-based JWT authentication, honors the configured filename, and bounds memory use. Output is inserted as text, including log lines containing HTML.
- Maven wrapper settings are no longer ignored, new rotated logs are ignored, and HELP.md references the project's Spring Boot generation.

Spring Boot was updated from 3.5.6 to 3.5.16 to take the available fixes within the same generation.
The original dependency versions fall within the affected ranges for
[CVE-2026-22732](https://spring.io/security/cve-2026-22732) (servlet response headers) and
[CVE-2026-40973](https://spring.io/security/cve-2026-40973/) (application temporary directories).
The latter advisory's session-persistence exploit condition is not enabled by this stateless application's configuration.
This dependency update is not a claim that every advisory is exploitable here or that a complete dependency vulnerability scan has been performed.

Verification completed on Java 25:

- `mvn -o verify`: 64 tests, zero failures/errors/skips, and a packaged executable JAR.
- A separate `mvn -o test` run with datasource environment variables pointing to an isolated PostgreSQL 18 database: 64 tests, zero failures/errors/skips. The Spring integration contexts used PostgreSQL; standalone migration unit tests still use their explicit H2 URLs.
- The packaged JAR started on a loopback-only random port and passed 17 HTTP smoke checks, including registration/login, duplicate conflict, anonymous/admin restrictions, pagination, invalid IDs/sorts/usernames, and unsupported request content type.
- Both changed JavaScript files passed `node --check`; `git diff --check` passed.
- The local machine has no Docker, so the Testcontainers PostgreSQL 17 profile was not run locally. CI retains its existing `-Ppostgres verify` job. Temporary local application/database processes were stopped after verification.

## Architecture improvements to prioritize

| Priority | Area | Recommended change and reason |
| --- | --- | --- |
| P1 | Supported dependencies | Plan and test a migration to a maintained Spring Boot generation, including the matching springdoc version. [3.5.16 is the last OSS release of 3.5.x](https://spring.io/blog/2026/06/25/spring-boot-3-5-16-available-now/); a patch upgrade does not restore ongoing OSS support. Add dependency and GitHub Actions update checks to CI. |
| P1 | Multi-instance sync | Process-local admission, coalescing and bounded 429 retries are implemented. Before scaling sync across replicas with one outbound identity, introduce a shared coordinator or a dedicated sync worker; retain the existing transaction boundary. |
| P2 | Time model | Establish one UTC policy for all persisted timestamps; prefer Instant with an explicit schema/data migration. Do not reinterpret historical local timestamps without knowing their source time zone. |
| P2 | Feature boundaries | Keep a modular monolith, with packages for auth, players/games, Lichess integration, and observability. Keep transport DTOs and upstream mapping at their respective boundaries; move demo security endpoints into a dev-only module or profile. |
| P2 | Authentication lifecycle | If persistent browser sessions and server-side logout become requirements, introduce short-lived access tokens and revocable refresh sessions. Evaluate an HttpOnly-cookie/BFF flow together with CSRF protection; the current explicit Bearer-token model has no server-side token revocation. |

Lichess field and export behavior were checked against the
[official API specification](https://github.com/lichess-org/api/blob/master/doc/specs/tags/games/api-games-user-username.yaml).
Historical username limits come from [Lichess's form constraints](https://github.com/lichess-org/lila/blob/master/modules/common/src/main/Form.scala).
