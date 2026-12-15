package dev.xine.friend.brain;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;

public final class BasalGangliaSystem {
    public static final int ACTION_COUNT = 8;
    public static final int STATE_SIZE = 32;
    private static final double DISCOUNT = 0.94D;
    private static final double TRACE_DECAY = 0.82D;
    private static final double CRITIC_RATE = 0.018D;
    private static final double ACTOR_RATE = 0.0035D;
    private static final double POLICY_TEMPERATURE = 0.72D;
    private static final String[] ACTION_NAMES = {
            "ESCAPE", "GATHER", "CRAFT", "EXPLORE",
            "SOCIAL", "OBSERVE", "REST", "INTERACT"
    };

    private final float[][] actor = new float[ACTION_COUNT][STATE_SIZE];
    private final float[] critic = new float[STATE_SIZE];
    private final float[][] actorEligibility = new float[ACTION_COUNT][STATE_SIZE];
    private final float[] criticEligibility = new float[STATE_SIZE];
    private final long[] actionSelections = new long[ACTION_COUNT];

    private float[] pendingState;
    private int pendingAction = -1;
    private float pendingValue;
    private float pendingHealth;
    private int pendingFood;
    private double pendingInventoryProgress;
    private WorldVector pendingPosition;
    private WorldVector pendingTarget;
    private long pendingTick = Long.MIN_VALUE;
    private long transitions;
    private double cumulativeReward;
    private double lastReward;
    private double lastPredictionError;
    private double lastValue;
    private double policyEntropy;

    public double observeOutcome(
            PerceptionFrame frame,
            SelfModel.SelfSnapshot self,
            int newlyObservedCount,
            boolean planFailed,
            MotivationState motivation,
            CognitiveWorkspace workspace,
            NeuromodulatorSystem.NeuromodulatorState neuromodulators
    ) {
        if (frame == null || self == null || this.pendingState == null || this.pendingAction < 0) {
            return 0.0D;
        }

        double healthChange = (self.health() - this.pendingHealth) * 0.115D;
        double foodChange = (self.food() - this.pendingFood) * 0.025D;
        double inventoryAdvancement = (self.inventoryProgress() - this.pendingInventoryProgress) * 1.1D;
        double routeProgress = 0.0D;
        if (this.pendingTarget != null && this.pendingPosition != null) {
            double oldDistance = this.pendingPosition.distanceTo(this.pendingTarget);
            double newDistance = frame.self().position().distanceTo(this.pendingTarget);
            routeProgress = clamp((oldDistance - newDistance) * 0.045D, -0.12D, 0.12D);
        }

        double noveltyReward = Math.min(0.10D, Math.max(0, newlyObservedCount) * 0.018D);
        double bodilyCost = self.injuryNeed() * 0.035D + self.hungerNeed() * 0.018D;
        double movementCost = this.pendingAction == 6 ? 0.0D : 0.002D;
        double failureCost = planFailed ? 0.22D : 0.0D;
        double reward = clamp(
                healthChange + foodChange + inventoryAdvancement + routeProgress + noveltyReward
                        - bodilyCost - movementCost - failureCost,
                -1.0D,
                1.0D
        );

        float[] nextState = this.encodeState(frame, self, motivation, workspace, neuromodulators);
        double nextValue = this.value(nextState);
        double temporalDifference = clamp(
                reward + DISCOUNT * nextValue - this.pendingValue,
                -1.0D,
                1.0D
        );

        for (int feature = 0; feature < STATE_SIZE; feature++) {
            this.criticEligibility[feature] = (float) (
                    this.criticEligibility[feature] * DISCOUNT * TRACE_DECAY
                            + this.pendingState[feature]
            );
            this.critic[feature] = boundedWeight(
                    (float) (this.critic[feature] + CRITIC_RATE * temporalDifference
                            * this.criticEligibility[feature])
            );
        }

        double[] probabilities = this.policy(this.pendingState);
        for (int action = 0; action < ACTION_COUNT; action++) {
            double advantage = (action == this.pendingAction ? 1.0D : 0.0D) - probabilities[action];
            for (int feature = 0; feature < STATE_SIZE; feature++) {
                this.actorEligibility[action][feature] = (float) (
                        this.actorEligibility[action][feature] * DISCOUNT * TRACE_DECAY
                                + advantage * this.pendingState[feature]
                );
                this.actor[action][feature] = boundedWeight(
                        (float) (this.actor[action][feature]
                                + ACTOR_RATE * temporalDifference
                                * this.actorEligibility[action][feature])
                );
            }
        }

        if (planFailed || self.injuryNeed() > 0.85D) {
            this.clearEligibility();
        }

        this.lastReward = reward;
        this.cumulativeReward += reward;
        this.lastPredictionError = temporalDifference;
        this.lastValue = nextValue;
        this.transitions++;
        this.pendingState = null;
        this.pendingAction = -1;
        this.pendingTick = Long.MIN_VALUE;
        return temporalDifference;
    }

