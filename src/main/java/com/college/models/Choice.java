package com.college.models;

public enum Choice {
    FOR("בעד"), AGAINST("נגד");

    private final String label;

    Choice(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
