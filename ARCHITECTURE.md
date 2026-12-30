# ארכיטקטורת המערכת: דמוקרטיה נזילה

צוות **tyt**: Tehila Elashvili, Yanir Katanov, Tal Dalal

המסמך מתאר את המערכת כולה, ולכן אותו מסמך נמצא [במאגר השרת](https://github.com/TehilaElashvili/liquid-democracy-server-tyt) ו[במאגר האתר](https://github.com/TehilaElashvili/liquid-democracy-client-tyt). כשמשנים אותו, מעדכנים את שניהם.

## המערכת במבט אחד

למערכת שלושה חלקים. האתר מציג ושולח בקשות, השרת מחליט, והמסד שומר.

```mermaid
flowchart LR
    User(["משתמש"]) --> Client
    Client["אתר<br/>React + Vite<br/>פורט 5173"]
    Server["שרת<br/>Spring Boot<br/>פורט 8080"]
    DB[("PostgreSQL<br/>סכמה tyt")]
    Client -->|"בקשות HTTP"| Server
    Server -->|"לוח חי, SSE"| Client
    Server -->|"SQL"| DB
```

| חלק | אחראי על | לא אחראי על |
| --- | --- | --- |
| אתר | מסכים, טפסים, הצגת הלוח החי | הרשאות, ספירה, קביעה אם הצבעה פתוחה |
| שרת | זהות, כללי ההצבעה, ספירה, שעון, סימולציה | עיצוב ותצוגה |
| מסד | שמירת הנתונים ואכיפת כללים בסיסיים, כמו קול אחד לחבר בהצעה | חישוב התוצאה |

**העיקרון המרכזי:** השרת לא סומך על האתר. גם אם מישהו ישלח בקשה בלי האתר, אותם כללים יחולו עליו.

## צד השרת

השרת כתוב ב-Java וב-Spring Boot ומחולק לשכבות. בקשה עוברת בהן מלמעלה למטה.

```mermaid
flowchart TB
    Auth["AuthInterceptor<br/>מי המשתמש?"]
    subgraph Controllers["Controllers: קבלת בקשות"]
        AC["AuthController"]
        PC["ProposalController"]
        VC["VotingController"]
        GC["GeneralController"]
        SC["SimulationController"]
    end
    subgraph Services["Services: הכללים"]
        AS["AuthService"]
        PS["ProposalService"]
        VS["VotingService"]
        DS["DelegationService"]
        SS["SimulationService"]
        TS["TallyService + VoteCounter"]
        BB["BoardBroadcaster"]
    end
    DU["DbUtils: גישה לנתונים"]
    DB[("PostgreSQL")]
    Auth --> Controllers
    AC --> AS
    PC --> PS
    VC --> VS
    VC --> BB
    GC --> DS
    SC --> SS
    SS --> VS
    SS --> DS
    AS --> TS
    VS --> TS
    DS --> TS
    TS -->|"הלוח השתנה"| BB
    Services --> DU --> DB
```

| רכיב | תפקיד |
| --- | --- |
| `AuthInterceptor` | מזהה את המשתמש לפי עוגיית החיבור. כל נתיב מוגן, חוץ מרשימה קצרה של נתיבים פתוחים. |
| `AuthService` | הרשמה, התחברות וחיבורים. סיסמאות נשמרות מגובבות ב-BCrypt. |
| `ProposalService` | פרסום הצעות ובדיקת המועדים. |
| `VotingService` | הצבעה, ביטול, הלוח ו"הקול שלי". |
| `DelegationService` | בחירת נציג וביטולו, ומניעת מעגלים. |
| `TallyService` | נעילת הקהילה, תוצאה סופית ורישום אירועים. |
| `VoteCounter` | כללי הספירה בלבד, בלי מסד ובלי שעון, ולכן קל לבדוק אותם. |
| `SimulationService` | תכנון הפעולות של החברים המדומים והרצתן. |
| `BoardBroadcaster` | שליחת הלוח לכל הצופים. |
| `BackgroundJobs` | פעולות לפי שעון: סגירת הצעות, הרצת סימולציה ועדכון הצופים. |
| `DbUtils` | יצירת הטבלאות ורוב השאילתות. חלק משאילתות ההאצלה נמצאות ב-`DelegationService`. |

### הנתיבים

| פעולה | נתיב |
| --- | --- |
| הרשמה, כניסה, יציאה, מי אני | `POST /register`, `POST /login`, `POST /logout`, `GET /me` |
| הצעות | `GET /proposals`, `GET /proposals/{id}`, `POST /proposals` |
| הצבעה וביטול | `PUT /proposals/{id}/vote`, `DELETE /proposals/{id}/vote` |
| לוח, לוח חי, הקול שלי | `GET /proposals/{id}/board`, `/live`, `/my-vote` |
| חברים ונציג כללי | `GET /members`, `POST /delegate-general`, `DELETE /delegate-general` |
| נציג לנושא | `POST /delegate-topic`, `DELETE /delegate-topic` |
| מסלול הקול | `GET /trace-vote-path` |
| סימולציה ותרחיש | `POST /simulations`, `POST /simulations/four-members` |
| פרטי הצוות | `GET /get-system-info`, `GET /get-team-members` |

## צד הלקוח

האתר כתוב ב-React. `App.jsx` בודק אם יש חיבור פעיל ובוחר מסך לפי הכתובת שאחרי ה-`#`.

```mermaid
flowchart TB
    App["App.jsx"]
    App -->|"לא מחובר"| Login["Login.jsx<br/>הרשמה וכניסה"]
    App -->|"מסך ראשי"| Proposals["Proposals.jsx<br/>רשימת הצעות"]
    App -->|"מסך ראשי"| Dashboard["Dashboard.jsx<br/>פרטי הצוות"]
    App -->|"הצבעה"| Page["ProposalPage.jsx<br/>לוח, הקול שלי, אירועים"]
    App -->|"נציג"| Delegate["DelegatePage.jsx<br/>הנציג שלי"]
    Proposals --> New["NewProposal.jsx<br/>הצעה או סימולציה"]
    Page --> Board["useBoard.js<br/>חיבור חי"]
    Login --> Http["server.js<br/>Axios"]
    Proposals --> Http
    Dashboard -.->|"נתונים דרך App"| App
    New --> Http
    Page --> Http
    Delegate --> Http
    Board --> Http
```

- **`server.js`** מרכז את כתובת השרת, שליחת העוגייה והודעות השגיאה.
- **`useBoard.js`** פותח את החיבור החי, מתחבר שוב אם הוא נופל ומתעלם מלוח ישן שהגיע באיחור.
- **מצב המסכים** נשמר ב-`useState`. אין ספריית ניהול מצב, כי כל מסך טוען את הנתונים שלו מהשרת.
- **קישורים:** לכל הצבעה יש כתובת קבועה, למשל `#proposal/12`.

## הנתונים

```mermaid
erDiagram
    users ||--o{ user_sessions : "מחובר"
    users ||--o{ proposals : "מפרסם"
    users ||--o| delegations : "נציג כללי"
    users ||--o{ topic_delegations : "נציג לנושא"
    users ||--o{ votes : "מצביע"
    proposals ||--o{ votes : "מקבלת"
    proposals ||--o{ proposal_snapshots : "תוצאה סופית"
    proposals ||--o{ vote_events : "יומן"
    proposals ||--o{ simulation_actions : "פעולות מתוכננות"
```

| טבלה | מה נשמר |
| --- | --- |
| `users` | החברים, והקהילה של כל אחד בעמודה `scope` |
| `user_sessions` | גיבוב של קוד החיבור ומועד התפוגה, 7 ימים |
| `proposals` | תוכן, נושא, מועד פתיחה ומועד סגירה |
| `delegations`, `topic_delegations` | נציג כללי אחד, ונציג אחד לכל נושא |
| `votes` | הצבעות אישיות בלבד. המפתח הוא הצעה וחבר, ולכן אין קול כפול. |
| `proposal_snapshots` | הקול הסופי של כל חבר ברגע הסגירה |
| `vote_events` | מה קרה, כמה קולות הושפעו והספירה אחרי האירוע |
| `simulation_actions` | הפעולות המתוכננות של החברים המדומים |

יש שלוש קהילות נפרדות: `REAL` לחברים אמיתיים, `SIM_1000` לסימולציה ו-`TEST_4` לתרחיש ארבעת החברים. אי אפשר להצביע או לבחור נציג בין קהילות.

## מה קורה כשמצביעים

```mermaid
sequenceDiagram
    actor U as מצביע
    participant C as אתר
    participant S as שרת
    participant D as PostgreSQL
    participant V as צופים
    U->>C: לחיצה על להצביע בעד
    C->>S: PUT vote עם עוגיית החיבור
    S->>D: זיהוי המשתמש
    S->>D: פתיחת טרנזקציה ונעילת הקהילה
    S->>S: בדיקה שההצבעה פתוחה לפי שעון השרת
    S->>D: שמירת הקול ורישום האירוע
    S->>D: סיום הטרנזקציה
    S-->>C: מצב הקול שלי
    S-->>V: לוח מלא ומעודכן
```

### איך סופרים

לכל חבר השרת מחפש קול לפי הסדר:

1. הצבעה אישית.
2. אם אין, הנציג לנושא של ההצעה.
3. אם אין, הנציג הכללי.

כשעוברים לנציג, חוזרים על אותם שלבים אצלו. שרשרת שנגמרת בלי הצבעה לא נספרת. לכל חבר יש תוצאה אחת, ולכן הוא נספר פעם אחת.

### איך הצבעה נסגרת

המצב של הצעה (מתוכננת, פתוחה או סגורה) מחושב מהמועדים ומשעון השרת. אחרי הסגירה השרת שומר את הקול הסופי של כל חבר. לפני כל שינוי בקהילה הוא סוגר קודם הצעות שזמנן עבר, ולכן שינוי מאוחר לא משפיע גם אם השרת היה כבוי ברגע הסגירה.

## החלטות מרכזיות

| החלטה | החלופה | למה בחרנו כך | המחיר |
| --- | --- | --- | --- |
| חיבור שמור במסד | אסימון חתום, JWT | אפשר לבטל חיבור מיד, ואין מפתח סודי | שאילתה בכל בקשה מוגנת |
| עדכון חי ב-SSE | בקשה חוזרת או WebSocket | הצופה רק מקבל, והדפדפן מתחבר שוב לבד | חיבור פתוח לכל צופה |
| נעילת הקהילה בכל שינוי | נעילת שורות בודדות | שתי האצלות יחד לא יוצרות מעגל | שינויים באותה קהילה מחכים זה לזה |
| שמירת התוצאה בסגירה | חישוב מחדש בכל צפייה | שינוי נציג אחרי הסגירה לא משנה תוצאה | שורה לכל חבר בכל הצעה |
| סימולציה דרך אותם שירותים | עדכון ישיר של הטבלאות | הסימולציה עוברת את אותם כללים | איטי יותר מכתיבה ישירה |

הבחירה ב-SSE ממתינה לאישור כל הצוות. הפרטים ב-`AI_LOG.md` שבמאגר השרת.

## אבטחה ופרטיות

- הזהות נלקחת רק מהחיבור, אף פעם לא ממספר משתמש שנשלח בבקשה.
- קוד JavaScript לא יכול לקרוא את עוגיית החיבור (`HttpOnly`), והיא לא נשלחת מאתרים אחרים (`SameSite=Strict`).
- סיסמת המסד נמצאת במשתנה סביבה ולא בקוד.
- ביומן של הצבעה אמיתית אין שמות או בחירות אישיות.

## מגבלות ידועות

- הצופים רשומים בזיכרון של שרת אחד. כמה שרתים במקביל ידרשו מנגנון משותף.
- אין הגבלה על מספר ניסיונות ההתחברות.

## איפה ההרחבות משתלבות

| הרחבה | מה יש | מה חסר |
| --- | --- | --- |
| האצלה לפי נושא | טבלה, נתיבים ובדיקות בשרת | מסך באתר |
| המסלול של הקול שלי | `GET /trace-vote-path` | מסך ובדיקה אוטומטית |
| זיהוי הצעות דומות | טופס הפרסום ב-`NewProposal.jsx` | לוגיקה בשרת ותצוגה בטופס |
| מפת האצלות אינטראקטיבית | טבלאות ההאצלה | נתיב בשרת ומסך |
