package dev.xine.friend.brain;

import net.minecraft.core.BlockPos;

import java.util.List;

final class ObstacleAvoidanceController {
    private static final double FRONT_THRESHOLD = 0.22D;
    private static final double SIDE_SWITCH_MARGIN = 0.18D;
    private static final double TARGET_RESET_DISTANCE = 6.0D;
    private static final float DETOUR_ANGLE = 52.0F;
    private static final int MIN_DETOUR_TICKS = 12;
    private static final int CLEAR_TICKS_TO_RELEASE = 7;
    private static final int SIDE_REASSESS_TICKS = 14;

    private int activeTurnSide;
    private int lastTurnSide = -1;
    private int activeTicks;
    private int clearTicks;
    private WorldVector lastTargetPosition;

    float steer(
            SelfState self,
            List<BlockObservation> blocks,
            float desiredYaw,
            WorldVector targetPosition
    ) {
        this.resetForChangedTarget(targetPosition);

        double yawRadians = Math.toRadians(desiredYaw);
        double forwardX = -Math.sin(yawRadians);
        double forwardZ = Math.cos(yawRadians);
        double rightX = Math.cos(yawRadians);
        double rightZ = Math.sin(yawRadians);
        double frontPressure = 0.0D;
        double leftPressure = 0.0D;
        double rightPressure = 0.0D;

        for (BlockObservation block : blocks) {
            if (!block.hit()) continue;
            BlockPos position = BlockPos.of(block.packedPosition());
            double dx = position.getX() + 0.5D - self.position().x();
            double dz = position.getZ() + 0.5D - self.position().z();
            double forward = dx * forwardX + dz * forwardZ;
            double side = dx * rightX + dz * rightZ;
            if (forward <= 0.15D || forward >= 3.8D) continue;

            double proximity = Math.max(0.0D, 1.0D - forward / 3.8D);
            if (Math.abs(side) < 1.15D) {
                frontPressure = Math.max(frontPressure, proximity);
            }
            if (side < -0.25D && Math.abs(side) < 1.8D) {
                leftPressure = Math.max(leftPressure, proximity);
            }
            if (side > 0.25D && Math.abs(side) < 1.8D) {
                rightPressure = Math.max(rightPressure, proximity);
            }
        }

        if (frontPressure >= FRONT_THRESHOLD) {
            this.clearTicks = 0;
            this.activeTicks++;
            if (this.activeTurnSide == 0) {
                this.activeTurnSide = chooseTurnSide(leftPressure, rightPressure, this.lastTurnSide);
                this.lastTurnSide = this.activeTurnSide;
            } else if (this.activeTicks >= SIDE_REASSESS_TICKS) {
                double selectedPressure = this.activeTurnSide > 0 ? leftPressure : rightPressure;
                double oppositePressure = this.activeTurnSide > 0 ? rightPressure : leftPressure;
                if (selectedPressure > oppositePressure + SIDE_SWITCH_MARGIN) {
                    this.activeTurnSide = -this.activeTurnSide;
                    this.lastTurnSide = this.activeTurnSide;
                    this.activeTicks = 0;
                }
            }
            return wrapDegrees(desiredYaw + this.activeTurnSide * DETOUR_ANGLE);
        }

        if (this.activeTurnSide != 0) {
            this.clearTicks++;
            this.activeTicks++;
            if (this.activeTicks < MIN_DETOUR_TICKS
                    || this.clearTicks < CLEAR_TICKS_TO_RELEASE) {
                return wrapDegrees(desiredYaw + this.activeTurnSide * DETOUR_ANGLE);
            }
            this.activeTurnSide = 0;
            this.activeTicks = 0;
            this.clearTicks = 0;
        }

        return wrapDegrees(desiredYaw);
    }

    void reset() {
        this.activeTurnSide = 0;
        this.lastTurnSide = -1;
        this.activeTicks = 0;
        this.clearTicks = 0;
        this.lastTargetPosition = null;
    }

    private void resetForChangedTarget(WorldVector targetPosition) {
        if (targetPosition == null) return;
        if (this.lastTargetPosition != null
                && this.lastTargetPosition.horizontalDistanceTo(targetPosition) > TARGET_RESET_DISTANCE) {
            this.activeTurnSide = 0;
            this.activeTicks = 0;
            this.clearTicks = 0;
        }
        this.lastTargetPosition = targetPosition;
    }

    private static int chooseTurnSide(double leftPressure, double rightPressure, int previousSide) {
        if (leftPressure + 0.05D < rightPressure) return 1;
        if (rightPressure + 0.05D < leftPressure) return -1;
        return previousSide == 0 ? 1 : -previousSide;
    }

    private static float wrapDegrees(float degrees) {
        float wrapped = degrees % 360.0F;
        if (wrapped >= 180.0F) wrapped -= 360.0F;
        if (wrapped < -180.0F) wrapped += 360.0F;
        return wrapped;
    }
}