    public void rememberDecision(
            PerceptionFrame frame,
            SelfModel.SelfSnapshot self,
            MotivationState motivation,
            CognitiveWorkspace workspace,
            NeuromodulatorSystem.NeuromodulatorState neuromodulators,
            Goal goal,
            MotorCommand command,
            boolean survivalTaskActive
    ) {
        if (frame == null || self == null || motivation == null || workspace == null) return;
        int action = actionIndexFor(goal, command, survivalTaskActive);
        float[] state = this.encodeState(frame, self, motivation, workspace, neuromodulators);
        this.pendingState = state;
        this.pendingAction = action;
        this.pendingValue = (float) this.value(state);
        this.pendingHealth = self.health();
        this.pendingFood = self.food();
        this.pendingInventoryProgress = self.inventoryProgress();
        this.pendingPosition = frame.self().position();
        this.pendingTarget = goal == null ? null : goal.targetPosition();
        this.pendingTick = frame.gameTick();
        this.actionSelections[action]++;
        this.policyEntropy = this.entropy(this.policy(state));
    }

    public Goal selectGoal(Goal candidate, Goal current, float[] state) {
        return this.selectGoal(candidate, current, state, null);
    }

    public Goal selectGoal(Goal candidate, Goal current, float[] state, double[] episodicBias) {
        if (candidate == null || candidate.type() == GoalType.ESCAPE || current == null
                || current.type() == GoalType.ESCAPE || candidate.key().equals(current.key())
                || candidate.priority() >= current.priority() + 35) {
            return candidate;
        }

        int candidateAction = actionIndexFor(candidate, null, false);
        int currentAction = actionIndexFor(current, null, false);
        double candidateScore = this.actionScore(candidateAction, state)
                + episodicBias(episodicBias, candidateAction) * 0.18D;
        double currentScore = this.actionScore(currentAction, state)
                + episodicBias(episodicBias, currentAction) * 0.18D;
        if (currentScore > candidateScore + 0.16D) {
            return current;
        }
        return candidate;
    }

    private static double episodicBias(double[] bias, int action) {
        return bias == null || action < 0 || action >= bias.length ? 0.0D : bias[action];
    }

