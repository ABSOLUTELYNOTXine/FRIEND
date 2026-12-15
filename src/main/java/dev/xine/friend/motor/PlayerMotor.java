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

    private final AngularMotionController headYaw = new AngularMotionController(true);
    private final AngularMotionController bodyYaw = new AngularMotionController(true);
    private final AngularMotionController pitch = new AngularMotionController(false);

    private boolean initialized;
    private boolean pendingLookTarget;
    private float targetYaw;
    private float targetPitch;
    private boolean pendingMovementTarget;
    private boolean urgentMovementTarget;
    private float movementTargetYaw;
    private float forwardInput;
    private float strafeInput;

    public static boolean isSprintInputAllowed(
            boolean requested,
            float forwardInput,
            boolean sneaking,
            boolean usingItem,
            boolean canSprint
    ) {
        return requested
                && forwardInput > 0.05F
                && !sneaking
                && !usingItem
                && canSprint;
    }

    public void setLookTarget(float yaw, float pitch) {
        this.targetYaw = AngularMotionController.wrapDegrees(yaw);
        this.targetPitch = Mth.clamp(pitch, -90.0F, 90.0F);
        this.pendingLookTarget = true;
    }

    public void setMovementTarget(float yaw) {
        this.setMovementTarget(yaw, false);
    }

    public void setMovementTarget(float yaw, boolean urgent) {
        this.setBodyYawTarget(yaw, urgent);
    }

    public void setBodyYawTarget(float yaw) {
        this.setBodyYawTarget(yaw, false);
    }

    public void setBodyYawTarget(float yaw, boolean urgent) {
        this.movementTargetYaw = AngularMotionController.wrapDegrees(yaw);
        this.pendingMovementTarget = true;
        this.urgentMovementTarget = urgent;
    }

    public void clearLookTarget(float currentHeadYaw) {
        this.targetYaw = AngularMotionController.wrapDegrees(currentHeadYaw);
        this.targetPitch = 0.0F;
        this.pendingLookTarget = false;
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

        float bodyTarget = this.bodyYaw.getPosition();
        if (this.pendingMovementTarget) {
            bodyTarget = this.movementTargetYaw;
        }

        float bodyMaxSpeed = this.urgentMovementTarget ? 420.0F : BODY_MAX_SPEED;
        float bodyAcceleration = this.urgentMovementTarget ? 2200.0F : BODY_ACCELERATION;
        float newBodyYaw = this.bodyYaw.step(
                bodyTarget, dt, bodyMaxSpeed, bodyAcceleration
        );
        this.pendingMovementTarget = false;
        this.urgentMovementTarget = false;

        float forwardRate = Math.abs(input.forward()) > Math.abs(this.forwardInput) ? 5.0F : 8.0F;
        float strafeRate = Math.abs(input.strafe()) > Math.abs(this.strafeInput) ? 5.5F : 9.0F;
        this.forwardInput = approach(this.forwardInput, input.forward(), forwardRate * dt);
        this.strafeInput = approach(this.strafeInput, input.strafe(), strafeRate * dt);

        return new Output(newHeadYaw, newBodyYaw, newPitch, this.forwardInput, this.strafeInput);
    }

    public void reset(float headYaw, float currentBodyYaw, float currentPitch) {
        this.headYaw.reset(headYaw);
        this.bodyYaw.reset(currentBodyYaw);
        this.pitch.reset(currentPitch);
        this.targetYaw = AngularMotionController.wrapDegrees(headYaw);
        this.targetPitch = Mth.clamp(currentPitch, -90.0F, 90.0F);
        this.pendingLookTarget = false;
        this.pendingMovementTarget = false;
        this.urgentMovementTarget = false;
        this.forwardInput = 0.0F;
        this.strafeInput = 0.0F;
        this.initialized = true;
    }

    public float getBodyYaw() {
        return this.bodyYaw.getPosition();
    }

    public float getCameraYaw() {
        return this.headYaw.getPosition();
    }

    private static float approach(float current, float target, float maximumChange) {
        if (current < target) {
            return Math.min(target, current + maximumChange);
        }
        return Math.max(target, current - maximumChange);
    }

    public record Output(
            float cameraYaw,
            float bodyYaw,
            float pitch,
            float forwardInput,
            float strafeInput
    ) {
    }
}
