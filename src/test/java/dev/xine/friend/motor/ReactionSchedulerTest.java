package dev.xine.friend.motor;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReactionSchedulerTest {
    @Test
    void repeatedEventDoesNotRestartItsReactionDelay() {
        ReactionScheduler scheduler = new ReactionScheduler(new ReactionDelayModel(4L));
        assertTrue(scheduler.schedule(
                "footstep:player-a",
                ReactionKind.VISUAL_ACQUISITION,
                20,
                0.5F,
                0.2F,
                1_000_000L
        ));

        long originalDeadline = scheduler.getPending().orElseThrow().deadlineNanos();

        assertFalse(scheduler.schedule(
                "footstep:player-a",
                ReactionKind.VISUAL_ACQUISITION,
                20,
                0.5F,
                0.2F,
                2_000_000L
        ));

        assertEquals(originalDeadline, scheduler.getPending().orElseThrow().deadlineNanos());
    }

    @Test
    void higherPriorityEventCanPreemptPendingReaction() {
        ReactionScheduler scheduler = new ReactionScheduler(new ReactionDelayModel(8L));
        scheduler.schedule("ambient", ReactionKind.COMPLEX_DECISION, 10, 0.2F, 0.8F, 0L);

        assertTrue(scheduler.schedule(
                "urgent-turn",
                ReactionKind.URGENT_ORIENTATION,
                100,
                1.0F,
                0.0F,
                10L
        ));

        assertEquals("urgent-turn", scheduler.getPending().orElseThrow().eventKey());
    }

    @Test
    void reactionIsNotAvailableBeforeItsDeadline() {
        ReactionScheduler scheduler = new ReactionScheduler(new ReactionDelayModel(12L));
        scheduler.schedule("visual-target", ReactionKind.VISUAL_ACQUISITION, 20, 1.0F, 0.0F, 50L);

        long deadline = scheduler.getPending().orElseThrow().deadlineNanos();
        assertTrue(scheduler.pollReady(deadline - 1).isEmpty());
        assertEquals("visual-target", scheduler.pollReady(deadline).orElseThrow().eventKey());
        assertTrue(scheduler.getPending().isEmpty());
    }
}
