# Lichess Stats Backend

Java 25 / Spring Boot application for importing completed Lichess games, calculating player statistics,
and preparing positions for personal training.
PostgreSQL 18 is used for local development, integration tests, and production. H2 is not a dependency.

## Local Windows development

Install PostgreSQL binaries and Java 25; Maven 3.9+ or the Maven wrapper is required.
The scripts discover PostgreSQL under `C:/Program Files/PostgreSQL`; alternatively set `POSTGRES_BIN` to its `bin` directory.

```powershell
./scripts/Start-Application.ps1
```

This starts a separate project-owned PostgreSQL cluster on `127.0.0.1:55440`, creates the `lichess` database,
loads local credentials into the process environment, and starts the application on loopback.
Database files persist in `.local/postgres/data` across application and database restarts.
Random database credentials and a random JWT key are saved in `.local/postgres/settings.json`.
The entire `.local` directory is ignored by Git; do not publish its contents.
No existing PostgreSQL services or databases are changed by these scripts.

Install the pinned local chess engine once:

```powershell
./scripts/Install-Stockfish.ps1
```

The installer downloads the official Stockfish 19 Windows universal build, verifies its pinned SHA-256,
and keeps the archive, GPL license and executable under ignored `.local/stockfish`.
`Start-Application.ps1` loads its path automatically. For a different installation or Linux, set `STOCKFISH_PATH`.
The engine uses one CPU thread, 128 MiB hash and one second per search by default.

To load database environment variables in an existing PowerShell session:

```powershell
. ./scripts/Start-LocalDatabase.ps1
mvn spring-boot:run
```

To stop only this project's cluster, preserving all data:

```powershell
./scripts/Stop-LocalDatabase.ps1
```

The application exposes `/login.html`, `/register.html`, `/dashboard.html`, `/players-page`, and Swagger at `/swagger-ui/index.html`.
The logs page loads `/api/admin/logs` with a Bearer token; log data requires ADMIN.
Administrators can be assigned through an explicit database update; public registration never accepts a role.
Registration defaults to `FIRST_USER`: the first account can register, then registration closes automatically.
Concurrent first registrations are serialized in PostgreSQL. Set `REGISTRATION_MODE=CLOSED` to disable all registrations,
or explicitly choose `OPEN` for a shared installation. Local development binds to loopback.

After signing in, open `/players-page` and link your Lichess username in **My Lichess profile**.
Synchronization is restricted to that profile. Linking declares the training account; it does not verify ownership through OAuth.
The page displays durable job history and supports cancellation. Refresh the page after a successful sync to update the players table.

## Production configuration

Set `SPRING_PROFILES_ACTIVE=prod`, `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`, and `JWT_SECRET`.
JWT_SECRET must be Base64-encoded random key material of at least 32 bytes.
There are no fallback production credentials. The database role must be allowed to apply Flyway migrations.

```powershell
mvn package
java -jar target/lichess-backend-0.0.1-SNAPSHOT.jar
```

Provision persistent PostgreSQL storage and normal backups. Never use an application database for tests.

## Tests

```powershell
./scripts/Test-Project.ps1
./scripts/Test-Project.ps1 -Package
./scripts/Test-Project.ps1 -Test LichessClientTest
./scripts/Test-Project.ps1 -Offline
```

The native script creates a uniquely named `lichess_test_<uuid>` database in the project-owned cluster,
runs tests, and drops only that test database in a finally block. Application data in `lichess` is preserved.
`-Clean` additionally performs a Maven clean build.
Use `-Offline` only after dependencies have been downloaded to the local Maven cache.

Without the native script, `mvn test` uses one shared PostgreSQL 18 Testcontainers instance if Docker is available.
To use another isolated test server, provide `TEST_DATABASE_URL`, `TEST_DATABASE_USERNAME`, and `TEST_DATABASE_PASSWORD`.
The URL must identify a database named `lichess_test` or `lichess_test_<suffix>`; application DB_URL is never reused as a test URL.
Migration tests create separate schemas in this isolated database.
GitHub Actions supplies a PostgreSQL 18 service and runs `mvn verify` with the same test configuration.
All integration, migration, concurrency, query-count and real HTTP tests run against PostgreSQL.

## Application boundaries

- Controllers adapt HTTP requests; services own application behavior and transactions.
- AuthService authenticates users and encodes passwords. Registration and login enforce BCrypt's 72-byte UTF-8 limit.
- SyncJobService persists queue state, owns admission and worker fencing, and commits games and job success in one transaction.
- SyncJobWorker fetches games outside database transactions. A separate PlayerGameImportService owns atomic imports.
- PostgreSQL coordinates dispatch and 429 cooldowns across instances sharing this database; only one job runs at a time.
- LichessRequestGate provides additional process-local admission and short 429 retries.
- Game/player responses are DTOs built in service transactions. Open Session in View is disabled.
- One game record represents one player's perspective; `(player_id, lichess_game_id)` is unique.
- Database lock buckets keyed by canonical username coordinate player/game writers across instances.
- Player lookup uses the unique canonical username index; player list counts are aggregated in SQL.
- Statistics use result-count and top-five-opening projections in one repeatable-read snapshot, without loading Game entities.
- Imports query existing games once per batch, deduplicate IDs, and backfill sources for previously imported games.
- GameSourceStore stores immutable source versions shared by both player perspectives. Source inserts are idempotent and consistently ordered.
- PersonalGameService checks the linked player before returning personal games or replay positions.
- List sorting is validated and includes a stable primary-key tie break.
- API errors retain their HTTP status; servlet ERROR dispatch does not turn 403 into 401.
- LogService honors `logging.file.name` and reads at most 256 KiB / 200 lines. Protected log responses are not cached.

