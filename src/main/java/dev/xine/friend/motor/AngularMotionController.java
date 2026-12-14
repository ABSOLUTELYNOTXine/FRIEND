package dev.xine.friend.motor;

public final class AngularMotionController {
    private final boolean cyclic;
    private float position;
    private float velocity;
    private boolean initialized;

    public AngularMotionController(boolean cyclic) {
        this.cyclic = cyclic;
    }

    public void reset(float value) {
        this.position = normalize(value);
        this.velocity = 0.0F;
        this.initialized = true;
    }

    public float step(float target, float deltaSeconds, float maxSpeed, float acceleration) {
        if (!this.initialized) {
            reset(target);
            return this.position;
        }

        if (!Float.isFinite(target) || !Float.isFinite(deltaSeconds)
                || !Float.isFinite(maxSpeed) || !Float.isFinite(acceleration)
                || deltaSeconds <= 0.0F || maxSpeed <= 0.0F || acceleration <= 0.0F) {
            return this.position;
        }

        float error = difference(target);
        if (Math.abs(error) < 0.01F && Math.abs(this.velocity) < 0.05F) {
            this.position = normalize(target);
            this.velocity = 0.0F;
            return this.position;
        }

        float brakingSpeed = (float) Math.sqrt(2.0F * acceleration * Math.abs(error));
        float desiredVelocity = Math.signum(error) * Math.min(maxSpeed, brakingSpeed);
        float nextVelocity = moveTowards(this.velocity, desiredVelocity, acceleration * deltaSeconds);
        float displacement = (this.velocity + nextVelocity) * 0.5F * deltaSeconds;

        if (Math.signum(error) == Math.signum(displacement)
                && Math.abs(displacement) >= Math.abs(error)) {
            this.position = normalize(target);
            this.velocity = 0.0F;
            return this.position;
        }

        this.position = normalize(this.position + displacement);
        this.velocity = nextVelocity;
        return this.position;
    }

    public float getPosition() {
        return this.position;
    }

    public float getVelocity() {
        return this.velocity;
    }

    private float difference(float target) {
        float delta = target - this.position;
        return this.cyclic ? wrapDegrees(delta) : delta;
    }

    private float normalize(float value) {
        return this.cyclic ? wrapDegrees(value) : value;
    }

    public static float wrapDegrees(float value) {
        float wrapped = value % 360.0F;
        if (wrapped >= 180.0F) {
            wrapped -= 360.0F;
        }
        if (wrapped < -180.0F) {
            wrapped += 360.0F;
        }
        return wrapped;
    }

    private static float moveTowards(float current, float target, float maxDelta) {
        if (Math.abs(target - current) <= maxDelta) {
            return target;
        }

        return current + Math.signum(target - current) * maxDelta;
    }
}
