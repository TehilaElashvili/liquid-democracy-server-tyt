package com.college.responses;

import com.college.models.Choice;

/** איך הקול של המשתמש המחובר נספר, ומה אפשר לעשות. */
public class MyVoteResponse extends BasicResponse {
    private final String source;
    private final Choice choice;
    private final String representative;
    private final String message;
    private final String hint;

    public MyVoteResponse(String source, Choice choice, String representative, String message, String hint) {
        super(true, null);
        this.source = source;
        this.choice = choice;
        this.representative = representative;
        this.message = message;
        this.hint = hint;
    }

    public String getSource() {
        return source;
    }

    public Choice getChoice() {
        return choice;
    }

    public String getRepresentative() {
        return representative;
    }

    public String getMessage() {
        return message;
    }

    public String getHint() {
        return hint;
    }
}
