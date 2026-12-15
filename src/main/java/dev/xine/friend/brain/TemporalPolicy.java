package dev.xine.friend.brain;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.DiggerItem;
import net.minecraft.world.item.BlockItem;
import net.minecraft.util.Mth;
import dev.xine.friend.network.HumanActionPacket;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.SplittableRandom;

public final class TemporalPolicy {
    private static final int FAST_SIZE = 64;
    private static final int SLOW_SIZE = 32;
    private static final int READOUT_SIZE = FAST_SIZE + SLOW_SIZE + 1;
    private static final int ACTION_COUNT = 30;
    private static final int TRANSITION_READOUT_SIZE = READOUT_SIZE + ACTION_COUNT;
    private static final int MAX_ENTITIES = 7;
    private static final int MAX_BLOCKS = 64;
    private static final int BLOCK_COUNT_FEATURE = 293;
    private static final int BLOCK_FEATURE_OFFSET = 294;
    private static final int BLOCK_FEATURES_PER_RAY = 18;
    private static final int MENU_SLOT_FEATURE = BLOCK_FEATURE_OFFSET
            + MAX_BLOCKS * BLOCK_FEATURES_PER_RAY;
    private static final int CARRIED_ITEM_FEATURE = MENU_SLOT_FEATURE + 1;
    private static final int CARRIED_COUNT_FEATURE = CARRIED_ITEM_FEATURE + 1;
    private static final int EVENT_FEATURE_OFFSET = CARRIED_COUNT_FEATURE + 1;
    private static final int EVENT_HASH_OFFSET = EVENT_FEATURE_OFFSET + 16;
    private static final int SELF_CONTEXT_OFFSET = EVENT_HASH_OFFSET + 8;
    private static final int FEATURE_COUNT = SELF_CONTEXT_OFFSET + 9;
    private static final float FORGETTING_FACTOR = 0.9975F;
    private static final float INITIAL_COVARIANCE = 18.0F;
    private static final int MIN_ACTION_SAMPLES = 128;
    private static final int MIN_TRANSITION_SAMPLES = 128;
    private static final float MAX_POLICY_BLEND = 0.78F;
    private static final float[] EMPTY_FEATURES = new float[FEATURE_COUNT];

    private final float[][] fastInput = new float[FAST_SIZE][FEATURE_COUNT];
    private final float[][] fastRecurrent = new float[FAST_SIZE][FAST_SIZE];
    private final float[][] fastSlow = new float[FAST_SIZE][SLOW_SIZE];
    private final float[] fastBias = new float[FAST_SIZE];
    private final float[][] slowInput = new float[SLOW_SIZE][FEATURE_COUNT];
    private final float[][] slowRecurrent = new float[SLOW_SIZE][SLOW_SIZE];
    private final float[] slowBias = new float[SLOW_SIZE];

    private final float[][] actionWeights = new float[ACTION_COUNT][READOUT_SIZE];
    private final float[][] actionCovariance = new float[READOUT_SIZE][READOUT_SIZE];
    private final float[][] predictionWeights = new float[FEATURE_COUNT][TRANSITION_READOUT_SIZE];
    private final float[][] predictionCovariance = new float[TRANSITION_READOUT_SIZE][TRANSITION_READOUT_SIZE];

    private final float[] demonstrationFast = new float[FAST_SIZE];
    private final float[] demonstrationSlow = new float[SLOW_SIZE];
    private final float[] agentFast = new float[FAST_SIZE];
    private final float[] agentSlow = new float[SLOW_SIZE];

    private float[] pendingDemonstrationReadout;
    private float[] pendingAgentReadout;
    private long pendingAgentTick = Long.MIN_VALUE;
    private long selfTransitionSamples;
    private long pendingDemonstrationTick = Long.MIN_VALUE;
    private String pendingDimension = "";
    private float[] latestActionOutput = new float[ACTION_COUNT];
    private float[] lastAdvanceFeatures;
    private float[] lastAdvanceFastBefore;
    private float[] lastAdvanceSlowBefore;
    private float[] lastAdvanceFastAfter;
    private float[] lastAdvanceSlowCandidate;
    private static final float RESERVOIR_LEARNING_RATE = 0.00012F;
    private float lastActionLoss;
    private float lastPredictionLoss;
    private long actionSamples;
    private long gameplaySamples;
    private long interfaceSamples;
    private long transitionSamples;
    private long inferenceTick = Long.MIN_VALUE;

    public TemporalPolicy(long seed) {
        this.initialize(seed);
    }

