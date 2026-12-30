package com.college.services;

import com.college.models.Choice;
import com.college.models.Resolution;
import com.college.models.Resolution.Source;

import java.util.*;

/**
 * כללי הספירה, בלי מסד נתונים ובלי שעון.
 * בכל שלב בשרשרת: הצבעה אישית, אחריה נציג לנושא, ולבסוף נציג כללי.
 * לכל חבר יש תוצאה אחת במפה, ולכן אי אפשר לספור קול פעמיים.
 */
public final class VoteCounter {

    private VoteCounter() {
    }

    public static Map<Long, Resolution> resolve(Collection<Long> members, Map<Long, Choice> votes,
                                                Map<Long, Long> generalDelegates, Map<Long, Long> topicDelegates) {
        Set<Long> memberSet = new HashSet<>(members);
        Map<Long, Resolution> results = new HashMap<>(members.size() * 2);
        for (Long member : members) {
            // הולכים לאורך השרשרת עד תשובה, ושומרים אותה לכל מי שעברנו בדרך. כך כל חבר נבדק פעם אחת.
            Set<Long> path = new LinkedHashSet<>();
            Long current = member;
            Resolution inherited = null;
            while (inherited == null) {
                Resolution known = results.get(current);
                Choice vote = votes.get(current);
                if (known != null) {
                    inherited = represented(known);
                } else if (vote != null) {
                    results.put(current, new Resolution(vote, Source.DIRECT, current));
                    inherited = new Resolution(vote, Source.DELEGATED, current);
                } else if (!path.add(current)) {
                    inherited = new Resolution(null, Source.NONE, null); // מעגל, לא אמור לקרות
                } else {
                    Long next = topicDelegates.getOrDefault(current, generalDelegates.get(current));
                    if (next == null || !memberSet.contains(next)) {
                        inherited = new Resolution(null, Source.NONE, current);
                    } else {
                        current = next;
                    }
                }
            }
            for (Long step : path) {
                results.put(step, inherited);
            }
        }
        return results;
    }

    private static Resolution represented(Resolution delegate) {
        Source source = delegate.choice() == null ? Source.NONE : Source.DELEGATED;
        return new Resolution(delegate.choice(), source, delegate.resolvedBy());
    }
}
