package dev.xine.friend.brain;

import net.minecraft.nbt.CompoundTag;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

public final class CerebellarForwardModel {
    private static final int STATE_FEATURES = BasalGangliaSystem.STATE_SIZE;
    private static final int ACTION_FEATURES = 10;
    private static final int INPUT_SIZE = STATE_FEATURES + ACTION_FEATURES;
    private static final int OUTPUT_SIZE = 9;
    private static final float FORGETTING_FACTOR = 0.996F;
    private static final float INITIAL_COVARIANCE = 12.0F;

    private final float[][] weights = new float[OUTPUT_SIZE][INPUT_SIZE];
    private final float[][] covariance = new float[INPUT_SIZE][INPUT_SIZE];
    private float[] pendingInput;
    private WorldVector pendingPosition;
    private WorldVector pendingVelocity;
    private float pendingHealth;
    private int pendingFood;
    private double pendingInventoryProgress;
    private long pendingTick = Long.MIN_VALUE;
    private long transitions;
    private double lastPredictionError;
    private double averagePredictionError;
    private double[] lastPrediction = new double[OUTPUT_SIZE];
    private double[] lastObservedChange = new double[OUTPUT_SIZE];

    public CerebellarForwardModel() {
        for (int i = 0; i < INPUT_SIZE; i++) {
            this.covariance[i][i] = INITIAL_COVARIANCE;
        }
    }

    public void rememberDecision(
            float[] state,
            MotorCommand command,
            SelfModel.SelfSnapshot self,
            long gameTick
    ) {
        if (state == null || state.length != STATE_FEATURES || command == null || self == null) return;
        this.pendingInput = this.encodeAction(state, command);
        this.pendingPosition = self.position();
        this.pendingVelocity = self.velocity();
        this.pendingHealth = self.health();
        this.pendingFood = self.food();
        this.pendingInventoryProgress = self.inventoryProgress();
        this.pendingTick = gameTick;
    }

    public double observeOutcome(SelfModel.SelfSnapshot self, long gameTick) {
        if (this.pendingInput == null || self == null || gameTick <= this.pendingTick) return 0.0D;

        double[] actual = new double[OUTPUT_SIZE];
        actual[0] = clamp((self.position().x() - this.pendingPosition.x()) / 0.65D, -1.0D, 1.0D);
        actual[1] = clamp((self.position().y() - this.pendingPosition.y()) / 0.65D, -1.0D, 1.0D);
        actual[2] = clamp((self.position().z() - this.pendingPosition.z()) / 0.65D, -1.0D, 1.0D);
        actual[3] = clamp((self.velocity().x() - this.pendingVelocity.x()) / 0.45D, -1.0D, 1.0D);
        actual[4] = clamp((self.velocity().y() - this.pendingVelocity.y()) / 0.45D, -1.0D, 1.0D);
        actual[5] = clamp((self.velocity().z() - this.pendingVelocity.z()) / 0.45D, -1.0D, 1.0D);
        actual[6] = clamp((self.health() - this.pendingHealth) / 4.0D, -1.0D, 1.0D);
        actual[7] = clamp((self.food() - this.pendingFood) / 4.0D, -1.0D, 1.0D);
        actual[8] = clamp(
                (self.inventoryProgress() - this.pendingInventoryProgress) / 0.25D,
                -1.0D,
                1.0D
        );

        double squaredError = 0.0D;
        for (int output = 0; output < OUTPUT_SIZE; output++) {
            double prediction = this.predictOutput(output, this.pendingInput);
            this.lastPrediction[output] = prediction;
            this.lastObservedChange[output] = actual[output];
            double error = actual[output] - prediction;
            squaredError += error * error;
        }

        this.updateReadout(this.pendingInput, actual);
        this.lastPredictionError = Math.sqrt(squaredError / OUTPUT_SIZE);
        this.averagePredictionError = this.transitions == 0L
                ? this.lastPredictionError
                : this.averagePredictionError * 0.985D + this.lastPredictionError * 0.015D;
        this.transitions++;
        this.pendingInput = null;
        this.pendingTick = Long.MIN_VALUE;
        return clamp(this.lastPredictionError, 0.0D, 1.0D);
    }

