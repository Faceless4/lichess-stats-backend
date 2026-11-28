# Lichess Stats Backend

Java 25 / Spring Boot application for importing completed Lichess games and calculating player statistics.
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
```

The native script creates a uniquely named `lichess_test_<uuid>` database in the project-owned cluster,
runs tests, and drops only that test database in a finally block. Application data in `lichess` is preserved.
`-Clean` additionally performs a Maven clean build.

Without the native script, `mvn test` uses one shared PostgreSQL 18 Testcontainers instance if Docker is available.
To use another isolated test server, provide `TEST_DATABASE_URL`, `TEST_DATABASE_USERNAME`, and `TEST_DATABASE_PASSWORD`.
The URL must identify a database named `lichess_test` or `lichess_test_<suffix>`; application DB_URL is never reused as a test URL.
Migration tests create separate schemas in this isolated database.
GitHub Actions supplies a PostgreSQL 18 service and runs `mvn verify` with the same test configuration.
All integration, migration, concurrency, query-count and real HTTP tests run against PostgreSQL.

## Application boundaries

- Controllers adapt HTTP requests; services own application behavior and transactions.
- AuthService authenticates users and encodes passwords. Registration and login enforce BCrypt's 72-byte UTF-8 limit.
- PlayerSyncService fetches games before invoking the atomic PlayerGameImportService transaction.
- Concurrent case variants of one player share an in-flight result. Duplicate waiters have a bounded timeout and never cancel the leader.
- LichessRequestGate permits one upstream request per process, shares 429 cooldowns, and fails busy requests with 503/Retry-After.
- Game/player responses are DTOs built in service transactions. Open Session in View is disabled.
- One game record represents one player's perspective; `(player_id, lichess_game_id)` is unique.
- Database lock buckets keyed by canonical username coordinate player/game writers across instances.
- Player lookup uses the unique canonical username index; player list counts are aggregated in SQL.
- Statistics use result-count and top-five-opening projections in one repeatable-read snapshot, without loading Game entities.
- Imports query existing game IDs once per batch and deduplicate IDs within that batch.
- List sorting is validated and includes a stable primary-key tie break.
- API errors retain their HTTP status; servlet ERROR dispatch does not turn 403 into 401.
- LogService honors `logging.file.name` and reads at most 256 KiB / 200 lines. Protected log responses are not cached.

## Synchronization settings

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
- `lichess.sync.max-retry-delay=2s`: longer delays return 503/Retry-After immediately.
- `lichess.sync.join-timeout=90s`: duplicate-request wait limit.

Retry-After accepts seconds and HTTP dates; absent/invalid values use one minute.
Current admission/coalescing is process-local: use a single sync instance per shared outbound identity until a shared coordinator is added.
The current recent-game import is not a complete-history synchronization.

## Database migrations and time

Applied V1–V4 migrations are unchanged. Add a new Flyway version for schema changes.
V1 creates the schema, V2 scopes game uniqueness to a player, V3 introduces canonical usernames and write locks,
and V4 converts legacy timestamps to `TIMESTAMP(6) WITH TIME ZONE`.
Existing case-colliding player names must be resolved before V3.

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
The project review and database switch were validated with 84 tests, executable JAR packaging, and PostgreSQL 18.