    public float[] encodeState(
            PerceptionFrame frame,
            SelfModel.SelfSnapshot self,
            MotivationState motivation,
            CognitiveWorkspace workspace,
            NeuromodulatorSystem.NeuromodulatorState neuromodulators
    ) {
        float[] state = new float[STATE_SIZE];
        state[0] = (float) clamp(self.health() / 20.0D, 0.0D, 1.0D);
        state[1] = (float) clamp(self.food() / 20.0D, 0.0D, 1.0D);
        state[2] = (float) clamp(self.armor() / 20.0D, 0.0D, 1.0D);
        state[3] = frame.self().onGround() ? 1.0F : 0.0F;
        state[4] = frame.self().inWater() ? 1.0F : 0.0F;
        state[5] = (float) clamp(self.horizontalSpeed() / 0.35D, 0.0D, 1.0D);
        state[6] = (float) clamp(self.velocity().y() / 0.8D, -1.0D, 1.0D);
        state[7] = frame.environment().isNight() ? 1.0F : 0.0F;
        state[8] = frame.environment().raining() ? 1.0F : 0.0F;

        double nearestHostile = frame.entities().stream()
                .filter(entity -> entity.visible() && entity.kind() == EntityKind.HOSTILE)
                .mapToDouble(EntityObservation::distance)
                .min()
                .orElse(40.0D);
        double nearestPassive = frame.entities().stream()
                .filter(entity -> entity.visible() && entity.kind() == EntityKind.PASSIVE)
                .mapToDouble(EntityObservation::distance)
                .min()
                .orElse(40.0D);
        state[9] = (float) clamp(1.0D - nearestHostile / 24.0D, 0.0D, 1.0D);
        state[10] = (float) clamp(1.0D - nearestPassive / 24.0D, 0.0D, 1.0D);
        state[11] = (float) clamp(frame.entities().size() / 12.0D, 0.0D, 1.0D);

        if (workspace != null) {
            state[12] = (float) workspace.activation(CognitiveWorkspace.ContentType.THREAT);
            state[13] = (float) workspace.activation(CognitiveWorkspace.ContentType.NOVELTY);
            state[14] = (float) workspace.activation(CognitiveWorkspace.ContentType.BODY_NEED);
            state[15] = (float) workspace.activation(CognitiveWorkspace.ContentType.OBSTACLE);
            state[16] = (float) workspace.activation(CognitiveWorkspace.ContentType.SOCIAL_CUE);
            state[17] = (float) Math.max(
                    workspace.activation(CognitiveWorkspace.ContentType.MEMORY_RECALL),
                    workspace.activation(CognitiveWorkspace.ContentType.SEMANTIC_KNOWLEDGE) * 0.4D
            );
        }

        if (motivation != null) {
            state[18] = (float) motivation.safety();
            state[19] = (float) motivation.curiosity();
            state[20] = (float) motivation.fatigue();
            state[21] = (float) motivation.competence();
            state[22] = (float) motivation.social();
        }

        double yaw = Math.toRadians(frame.self().yaw());
        state[23] = (float) Math.sin(yaw);
        state[24] = (float) Math.cos(yaw);
        state[25] = (float) clamp(self.movementCapacity(), 0.0D, 1.0D);
        state[26] = (float) clamp(self.hungerNeed(), 0.0D, 1.0D);
        state[27] = (float) clamp(self.injuryNeed(), 0.0D, 1.0D);
        if (neuromodulators != null) {
            state[28] = (float) neuromodulators.dopamineTone();
            state[29] = (float) neuromodulators.norepinephrine();
            state[30] = (float) neuromodulators.acetylcholine();
            state[31] = (float) neuromodulators.serotonin();
        }
        return state;
    }

    public double actionScore(int action, float[] state) {
        if (state == null || state.length != STATE_SIZE) return 0.0D;
        return this.logit(action, state) + this.value(state) * 0.08D;
    }

    public long transitions() {
        return this.transitions;
    }

    public long actionSelections(int action) {
        return action < 0 || action >= ACTION_COUNT ? 0L : this.actionSelections[action];
    }

    public double lastReward() {
        return this.lastReward;
    }

    public double lastPredictionError() {
        return this.lastPredictionError;
    }

    public CompoundTag saveState() {
        CompoundTag tag = new CompoundTag();
        tag.putInt("Version", 1);
        tag.putByteArray("Actor", pack(flatten(this.actor)));
        tag.putByteArray("Critic", pack(this.critic));
        tag.putByteArray("ActorEligibility", pack(flatten(this.actorEligibility)));
        tag.putByteArray("CriticEligibility", pack(this.criticEligibility));
        tag.putLongArray("ActionSelections", this.actionSelections);
        tag.putLong("Transitions", this.transitions);
        tag.putDouble("CumulativeReward", this.cumulativeReward);
        tag.putDouble("LastReward", this.lastReward);
        tag.putDouble("LastPredictionError", this.lastPredictionError);
        tag.putDouble("LastValue", this.lastValue);
        tag.putDouble("PolicyEntropy", this.policyEntropy);
        if (this.pendingState != null) {
            tag.putByteArray("PendingState", pack(this.pendingState));
            tag.putInt("PendingAction", this.pendingAction);
            tag.putFloat("PendingValue", this.pendingValue);
            tag.putFloat("PendingHealth", this.pendingHealth);
            tag.putInt("PendingFood", this.pendingFood);
            tag.putDouble("PendingInventoryProgress", this.pendingInventoryProgress);
            tag.putLong("PendingTick", this.pendingTick);
            if (this.pendingPosition != null) {
                tag.putBoolean("HasPendingPosition", true);
                tag.putDouble("PendingX", this.pendingPosition.x());
                tag.putDouble("PendingY", this.pendingPosition.y());
                tag.putDouble("PendingZ", this.pendingPosition.z());
            }
            if (this.pendingTarget != null) {
                tag.putBoolean("HasPendingTarget", true);
                tag.putDouble("TargetX", this.pendingTarget.x());
                tag.putDouble("TargetY", this.pendingTarget.y());
                tag.putDouble("TargetZ", this.pendingTarget.z());
            }
        }
        return tag;
    }

