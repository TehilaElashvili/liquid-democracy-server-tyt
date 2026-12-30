package com.college.services;

import com.college.models.AppUser;
import com.college.utils.DbUtils;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Optional;

/**
 * הרשמה, התחברות וזיהוי המשתמש המחובר.
 * הסיסמה נשמרת כגיבוב BCrypt בלבד, וקוד החיבור נשמר במסד כגיבוב SHA-256,
 * כך שמי שקורא את המסד לא יכול להתחבר בשם אחר.
 */
@Service
public class AuthService {

    public static final Duration SESSION_LENGTH = Duration.ofDays(7);
    private static final int MIN_PASSWORD_LENGTH = 8;
    private static final int MAX_PASSWORD_BYTES = 72; // המגבלה של BCrypt

    private final DbUtils dbUtils;
    private final TallyService tallyService;
    private final TransactionTemplate transaction;
    private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();
    private final SecureRandom random = new SecureRandom();
    private final String dummyHash = passwordEncoder.encode("no-such-user");

    public AuthService(DbUtils dbUtils, TallyService tallyService, TransactionTemplate transaction) {
        this.dbUtils = dbUtils;
        this.tallyService = tallyService;
        this.transaction = transaction;
    }

    /** יוצר משתמש חדש. מחזיר ריק אם שם המשתמש כבר תפוס. */
    public Optional<AppUser> register(String username, String displayName, String password) {
        String cleanUsername = normalize(username);
        String cleanName = displayName == null ? "" : displayName.trim();
        if (!cleanUsername.matches("[a-z0-9_]{3,30}")) {
            throw new IllegalArgumentException("שם המשתמש צריך להכיל 3 עד 30 תווים: אותיות באנגלית, ספרות או קו תחתון.");
        }
        if (cleanUsername.startsWith("sim_") || cleanUsername.startsWith("demo_")) {
            throw new IllegalArgumentException("שמות שמתחילים ב-sim_ או ב-demo_ שמורים להדגמה.");
        }
        if (cleanName.isEmpty() || cleanName.length() > 150) {
            throw new IllegalArgumentException("יש להזין שם לתצוגה, עד 150 תווים.");
        }
        if (password == null || password.length() < MIN_PASSWORD_LENGTH) {
            throw new IllegalArgumentException("הסיסמה צריכה להכיל לפחות " + MIN_PASSWORD_LENGTH + " תווים.");
        }
        if (isTooLong(password)) {
            throw new IllegalArgumentException("הסיסמה ארוכה מדי.");
        }
        String hash = passwordEncoder.encode(password);
        // חבר חדש משנה את מספר בעלי זכות ההצבעה, ולכן גם ההצטרפות מחכה בתור של הקהילה.
        return transaction.execute(status -> {
            tallyService.lockCommunity(DbUtils.REAL);
            Optional<AppUser> user = dbUtils.insertUser(cleanUsername, cleanName, hash);
            if (user.isPresent()) {
                tallyService.openProposals(DbUtils.REAL).forEach(proposal -> tallyService.announce(proposal.id()));
            }
            return user;
        });
    }

    public String hashPassword(String password) {
        return passwordEncoder.encode(password);
    }

    /** מחזיר את המשתמש אם שם המשתמש והסיסמה נכונים. */
    public Optional<AppUser> authenticate(String username, String password) {
        if (password == null || isTooLong(password)) {
            return Optional.empty();
        }
        String cleanUsername = normalize(username);
        Optional<String> hash = dbUtils.findPasswordHash(cleanUsername);
        // בודקים סיסמה גם כשהמשתמש לא קיים, כדי שזמן התגובה לא יחשוף אילו שמות רשומים.
        boolean matches = passwordEncoder.matches(password, hash.orElse(dummyHash));
        return hash.isPresent() && matches ? dbUtils.findUserByUsername(cleanUsername) : Optional.empty();
    }

    /** פותח חיבור חדש ומחזיר את הקוד הסודי שיישמר בעוגיית הדפדפן. */
    public String openSession(long userId) {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        dbUtils.deleteExpiredSessions();
        dbUtils.insertSession(sha256(token), userId, SESSION_LENGTH);
        return token;
    }

    public Optional<AppUser> findLoggedInUser(String token) {
        return token == null || token.isEmpty() ? Optional.empty() : dbUtils.findUserBySession(sha256(token));
    }

    public void closeSession(String token) {
        if (token != null && !token.isEmpty()) {
            dbUtils.deleteSession(sha256(token));
        }
    }

    private static String normalize(String username) {
        return username == null ? "" : username.trim().toLowerCase(Locale.ROOT);
    }

    private static boolean isTooLong(String password) {
        return password.getBytes(StandardCharsets.UTF_8).length > MAX_PASSWORD_BYTES;
    }

    private static String sha256(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