    public void observeDemonstration(
            PerceptionFrame frame,
            ServerPlayer demonstrator,
            HumanActionPacket sample,
            List<String> events
    ) {
        if (frame == null || demonstrator == null || sample == null) return;
        float[] features = encode(frame, demonstrator, sample, events);
        long tick = frame.gameTick();
        String dimension = frame.self().dimension();

        if (this.pendingDemonstrationReadout != null
                && tick > this.pendingDemonstrationTick
                && tick - this.pendingDemonstrationTick <= 2L
                && dimension.equals(this.pendingDimension)) {
            this.lastPredictionLoss = this.trainPrediction(
                    this.pendingDemonstrationReadout,
                    features
            );
            this.transitionSamples++;
        }

        float[] readout = this.advance(
                features,
                this.demonstrationFast,
                this.demonstrationSlow
        );
        float[] demonstratedAction = this.trainAction(readout, sample);
        this.pendingDemonstrationReadout = transitionReadout(readout, demonstratedAction);
        this.pendingDemonstrationTick = tick;
        this.pendingDimension = dimension;
        this.actionSamples++;
        if (sample.screenMode() == HumanActionPacket.GAME) {
            this.gameplaySamples++;
        } else if (sample.screenMode() == HumanActionPacket.INVENTORY
                || sample.screenMode() == HumanActionPacket.CONTAINER) {
            this.interfaceSamples++;
        }
    }

    public MotorCommand applyLearnedControl(
            MotorCommand command,
            PerceptionFrame frame,
            ServerPlayer actor
    ) {
        if (command == null || frame == null || actor == null || !this.isReady()) {
            return command;
        }
        if (this.inferenceTick == frame.gameTick()) {
            return command;
        }
        this.inferenceTick = frame.gameTick();
        float[] features = encode(frame, actor, null, List.of());
        if (this.pendingAgentReadout != null
                && frame.gameTick() > this.pendingAgentTick
                && frame.gameTick() - this.pendingAgentTick <= 2L) {
            this.lastPredictionLoss = this.trainPrediction(this.pendingAgentReadout, features);
            this.selfTransitionSamples++;
        }
        float[] readout = this.advance(features, this.agentFast, this.agentSlow);
        this.latestActionOutput = this.predictAction(readout);
        this.pendingAgentReadout = transitionReadout(readout, this.latestActionOutput);
        this.pendingAgentTick = frame.gameTick();

        float confidence = Math.min(
                1.0F,
                Math.min(
                        this.gameplaySamples / 1600.0F,
                        this.transitionSamples / 1200.0F
                )
        );
        float predictionReliability = 1.0F / (1.0F + Math.max(0.0F, this.lastPredictionLoss) * 4.0F);
        confidence *= predictionReliability;
        float blend = MAX_POLICY_BLEND * confidence;

        float predictedForward = clamp(this.latestActionOutput[0], -1.0F, 1.0F);
        float movementBlend = command.hasMovementTarget()
                && Math.abs(command.forward()) > 0.01F
                ? Math.min(blend, 0.18F)
                : 0.0F;
        float forward = mix(command.forward(), predictedForward, movementBlend);
        if (command.forward() > 0.0F) {
            forward = Math.max(0.0F, forward);
        } else if (command.forward() < 0.0F) {
            forward = Math.min(0.0F, forward);
        } else {
            forward = 0.0F;
        }
        float strafe = command.strafe();

        boolean jump = command.jump()
                || (command.hasMovementTarget() && confidence > 0.10F
                && this.latestActionOutput[2] > 0.65F);
        boolean sneak = command.sneak();
        boolean sprint = command.sprint()
                || (command.hasMovementTarget()
                && forward > 0.05F
                && !sneak
                && this.latestActionOutput[4] > 0.65F);

        return new MotorCommand(
                forward,
                strafe,
                jump,
                sneak,
                sprint,
                command.hasLookTarget(),
                command.lookYaw(),
                command.lookPitch(),
                command.focusEntityId(),
                command.description() + " [temporal policy]",
                command.hasMovementTarget(),
                command.movementYaw()
        );
    }

    public boolean shouldAttack() {
        return this.isReady() && this.latestActionOutput[5] > 0.65F;
    }

    public boolean shouldUse() {
        return this.isReady() && this.latestActionOutput[6] > 0.65F;
    }

    public int selectedHotbarSlot(int currentSlot) {
        if (!this.isReady()) return currentSlot;
        int bestSlot = currentSlot;
        float bestScore = 0.30F;
        for (int slot = 0; slot < 9; slot++) {
            float score = this.latestActionOutput[13 + slot];
            if (score > bestScore) {
                bestScore = score;
                bestSlot = slot;
            }
        }
        if (this.latestActionOutput[22] > bestScore + 0.15F) {
            return currentSlot;
        }
        return bestSlot;
    }

    public boolean isReady() {
        return this.gameplaySamples >= MIN_ACTION_SAMPLES
                && this.transitionSamples >= MIN_TRANSITION_SAMPLES;
    }

    public long actionSamples() {
        return this.actionSamples;
    }

    public long gameplaySamples() {
        return this.gameplaySamples;
    }

    public long interfaceSamples() {
        return this.interfaceSamples;
    }

    public long transitionSamples() {
        return this.transitionSamples;
    }

    public float actionLoss() {
        return this.lastActionLoss;
    }

    public float predictionLoss() {
        return this.lastPredictionLoss;
    }

