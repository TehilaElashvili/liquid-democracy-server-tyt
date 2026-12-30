package com.college;

import com.college.models.Choice;
import com.college.models.Resolution;
import com.college.models.Resolution.Source;
import com.college.models.Tally;
import com.college.services.VoteCounter;
import org.junit.jupiter.api.Test;

import java.util.*;
import java.util.stream.LongStream;

import static com.college.models.Choice.AGAINST;
import static com.college.models.Choice.FOR;
import static org.junit.jupiter.api.Assertions.*;

/** כללי הספירה לבדם, בלי מסד ובלי שרת. */
class VoteCounterTest {

    private static final List<Long> MEMBERS = List.of(1L, 2L, 3L, 4L);

    @Test
    void personalVoteBeatsTopicDelegateWhichBeatsGeneralDelegate() {
        Map<Long, Long> general = Map.of(1L, 2L);
        Map<Long, Long> topic = Map.of(1L, 3L);
        Map<Long, Choice> votes = new HashMap<>(Map.of(2L, FOR, 3L, AGAINST));

        assertEquals(FOR, choiceOf(1, votes, general, Map.of()));
        assertEquals(AGAINST, choiceOf(1, votes, general, topic));
        votes.put(1L, FOR);
        assertEquals(new Resolution(FOR, Source.DIRECT, 1L),
                VoteCounter.resolve(MEMBERS, votes, general, topic).get(1L));
    }

    @Test
    void chainWithoutAVoteIsNotCountedAndReportsWhereItStopped() {
        var result = VoteCounter.resolve(MEMBERS, Map.of(), Map.of(1L, 2L, 2L, 3L), Map.of());
        assertEquals(new Resolution(null, Source.NONE, 3L), result.get(1L));
        assertEquals(new Tally(0, 0, 0, 0, 4, 4), Tally.of(result.values()));
    }

    @Test
    void brokenDataWithACycleDoesNotHangOrCount() {
        var result = VoteCounter.resolve(MEMBERS, Map.of(4L, FOR), Map.of(1L, 2L, 2L, 3L, 3L, 1L), Map.of());
        assertEquals(new Tally(1, 0, 1, 0, 3, 4), Tally.of(result.values()));
    }

    /** משווה לחישוב פשוט ואיטי שהולך לאורך השרשרת של כל חבר בנפרד. */
    @Test
    void matchesASimpleCalculationOnRandomCommunities() {
        for (int seed = 0; seed < 200; seed++) {
            Random random = new Random(seed);
            List<Long> members = new ArrayList<>(LongStream.range(0, 60).boxed().toList());
            Map<Long, Long> general = new HashMap<>();
            Map<Long, Long> topic = new HashMap<>();
            Map<Long, Choice> votes = new HashMap<>();
            for (long member = 1; member < 60; member++) {
                if (random.nextInt(4) > 0) general.put(member, (long) random.nextInt((int) member));
                if (random.nextInt(4) == 0) topic.put(member, (long) random.nextInt((int) member));
                if (random.nextInt(5) == 0) votes.put(member, random.nextBoolean() ? FOR : AGAINST);
            }
            Collections.shuffle(members, random);
            var result = VoteCounter.resolve(members, votes, general, topic);
            assertEquals(60, result.size());
            for (Long member : members) {
                Long current = member;
                while (current != null && !votes.containsKey(current)) {
                    current = topic.containsKey(current) ? topic.get(current) : general.get(current);
                }
                assertEquals(current == null ? null : votes.get(current), result.get(member).choice());
            }
        }
    }

    private static Choice choiceOf(long member, Map<Long, Choice> votes, Map<Long, Long> general, Map<Long, Long> topic) {
        return VoteCounter.resolve(MEMBERS, votes, general, topic).get(member).choice();
    }
}