## Synchronization settings

`POST /api/players/{username}/sync` now returns **202 Accepted**, a job DTO and a `Location` header.
It queues work for the authenticated user's linked profile. It no longer waits for the upstream response.

| Endpoint | Behavior |
| --- | --- |
| `GET /api/me/lichess-profile` | Read my linked profile; 404 if absent |
| `PUT /api/me/lichess-profile` | Link `{ "username": "my-account" }`; 409 during an active sync |
| `POST /api/me/sync-jobs` | Queue synchronization; repeated requests return the active job |
| `GET /api/me/sync-jobs` | My latest 20 jobs |
| `GET /api/me/sync-jobs/{id}` | My job status; another account receives 404 |
| `DELETE /api/me/sync-jobs/{id}` | Cancel my queued/running job; terminal states stay unchanged |
| `GET /api/me/games` | Paginated games of my linked player |
| `GET /api/me/games/{id}/positions?fromPly=0&limit=100` | My game's replay; at most 200 positions per page |

Job states are `PENDING`, `RUNNING`, `RETRY_WAIT`, `SUCCEEDED`, `FAILED`, and `CANCELLED`.
The database permits one active job per account. Dispatch uses short transactions and `FOR UPDATE SKIP LOCKED`.
Each attempt receives a fresh lease token: a cancelled or superseded worker cannot commit its result.
The worker enforces a 90-second execution limit; abandoned leases can be reclaimed after 120 seconds, with at most three attempts.
Rate-limit retry dates and the shared outbound cooldown survive application restarts. Invalid data fails without automatic retries.
Cancellation prevents a future import commit; an import that already committed remains successful.
Normal application shutdown interrupts the worker; an uncompleted lease is recovered on restart.

Lichess NDJSON is parsed incrementally into typed records. Required fields, JSON scalar types,
known statuses, and status/winner consistency are validated before any import transaction starts.
Unfinished and unscored unknown-finish games are skipped; a decisive status without a winner fails the batch.
Imports accept at most 500 requested records, 256 KiB per line, and 8 MiB per response.
The reader checks interruption and a monotonic 60-second processing deadline between reads;
an individual blocked read is bounded separately by the configured socket read timeout.

- `lichess.sync.max-games=30`: recent-game request limit.
- `lichess.connect-timeout=5s`, `lichess.read-timeout=30s`.
- `lichess.user-agent=lichess-stats-backend`.
- `lichess.sync.max-retries=1`: 0–3 automatic retries after 429.
- `lichess.sync.max-retry-delay=2s`: longer delays are persisted as `RETRY_WAIT`.
- `lichess.sync.worker-enabled=true`: disable only when intentionally running an API instance without a worker.

Retry-After accepts seconds and HTTP dates; absent/invalid values use one minute.
Instances sharing an outbound identity must use the same queue database for shared admission and cooldowns.
The current recent-game import is not a complete-history synchronization.

## Training foundation

Imports request SAN moves and PGN and preserve the initial FEN, variant, result, participants, and the linked player's color.
Standard chess is replayed with chesslib 1.3.7; every decoded move must occur in the position's legal-move list.
Castling, promotion and en passant are covered by regression tests. Checkmate/stalemate statuses are checked against the final board.
Replay returns FEN positions with ply numbers and preceding UCI moves; ply zero is the initial position.
Other variants are archived and explicitly rejected by the replay API with 409.
Legacy/manual games without a source return 404 for replay; synchronize again to backfill games within the recent-game limit.

Stockfish execution, mistake detection, training attempts and cloud explanations are subsequent features.
This foundation performs no paid AI calls. The next analysis module should consume immutable source versions,
persist engine version/settings and results, and use player color when measuring move quality.
Exercise selection should use engine-verified loss of evaluation; the language model should explain those verified facts.
The agreed 5 EUR monthly explanation cap must be enforced transactionally before introducing paid calls.

## Database migrations and time

Applied V1–V4 migrations are unchanged. Add a new Flyway version for schema changes.
V1 creates the schema, V2 scopes game uniqueness to a player, V3 introduces canonical usernames and write locks,
and V4 converts legacy timestamps to `TIMESTAMP(6) WITH TIME ZONE`.
V5 adds versioned game sources; V6 adds personal profiles and registration admission; V7 adds the durable synchronization queue.
Existing case-colliding player names must be resolved before V3.
The old in-memory H2 database is not copied automatically: a still-running legacy instance must export any needed data before shutdown.

Player audit times, game dates and HTTP DTOs use Instant. JSON timestamps use UTC with Z;
manual game requests require an explicit UTC offset. Application writes use microsecond precision.
The browser alone converts dates to the local display zone.

Before upgrading a populated legacy database, stop old application instances and use the normal backup procedure.
V4 uses `LEGACY_PLAYER_TIME_ZONE` and `LEGACY_GAME_TIME_ZONE`, both defaulting to the confirmed installation zone Europe/Vilnius.
Set the game source zone to UTC only if the entire old game column already contains UTC wall-clock values.
Mixed-source legacy columns must be reconciled before migration.
`LEGACY_TIMESTAMP_OFFSETS` can supply verified offsets for ambiguous records, such as
`players.created_at.42=+03:00;games.played_at.7=+02:00`.
DST overlaps without a verified offset and nonexistent spring-forward times stop V4 before any column changes.

## Maintenance

Spring Boot 3.5.16 is the final OSS patch of that generation; plan a tested migration to a maintained generation.
Browser logout currently removes the local JWT; server-side token revocation is not implemented.
The review and training foundation are verified with PostgreSQL integration, migration, ownership, replay, and queue-concurrency tests.
