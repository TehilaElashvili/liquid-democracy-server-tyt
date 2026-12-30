package com.college.models;

import java.time.Instant;

/** פעולה מתוכננת של חבר מדומה. expected הוא התוצאה הצפויה בתרחיש הבדיקה, בצורה "בעד,נגד,ללא". */
public record SimulationAction(long id, long proposalId, Instant runAt, long actorId, Type type,
                               Choice choice, Long delegateId, String expected) {

    public enum Type {
        VOTE, CANCEL_VOTE, DELEGATE, REMOVE_DELEGATE
    }
}
