package com.college.services;

import com.college.utils.DbUtils;
import com.college.utils.Definitions;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.*;

/** יוצר בהפעלה הראשונה את 1,000 החברים המדומים ואת ארבעת חברי תרחיש הבדיקה. */
@Component
@Order(2)
public class DemoCommunity implements ApplicationRunner {

    public static final int SIZE = 1000;
    static final int LEADERS = 20;   // לא מאצילים לאף אחד
    static final int CONNECTORS = 100; // מאצילים למובילים ומייצגים אחרים, ולכן יוצרים שרשראות

    private static final String[] FIRST_NAMES = {
            "נועם", "מאיה", "איתי", "תמר", "אורי", "שירה", "יונתן", "רוני", "עידו", "הילה",
            "דניאל", "מיכל", "גיא", "ליאור", "עדי", "אסף", "רותם", "יובל", "ענבר", "שחר",
            "אלון", "גל", "נטע", "עמית", "ספיר", "אביב", "הדר", "רועי", "יערה", "טליה",
            "ברק", "סתיו", "אריאל", "כרמל", "ניר", "דנה", "אמיר", "לינוי", "עופר", "ורד"};
    private static final String[] LAST_NAMES = {
            "כהן", "לוי", "מזרחי", "פרץ", "ביטון", "דהן", "אברהם", "פרידמן", "אזולאי", "כץ",
            "גבאי", "חדד", "עמר", "אוחיון", "שפירא", "בן דוד", "רוזנברג", "סויסה", "מלכה", "אשכנזי",
            "ברק", "שרון", "גולן", "חן", "נחום", "סגל", "טל", "קפלן", "רביבו", "הראל",
            "וקנין", "זוהר", "אלון", "שלום", "גרוס"};

    private final DbUtils dbUtils;
    private final AuthService authService;

    public DemoCommunity(DbUtils dbUtils, AuthService authService) {
        this.dbUtils = dbUtils;
        this.authService = authService;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (dbUtils.findMemberIds(DbUtils.SIM_1000).size() < SIZE) {
            List<String> names = new ArrayList<>();
            for (String last : LAST_NAMES) {
                for (String first : FIRST_NAMES) {
                    names.add(first + " " + last);
                }
            }
            Collections.shuffle(names, new Random(2026)); // אותו סדר בכל מחשב, וכל שם מופיע פעם אחת
            dbUtils.insertSimulatedUsers(names.subList(0, SIZE));
        }
        if (dbUtils.findMemberIds(DbUtils.TEST_4).size() < 4) {
            String hash = authService.hashPassword(Definitions.DEMO_PASSWORD);
            dbUtils.insertDemoUser("demo_noa", "נועה", hash, DbUtils.TEST_4);
            dbUtils.insertDemoUser("demo_omer", "עומר", hash, DbUtils.TEST_4);
            dbUtils.insertDemoUser("demo_yael", "יעל", hash, DbUtils.TEST_4);
            dbUtils.insertDemoUser("demo_dani", "דני", hash, DbUtils.TEST_4);
        }
    }

    /**
     * רשת ההאצלות שכל סימולציה מתחילה ממנה.
     * כל חבר מאציל רק למי שנמצא לפניו ברשימה, ולכן אין בה מעגלים.
     */
    static Map<Long, Long> startingDelegations(List<Long> members) {
        Random random = new Random(464);
        Map<Long, Long> delegates = new LinkedHashMap<>();
        for (int i = LEADERS; i < members.size(); i++) {
            double kind = random.nextDouble();
            int delegate;
            if (i < LEADERS + CONNECTORS) {
                delegate = kind < 0.85 ? popular(random, LEADERS) : -1;
            } else if (kind < 0.30) {
                delegate = popular(random, LEADERS);
            } else if (kind < 0.65) {
                delegate = LEADERS + random.nextInt(CONNECTORS);
            } else if (kind < 0.75) {
                delegate = random.nextInt(i);
            } else {
                delegate = -1; // בלי נציג
            }
            if (delegate >= 0) {
                delegates.put(members.get(i), members.get(delegate));
            }
        }
        return delegates;
    }

    /** מעדיף את הראשונים, כדי שיהיו נציגים שמייצגים הרבה חברים ואחרים שמייצגים מעט. */
    private static int popular(Random random, int bound) {
        return (int) (bound * Math.pow(random.nextDouble(), 2));
    }
}
