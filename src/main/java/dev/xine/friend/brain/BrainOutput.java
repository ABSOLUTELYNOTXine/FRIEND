package dev.xine.friend.brain;

import dev.xine.friend.motor.InputFrame;

import java.util.UUID;

public record BrainOutput(
        InputFrame inputFrame,
        boolean hasLookTarget,
        float lookYaw,
        float lookPitch,
        String activeGoal,
        UUID focusEntityId,
        boolean waitingForReaction,
        String internalDecision,
        boolean hasMovementTarget,
        float movementYaw,
        boolean hasBodyYawTarget,
        float bodyYawTarget
) {
    public BrainOutput(
            InputFrame inputFrame,
            boolean hasLookTarget,
            float lookYaw,
            float lookPitch,
            String activeGoal,
            UUID focusEntityId,
            boolean waitingForReaction,
            String internalDecision,
            boolean hasMovementTarget,
            float movementYaw
    ) {
        this(inputFrame, hasLookTarget, lookYaw, lookPitch, activeGoal,
                focusEntityId, waitingForReaction, internalDecision,
                hasMovementTarget, movementYaw, hasMovementTarget, movementYaw);
    }
}