    public CompoundTag saveState() {
        CompoundTag tag = new CompoundTag();
        tag.putInt("Version", 6);
        tag.putLong("ActionSamples", this.actionSamples);
        tag.putLong("GameplaySamples", this.gameplaySamples);
        tag.putLong("InterfaceSamples", this.interfaceSamples);
        tag.putLong("TransitionSamples", this.transitionSamples);
        tag.putLong("SelfTransitionSamples", this.selfTransitionSamples);
        tag.putFloat("LastActionLoss", this.lastActionLoss);
        tag.putFloat("LastPredictionLoss", this.lastPredictionLoss);
        tag.putByteArray("ActionWeights", pack(this.actionWeights));
        tag.putByteArray("ActionCovariance", pack(this.actionCovariance));
        tag.putByteArray("PredictionWeights", pack(this.predictionWeights));
        tag.putByteArray("PredictionCovariance", pack(this.predictionCovariance));
        tag.putByteArray("FastInputWeights", pack(this.fastInput));
        tag.putByteArray("FastRecurrentWeights", pack(this.fastRecurrent));
        tag.putByteArray("FastSlowWeights", pack(this.fastSlow));
        tag.putByteArray("FastBias", packVector(this.fastBias));
        tag.putByteArray("SlowInputWeights", pack(this.slowInput));
        tag.putByteArray("SlowRecurrentWeights", pack(this.slowRecurrent));
        tag.putByteArray("SlowBias", packVector(this.slowBias));
        tag.putByteArray("AgentFast", packVector(this.agentFast));
        tag.putByteArray("AgentSlow", packVector(this.agentSlow));
        tag.putByteArray("DemonstrationFast", packVector(this.demonstrationFast));
        tag.putByteArray("DemonstrationSlow", packVector(this.demonstrationSlow));
        return tag;
    }

    public void loadState(CompoundTag tag) {
        if (tag == null) return;
        int version = tag.getInt("Version");
        if (version != 6) return;
        read(tag.getByteArray("ActionWeights"), this.actionWeights);
        read(tag.getByteArray("ActionCovariance"), this.actionCovariance);
        read(tag.getByteArray("FastRecurrentWeights"), this.fastRecurrent);
        read(tag.getByteArray("FastSlowWeights"), this.fastSlow);
        readVector(tag.getByteArray("FastBias"), this.fastBias);
        read(tag.getByteArray("SlowRecurrentWeights"), this.slowRecurrent);
        readVector(tag.getByteArray("SlowBias"), this.slowBias);
        read(tag.getByteArray("PredictionWeights"), this.predictionWeights);
        read(tag.getByteArray("PredictionCovariance"), this.predictionCovariance);
        read(tag.getByteArray("FastInputWeights"), this.fastInput);
        read(tag.getByteArray("SlowInputWeights"), this.slowInput);
        readVector(tag.getByteArray("AgentFast"), this.agentFast);
        readVector(tag.getByteArray("AgentSlow"), this.agentSlow);
        readVector(tag.getByteArray("DemonstrationFast"), this.demonstrationFast);
        readVector(tag.getByteArray("DemonstrationSlow"), this.demonstrationSlow);
        this.actionSamples = Math.max(0L, tag.getLong("ActionSamples"));
        this.gameplaySamples = Math.max(0L, tag.getLong("GameplaySamples"));
        this.interfaceSamples = Math.max(0L, tag.getLong("InterfaceSamples"));
        this.transitionSamples = Math.max(0L, tag.getLong("TransitionSamples"));
        this.selfTransitionSamples = Math.max(0L, tag.getLong("SelfTransitionSamples"));
        this.lastActionLoss = finite(tag.getFloat("LastActionLoss"));
        this.lastPredictionLoss = finite(tag.getFloat("LastPredictionLoss"));
        this.pendingDemonstrationReadout = null;
        this.pendingDemonstrationTick = Long.MIN_VALUE;
        this.inferenceTick = Long.MIN_VALUE;
    }

    public String diagnosticsJson() {
        return "{\"ready\":" + this.isReady()
                + ",\"actionSamples\":" + this.actionSamples
                + ",\"gameplaySamples\":" + this.gameplaySamples
                + ",\"interfaceSamples\":" + this.interfaceSamples
                + ",\"transitionSamples\":" + this.transitionSamples
                + ",\"actionLoss\":" + this.lastActionLoss
                + ",\"predictionLoss\":" + this.lastPredictionLoss
                + ",\"latestAction\":{\"forward\":" + this.latestActionOutput[0]
                + ",\"strafe\":" + this.latestActionOutput[1]
                + ",\"sneak\":" + this.latestActionOutput[3]
                + ",\"sprint\":" + this.latestActionOutput[4]
                + ",\"attack\":" + this.latestActionOutput[5]
                + ",\"use\":" + this.latestActionOutput[6]
                + ",\"yawDelta\":" + this.latestActionOutput[11]
                + ",\"pitchDelta\":" + this.latestActionOutput[12]
                + "}}";
    }

    private void initialize(long seed) {
        SplittableRandom random = new SplittableRandom(seed ^ 0xA0761D6478BD642FL);
        initializeMatrix(this.fastInput, random, 0.11F);
        initializeMatrix(this.fastRecurrent, random, 0.045F);
        initializeMatrix(this.fastSlow, random, 0.08F);
        initializeMatrix(this.slowInput, random, 0.075F);
        initializeMatrix(this.slowRecurrent, random, 0.035F);
        for (int i = 0; i < READOUT_SIZE; i++) {
            this.actionCovariance[i][i] = INITIAL_COVARIANCE;
        }
        for (int i = 0; i < TRANSITION_READOUT_SIZE; i++) {
            this.predictionCovariance[i][i] = INITIAL_COVARIANCE;
        }
    }

