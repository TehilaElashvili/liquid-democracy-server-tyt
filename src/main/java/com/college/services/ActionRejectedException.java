package com.college.services;

/** פעולה שכללי ההצבעה לא מאפשרים. ההודעה מיועדת למשתמש. */
public class ActionRejectedException extends IllegalStateException {
    private final int errorCode;

    public ActionRejectedException(int errorCode, String message) {
        super(message);
        this.errorCode = errorCode;
    }

    public int errorCode() {
        return errorCode;
    }
}
