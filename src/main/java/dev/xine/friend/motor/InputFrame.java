package dev.xine.friend.motor;

public record InputFrame(
        float forward,
        float strafe,
        boolean jump,
        boolean sneak,
        boolean sprint,
        boolean attack,
        boolean use,
        int selectedSlot,
        float mouseDeltaYawDegrees,
        float mouseDeltaPitchDegrees
) {
    public static final InputFrame IDLE = new InputFrame(
            0.0F, 0.0F, false, false, false, false, false, 0, 0.0F, 0.0F
    );

    public InputFrame {
        forward = clamp(forward, -1.0F, 1.0F);
        strafe = clamp(strafe, -1.0F, 1.0F);
        selectedSlot = Math.max(0, Math.min(8, selectedSlot));
        mouseDeltaYawDegrees = clamp(mouseDeltaYawDegrees, -180.0F, 180.0F);
        mouseDeltaPitchDegrees = clamp(mouseDeltaPitchDegrees, -90.0F, 90.0F);
    }

    public InputFrame withoutMouseDeltas() {
        return new InputFrame(
                this.forward,
                this.strafe,
                this.jump,
                this.sneak,
                this.sprint,
                this.attack,
                this.use,
                this.selectedSlot,
                0.0F,
                0.0F
        );
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }
}