    private static void initializeMatrix(float[][] matrix, SplittableRandom random, float scale) {
        for (float[] row : matrix) {
            for (int i = 0; i < row.length; i++) {
                row[i] = (float) random.nextDouble(-scale, scale);
            }
        }
    }

    private float[] advance(float[] features, float[] fastState, float[] slowState) {
        this.lastAdvanceFeatures = features.clone();
        this.lastAdvanceFastBefore = fastState.clone();
        this.lastAdvanceSlowBefore = slowState.clone();
        float[] nextFast = new float[FAST_SIZE];
        for (int neuron = 0; neuron < FAST_SIZE; neuron++) {
            double value = this.fastBias[neuron];
            for (int input = 0; input < FEATURE_COUNT; input++) {
                value += this.fastInput[neuron][input] * features[input];
            }
            for (int source = 0; source < FAST_SIZE; source++) {
                value += this.fastRecurrent[neuron][source] * fastState[source];
            }
            for (int source = 0; source < SLOW_SIZE; source++) {
                value += this.fastSlow[neuron][source] * slowState[source];
            }
            nextFast[neuron] = (float) Math.tanh(value);
        }

        float[] nextSlow = new float[SLOW_SIZE];
        float[] slowCandidates = new float[SLOW_SIZE];
        for (int neuron = 0; neuron < SLOW_SIZE; neuron++) {
            double value = this.slowBias[neuron];
            for (int input = 0; input < FEATURE_COUNT; input++) {
                value += this.slowInput[neuron][input] * features[input];
            }
            for (int source = 0; source < SLOW_SIZE; source++) {
                value += this.slowRecurrent[neuron][source] * slowState[source];
            }
            float candidate = (float) Math.tanh(value);
            slowCandidates[neuron] = candidate;
            nextSlow[neuron] = slowState[neuron] * 0.94F + candidate * 0.06F;
        }

        this.lastAdvanceFastAfter = nextFast.clone();
        this.lastAdvanceSlowCandidate = slowCandidates;
        System.arraycopy(nextFast, 0, fastState, 0, FAST_SIZE);
        System.arraycopy(nextSlow, 0, slowState, 0, SLOW_SIZE);
        return readoutVector(fastState, slowState);
    }

    private float[] trainAction(float[] readout, HumanActionPacket sample) {
        float[] target = new float[ACTION_COUNT];
        boolean[] mask = new boolean[ACTION_COUNT];
        if (sample.screenMode() == HumanActionPacket.GAME) {
            target[0] = sample.forward();
            target[1] = sample.strafe();
            target[2] = binary(sample.jump());
            target[3] = binary(sample.sneak());
            target[4] = binary(sample.sprint());
            target[5] = binary(sample.attack());
            target[6] = binary(sample.use());
            target[11] = clamp(sample.yawDelta() / 90.0F, -1.0F, 1.0F);
            target[12] = clamp(sample.pitchDelta() / 45.0F, -1.0F, 1.0F);
            target[hotbarTarget(sample.previousSelectedSlot(), sample.selectedSlot())] = 1.0F;
            Arrays.fill(mask, 0, 7, true);
            mask[11] = true;
            mask[12] = true;
            Arrays.fill(mask, 13, 23, true);
            target[23] = binary(sample.keyPressed(HumanActionPacket.KEY_DROP));
            target[24] = binary(sample.keyPressed(HumanActionPacket.KEY_SWAP_OFFHAND));
            target[25] = binary(sample.keyPressed(HumanActionPacket.KEY_INVENTORY));
            target[26] = binary(sample.keyPressed(HumanActionPacket.KEY_CHAT));
            target[27] = binary(sample.keyPressed(HumanActionPacket.KEY_PICK_BLOCK));
            target[28] = binary(sample.keyPressed(HumanActionPacket.KEY_PLAYER_LIST));
            target[29] = binary(sample.keyPressed(HumanActionPacket.KEY_PERSPECTIVE));
            Arrays.fill(mask, 23, 30, true);
        } else if (sample.screenMode() == HumanActionPacket.INVENTORY
                || sample.screenMode() == HumanActionPacket.CONTAINER) {
            target[7] = binary(sample.screenMode() == HumanActionPacket.INVENTORY);
            target[8] = binary(sample.screenMode() == HumanActionPacket.CONTAINER);
            target[9] = binary(sample.mouseButton() == 0);
            target[10] = binary(sample.mouseButton() == 1);
            mask[7] = true;
            mask[8] = true;
            mask[9] = true;
            mask[10] = true;
        } else {
            return target;
        }
        this.updateRecurrentCore(readout, target, mask);
        this.lastActionLoss = this.updateReadout(
                this.actionWeights,
                this.actionCovariance,
                readout,
                target,
                mask
        );
        return target;
    }