    public double[] predict(float[] state, MotorCommand command) {
        if (state == null || state.length != STATE_FEATURES || command == null) {
            return new double[OUTPUT_SIZE];
        }
        float[] input = this.encodeAction(state, command);
        double[] prediction = new double[OUTPUT_SIZE];
        for (int output = 0; output < OUTPUT_SIZE; output++) {
            prediction[output] = this.predictOutput(output, input);
        }
        return prediction;
    }

    public MotorCommand refineCommand(
            float[] state,
            MotorCommand command,
            SelfModel.SelfSnapshot self,
            WorldVector desiredDirection
    ) {
        if (state == null || state.length != STATE_FEATURES || command == null
                || self == null || !command.hasMovementTarget()
                || command.forward() <= 0.05F || this.transitions < 80L) {
            return command;
        }

        double confidence = Math.min(1.0D, this.transitions / 320.0D)
                * clamp(1.0D - this.averagePredictionError * 1.8D, 0.0D, 1.0D);
        if (confidence < 0.12D) return command;

        WorldVector direction = desiredDirection == null
                ? new WorldVector(
                        -Math.sin(Math.toRadians(command.movementYaw())),
                        0.0D,
                        Math.cos(Math.toRadians(command.movementYaw()))
                )
                : desiredDirection.normalizeHorizontal();
        if (direction.horizontalLength() < 1.0E-5D) return command;

        float bestForward = command.forward();
        float bestStrafe = command.strafe();
        double bestScore = this.scoreCommand(state, command, direction);

        float[] forwardCandidates = {
                command.forward(),
                Math.max(0.0F, command.forward() - 0.12F),
                Math.min(1.0F, command.forward() + 0.10F)
        };
        float[] strafeCandidates = {
                command.strafe(),
                Math.max(-0.35F, command.strafe() - 0.12F),
                Math.min(0.35F, command.strafe() + 0.12F)
        };

        for (float forward : forwardCandidates) {
            for (float strafe : strafeCandidates) {
                MotorCommand candidate = withAxes(command, forward, strafe);
                double score = this.scoreCommand(state, candidate, direction);
                if (score > bestScore) {
                    bestScore = score;
                    bestForward = forward;
                    bestStrafe = strafe;
                }
            }
        }

        double baseline = this.scoreCommand(state, command, direction);
        if (bestScore - baseline < 0.025D) return command;

        float correction = (float) Math.min(0.30D, confidence * 0.30D);
        float forward = command.forward() + (bestForward - command.forward()) * correction;
        float strafe = command.strafe() + (bestStrafe - command.strafe()) * correction;
        return withAxes(command, forward, strafe);
    }

    private double scoreCommand(float[] state, MotorCommand command, WorldVector direction) {
        double[] predicted = this.predict(state, command);
        double forwardProgress = predicted[0] * 0.65D * direction.x()
                + predicted[2] * 0.65D * direction.z();
        double verticalCost = Math.abs(predicted[1]) * 0.65D * 0.06D;
        double healthCost = Math.max(0.0D, -predicted[6]) * 0.18D;
        double foodCost = Math.max(0.0D, -predicted[7]) * 0.035D;
        return forwardProgress - verticalCost - healthCost - foodCost
                - Math.abs(command.strafe()) * 0.012D;
    }

    private static MotorCommand withAxes(MotorCommand command, float forward, float strafe) {
        return new MotorCommand(
                forward,
                strafe,
                command.jump(),
                command.sneak(),
                command.sprint(),
                command.hasLookTarget(),
                command.lookYaw(),
                command.lookPitch(),
                command.focusEntityId(),
                command.description(),
                command.hasMovementTarget(),
                command.movementYaw(),
                command.hasBodyYawTarget(),
                command.bodyYawTarget()
        );
    }


