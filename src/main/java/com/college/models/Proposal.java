package com.college.models;

import java.time.Instant;

public record Proposal(long id, String title, String description, String topic, String authorName,
                       Instant opensAt, Instant closesAt, Instant createdAt,
                       long authorId, String scope, boolean simulation, boolean finalized) {

    /**
     * המצב מחושב מהמועדים בכל פעם מחדש ולא נשמר במסד, ולכן הוא מתחלף בדיוק בזמן.
     * רגע הפתיחה כבר פתוח, ורגע הסיום כבר סגור.
     */
    public ProposalStatus statusAt(Instant now) {
        if (now.isBefore(opensAt)) {
            return ProposalStatus.SCHEDULED;
        }
        return now.isBefore(closesAt) ? ProposalStatus.OPEN : ProposalStatus.CLOSED;
    }
}