    private void updateRecurrentCore(float[] readout, float[] target, boolean[] mask) {
        if (this.lastAdvanceFeatures == null
                || this.lastAdvanceFastBefore == null
                || this.lastAdvanceSlowBefore == null
                || this.lastAdvanceFastAfter == null
                || this.lastAdvanceSlowCandidate == null) return;

        float[] gradient = new float[READOUT_SIZE];
        int active = 0;
        for (int output = 0; output < ACTION_COUNT; output++) {
            if (!mask[output]) continue;
            double prediction = 0.0D;
            for (int i = 0; i < READOUT_SIZE; i++) {
                prediction += this.actionWeights[output][i] * readout[i];
            }
            double error = prediction - target[output];
            if (!Double.isFinite(error)) continue;
            active++;
            for (int i = 0; i < READOUT_SIZE - 1; i++) {
                gradient[i] += (float) (2.0D * error * this.actionWeights[output][i]);
            }
        }
        if (active == 0) return;
        float normalizer = 1.0F / active;
        for (int i = 0; i < gradient.length; i++) gradient[i] *= normalizer;

        for (int neuron = 0; neuron < FAST_SIZE; neuron++) {
            float activation = this.lastAdvanceFastAfter[neuron];
            float delta = clamp(gradient[neuron], -3.0F, 3.0F)
                    * (1.0F - activation * activation);
            this.fastBias[neuron] -= RESERVOIR_LEARNING_RATE * delta;
            for (int input = 0; input < FEATURE_COUNT; input++) {
                this.fastInput[neuron][input] -= RESERVOIR_LEARNING_RATE
                        * delta * this.lastAdvanceFeatures[input];
            }
            for (int source = 0; source < FAST_SIZE; source++) {
                this.fastRecurrent[neuron][source] -= RESERVOIR_LEARNING_RATE
                        * delta * this.lastAdvanceFastBefore[source];
            }
            for (int source = 0; source < SLOW_SIZE; source++) {
                this.fastSlow[neuron][source] -= RESERVOIR_LEARNING_RATE
                        * delta * this.lastAdvanceSlowBefore[source];
            }
        }

        for (int neuron = 0; neuron < SLOW_SIZE; neuron++) {
            int index = FAST_SIZE + neuron;
            float candidate = this.lastAdvanceSlowCandidate[neuron];
            float delta = clamp(gradient[index], -3.0F, 3.0F)
                    * 0.06F * (1.0F - candidate * candidate);
            this.slowBias[neuron] -= RESERVOIR_LEARNING_RATE * delta;
            for (int input = 0; input < FEATURE_COUNT; input++) {
                this.slowInput[neuron][input] -= RESERVOIR_LEARNING_RATE
                        * delta * this.lastAdvanceFeatures[input];
            }
            for (int source = 0; source < SLOW_SIZE; source++) {
                this.slowRecurrent[neuron][source] -= RESERVOIR_LEARNING_RATE
                        * delta * this.lastAdvanceSlowBefore[source];
            }
        }
    }

    private float trainPrediction(float[] readout, float[] nextFeatures) {
        boolean[] mask = new boolean[FEATURE_COUNT];
        Arrays.fill(mask, true);
        return this.updateReadout(
                this.predictionWeights,
                this.predictionCovariance,
                readout,
                nextFeatures,
                mask
        );
    }

    private float updateReadout(
            float[][] weights,
            float[][] covariance,
            float[] input,
            float[] target,
            boolean[] mask
    ) {
        int dimension = input.length;
        if (covariance.length != dimension) return 0.0F;
        float[] projected = new float[dimension];
        for (int i = 0; i < dimension; i++) {
            double sum = 0.0D;
            for (int j = 0; j < dimension; j++) {
                sum += covariance[i][j] * input[j];
            }
            projected[i] = (float) sum;
        }

        double denominator = 1.0D / FORGETTING_FACTOR;
        for (int i = 0; i < dimension; i++) {
            denominator += input[i] * projected[i];
        }
        if (!Double.isFinite(denominator) || denominator <= 1.0E-6D) {
            return 0.0F;
        }

        float scale = (float) (1.0D / denominator);
        float[] gain = new float[dimension];
        for (int i = 0; i < dimension; i++) {
            gain[i] = projected[i] * scale;
        }

        double loss = 0.0D;
        int active = 0;
        for (int output = 0; output < target.length; output++) {
            if (!mask[output]) continue;
            double prediction = 0.0D;
            for (int i = 0; i < dimension; i++) {
                prediction += weights[output][i] * input[i];
            }
            double error = target[output] - prediction;
            if (!Double.isFinite(error)) continue;
            loss += error * error;
            active++;
            for (int i = 0; i < dimension; i++) {
                weights[output][i] += gain[i] * (float) error;
            }
        }

        for (int row = 0; row < dimension; row++) {
            for (int column = 0; column < dimension; column++) {
                covariance[row][column] = (
                        covariance[row][column]
                                - gain[row] * projected[column]
                ) / FORGETTING_FACTOR;
                if (!Float.isFinite(covariance[row][column])) {
                    covariance[row][column] = row == column ? INITIAL_COVARIANCE : 0.0F;
                }
            }
        }
        return active == 0 ? 0.0F : (float) (loss / active);
    }

    private float[] predictAction(float[] readout) {
        float[] output = new float[ACTION_COUNT];
        for (int action = 0; action < ACTION_COUNT; action++) {
            double value = 0.0D;
            for (int i = 0; i < READOUT_SIZE; i++) {
                value += this.actionWeights[action][i] * readout[i];
            }
            output[action] = clamp((float) value, -1.0F, 1.0F);
        }
        return output;
    }

