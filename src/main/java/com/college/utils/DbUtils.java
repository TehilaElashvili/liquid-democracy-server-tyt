package com.college.utils;

import com.college.models.AppUser;
import com.college.models.Proposal;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

@Component
public class DbUtils implements ApplicationRunner {

    private static final Logger LOGGER = LoggerFactory.getLogger(DbUtils.class);
    private static final RowMapper<AppUser> USER_MAPPER = (row, index) -> new AppUser(
            row.getLong("id"), row.getString("username"),
            row.getString("display_name"), row.getString("scope"));
    private static final RowMapper<Proposal> PROPOSAL_MAPPER = (row, index) -> new Proposal(
            row.getLong("id"), row.getString("title"), row.getString("description"),
            row.getString("topic"), row.getString("author_name"),
            row.getObject("opens_at", OffsetDateTime.class).toInstant(),
            row.getObject("closes_at", OffsetDateTime.class).toInstant(),
            row.getObject("created_at", OffsetDateTime.class).toInstant());
    private static final String SELECT_PROPOSAL = """
            SELECT p.id, p.title, p.description, p.topic, u.display_name AS author_name,
                   p.opens_at, p.closes_at, p.created_at
            FROM proposals p JOIN users u ON u.id = p.created_by
        """;
    private final JdbcTemplate jdbcTemplate;