    private float[] encodeAction(float[] state, MotorCommand command) {
        float[] input = new float[INPUT_SIZE];
        System.arraycopy(state, 0, input, 0, STATE_FEATURES);
        int offset = STATE_FEATURES;
        input[offset] = command.forward();
        input[offset + 1] = command.strafe();
        input[offset + 2] = command.jump() ? 1.0F : 0.0F;
        input[offset + 3] = command.sneak() ? 1.0F : 0.0F;
        input[offset + 4] = command.sprint() ? 1.0F : 0.0F;
        input[offset + 5] = command.hasMovementTarget() ? 1.0F : 0.0F;
        input[offset + 6] = command.hasLookTarget() ? 1.0F : 0.0F;
        input[offset + 7] = command.hasLookTarget()
                ? (float) clamp(command.lookYaw() / 180.0F, -1.0D, 1.0D)
                : 0.0F;
        input[offset + 8] = command.hasLookTarget()
                ? (float) clamp(command.lookPitch() / 90.0F, -1.0D, 1.0D)
                : 0.0F;
        input[offset + 9] = command.hasBodyYawTarget()
                ? (float) clamp(command.bodyYawTarget() / 180.0F, -1.0D, 1.0D)
                : 0.0F;
        return input;
    }

    private double predictOutput(int output, float[] input) {
        double prediction = 0.0D;
        for (int feature = 0; feature < INPUT_SIZE; feature++) {
            prediction += this.weights[output][feature] * input[feature];
        }
        return clamp(prediction, -1.0D, 1.0D);
    }

    private void updateReadout(float[] input, double[] target) {
        float[] projected = new float[INPUT_SIZE];
        for (int row = 0; row < INPUT_SIZE; row++) {
            double sum = 0.0D;
            for (int column = 0; column < INPUT_SIZE; column++) {
                sum += this.covariance[row][column] * input[column];
            }
            projected[row] = (float) sum;
        }

        double denominator = 1.0D / FORGETTING_FACTOR;
        for (int i = 0; i < INPUT_SIZE; i++) {
            denominator += input[i] * projected[i];
        }
        if (!Double.isFinite(denominator) || denominator <= 1.0E-6D) return;

        float scale = (float) (1.0D / denominator);
        float[] gain = new float[INPUT_SIZE];
        for (int i = 0; i < INPUT_SIZE; i++) gain[i] = projected[i] * scale;

        for (int output = 0; output < OUTPUT_SIZE; output++) {
            double prediction = this.predictOutput(output, input);
            double error = clamp(target[output] - prediction, -2.0D, 2.0D);
            for (int feature = 0; feature < INPUT_SIZE; feature++) {
                this.weights[output][feature] = bounded(
                        this.weights[output][feature] + gain[feature] * (float) error
                );
            }
        }

        for (int row = 0; row < INPUT_SIZE; row++) {
            for (int column = 0; column < INPUT_SIZE; column++) {
                float updated = (this.covariance[row][column]
                        - gain[row] * projected[column]) / FORGETTING_FACTOR;
                this.covariance[row][column] = Float.isFinite(updated)
                        ? Math.max(-100.0F, Math.min(100.0F, updated))
                        : row == column ? INITIAL_COVARIANCE : 0.0F;
            }
        }
    }

    public long transitions() {
        return this.transitions;
    }

    public double lastPredictionError() {
        return this.lastPredictionError;
    }

    public double averagePredictionError() {
        return this.averagePredictionError;
    }

    public CompoundTag saveState() {
        CompoundTag tag = new CompoundTag();
        tag.putInt("Version", 1);
        tag.putByteArray("Weights", pack(this.weights));
        tag.putByteArray("Covariance", pack(this.covariance));
        tag.putLong("Transitions", this.transitions);
        tag.putDouble("LastPredictionError", this.lastPredictionError);
        tag.putDouble("AveragePredictionError", this.averagePredictionError);
        if (this.pendingInput != null) {
            tag.putByteArray("PendingInput", pack(this.pendingInput));
            tag.putLong("PendingTick", this.pendingTick);
            tag.putDouble("PendingPositionX", this.pendingPosition.x());
            tag.putDouble("PendingPositionY", this.pendingPosition.y());
            tag.putDouble("PendingPositionZ", this.pendingPosition.z());
            tag.putDouble("PendingVelocityX", this.pendingVelocity.x());
            tag.putDouble("PendingVelocityY", this.pendingVelocity.y());
            tag.putDouble("PendingVelocityZ", this.pendingVelocity.z());
            tag.putFloat("PendingHealth", this.pendingHealth);
            tag.putInt("PendingFood", this.pendingFood);
            tag.putDouble("PendingInventoryProgress", this.pendingInventoryProgress);
        }
        return tag;
    }