    private static float[] transitionReadout(float[] readout, float[] action) {
        float[] result = new float[TRANSITION_READOUT_SIZE];
        System.arraycopy(readout, 0, result, 0, READOUT_SIZE);
        if (action != null) {
            System.arraycopy(action, 0, result, READOUT_SIZE, Math.min(ACTION_COUNT, action.length));
        }
        return result;
    }

    private static float[] readoutVector(float[] fast, float[] slow) {
        float[] result = new float[READOUT_SIZE];
        System.arraycopy(fast, 0, result, 0, FAST_SIZE);
        System.arraycopy(slow, 0, result, FAST_SIZE, SLOW_SIZE);
        result[READOUT_SIZE - 1] = 1.0F;
        return result;
    }

    private static float[] encode(
            PerceptionFrame frame,
            ServerPlayer actor,
            HumanActionPacket sample,
            List<String> events
    ) {
        float[] features = new float[FEATURE_COUNT];
        var self = frame.self();
        var velocity = actor.getDeltaMovement();
        features[0] = self.healthRatio();
        features[1] = actor.getFoodData().getFoodLevel() / 20.0F;
        features[2] = actor.getArmorValue() / 20.0F;
        features[3] = self.onGround() ? 1.0F : 0.0F;
        features[4] = self.inWater() ? 1.0F : 0.0F;
        features[5] = clamp((float) velocity.horizontalDistance() / 0.45F, 0.0F, 1.0F);
        features[6] = clamp((float) velocity.y / 0.65F, -1.0F, 1.0F);

        float yaw = sample == null ? actor.getYHeadRot() : sample.yaw();
        float pitch = sample == null ? actor.getXRot() : sample.pitch();
        double yawRadians = Math.toRadians(yaw);
        features[7] = (float) Math.sin(yawRadians);
        features[8] = (float) Math.cos(yawRadians);
        features[9] = clamp(pitch / 90.0F, -1.0F, 1.0F);

        double dayAngle = Math.floorMod(frame.environment().dayTime(), 24000L)
                * Math.PI * 2.0D / 24000.0D;
        features[10] = (float) Math.sin(dayAngle);
        features[11] = (float) Math.cos(dayAngle);
        features[12] = frame.environment().raining() ? 1.0F : 0.0F;
        features[13] = frame.environment().thundering() ? 1.0F : 0.0F;
        encodeHash(frame.self().dimension(), features, 14);
        features[16] = frame.environment().isNight() ? 1.0F : 0.0F;

        int inventoryOccupied = 0;
        if (sample != null) {
            String[] ids = sample.inventoryItems();
            int[] counts = sample.inventoryCounts();
            int[] damage = sample.inventoryDamage();
            for (int slot = 0; slot < HumanActionPacket.INVENTORY_SLOT_COUNT; slot++) {
                if (counts[slot] > 0 && !ids[slot].isBlank()) inventoryOccupied++;
            }
            features[18] = sample.selectedSlot() / 8.0F;
            features[19] = sample.inventoryChanged() ? 1.0F : 0.0F;
            features[20] = sample.screenMode() / 4.0F;
            features[21] = sample.mouseButton() / 2.0F;
            features[22] = clamp(sample.mouseX() / (float) sample.screenWidth(), 0.0F, 1.0F);
            features[23] = clamp(sample.mouseY() / (float) sample.screenHeight(), 0.0F, 1.0F);
            features[CARRIED_COUNT_FEATURE] = clamp(sample.carriedCount() / 64.0F, 0.0F, 1.0F);
            features[MENU_SLOT_FEATURE] = clamp(sample.menuSlotCount() / 128.0F, 0.0F, 1.0F);
            features[CARRIED_ITEM_FEATURE] = (float) Math.sin(sample.carriedItem().hashCode() * 0.000013D);
            encodeInventory(features, ids, counts, damage);
        } else {
            for (int slot = 0; slot < actor.getInventory().getContainerSize(); slot++) {
                if (!actor.getInventory().getItem(slot).isEmpty()) inventoryOccupied++;
            }
            features[18] = actor.getInventory().selected / 8.0F;
            features[MENU_SLOT_FEATURE] = clamp(actor.containerMenu.slots.size() / 128.0F, 0.0F, 1.0F);
            ItemStack carried = actor.containerMenu.getCarried();
            features[CARRIED_ITEM_FEATURE] = (float) Math.sin((carried.isEmpty() ? 0
                    : net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(carried.getItem()).toString().hashCode()) * 0.000013D);
            for (int slot = 0; slot < HumanActionPacket.INVENTORY_SLOT_COUNT; slot++) {
                ItemStack stack = actor.getInventory().getItem(slot);
                encodeItem(features, 24 + slot * 5, stack, stack.isEmpty() ? ""
                        : net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem()).toString());
            }
        }
        features[17] = inventoryOccupied / 41.0F;

