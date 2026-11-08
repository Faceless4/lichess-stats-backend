# Lichess Stats Backend

Spring Boot application for importing a player's recent Lichess games and calculating statistics.
Requires Java 25 and Maven 3.9+. The Maven wrapper is also available.

## Architecture

- Controllers adapt HTTP requests; services own application behavior.
- AuthService registers regular users and authenticates credentials. Public registration never accepts a role.
- PlayerService handles player queries and creation.
- PlayerSyncService fetches games before invoking PlayerGameImportService.
- PlayerGameImportService saves the fetched batch in one transaction. A failed batch rolls back entirely.
- LichessClient receives RestClient and Spring's ObjectMapper through its constructor. HTTP timeouts and the import limit are configurable.
- GameResult is a string-backed enum: WIN, LOSS, DRAW.
- A stored game represents one player's perspective. The pair (player_id, lichess_game_id) is unique, so both players can store the same Lichess game with their own results.
- Game and player HTTP responses are DTOs. Games expose playerId instead of a nested player; players expose storedGames and timestamps instead of nested games.
- DTOs are materialized in service transactions; Open Session in View is disabled. Player list counts are aggregated in the database.
- The public players page reads server-rendered DTOs. Its forms call the authenticated REST API with the browser's JWT; the old MVC POST routes have been removed.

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
