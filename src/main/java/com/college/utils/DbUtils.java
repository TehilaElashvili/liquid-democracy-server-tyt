package com.college.utils;

import com.college.models.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.ResultSetExtractor;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Component
@Order(1)
public class DbUtils implements ApplicationRunner {

    public static final String REAL = "REAL";
    public static final String SIM_1000 = "SIM_1000";
    public static final String TEST_4 = "TEST_4";

    private static final Logger LOGGER = LoggerFactory.getLogger(DbUtils.class);
    private static final RowMapper<AppUser> USER_MAPPER = (row, index) -> new AppUser(
            row.getLong("id"), row.getString("username"),
            row.getString("display_name"), row.getString("scope"));
    private static final RowMapper<Proposal> PROPOSAL_MAPPER = (row, index) -> new Proposal(
            row.getLong("id"), row.getString("title"), row.getString("description"),
            row.getString("topic"), row.getString("author_name"),
            row.getObject("opens_at", OffsetDateTime.class).toInstant(),
            row.getObject("closes_at", OffsetDateTime.class).toInstant(),
            row.getObject("created_at", OffsetDateTime.class).toInstant(),
            row.getLong("created_by"), row.getString("scope"),
            row.getBoolean("is_simulation"), row.getBoolean("is_finalized"));
    private static final String SELECT_PROPOSAL = """
            SELECT p.id, p.title, p.description, p.topic, u.display_name AS author_name,
                   p.opens_at, p.closes_at, p.created_at,
                   p.created_by, p.scope, p.is_simulation, p.is_finalized
            FROM proposals p JOIN users u ON u.id = p.created_by
        """;
    private final JdbcTemplate jdbcTemplate;
    private final String schema;

    public DbUtils(JdbcTemplate jdbcTemplate, @Value("${app.schema:}") String schema) {
        this.jdbcTemplate = jdbcTemplate;
        this.schema = Definitions.schema(schema);
    }