        var entities = frame.entities().stream()
                .sorted(Comparator.comparingDouble(EntityObservation::distance))
                .limit(MAX_ENTITIES)
                .toList();
        features[229] = entities.size() / (float) MAX_ENTITIES;
        for (int i = 0; i < entities.size(); i++) {
            EntityObservation entity = entities.get(i);
            int offset = 230 + i * 9;
            features[offset] = entity.kind().ordinal() / 3.0F;
            features[offset + 1] = (float) Math.sin(Math.toRadians(entity.position().x() - self.position().x()));
            features[offset + 2] = (float) Math.sin(Math.toRadians(entity.position().z() - self.position().z()));
            features[offset + 3] = clamp((float) entity.distance() / 38.0F, 0.0F, 1.0F);
            features[offset + 4] = clamp((float) entity.velocity().horizontalLength() / 0.45F, 0.0F, 1.0F);
            features[offset + 5] = entity.peripheral() ? 1.0F : 0.0F;
            features[offset + 6] = entity.lookingAtSelf() ? 1.0F : 0.0F;
            encodeHash(entity.typeId(), features, offset + 7);
        }

        var blocks = frame.blocks().stream()
                .limit(MAX_BLOCKS)
                .toList();
        features[BLOCK_COUNT_FEATURE] = blocks.size() / (float) MAX_BLOCKS;
        for (int i = 0; i < blocks.size(); i++) {
            BlockObservation block = blocks.get(i);
            int offset = BLOCK_FEATURE_OFFSET + i * BLOCK_FEATURES_PER_RAY;
            features[offset] = block.hit() ? 1.0F : 0.0F;
            features[offset + 1] = clamp((float) block.distance() / 24.0F, 0.0F, 1.0F);
            features[offset + 2] = block.hit()
                    ? clamp((BlockPos.getX(block.packedPosition()) + 0.5F - (float) self.position().x()) / 24.0F, -1.0F, 1.0F)
                    : 0.0F;
            features[offset + 3] = block.hit()
                    ? clamp((BlockPos.getY(block.packedPosition()) + 0.5F - (float) self.position().y()) / 24.0F, -1.0F, 1.0F)
                    : 0.0F;
            features[offset + 4] = block.hit()
                    ? clamp((BlockPos.getZ(block.packedPosition()) + 0.5F - (float) self.position().z()) / 24.0F, -1.0F, 1.0F)
                    : 0.0F;
            features[offset + 5] = block.yawOffset() / 72.0F;
            features[offset + 6] = block.pitchOffset() / 45.0F;
            features[offset + 7] = block.faceX();
            features[offset + 8] = block.faceY();
            features[offset + 9] = block.faceZ();
            features[offset + 10] = block.centerRay() ? 1.0F : 0.0F;
            encodeHash(block.blockId(), features, offset + 11);
            features[offset + 13] = clamp(block.destroySpeed() / 10.0F, -1.0F, 1.0F);
            features[offset + 14] = block.requiresCorrectTool() ? 1.0F : 0.0F;
            features[offset + 15] = block.solid() ? 1.0F : 0.0F;
            features[offset + 16] = block.fluid() ? 1.0F : 0.0F;
            features[offset + 17] = block.blockLight() / 15.0F;
        }