    public DbUtils(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public void run(ApplicationArguments args) {
       jdbcTemplate.execute("CREATE SCHEMA IF NOT EXISTS \"" + Definitions.TEAM_NAME + "\"");
        if (!isTeamSchemaActive()) {
            throw new IllegalStateException("Cannot use the team schema. Check PostgreSQL permissions.");
        }
        createTables();
        LOGGER.info("Team schema is ready: {}", Definitions.TEAM_NAME);
    }

    private void createTables() {
        // 1. טבלת חברי הקהילה (אמיתיים, סימולציה 1000, ותרחיש 4 החברים)
        jdbcTemplate.execute("""
            CREATE TABLE IF NOT EXISTS users (
                id BIGSERIAL PRIMARY KEY,
                username VARCHAR(100) NOT NULL UNIQUE,
                display_name VARCHAR(150) NOT NULL,
                password_hash VARCHAR(255) NOT NULL,
                scope VARCHAR(20) NOT NULL DEFAULT 'REAL'
                    CHECK (scope IN ('REAL', 'SIM_1000', 'TEST_4')),
                is_simulated BOOLEAN NOT NULL DEFAULT FALSE,
                created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
            )
        """);

        // 2. טבלת הצעות (עם מועדי פתיחה וסגירה נעולים לפי שעון השרת)
        jdbcTemplate.execute("""
            CREATE TABLE IF NOT EXISTS proposals (
                id BIGSERIAL PRIMARY KEY,
                title VARCHAR(255) NOT NULL,
                description TEXT NOT NULL,
                topic VARCHAR(100) NOT NULL,
                created_by BIGINT NOT NULL REFERENCES users(id),
                opens_at TIMESTAMPTZ NOT NULL,
                closes_at TIMESTAMPTZ NOT NULL,
                scope VARCHAR(20) NOT NULL DEFAULT 'REAL'
                    CHECK (scope IN ('REAL', 'SIM_1000', 'TEST_4')),
                is_simulation BOOLEAN NOT NULL DEFAULT FALSE,
                is_finalized BOOLEAN NOT NULL DEFAULT FALSE,
                created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
                CHECK (closes_at > opens_at)
            )
        """);

        // 3. טבלת האצלה כללית (לכל חבר נציג אחד לכל היותר, לא יכול להאציל לעצמו)
        jdbcTemplate.execute("""
            CREATE TABLE IF NOT EXISTS delegations (
                delegator_id BIGINT PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
                delegate_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
                updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
                CHECK (delegator_id <> delegate_id)
            )
        """);

        // 4. טבלת הצבעות אישיות (קול אחד לכל משתמש בכל הצעה)
        jdbcTemplate.execute("""
            CREATE TABLE IF NOT EXISTS votes (
                proposal_id BIGINT NOT NULL REFERENCES proposals(id) ON DELETE CASCADE,
                user_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
                choice VARCHAR(10) NOT NULL CHECK (choice IN ('FOR', 'AGAINST')),
                updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
                PRIMARY KEY (proposal_id, user_id)
            )
        """);

        // 5. צילום מצב סופי של הצעה סגורה (כדי ששינוי נציג אחרי הסגירה לא ישפיע)
        jdbcTemplate.execute("""
            CREATE TABLE IF NOT EXISTS proposal_snapshots (
                proposal_id BIGINT NOT NULL REFERENCES proposals(id) ON DELETE CASCADE,
                user_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
                effective_choice VARCHAR(15) NOT NULL
                    CHECK (effective_choice IN ('FOR', 'AGAINST', 'ABSTAIN')),
                source_type VARCHAR(15) NOT NULL
                    CHECK (source_type IN ('DIRECT', 'DELEGATED', 'NONE')),
                resolved_by_user_id BIGINT REFERENCES users(id),
                PRIMARY KEY (proposal_id, user_id)
            )
        """);

        // 6. יומן אירועים ללוח החי ולסימולציה
        jdbcTemplate.execute("""
            CREATE TABLE IF NOT EXISTS vote_events (
                id BIGSERIAL PRIMARY KEY,
                proposal_id BIGINT NOT NULL REFERENCES proposals(id) ON DELETE CASCADE,
                actor_user_id BIGINT NOT NULL REFERENCES users(id),
                event_type VARCHAR(30) NOT NULL,
                choice VARCHAR(15),
                affected_votes_delta INTEGER NOT NULL DEFAULT 0,
                description TEXT NOT NULL,
                created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
            )
        """);

        // 7. טבלת האצלה לפי נושא
        jdbcTemplate.execute("""
            CREATE TABLE IF NOT EXISTS topic_delegations (
                delegator_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
                topic VARCHAR(100) NOT NULL,
                delegate_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
                updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
                PRIMARY KEY (delegator_id, topic),
                CHECK (delegator_id <> delegate_id)
            )
        """);

        // 8. חיבורים פעילים. נשמר רק גיבוב של קוד החיבור, לא הקוד עצמו
        jdbcTemplate.execute("""
            CREATE TABLE IF NOT EXISTS user_sessions (
                token_hash CHAR(64) PRIMARY KEY,
                user_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
                created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
                expires_at TIMESTAMPTZ NOT NULL
            )
        """);

        // אינדקסים לביצועים מהירים בסימולציה של 1,000+ חברים
        jdbcTemplate.execute("CREATE INDEX IF NOT EXISTS idx_users_scope ON users(scope)");
        jdbcTemplate.execute("CREATE INDEX IF NOT EXISTS idx_proposals_scope ON proposals(scope)");
        jdbcTemplate.execute("CREATE INDEX IF NOT EXISTS idx_delegations_delegate ON delegations(delegate_id)");
        jdbcTemplate.execute("CREATE INDEX IF NOT EXISTS idx_topic_delegations_delegate ON topic_delegations(delegate_id)");
        jdbcTemplate.execute("CREATE INDEX IF NOT EXISTS idx_votes_proposal ON votes(proposal_id)");
        jdbcTemplate.execute("CREATE INDEX IF NOT EXISTS idx_events_proposal ON vote_events(proposal_id, id)");
    }

    // --- משתמשים ---

    /** מחזיר ריק אם שם המשתמש תפוס, גם כששתי הרשמות מגיעות יחד. */
    public Optional<AppUser> insertUser(String username, String displayName, String passwordHash) {
        return jdbcTemplate.query("""
            INSERT INTO users (username, display_name, password_hash)
            VALUES (?, ?, ?)
            ON CONFLICT (username) DO NOTHING
            RETURNING id, username, display_name, scope
        """, USER_MAPPER, username, displayName, passwordHash).stream().findFirst();
    }

    public Optional<AppUser> findUserByUsername(String username) {
        return jdbcTemplate.query(
                "SELECT id, username, display_name, scope FROM users WHERE username = ?",
                USER_MAPPER, username).stream().findFirst();
    }

    /** חברי הסימולציה אינם אנשים אמיתיים ולכן אי אפשר להתחבר בשמם. */
    public Optional<String> findPasswordHash(String username) {
        return jdbcTemplate.queryForList(
                "SELECT password_hash FROM users WHERE username = ? AND scope <> 'SIM_1000'",
                String.class, username).stream().findFirst();
    }

    // --- חיבורים ---

    public void insertSession(String tokenHash, long userId, Duration length) {
        jdbcTemplate.update("""
            INSERT INTO user_sessions (token_hash, user_id, expires_at)
            VALUES (?, ?, NOW() + ? * INTERVAL '1 second')
        """, tokenHash, userId, length.toSeconds());
    }

    public Optional<AppUser> findUserBySession(String tokenHash) {
        return jdbcTemplate.query("""
            SELECT u.id, u.username, u.display_name, u.scope
            FROM user_sessions s JOIN users u ON u.id = s.user_id
            WHERE s.token_hash = ? AND s.expires_at > NOW()
        """, USER_MAPPER, tokenHash).stream().findFirst();
    }

    public void deleteSession(String tokenHash) {
        jdbcTemplate.update("DELETE FROM user_sessions WHERE token_hash = ?", tokenHash);
    }

    public void deleteExpiredSessions() {
        jdbcTemplate.update("DELETE FROM user_sessions WHERE expires_at <= NOW()");
    }

    // --- הצעות ---

    /** ההצעה נשמרת בקהילה של מי שפרסם אותה. */
    public Proposal insertProposal(AppUser author, String title, String description, String topic,
                                   Instant opensAt, Instant closesAt) {
        Long id = jdbcTemplate.queryForObject("""
            INSERT INTO proposals (title, description, topic, created_by, opens_at, closes_at, scope)
            VALUES (?, ?, ?, ?, ?, ?, ?)
            RETURNING id
        """, Long.class, title, description, topic, author.id(), utc(opensAt), utc(closesAt), author.scope());
        return jdbcTemplate.queryForObject(SELECT_PROPOSAL + " WHERE p.id = ?", PROPOSAL_MAPPER, id);
    }

    public List<Proposal> findProposals(String scope) {
        return jdbcTemplate.query(
                SELECT_PROPOSAL + " WHERE p.scope = ? ORDER BY p.closes_at, p.id", PROPOSAL_MAPPER, scope);
    }

    public Optional<Proposal> findProposal(long id, String scope) {
        return jdbcTemplate.query(
                SELECT_PROPOSAL + " WHERE p.id = ? AND p.scope = ?", PROPOSAL_MAPPER, id, scope)
                .stream().findFirst();
    }

    private static OffsetDateTime utc(Instant instant) {
        return instant.atOffset(ZoneOffset.UTC);
    }

    public boolean isTeamSchemaActive() {
        String schema = jdbcTemplate.queryForObject("SELECT current_schema()", String.class);
        return Definitions.TEAM_NAME.equals(schema);
    }
}