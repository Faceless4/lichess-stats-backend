# Lichess Stats Backend

Java 25 / Spring Boot application for importing completed Lichess games, calculating player statistics,
and preparing positions for personal training.
PostgreSQL 18 is used for local development, integration tests, and production. H2 is not a dependency.

## Local Windows development

Install PostgreSQL binaries and Java 25; Maven 3.9+ or the Maven wrapper is required for terminal builds.
Use PowerShell 7 when running the optional setup and test scripts from a terminal.
The scripts discover PostgreSQL under `C:/Program Files/PostgreSQL`; alternatively set `POSTGRES_BIN` to its `bin` directory.

In IntelliJ IDEA, open `LichessBackendApplication` and click **Run** next to `main`.
Use Java 25 and the project root as the run configuration's **Working directory** (the IDEA default).
With the default `dev` profile, the application prepares PostgreSQL automatically and loads saved local
database credentials, the JWT key and the installed Stockfish path. No terminal command or manually copied secrets are needed.
Automatic database preparation uses Windows' built-in PowerShell and does not require a separate PowerShell 7 installation.
PostgreSQL remains running after the application stops so that restarts are quick and saved data is preserved.
Startup details are written to `.local/postgres/bootstrap.log`.
For an external database, supply `DB_URL`, `DB_USERNAME`, `DB_PASSWORD` and `JWT_SECRET`.
Set `local.development.enabled=false` to disable all automatic local preparation.
The initializer is inactive in `prod` and `test` and is not invoked by Spring context tests.

The terminal launcher remains available:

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
Both the main class and `Start-Application.ps1` load its path automatically. For a different installation or Linux, set `STOCKFISH_PATH`.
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
Open the running application at `http://127.0.0.1:8080/login.html`, then `http://127.0.0.1:8080/players-page`.
Creating the first local application account uses `http://127.0.0.1:8080/register.html`; its login is separate from your Lichess account.
HTML files under `src/main/resources/templates` are server templates: opening them directly from disk or through an IDE preview does not run the application.
For your own account, **Link profile** creates the player automatically; **Add player** is optional.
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

Stockfish execution, mistake detection, interactive exercises and Codex explanations are implemented below.
Analysis consumes immutable source versions and persists engine version/settings and results, using player color when measuring move quality.
Future exercise selection and explanations should consume these engine results.
Explanations use your locally authenticated Codex CLI, your ChatGPT plan allowance and cached responses.
Background game analysis itself makes no Codex calls. An explanation is requested after you submit a training move.

## Personal training

1. Synchronize games and wait for analysis to succeed.
2. Click **Потренироваться** beside a game or a weak move. **Потренироваться на следующей ошибке** selects the next unsolved position.
   Inside the trainer, **Следующая позиция** advances through all weak moves in game order, even before solving the current position.
   The counter shows the current position and total; after the last position, **К первой позиции** restarts the cycle.
   Navigation preserves attempts and solved progress. With only one weak move, the next-position button is disabled.
3. The board opens before the original mistake, oriented toward your side. The answer stays hidden.
4. Click or drag a piece to a legal destination, choose a promotion if needed, then click **Проверить ход**.
5. Stockfish checks the move. A different move is accepted when its CP score is within 30 centipawns of the best,
   or when it preserves the relevant forced-mate outcome. CP searches below depth 8 remain uncertain.
6. Review your line and the best line with the arrow buttons. Codex explains the original mistake and your attempt in Russian.

Legal move previews, SAN and FEN come from the server, including castling, promotion and en passant.
Each request has an idempotency UUID: a repeated network request does not repeat the engine check.
Attempts, accepted positions and explanations are stored in PostgreSQL. **Продолжить тренировку** reopens the last exercise;
**Последняя попытка** restores its saved feedback and explanation.
Training is scoped to the authenticated owner and to an immutable analyzed source. Changing Stockfish requires a new compatible game analysis.
Training and background analysis share a leased Stockfish slot; a busy engine returns an actionable retry message.
Move checks execute outside database transactions. Interrupted checks expire after 90 seconds and can be submitted again.

The Codex CLI must be installed and signed in with **ChatGPT** (`codex login`). On this Windows machine it is already available.
The runtime discovers the native npm-installed binary; `CODEX_CLI_PATH` can explicitly select an executable.
`CODEX_COACH_MODEL` optionally selects an available model; otherwise the CLI default is used.
The runner forces ChatGPT authentication, strips API keys and backend credentials from the child environment,
ignores user Codex configuration, disables shell/app/image/web tools and runs in a separate read-only working folder.
No API-key fallback is implemented. The model receives only bounded, engine-verified chess facts, never application passwords or user identity.
Responses use a strict JSON schema, UTF-8, text rendering and a 90-second deadline; output is bounded and child processes are cleaned up.

Explanations are queued and cached. Opening the same saved attempt reuses its explanation.
Equivalent verified contexts can also reuse a cached response. Generation failures do not discard engine feedback.
Retries are explicit and limited to three launches per explanation; abandoned generation is not retried automatically.
`coach.max-launches-per-day=10` limits launches across the application per UTC day, including failed launches.
Set it to zero to disable new generations. This application limit is independent of the remaining ChatGPT plan allowance.
`coach.worker-enabled=false` disables the generator worker. Normal tests use a fake gateway and never consume Codex usage.