        features[SELF_CONTEXT_OFFSET] = (float) Math.tanh(actor.getX() / 512.0D);
        features[SELF_CONTEXT_OFFSET + 1] = (float) Math.tanh(actor.getY() / 128.0D);
        features[SELF_CONTEXT_OFFSET + 2] = (float) Math.tanh(actor.getZ() / 512.0D);
        features[SELF_CONTEXT_OFFSET + 3] = clamp((float) velocity.x / 0.7F, -1.0F, 1.0F);
        features[SELF_CONTEXT_OFFSET + 4] = clamp((float) velocity.y / 0.7F, -1.0F, 1.0F);
        features[SELF_CONTEXT_OFFSET + 5] = clamp((float) velocity.z / 0.7F, -1.0F, 1.0F);
        double bodyYawRadians = Math.toRadians(actor.getYRot());
        features[SELF_CONTEXT_OFFSET + 6] = (float) Math.sin(bodyYawRadians);
        features[SELF_CONTEXT_OFFSET + 7] = (float) Math.cos(bodyYawRadians);
        features[SELF_CONTEXT_OFFSET + 8] = actor.isSprinting() ? 1.0F : 0.0F;
        encodeEvents(features, events);
        return features;
    }

    private static void encodeInventory(
            float[] features,
            String[] ids,
            int[] counts,
            int[] damage
    ) {
        for (int slot = 0; slot < HumanActionPacket.INVENTORY_SLOT_COUNT; slot++) {
            String id = ids[slot];
            int count = counts[slot];
            ItemStack stack = stackFromRegistry(id, count, damage[slot]);
            encodeItem(features, 24 + slot * 5, stack, id);
        }
    }

    private static void encodeItem(float[] features, int offset, ItemStack stack, String id) {
        if (stack.isEmpty()) return;
        encodeHash(id, features, offset);
        features[offset + 2] = clamp(stack.getCount() / 64.0F, 0.0F, 1.0F);
        features[offset + 3] = stack.isDamageableItem()
                ? clamp((stack.getMaxDamage() - stack.getDamageValue()) / (float) stack.getMaxDamage(), 0.0F, 1.0F)
                : 0.0F;
        features[offset + 4] = (stack.getItem() instanceof DiggerItem ? 0.33F : 0.0F)
                + (stack.isEdible() ? 0.33F : 0.0F)
                + (stack.getItem() instanceof BlockItem ? 0.34F : 0.0F);
    }

    private static ItemStack stackFromRegistry(String id, int count, int remainingDurability) {
        if (id == null || id.isBlank() || count <= 0) return ItemStack.EMPTY;
        net.minecraft.resources.ResourceLocation key = net.minecraft.resources.ResourceLocation.tryParse(id);
        if (key == null) return ItemStack.EMPTY;
        var item = net.minecraft.core.registries.BuiltInRegistries.ITEM.get(key);
        if (item == net.minecraft.world.item.Items.AIR) return ItemStack.EMPTY;
        ItemStack stack = new ItemStack(item, Math.max(1, Math.min(64, count)));
        if (stack.isDamageableItem()) {
            int remaining = Math.max(0, Math.min(stack.getMaxDamage(), remainingDurability));
            stack.setDamageValue(stack.getMaxDamage() - remaining);
        }
        return stack;
    }

    private static void encodeEvents(float[] features, List<String> events) {
        if (events == null || events.isEmpty()) return;
        int count = Math.min(64, events.size());
        for (String event : events) {
            if (event == null || event.isBlank()) continue;
            int separator = event.indexOf('|');
            String action = separator < 0 ? event : event.substring(0, separator);
            int bucket = switch (action) {
                case "BLOCK_BREAK" -> 0;
                case "BLOCK_PLACE" -> 1;
                case "BLOCK_LEFT_CLICK" -> 2;
                case "BLOCK_RIGHT_CLICK" -> 3;
                case "CRAFT" -> 4;
                case "SMELT" -> 5;
                case "ITEM_PICKUP" -> 6;
                case "ITEM_RIGHT_CLICK" -> 7;
                case "ITEM_USE_START" -> 8;
                case "ITEM_USE_FINISH" -> 9;
                case "ITEM_USE_STOP" -> 10;
                case "ENTITY_INTERACT" -> 11;
                case "ENTITY_INTERACT_SPECIFIC" -> 12;
                case "COMBAT_HIT" -> 13;
                case "ENTITY_KILL" -> 14;
                default -> 15;
            };
            features[EVENT_FEATURE_OFFSET + bucket] = Math.min(
                    1.0F,
                    features[EVENT_FEATURE_OFFSET + bucket] + 1.0F / count
            );
            int hash = event.hashCode();
            int slot = Math.floorMod(hash, 8);
            features[EVENT_HASH_OFFSET + slot] += (hash & 1) == 0 ? 0.125F : -0.125F;
        }
    }

    private static void encodeHash(String value, float[] target, int offset) {
        int hash = value == null ? 0 : value.hashCode();
        target[offset] = (float) Math.sin(hash * 0.000013D);
        target[offset + 1] = (float) Math.cos(hash * 0.000013D);
    }

    private static int hotbarTarget(int previousSlot, int selectedSlot) {
        int previous = Math.max(0, Math.min(8, previousSlot));
        int selected = Math.max(0, Math.min(8, selectedSlot));
        return previous == selected ? 22 : 13 + selected;
    }

    private static float binary(boolean value) {
        return value ? 1.0F : -1.0F;
    }

    private static float mix(float first, float second, float amount) {
        return clamp(first * (1.0F - amount) + second * amount, -1.0F, 1.0F);
    }

    private static float clamp(float value, float min, float max) {
        if (!Float.isFinite(value)) return 0.0F;
        return Math.max(min, Math.min(max, value));
    }

    private static float finite(float value) {
        return Float.isFinite(value) ? value : 0.0F;
    }

    private static byte[] pack(float[][] matrix) {
        int values = 0;
        for (float[] row : matrix) values += row.length;
        ByteBuffer buffer = ByteBuffer.allocate(values * Float.BYTES).order(ByteOrder.LITTLE_ENDIAN);
        for (float[] row : matrix) for (float value : row) buffer.putFloat(finite(value));
        return buffer.array();
    }

    private static void read(byte[] bytes, float[][] matrix) {
        int expected = 0;
        for (float[] row : matrix) expected += row.length;
        if (bytes == null || bytes.length != expected * Float.BYTES) return;
        ByteBuffer buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        for (float[] row : matrix) {
            for (int i = 0; i < row.length; i++) row[i] = finite(buffer.getFloat());
        }
    }

    private static byte[] packVector(float[] values) {
        ByteBuffer buffer = ByteBuffer.allocate(values.length * Float.BYTES).order(ByteOrder.LITTLE_ENDIAN);
        for (float value : values) buffer.putFloat(finite(value));
        return buffer.array();
    }

    private static void readVector(byte[] bytes, float[] target) {
        if (bytes == null || bytes.length != target.length * Float.BYTES) return;
        ByteBuffer buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < target.length; i++) target[i] = finite(buffer.getFloat());
    }

    private static void copy(float[] source, float[] target) {
        if (source == null || source.length != target.length) return;
        for (int i = 0; i < target.length; i++) target[i] = finite(source[i]);
    }
}
