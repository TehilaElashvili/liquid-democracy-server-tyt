package com.college.models;

import java.time.Instant;

/** אירוע ביומן ההצבעה, יחד עם הספירה מיד אחריו והשינוי שהוא גרם. */
public record VoteEvent(long id, EventType type, String actorName, Choice choice, int affected, String description,
                        int totalFor, int totalAgainst, int uncounted, int deltaFor, int deltaAgainst,
                        String expected, Instant createdAt) {
}