| Endpoint | Behavior |
| --- | --- |
| `POST /api/me/training/exercises` | Start `{ "analysisJobId": "uuid", "ply": 32 }`; omit ply for the next unsolved position |
| `GET /api/me/training/exercises/{id}` | Position, legal moves/previews and progress; excludes the solution |
| `POST /api/me/training/exercises/{id}/next` | Next weak position in the same analysis, regardless of solved status; wraps to the first; 409 if only one exists |
| `POST /api/me/training/exercises/{id}/attempts` | Check `{ "requestId": "uuid", "move": "f6g4" }`; reveal feedback after checking |
| `GET /api/me/training/attempts/{id}` | Restore my attempt and engine feedback |
| `POST /api/me/training/attempts/{id}/explanation` | Idempotently request or reuse its Codex explanation |
| `GET /api/me/training/explanations/{id}` | My explanation's state and cached text |
| `POST /api/me/training/explanations/{id}/retry` | Explicitly retry a failed generation within the configured limits |

## Chess analysis

On `/players-page`, **My game analysis** lists the linked player's games. Click **Analyze**, then **View moves**.
Progress survives leaving the page. Use the weak-move filter, inspect FEN and both engine continuations, or show every analyzed move.
The action requires a synchronized, replayable source and a known player color. Unsupported variants and legacy games return 409.
After syncing, use **Refresh my games** to load new games. The current import still covers only the configured recent-game window.

| Endpoint | Behavior |
| --- | --- |
| `POST /api/me/games/{gameId}/analysis` | 202 with job and Location; repeated active requests coalesce; compatible completed results return 200 |
| `GET /api/me/analysis-jobs` | My latest 20 analyses |
| `GET /api/me/analysis-jobs/{id}` | Frozen source, engine/settings, progress, status and timestamps |
| `DELETE /api/me/analysis-jobs/{id}` | Cancel queued/running work; keep already saved positions |
| `GET /api/me/analysis-jobs/{id}/moves?weakOnly=true&page=0&size=50` | Paginated results; size 1–200; another account receives 404 |

Only the linked player's moves are evaluated. Both searches start from the same root and full game history;
`searchmoves` restricts the second search to the played move. If the played move is already best, the second search is unnecessary.
Search state is reset between searches. UCI output is bounded; startup, pipe writes and reads have deadlines.
The adapter rejects incomplete/bound-only scores and illegal principal variations, and terminates a failed or interrupted child process.

Scores are relative to the player making the move. `CP` and `MATE` remain separate types.
For CP scores, loss is `max(0, best - played)`: 50/100/200 centipawns classify inaccuracy/mistake/blunder.
These are application heuristics, not Lichess accuracy labels or proof of an objective mistake.
CP comparisons below depth 8 are `UNASSESSED`; slower winning mates and already-forced losing mates are not treated as new blunders.
Missing a winning mate is `MISSED_MATE`; introducing a forced loss by mate is `ALLOWS_MATE`.
Every saved result includes FEN, ply, actual/best move, both scores/depths and principal variations.

Analysis jobs use an immutable source snapshot, player color, binary SHA-256, resource limits and rule version (`cp-loss-v1`).
These inputs determine cache compatibility; a later source or engine/settings change requires new work.
Changing the configured executable does not silently change the engine used by an already queued job.
There are at most five queued/running jobs per account and one active engine across instances sharing a database.
A renewable 30-second lease fences workers. Each own move is checkpointed transactionally; an expired lease can be reclaimed
with the same saved positions, up to three attempts. The background CPU work holds no database transaction.
An explicit task timeout fails the attempt; cancellation prevents additional checkpoints. Terminal partial results stay readable.
Profile changes are blocked until pending sync and analysis jobs are completed or cancelled.

- `analysis.stockfish.path`: trusted executable path, configurable through `STOCKFISH_PATH`.
- `analysis.stockfish.move-time=1s`: 50 ms–5 s per search; checking a move can require two searches.
- `analysis.stockfish.threads=1`: allowed range 1–4.
- `analysis.stockfish.hash-mb=128`: allowed range 16–512.
- `analysis.stockfish.command-timeout=5s`: additional UCI-operation deadline.
- `analysis.job-timeout=15m`: per-attempt deadline, configurable from 30 s to 1 h for long games.
- `analysis.worker-enabled=true`: disable on API-only instances; tests disable scheduled workers.

Real-engine tests run when `STOCKFISH_PATH` or the default installed Windows executable is present.
The CI workflow installs the pinned Linux build and checks its SHA-256 before testing.

## Database migrations and time

Applied V1–V4 migrations are unchanged. Add a new Flyway version for schema changes.
V1 creates the schema, V2 scopes game uniqueness to a player, V3 introduces canonical usernames and write locks,
and V4 converts legacy timestamps to `TIMESTAMP(6) WITH TIME ZONE`.
V5 adds versioned game sources; V6 adds personal profiles and registration admission; V7 adds the durable synchronization queue.
V8 adds analysis jobs, lease coordination and per-move checkpoints. Previously applied migrations are unchanged.
V9 adds private exercises, attempts and shared engine admission; V10 adds cached Codex explanations and UTC launch accounting.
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
