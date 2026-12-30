package com.college.utils;

import java.util.List;

public class Definitions {

    public static final String TEAM_NAME = "tyt";

    public static final List<String> TEAM_MEMBERS = List.of(
            "Tehila Elashvili",
            "Yanir Katanov",
            "Tal Dalal"
    );

    // רשימה קבועה, כדי שהצעה ונציג לנושא ישתמשו תמיד באותו שם נושא בדיוק.
    public static final List<String> TOPICS = List.of(
            "תחבורה",
            "לימודים",
            "תרבות ואירועים",
            "קמפוס ושירותים",
            "תקציב",
            "אחר"
    );

    // סיסמת ארבעת משתמשי ההדגמה. היא גלויה בכוונה ומופיעה ב-README. הם מבודדים מהקהילה האמיתית.
    public static final String DEMO_PASSWORD = "tyt-demo-arbaa-haverim";

    /** שם הסכמה. בבדיקות אפשר להחליף אותו רק לשם שמתחיל בשם הצוות, למשל tyt_test. */
    public static String schema(String override) {
        if (override == null || override.isBlank()) {
            return TEAM_NAME;
        }
        if (!override.matches(TEAM_NAME + "_[a-z0-9_]{1,30}")) {
            throw new IllegalArgumentException("app.schema must start with " + TEAM_NAME + "_");
        }
        return override;
    }

    public static void validateTeam() {
        if (TEAM_NAME == null || !TEAM_NAME.matches("[a-z][a-z0-9_]{0,62}")
                || TEAM_NAME.equals("public") || TEAM_NAME.equals("information_schema")
                || TEAM_NAME.startsWith("pg_")) {
            throw new IllegalArgumentException(
                    "Invalid TEAM_NAME. Choose a unique lowercase team name, for example team_orbit.");
        }
        if (TEAM_MEMBERS.size() < 2 || TEAM_MEMBERS.size() > 4) {
            throw new IllegalArgumentException("TEAM_MEMBERS must contain 2 to 4 names.");
        }
        for (String name : TEAM_MEMBERS) {
            if (name.isBlank()) {
                throw new IllegalArgumentException("A name in TEAM_MEMBERS is blank.");
            }
        }
    }
}