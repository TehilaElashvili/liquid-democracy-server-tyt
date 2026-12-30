package com.college.responses;

/** תשובת שגיאה עם הסבר שאפשר להציג למשתמש. */
public class ErrorResponse extends BasicResponse {
    public static final int INVALID_INPUT = 10;
    public static final int USERNAME_TAKEN = 11;
    public static final int WRONG_CREDENTIALS = 12;
    public static final int NOT_LOGGED_IN = 13;
    public static final int NOT_FOUND = 14;
    public static final int VOTING_NOT_OPEN = 15;
    public static final int SIMULATION_RUNNING = 16;
    public static final int WATCH_ONLY = 17;

    private final String message;

    public ErrorResponse(int errorCode, String message) {
        super(false, errorCode);
        this.message = message;
    }

    public String getMessage() {
        return message;
    }
}
