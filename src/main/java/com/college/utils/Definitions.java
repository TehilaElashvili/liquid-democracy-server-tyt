package com.college.utils;

import java.util.List;

public class Definitions {

    public static final String TEAM_NAME = "tyt";

    public static final List<String> TEAM_MEMBERS = List.of(
            "TEHILA ELASHVILI",
            "YANIR KATANOV",
            "TAL DALAL"
    );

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