    public void loadState(CompoundTag tag) {
        if (tag == null || tag.getInt("Version") != 1) return;
        read(tag.getByteArray("Actor"), this.actor);
        read(tag.getByteArray("Critic"), this.critic);
        read(tag.getByteArray("ActorEligibility"), this.actorEligibility);
        read(tag.getByteArray("CriticEligibility"), this.criticEligibility);
        long[] counts = tag.getLongArray("ActionSelections");
        System.arraycopy(counts, 0, this.actionSelections, 0, Math.min(counts.length, this.actionSelections.length));
        this.transitions = Math.max(0L, tag.getLong("Transitions"));
        this.cumulativeReward = finite(tag.getDouble("CumulativeReward"));
        this.lastReward = finite(tag.getDouble("LastReward"));
        this.lastPredictionError = finite(tag.getDouble("LastPredictionError"));
        this.lastValue = finite(tag.getDouble("LastValue"));
        this.policyEntropy = Math.max(0.0D, finite(tag.getDouble("PolicyEntropy")));
        this.pendingState = null;
        this.pendingAction = -1;
        if (tag.contains("PendingState")) {
            float[] saved = unpack(tag.getByteArray("PendingState"), STATE_SIZE);
            if (saved != null) {
                this.pendingState = saved;
                this.pendingAction = Math.max(-1, Math.min(ACTION_COUNT - 1, tag.getInt("PendingAction")));
                this.pendingValue = finite(tag.getFloat("PendingValue"));
                this.pendingHealth = finite(tag.getFloat("PendingHealth"));
                this.pendingFood = Math.max(0, Math.min(20, tag.getInt("PendingFood")));
                this.pendingInventoryProgress = clamp(tag.getDouble("PendingInventoryProgress"), 0.0D, 1.0D);
                this.pendingTick = tag.getLong("PendingTick");
                this.pendingPosition = tag.getBoolean("HasPendingPosition")
                        ? new WorldVector(tag.getDouble("PendingX"), tag.getDouble("PendingY"), tag.getDouble("PendingZ"))
                        : null;
                this.pendingTarget = tag.getBoolean("HasPendingTarget")
                        ? new WorldVector(tag.getDouble("TargetX"), tag.getDouble("TargetY"), tag.getDouble("TargetZ"))
                        : null;
            }
        }
    }

    public String diagnosticsJson() {
        StringBuilder json = new StringBuilder(1024);
        json.append("{\"transitions\":").append(this.transitions)
                .append(",\"lastReward\":").append(this.lastReward)
                .append(",\"lastPredictionError\":").append(this.lastPredictionError)
                .append(",\"value\":").append(this.lastValue)
                .append(",\"policyEntropy\":").append(this.policyEntropy)
                .append(",\"actionSelections\":[");
        for (int i = 0; i < ACTION_COUNT; i++) {
            if (i > 0) json.append(',');
            json.append("{\"action\":\"").append(ACTION_NAMES[i])
                    .append("\",\"count\":").append(this.actionSelections[i]).append('}');
        }
        return json.append("]}").toString();
    }

    private double value(float[] state) {
        double result = 0.0D;
        for (int i = 0; i < STATE_SIZE; i++) result += this.critic[i] * state[i];
        return clamp(result, -2.0D, 2.0D);
    }

    private double logit(int action, float[] state) {
        if (action < 0 || action >= ACTION_COUNT) return 0.0D;
        double result = 0.0D;
        for (int i = 0; i < STATE_SIZE; i++) result += this.actor[action][i] * state[i];
        return clamp(result, -4.0D, 4.0D);
    }

