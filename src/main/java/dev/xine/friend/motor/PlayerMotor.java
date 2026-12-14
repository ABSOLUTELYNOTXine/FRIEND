package dev.xine.friend.motor;

import net.minecraft.util.Mth;

public final class PlayerMotor {
    private static final float TICK_SECONDS = 1.0F / 20.0F;

    private static final float HEAD_MAX_SPEED = 420.0F;
    private static final float HEAD_ACCELERATION = 2200.0F;
    private static final float BODY_MAX_SPEED = 165.0F;
    private static final float BODY_ACCELERATION = 650.0F;
    private static final float PITCH_MAX_SPEED = 300.0F;
    private static final float PITCH_ACCELERATION = 1500.0F;
    private static final float BODY_FOLLOW_THRESHOLD = 52.0F;

    private final AngularMotionController headYaw = new AngularMotionController(true);
    private final AngularMotionController bodyYaw = new AngularMotionController(true);
    private final AngularMotionController pitch = new AngularMotionController(false);

    private boolean initialized;
    private boolean pendingLookTarget;
    private float targetYaw;
    private float targetPitch;

    public void setLookTarget(float yaw, float pitch) {
        this.targetYaw = AngularMotionController.wrapDegrees(yaw);
        this.targetPitch = Mth.clamp(pitch, -90.0F, 90.0F);
        this.pendingLookTarget = true;
    }

    public void addMouseDelta(float yawDelta, float pitchDelta) {
        this.targetYaw = AngularMotionController.wrapDegrees(this.targetYaw + yawDelta);
        this.targetPitch = Mth.clamp(this.targetPitch + pitchDelta, -90.0F, 90.0F);
        this.pendingLookTarget = true;
    }

    public Output tick(
            float currentHeadYaw,
            float currentBodyYaw,
            float currentPitch,
            InputFrame input,
            float deltaSeconds
    ) {
        if (!this.initialized) {
            this.headYaw.reset(currentHeadYaw);
            this.bodyYaw.reset(currentBodyYaw);
            this.pitch.reset(currentPitch);
            if (!this.pendingLookTarget) {
                this.targetYaw = currentHeadYaw;
                this.targetPitch = currentPitch;
            }
            this.initialized = true;
        }

        float dt = deltaSeconds > 0.0F ? deltaSeconds : TICK_SECONDS;
        if (Math.abs(input.mouseDeltaYawDegrees()) > 0.0001F
                || Math.abs(input.mouseDeltaPitchDegrees()) > 0.0001F) {
            this.addMouseDelta(input.mouseDeltaYawDegrees(), input.mouseDeltaPitchDegrees());
        }

        float newHeadYaw = this.headYaw.step(
                this.targetYaw, dt, HEAD_MAX_SPEED, HEAD_ACCELERATION
        );
        float newPitch = this.pitch.step(
                this.targetPitch, dt, PITCH_MAX_SPEED, PITCH_ACCELERATION
        );

        boolean moving = Math.abs(input.forward()) > 0.001F
                || Math.abs(input.strafe()) > 0.001F;

        float bodyTarget = this.bodyYaw.getPosition();
        if (moving || Math.abs(AngularMotionController.wrapDegrees(
                newHeadYaw - bodyTarget)) > BODY_FOLLOW_THRESHOLD) {
            bodyTarget = newHeadYaw;
        }

        float newBodyYaw = this.bodyYaw.step(
                bodyTarget, dt, BODY_MAX_SPEED, BODY_ACCELERATION
        );

        return new Output(newHeadYaw, newBodyYaw, newPitch);
    }

    public float getBodyYaw() {
        return this.bodyYaw.getPosition();
    }

    public float getCameraYaw() {
        return this.headYaw.getPosition();
    }

    public record Output(float cameraYaw, float bodyYaw, float pitch) {
    }
}
