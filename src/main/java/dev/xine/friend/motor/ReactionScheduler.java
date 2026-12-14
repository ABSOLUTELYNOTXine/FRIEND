package dev.xine.friend.motor;

import java.util.Optional;

public final class ReactionScheduler {
    private final ReactionDelayModel delayModel;
    private ScheduledReaction pending;

    public ReactionScheduler(ReactionDelayModel delayModel) {
        this.delayModel = delayModel;
    }

    public boolean schedule(
            String eventKey,
            ReactionKind kind,
            int priority,
            float attention,
            float cognitiveLoad,
            long nowNanos
    ) {
        if (eventKey == null || eventKey.isBlank()) {
            return false;
        }

        if (this.pending != null) {
            if (this.pending.eventKey().equals(eventKey)) {
                return false;
            }

            if (priority <= this.pending.priority()) {
                return false;
            }
        }

        long delayNanos = this.delayModel.sampleDelayNanos(kind, attention, cognitiveLoad);
        this.pending = new ScheduledReaction(
                eventKey,
                kind,
                priority,
                nowNanos + delayNanos
        );
        return true;
    }

    public Optional<ScheduledReaction> pollReady(long nowNanos) {
        if (this.pending == null || nowNanos < this.pending.deadlineNanos()) {
            return Optional.empty();
        }

        ScheduledReaction ready = this.pending;
        this.pending = null;
        return Optional.of(ready);
    }

    public Optional<ScheduledReaction> getPending() {
        return Optional.ofNullable(this.pending);
    }

    public void cancel(String eventKey) {
        if (this.pending != null && this.pending.eventKey().equals(eventKey)) {
            this.pending = null;
        }
    }

    public void clear() {
        this.pending = null;
    }

    public record ScheduledReaction(
            String eventKey,
            ReactionKind kind,
            int priority,
            long deadlineNanos
    ) {
    }
}