    @Override
    public void run(ApplicationArguments args) {
        jdbcTemplate.execute("CREATE SCHEMA IF NOT EXISTS \"" + schema + "\"");
        if (!isTeamSchemaActive()) {
            throw new IllegalStateException("Cannot use the team schema. Check PostgreSQL permissions.");
        }
        createTables();
        LOGGER.info("Team schema is ready: {}", schema);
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

        // 9. הספירה אחרי כל אירוע, כדי להסביר מה השתנה. נוספת לטבלה קיימת בלי לפגוע בנתונים
        jdbcTemplate.execute("""
            ALTER TABLE vote_events
                ADD COLUMN IF NOT EXISTS total_for INTEGER NOT NULL DEFAULT 0,
                ADD COLUMN IF NOT EXISTS total_against INTEGER NOT NULL DEFAULT 0,
                ADD COLUMN IF NOT EXISTS uncounted INTEGER NOT NULL DEFAULT 0,
                ADD COLUMN IF NOT EXISTS delta_for INTEGER NOT NULL DEFAULT 0,
                ADD COLUMN IF NOT EXISTS delta_against INTEGER NOT NULL DEFAULT 0,
                ADD COLUMN IF NOT EXISTS expected_result VARCHAR(30)
        """);

        // 10. הפעולות המתוכננות של החברים המדומים
        jdbcTemplate.execute("""
            CREATE TABLE IF NOT EXISTS simulation_actions (
                id BIGSERIAL PRIMARY KEY,
                proposal_id BIGINT NOT NULL REFERENCES proposals(id) ON DELETE CASCADE,
                run_at TIMESTAMPTZ NOT NULL,
                actor_user_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
                action_type VARCHAR(20) NOT NULL
                    CHECK (action_type IN ('VOTE', 'CANCEL_VOTE', 'DELEGATE', 'REMOVE_DELEGATE')),
                choice VARCHAR(10) CHECK (choice IN ('FOR', 'AGAINST')),
                delegate_id BIGINT REFERENCES users(id) ON DELETE CASCADE,
                expected_result VARCHAR(30),
                is_done BOOLEAN NOT NULL DEFAULT FALSE
            )
        """);
        jdbcTemplate.execute("""
            CREATE INDEX IF NOT EXISTS idx_simulation_actions_due
            ON simulation_actions(run_at, id) WHERE NOT is_done
        """);
        jdbcTemplate.execute("""
            CREATE INDEX IF NOT EXISTS idx_proposals_not_finalized
            ON proposals(scope, closes_at) WHERE NOT is_finalized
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

    public Proposal insertProposal(long authorId, String title, String description, String topic,
                                   Instant opensAt, Instant closesAt, String scope, boolean simulation) {
        Long id = jdbcTemplate.queryForObject("""
            INSERT INTO proposals (title, description, topic, created_by, opens_at, closes_at, scope, is_simulation)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?)
            RETURNING id
        """, Long.class, title, description, topic, authorId, utc(opensAt), utc(closesAt), scope, simulation);
        return jdbcTemplate.queryForObject(SELECT_PROPOSAL + " WHERE p.id = ?", PROPOSAL_MAPPER, id);
    }

    public List<Proposal> findVisibleProposals(String scope) {
        return jdbcTemplate.query(SELECT_PROPOSAL + " WHERE p.scope = ? OR p.is_simulation ORDER BY p.closes_at, p.id",
                PROPOSAL_MAPPER, scope);
    }

    public List<Proposal> findOpenProposals(String scope, Instant now) {
        return jdbcTemplate.query(
                SELECT_PROPOSAL + " WHERE p.scope = ? AND p.opens_at <= ? AND p.closes_at > ? ORDER BY p.id",
                PROPOSAL_MAPPER, scope, utc(now), utc(now));
    }

    /** הצעות שזמנן הסתיים והתוצאה הסופית שלהן עוד לא נשמרה. */
    public List<Proposal> findDueProposals(String scope, Instant now) {
        return jdbcTemplate.query(
                SELECT_PROPOSAL + " WHERE p.scope = ? AND NOT p.is_finalized AND p.closes_at <= ? ORDER BY p.closes_at",
                PROPOSAL_MAPPER, scope, utc(now));
    }

    public boolean hasUnclosedProposal(String scope, Instant now) {
        return Boolean.TRUE.equals(jdbcTemplate.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM proposals WHERE scope = ? AND closes_at > ?)",
                Boolean.class, scope, utc(now)));
    }

    public Optional<Proposal> findProposal(long id) {
        return jdbcTemplate.query(SELECT_PROPOSAL + " WHERE p.id = ?", PROPOSAL_MAPPER, id).stream().findFirst();
    }

    public Optional<Proposal> findProposal(long id, String scope) {
        return jdbcTemplate.query(
                SELECT_PROPOSAL + " WHERE p.id = ? AND p.scope = ?", PROPOSAL_MAPPER, id, scope)
                .stream().findFirst();
    }

    public void markFinalized(long proposalId) {
        jdbcTemplate.update("UPDATE proposals SET is_finalized = TRUE WHERE id = ?", proposalId);
    }

    // --- הצבעה וספירה ---

    /** נעילה עד סוף הטרנזקציה. פעולות באותה קהילה מחכות זו לזו, וקהילות שונות לא מפריעות זו לזו. */
    public void lockCommunity(String scope) {
        jdbcTemplate.query("SELECT pg_advisory_xact_lock(hashtext(?))",
                (ResultSetExtractor<Void>) rows -> null, schema + ":" + scope);
    }

    public List<Long> findMemberIds(String scope) {
        return jdbcTemplate.queryForList("SELECT id FROM users WHERE scope = ? ORDER BY id", Long.class, scope);
    }

    public Map<Long, Choice> findVotes(long proposalId) {
        Map<Long, Choice> votes = new HashMap<>();
        jdbcTemplate.query("SELECT user_id, choice FROM votes WHERE proposal_id = ?",
                row -> { votes.put(row.getLong(1), Choice.valueOf(row.getString(2))); }, proposalId);
        return votes;
    }

    public Map<Long, Long> findGeneralDelegates(String scope) {
        Map<Long, Long> delegates = new HashMap<>();
        jdbcTemplate.query("""
            SELECT d.delegator_id, d.delegate_id
            FROM delegations d JOIN users u ON u.id = d.delegator_id WHERE u.scope = ?
        """, row -> { delegates.put(row.getLong(1), row.getLong(2)); }, scope);
        return delegates;
    }

    public Map<Long, Long> findTopicDelegates(String scope, String topic) {
        Map<Long, Long> delegates = new HashMap<>();
        jdbcTemplate.query("""
            SELECT d.delegator_id, d.delegate_id
            FROM topic_delegations d JOIN users u ON u.id = d.delegator_id WHERE u.scope = ? AND d.topic = ?
        """, row -> { delegates.put(row.getLong(1), row.getLong(2)); }, scope, topic);
        return delegates;
    }

    public void upsertVote(long proposalId, long userId, Choice choice) {
        jdbcTemplate.update("""
            INSERT INTO votes (proposal_id, user_id, choice) VALUES (?, ?, ?)
            ON CONFLICT (proposal_id, user_id) DO UPDATE SET choice = EXCLUDED.choice, updated_at = NOW()
        """, proposalId, userId, choice.name());
    }

    public void deleteVote(long proposalId, long userId) {
        jdbcTemplate.update("DELETE FROM votes WHERE proposal_id = ? AND user_id = ?", proposalId, userId);
    }

    public void insertSnapshots(long proposalId, Map<Long, Resolution> results) {
        jdbcTemplate.batchUpdate("""
            INSERT INTO proposal_snapshots (proposal_id, user_id, effective_choice, source_type, resolved_by_user_id)
            VALUES (?, ?, ?, ?, ?)
        """, results.entrySet(), 500, (statement, entry) -> {
            Resolution result = entry.getValue();
            statement.setLong(1, proposalId);
            statement.setLong(2, entry.getKey());
            statement.setString(3, result.choice() == null ? "ABSTAIN" : result.choice().name());
            statement.setString(4, result.source().name());
            statement.setObject(5, result.resolvedBy(), java.sql.Types.BIGINT);
        });
    }

    public Map<Long, Resolution> findSnapshots(long proposalId) {
        Map<Long, Resolution> results = new HashMap<>();
        jdbcTemplate.query("""
            SELECT user_id, effective_choice, source_type, resolved_by_user_id
            FROM proposal_snapshots WHERE proposal_id = ?
        """, row -> {
            String choice = row.getString("effective_choice");
            results.put(row.getLong("user_id"), new Resolution(
                    choice.equals("ABSTAIN") ? null : Choice.valueOf(choice),
                    Resolution.Source.valueOf(row.getString("source_type")),
                    row.getObject("resolved_by_user_id", Long.class)));
        }, proposalId);
        return results;
    }

    public void insertEvent(long proposalId, long actorId, EventType type, Choice choice, int affected,
                            String description, Tally after, int deltaFor, int deltaAgainst, Instant time) {
        jdbcTemplate.update("""
            INSERT INTO vote_events (proposal_id, actor_user_id, event_type, choice, affected_votes_delta, description,
                                     total_for, total_against, uncounted, delta_for, delta_against, created_at)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
        """, proposalId, actorId, type.name(), choice == null ? null : choice.name(), affected, description,
                after.totalFor(), after.totalAgainst(), after.uncounted(), deltaFor, deltaAgainst, utc(time));
    }

    /** האירועים האחרונים, מהחדש לישן. בלי showPeople לא נשלחים שמות ובחירות. */
    public List<VoteEvent> findEvents(long proposalId, int limit, boolean showPeople) {
        return jdbcTemplate.query("""
            SELECT e.*, u.display_name FROM vote_events e JOIN users u ON u.id = e.actor_user_id
            WHERE e.proposal_id = ? ORDER BY e.id DESC LIMIT ?
        """, (row, index) -> {
            String choice = showPeople ? row.getString("choice") : null;
            return new VoteEvent(row.getLong("id"), EventType.valueOf(row.getString("event_type")),
                    showPeople ? row.getString("display_name") : null,
                    choice == null ? null : Choice.valueOf(choice),
                    row.getInt("affected_votes_delta"), row.getString("description"),
                    row.getInt("total_for"), row.getInt("total_against"), row.getInt("uncounted"),
                    row.getInt("delta_for"), row.getInt("delta_against"), row.getString("expected_result"),
                    row.getObject("created_at", OffsetDateTime.class).toInstant());
        }, proposalId, limit);
    }

    public long findLastEventId(long proposalId) {
        Long id = jdbcTemplate.queryForObject(
                "SELECT COALESCE(MAX(id), 0) FROM vote_events WHERE proposal_id = ?", Long.class, proposalId);
        return id == null ? 0 : id;
    }

    public void setExpectedResult(long eventId, String expected) {
        jdbcTemplate.update("UPDATE vote_events SET expected_result = ? WHERE id = ?", expected, eventId);
    }

    // --- קהילה ונציגים ---

    public Optional<AppUser> findUser(long id) {
        return jdbcTemplate.query("SELECT id, username, display_name, scope FROM users WHERE id = ?",
                USER_MAPPER, id).stream().findFirst();
    }

    public String findDisplayName(long id) {
        return findUser(id).map(AppUser::displayName).orElse(null);
    }

    public List<AppUser> findMembers(String scope) {
        return jdbcTemplate.query(
                "SELECT id, username, display_name, scope FROM users WHERE scope = ? ORDER BY display_name, id",
                USER_MAPPER, scope);
    }

    // --- קהילות מדומות ---

    public void insertDemoUser(String username, String displayName, String passwordHash, String scope) {
        jdbcTemplate.update("""
            INSERT INTO users (username, display_name, password_hash, scope, is_simulated)
            VALUES (?, ?, ?, ?, TRUE) ON CONFLICT (username) DO NOTHING
        """, username, displayName, passwordHash, scope);
    }

    public void insertSimulatedUsers(List<String> displayNames) {
        // '!' אינו גיבוב תקין, ולכן שום סיסמה לא מתאימה לו.
        jdbcTemplate.batchUpdate("""
            INSERT INTO users (username, display_name, password_hash, scope, is_simulated)
            VALUES ('sim_' || ?, ?, '!', 'SIM_1000', TRUE) ON CONFLICT (username) DO NOTHING
        """, java.util.stream.IntStream.range(0, displayNames.size())
                .mapToObj(i -> new Object[]{String.format("%04d", i + 1), displayNames.get(i)}).toList());
    }

    public void replaceDelegations(String scope, Map<Long, Long> delegates) {
        for (String table : List.of("delegations", "topic_delegations")) {
            jdbcTemplate.update("DELETE FROM " + table
                    + " WHERE delegator_id IN (SELECT id FROM users WHERE scope = ?)", scope);
        }
        jdbcTemplate.batchUpdate("INSERT INTO delegations (delegator_id, delegate_id) VALUES (?, ?)",
                delegates.entrySet().stream()
                        .map(entry -> new Object[]{entry.getKey(), entry.getValue()}).toList());
    }

    public void insertSimulationActions(List<SimulationAction> actions) {
        jdbcTemplate.batchUpdate("""
            INSERT INTO simulation_actions
                (proposal_id, run_at, actor_user_id, action_type, choice, delegate_id, expected_result)
            VALUES (?, ?, ?, ?, ?, ?, ?)
        """, actions, 500, (statement, action) -> {
            statement.setLong(1, action.proposalId());
            statement.setObject(2, utc(action.runAt()));
            statement.setLong(3, action.actorId());
            statement.setString(4, action.type().name());
            statement.setString(5, action.choice() == null ? null : action.choice().name());
            statement.setObject(6, action.delegateId(), java.sql.Types.BIGINT);
            statement.setString(7, action.expected());
        });
    }

    public List<SimulationAction> findDueActions(Instant now, int limit) {
        return jdbcTemplate.query("""
            SELECT * FROM simulation_actions WHERE NOT is_done AND run_at <= ? ORDER BY run_at, id LIMIT ?
        """, (row, index) -> new SimulationAction(row.getLong("id"), row.getLong("proposal_id"),
                row.getObject("run_at", OffsetDateTime.class).toInstant(), row.getLong("actor_user_id"),
                SimulationAction.Type.valueOf(row.getString("action_type")),
                row.getString("choice") == null ? null : Choice.valueOf(row.getString("choice")),
                row.getObject("delegate_id", Long.class), row.getString("expected_result")), utc(now), limit);
    }

    public void markActionDone(long actionId) {
        jdbcTemplate.update("UPDATE simulation_actions SET is_done = TRUE WHERE id = ?", actionId);
    }

    private static OffsetDateTime utc(Instant instant) {
        return instant.atOffset(ZoneOffset.UTC);
    }

    public boolean isTeamSchemaActive() {
        return schema.equals(jdbcTemplate.queryForObject("SELECT current_schema()", String.class));
    }
}