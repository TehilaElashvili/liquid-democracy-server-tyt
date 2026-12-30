package com.college.models;

import java.util.Collection;

public record Tally(int directFor, int directAgainst, int totalFor, int totalAgainst, int uncounted, int members) {

    public static Tally of(Collection<Resolution> resolutions) {
        int directFor = 0, directAgainst = 0, totalFor = 0, totalAgainst = 0;
        for (Resolution resolution : resolutions) {
            boolean direct = resolution.source() == Resolution.Source.DIRECT;
            if (resolution.choice() == Choice.FOR) {
                totalFor++;
                directFor += direct ? 1 : 0;
            } else if (resolution.choice() == Choice.AGAINST) {
                totalAgainst++;
                directAgainst += direct ? 1 : 0;
            }
        }
        int members = resolutions.size();
        return new Tally(directFor, directAgainst, totalFor, totalAgainst,
                members - totalFor - totalAgainst, members);
    }
}