    private double[] policy(float[] state) {
        double[] probabilities = new double[ACTION_COUNT];
        double maximum = Double.NEGATIVE_INFINITY;
        for (int action = 0; action < ACTION_COUNT; action++) {
            probabilities[action] = this.logit(action, state) / POLICY_TEMPERATURE;
            maximum = Math.max(maximum, probabilities[action]);
        }

        double total = 0.0D;
        for (int action = 0; action < ACTION_COUNT; action++) {
            probabilities[action] = Math.exp(probabilities[action] - maximum);
            total += probabilities[action];
        }
        if (!Double.isFinite(total) || total <= 0.0D) {
            Arrays.fill(probabilities, 1.0D / ACTION_COUNT);
            return probabilities;
        }
        for (int action = 0; action < ACTION_COUNT; action++) probabilities[action] /= total;
        return probabilities;
    }

    private double entropy(double[] probabilities) {
        double value = 0.0D;
        for (double probability : probabilities) {
            if (probability > 1.0E-12D) value -= probability * Math.log(probability);
        }
        return value;
    }

    public static int actionIndexFor(Goal goal, MotorCommand command, boolean survivalTaskActive) {
        if (command != null && command.description().toLowerCase(java.util.Locale.ROOT).contains("crafted")) {
            return 2;
        }
        if (survivalTaskActive) {
            if (command != null && (command.description().toLowerCase(java.util.Locale.ROOT).contains("craft")
                    || command.description().toLowerCase(java.util.Locale.ROOT).contains("station"))) {
                return 2;
            }
            return 1;
        }
        if (goal == null) return 6;
        return switch (goal.type()) {
            case ESCAPE -> 0;
            case EXPLORE -> 3;
            case APPROACH_PLAYER, SOCIALIZE -> 4;
            case OBSERVE -> 5;
            case IDLE -> 6;
        };
    }

    public static String actionName(int action) {
        return action < 0 || action >= ACTION_NAMES.length ? "UNKNOWN" : ACTION_NAMES[action];
    }

    private void clearEligibility() {
        Arrays.fill(this.criticEligibility, 0.0F);
        for (float[] row : this.actorEligibility) Arrays.fill(row, 0.0F);
    }

    private static float[] flatten(float[][] matrix) {
        int count = 0;
        for (float[] row : matrix) count += row.length;
        float[] values = new float[count];
        int offset = 0;
        for (float[] row : matrix) {
            System.arraycopy(row, 0, values, offset, row.length);
            offset += row.length;
        }
        return values;
    }

    private static byte[] pack(float[] values) {
        ByteBuffer buffer = ByteBuffer.allocate(values.length * Float.BYTES).order(ByteOrder.LITTLE_ENDIAN);
        for (float value : values) buffer.putFloat(Float.isFinite(value) ? value : 0.0F);
        return buffer.array();
    }

    private static float[] unpack(byte[] bytes, int size) {
        if (bytes == null || bytes.length != size * Float.BYTES) return null;
        ByteBuffer buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        float[] values = new float[size];
        for (int i = 0; i < size; i++) values[i] = finite(buffer.getFloat());
        return values;
    }

    private static void read(byte[] bytes, float[] target) {
        float[] values = unpack(bytes, target.length);
        if (values != null) System.arraycopy(values, 0, target, 0, target.length);
    }

    private static void read(byte[] bytes, float[][] target) {
        float[] values = unpack(bytes, flatten(target).length);
        if (values == null) return;
        int offset = 0;
        for (float[] row : target) {
            System.arraycopy(values, offset, row, 0, row.length);
            offset += row.length;
        }
    }

    private static float boundedWeight(float value) {
        return Float.isFinite(value) ? Math.max(-6.0F, Math.min(6.0F, value)) : 0.0F;
    }

    private static float finite(float value) {
        return Float.isFinite(value) ? value : 0.0F;
    }

    private static double finite(double value) {
        return Double.isFinite(value) ? value : 0.0D;
    }

    private static double clamp(double value) {
        return clamp(value, 0.0D, 1.0D);
    }

    private static double clamp(double value, double minimum, double maximum) {
        if (!Double.isFinite(value)) return 0.0D;
        return Math.max(minimum, Math.min(maximum, value));
    }
}