    public void loadState(CompoundTag tag) {
        if (tag == null || tag.getInt("Version") != 1) return;
        read(tag.getByteArray("Weights"), this.weights);
        read(tag.getByteArray("Covariance"), this.covariance);
        this.transitions = Math.max(0L, tag.getLong("Transitions"));
        this.lastPredictionError = finite(tag.getDouble("LastPredictionError"));
        this.averagePredictionError = finite(tag.getDouble("AveragePredictionError"));
        this.pendingInput = unpack(tag.getByteArray("PendingInput"), INPUT_SIZE);
        if (this.pendingInput != null) {
            this.pendingTick = tag.getLong("PendingTick");
            this.pendingPosition = new WorldVector(
                    tag.getDouble("PendingPositionX"),
                    tag.getDouble("PendingPositionY"),
                    tag.getDouble("PendingPositionZ")
            );
            this.pendingVelocity = new WorldVector(
                    tag.getDouble("PendingVelocityX"),
                    tag.getDouble("PendingVelocityY"),
                    tag.getDouble("PendingVelocityZ")
            );
            this.pendingHealth = finite(tag.getFloat("PendingHealth"));
            this.pendingFood = Math.max(0, Math.min(20, tag.getInt("PendingFood")));
            this.pendingInventoryProgress = clamp(tag.getDouble("PendingInventoryProgress"), 0.0D, 1.0D);
        }
    }

    public String diagnosticsJson() {
        return "{\"transitions\":" + this.transitions
                + ",\"lastPredictionError\":" + this.lastPredictionError
                + ",\"averagePredictionError\":" + this.averagePredictionError
                + ",\"outputs\":["
                + this.lastPrediction[0] + "," + this.lastPrediction[1] + "," + this.lastPrediction[2] + ","
                + this.lastPrediction[3] + "," + this.lastPrediction[4] + "," + this.lastPrediction[5] + ","
                + this.lastPrediction[6] + "," + this.lastPrediction[7] + "," + this.lastPrediction[8] + "],"
                + "\"observedChanges\":["
                + this.lastObservedChange[0] + "," + this.lastObservedChange[1] + "," + this.lastObservedChange[2] + ","
                + this.lastObservedChange[3] + "," + this.lastObservedChange[4] + "," + this.lastObservedChange[5] + ","
                + this.lastObservedChange[6] + "," + this.lastObservedChange[7] + "," + this.lastObservedChange[8] + "]}";
    }

    private static byte[] pack(float[][] matrix) {
        int count = 0;
        for (float[] row : matrix) count += row.length;
        ByteBuffer buffer = ByteBuffer.allocate(count * Float.BYTES).order(ByteOrder.LITTLE_ENDIAN);
        for (float[] row : matrix) {
            for (float value : row) buffer.putFloat(Float.isFinite(value) ? value : 0.0F);
        }
        return buffer.array();
    }

    private static byte[] pack(float[] values) {
        ByteBuffer buffer = ByteBuffer.allocate(values.length * Float.BYTES).order(ByteOrder.LITTLE_ENDIAN);
        for (float value : values) buffer.putFloat(Float.isFinite(value) ? value : 0.0F);
        return buffer.array();
    }

    private static void read(byte[] bytes, float[][] target) {
        int size = 0;
        for (float[] row : target) size += row.length;
        if (bytes == null || bytes.length != size * Float.BYTES) return;
        ByteBuffer buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        for (float[] row : target) {
            for (int i = 0; i < row.length; i++) row[i] = finite(buffer.getFloat());
        }
    }

    private static float[] unpack(byte[] bytes, int size) {
        if (bytes == null || bytes.length != size * Float.BYTES) return null;
        ByteBuffer buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        float[] values = new float[size];
        for (int i = 0; i < size; i++) values[i] = finite(buffer.getFloat());
        return values;
    }

    private static double finite(double value) {
        return Double.isFinite(value) ? value : 0.0D;
    }

    private static float finite(float value) {
        return Float.isFinite(value) ? value : 0.0F;
    }

    private static float bounded(float value) {
        return Float.isFinite(value) ? Math.max(-8.0F, Math.min(8.0F, value)) : 0.0F;
    }

    private static double clamp(double value, double minimum, double maximum) {
        if (!Double.isFinite(value)) return 0.0D;
        return Math.max(minimum, Math.min(maximum, value));
    }
}