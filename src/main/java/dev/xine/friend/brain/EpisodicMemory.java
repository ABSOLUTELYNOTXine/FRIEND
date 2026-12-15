package dev.xine.friend.brain;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayDeque;
import java.util.Comparator;
import java.util.List;

public final class EpisodicMemory {
    private static final int CAPACITY = 512;
    private static final int STATE_SIZE = BasalGangliaSystem.STATE_SIZE;
    private static final int MAX_EPISODE_TICKS = 100;
    private static final double MIN_RECALL_SIMILARITY = 0.42D;

    private final ArrayDeque<Episode> episodes = new ArrayDeque<>();
    private PendingEpisode pending;
    private long storedEpisodes;
    private long recalledEpisodes;
    private long positiveOutcomes;
    private long negativeOutcomes;
    private double lastRecallStrength;

    public void rememberDecision(
            float[] state,
            int action,
            String actionName,
            Goal goal,
            SelfModel.SelfSnapshot self,
            long gameTick
    ) {
        if (state == null || state.length != STATE_SIZE || action < 0 || action >= BasalGangliaSystem.ACTION_COUNT
                || self == null) return;

        String goalKey = goal == null ? "" : goal.key();
        if (this.pending != null) {
            boolean sameIntent = this.pending.action == action
                    && this.pending.goalKey.equals(goalKey)
                    && this.pending.dimension.equals(self.dimension())
                    && gameTick - this.pending.tick < MAX_EPISODE_TICKS;
            if (sameIntent) return;
            this.finalizePending(gameTick);
        }

        this.pending = new PendingEpisode(
                state.clone(),
                action,
                actionName == null ? "UNKNOWN" : actionName,
                goalKey,
                goal == null ? null : goal.targetPosition(),
                self.position(),
                self.health(),
                self.food(),
                self.inventoryProgress(),
                gameTick,
                self.dimension()
        );
    }

    public void observeOutcome(
            SelfModel.SelfSnapshot self,
            long gameTick,
            double reward,
            double predictionError,
            boolean planFailed
    ) {
        if (this.pending == null || self == null || gameTick <= this.pending.lastObservedTick) return;

        this.pending.rewardSum += clamp(reward, -1.0D, 1.0D);
        this.pending.predictionErrorSum += clamp(predictionError, -1.0D, 1.0D);
        this.pending.outcomeUpdates++;
        this.pending.failed |= planFailed;
        this.pending.lastPosition = self.position();
        this.pending.lastHealth = self.health();
        this.pending.lastFood = self.food();
        this.pending.lastInventoryProgress = self.inventoryProgress();
        this.pending.lastObservedTick = gameTick;

        if (planFailed || gameTick - this.pending.tick >= MAX_EPISODE_TICKS) {
            this.finalizePending(gameTick);
        }
    }

    private void finalizePending(long outcomeTick) {
        if (this.pending == null) return;
        PendingEpisode pending = this.pending;
        this.pending = null;
        if (pending.outcomeUpdates == 0) return;

        double displacement = pending.position.distanceTo(pending.lastPosition);
        double healthDelta = pending.lastHealth - pending.health;
        int foodDelta = pending.lastFood - pending.food;
        double inventoryDelta = pending.lastInventoryProgress - pending.inventoryProgress;
        double totalReward = clamp(pending.rewardSum, -1.0D, 1.0D);
        double averagePredictionError = clamp(
                pending.predictionErrorSum / pending.outcomeUpdates,
                -1.0D,
                1.0D
        );
        long duration = Math.max(1L, outcomeTick - pending.tick);
        String outcome = "move=" + round(displacement)
                + ";health=" + round(healthDelta)
                + ";food=" + foodDelta
                + ";capability=" + round(inventoryDelta)
                + ";td=" + round(averagePredictionError)
                + ";duration=" + duration
                + ";updates=" + pending.outcomeUpdates
                + ";failed=" + pending.failed;

        Episode episode = new Episode(
                pending.state,
                pending.action,
                pending.actionName,
                pending.goalKey,
                pending.position,
                pending.target,
                pending.dimension,
                pending.tick,
                outcomeTick,
                totalReward,
                averagePredictionError,
                !pending.failed && pending.rewardSum > 0.015D,
                outcome
        );
        this.episodes.addLast(episode);
        while (this.episodes.size() > CAPACITY) this.episodes.removeFirst();
        this.storedEpisodes++;
        if (episode.success()) this.positiveOutcomes++;
        else this.negativeOutcomes++;
    }

    public List<Recall> recallSimilar(float[] state, int maximumResults) {
        if (state == null || state.length != STATE_SIZE || maximumResults <= 0) return List.of();
        List<Recall> recalls = this.episodes.stream()
                .map(episode -> new Recall(episode, cosine(state, episode.state())))
                .filter(recall -> recall.similarity() >= MIN_RECALL_SIMILARITY)
                .sorted(Comparator.comparingDouble(Recall::similarity).reversed())
                .limit(Math.min(8, maximumResults))
                .toList();
        this.recalledEpisodes += recalls.size();
        this.lastRecallStrength = recalls.isEmpty()
                ? 0.0D
                : recalls.stream().mapToDouble(Recall::similarity).max().orElse(0.0D);
        return recalls;
    }

    public double[] actionRewardBias(float[] state) {
        double[] rewardSums = new double[BasalGangliaSystem.ACTION_COUNT];
        double[] weights = new double[BasalGangliaSystem.ACTION_COUNT];
        for (Episode episode : this.episodes) {
            double similarity = cosine(state, episode.state());
            if (similarity < MIN_RECALL_SIMILARITY) continue;
            double weight = similarity * similarity * similarity;
            rewardSums[episode.action()] += weight * episode.reward();
            weights[episode.action()] += weight;
        }

        double[] result = new double[BasalGangliaSystem.ACTION_COUNT];
        for (int action = 0; action < result.length; action++) {
            if (weights[action] > 1.0E-8D) {
                result[action] = clamp(rewardSums[action] / weights[action], -1.0D, 1.0D);
            }
        }
        return result;
    }

    public long size() {
        return this.episodes.size();
    }

    public long storedEpisodes() {
        return this.storedEpisodes;
    }

    public long recalledEpisodes() {
        return this.recalledEpisodes;
    }

    public long positiveOutcomes() {
        return this.positiveOutcomes;
    }

    public long negativeOutcomes() {
        return this.negativeOutcomes;
    }

    public double lastRecallStrength() {
        return this.lastRecallStrength;
    }

    public CompoundTag saveState() {
        CompoundTag root = new CompoundTag();
        root.putInt("Version", 2);
        root.putLong("StoredEpisodes", this.storedEpisodes);
        root.putLong("RecalledEpisodes", this.recalledEpisodes);
        root.putLong("PositiveOutcomes", this.positiveOutcomes);
        root.putLong("NegativeOutcomes", this.negativeOutcomes);
        root.putDouble("LastRecallStrength", this.lastRecallStrength);

        ListTag list = new ListTag();
        for (Episode episode : this.episodes) {
            CompoundTag entry = new CompoundTag();
            entry.putByteArray("State", pack(episode.state()));
            entry.putInt("Action", episode.action());
            entry.putString("ActionName", episode.actionName());
            entry.putString("GoalKey", episode.goalKey());
            entry.putDouble("X", episode.position().x());
            entry.putDouble("Y", episode.position().y());
            entry.putDouble("Z", episode.position().z());
            if (episode.target() != null) {
                entry.putBoolean("HasTarget", true);
                entry.putDouble("TargetX", episode.target().x());
                entry.putDouble("TargetY", episode.target().y());
                entry.putDouble("TargetZ", episode.target().z());
            }
            entry.putString("Dimension", episode.dimension());
            entry.putLong("ActionTick", episode.actionTick());
            entry.putLong("OutcomeTick", episode.outcomeTick());
            entry.putDouble("Reward", episode.reward());
            entry.putDouble("PredictionError", episode.predictionError());
            entry.putBoolean("Success", episode.success());
            entry.putString("Outcome", episode.outcome());
            list.add(entry);
        }
        root.put("Episodes", list);

        if (this.pending != null) {
            CompoundTag entry = new CompoundTag();
            entry.putByteArray("State", pack(this.pending.state));
            entry.putInt("Action", this.pending.action);
            entry.putString("ActionName", this.pending.actionName);
            entry.putString("GoalKey", this.pending.goalKey);
            entry.putDouble("X", this.pending.position.x());
            entry.putDouble("Y", this.pending.position.y());
            entry.putDouble("Z", this.pending.position.z());
            if (this.pending.target != null) {
                entry.putBoolean("HasTarget", true);
                entry.putDouble("TargetX", this.pending.target.x());
                entry.putDouble("TargetY", this.pending.target.y());
                entry.putDouble("TargetZ", this.pending.target.z());
            }
            entry.putFloat("Health", this.pending.health);
            entry.putInt("Food", this.pending.food);
            entry.putDouble("InventoryProgress", this.pending.inventoryProgress);
            entry.putLong("Tick", this.pending.tick);
            entry.putString("Dimension", this.pending.dimension);
            entry.putDouble("RewardSum", this.pending.rewardSum);
            entry.putDouble("PredictionErrorSum", this.pending.predictionErrorSum);
            entry.putInt("OutcomeUpdates", this.pending.outcomeUpdates);
            entry.putBoolean("Failed", this.pending.failed);
            entry.putDouble("LastX", this.pending.lastPosition.x());
            entry.putDouble("LastY", this.pending.lastPosition.y());
            entry.putDouble("LastZ", this.pending.lastPosition.z());
            entry.putFloat("LastHealth", this.pending.lastHealth);
            entry.putInt("LastFood", this.pending.lastFood);
            entry.putDouble("LastInventoryProgress", this.pending.lastInventoryProgress);
            entry.putLong("LastObservedTick", this.pending.lastObservedTick);
            root.put("Pending", entry);
        }
        return root;
    }

    public void loadState(CompoundTag root) {
        this.episodes.clear();
        this.pending = null;
        if (root == null) return;
        int version = root.getInt("Version");
        if (version != 1 && version != 2) return;
        this.storedEpisodes = Math.max(0L, root.getLong("StoredEpisodes"));
        this.recalledEpisodes = Math.max(0L, root.getLong("RecalledEpisodes"));
        this.positiveOutcomes = Math.max(0L, root.getLong("PositiveOutcomes"));
        this.negativeOutcomes = Math.max(0L, root.getLong("NegativeOutcomes"));
        this.lastRecallStrength = clamp(root.getDouble("LastRecallStrength"), 0.0D, 1.0D);

        ListTag list = root.getList("Episodes", Tag.TAG_COMPOUND);
        for (int i = Math.max(0, list.size() - CAPACITY); i < list.size(); i++) {
            CompoundTag entry = list.getCompound(i);
            float[] state = unpack(entry.getByteArray("State"));
            if (state == null) continue;
            WorldVector position = new WorldVector(
                    entry.getDouble("X"), entry.getDouble("Y"), entry.getDouble("Z")
            );
            WorldVector target = entry.getBoolean("HasTarget")
                    ? new WorldVector(
                            entry.getDouble("TargetX"), entry.getDouble("TargetY"), entry.getDouble("TargetZ")
                    )
                    : null;
            this.episodes.addLast(new Episode(
                    state,
                    clampAction(entry.getInt("Action")),
                    entry.getString("ActionName"),
                    entry.getString("GoalKey"),
                    position,
                    target,
                    entry.getString("Dimension"),
                    entry.getLong("ActionTick"),
                    entry.getLong("OutcomeTick"),
                    clamp(entry.getDouble("Reward"), -1.0D, 1.0D),
                    clamp(entry.getDouble("PredictionError"), -1.0D, 1.0D),
                    entry.getBoolean("Success"),
                    entry.getString("Outcome")
            ));
        }

        if (root.contains("Pending", Tag.TAG_COMPOUND)) {
            CompoundTag entry = root.getCompound("Pending");
            float[] state = unpack(entry.getByteArray("State"));
            if (state != null) {
                WorldVector position = new WorldVector(
                        entry.getDouble("X"), entry.getDouble("Y"), entry.getDouble("Z")
                );
                WorldVector target = entry.getBoolean("HasTarget")
                        ? new WorldVector(
                                entry.getDouble("TargetX"), entry.getDouble("TargetY"), entry.getDouble("TargetZ")
                        )
                        : null;
                float health = entry.getFloat("Health");
                int food = Math.max(0, Math.min(20, entry.getInt("Food")));
                double inventoryProgress = clamp(entry.getDouble("InventoryProgress"), 0.0D, 1.0D);
                long tick = entry.getLong("Tick");
                this.pending = new PendingEpisode(
                        state,
                        clampAction(entry.getInt("Action")),
                        entry.getString("ActionName"),
                        entry.getString("GoalKey"),
                        target,
                        position,
                        health,
                        food,
                        inventoryProgress,
                        tick,
                        entry.getString("Dimension")
                );
                if (version == 2) {
                    this.pending.rewardSum = finite(entry.getDouble("RewardSum"));
                    this.pending.predictionErrorSum = finite(entry.getDouble("PredictionErrorSum"));
                    this.pending.outcomeUpdates = Math.max(0, entry.getInt("OutcomeUpdates"));
                    this.pending.failed = entry.getBoolean("Failed");
                    this.pending.lastPosition = new WorldVector(
                            entry.getDouble("LastX"), entry.getDouble("LastY"), entry.getDouble("LastZ")
                    );
                    this.pending.lastHealth = entry.getFloat("LastHealth");
                    this.pending.lastFood = Math.max(0, Math.min(20, entry.getInt("LastFood")));
                    this.pending.lastInventoryProgress = clamp(
                            entry.getDouble("LastInventoryProgress"), 0.0D, 1.0D
                    );
                    this.pending.lastObservedTick = entry.getLong("LastObservedTick");
                } else {
                    this.pending.lastPosition = position;
                    this.pending.lastHealth = health;
                    this.pending.lastFood = food;
                    this.pending.lastInventoryProgress = inventoryProgress;
                    this.pending.lastObservedTick = tick;
                }
            }
        }
    }

    public String diagnosticsJson() {
        return "{\"episodes\":" + this.episodes.size()
                + ",\"stored\":" + this.storedEpisodes
                + ",\"recalled\":" + this.recalledEpisodes
                + ",\"positive\":" + this.positiveOutcomes
                + ",\"negative\":" + this.negativeOutcomes
                + ",\"pending\":" + (this.pending == null ? "false" : "true")
                + ",\"lastRecallStrength\":" + this.lastRecallStrength + "}";
    }

    private static double cosine(float[] first, float[] second) {
        if (first == null || second == null || first.length != STATE_SIZE || second.length != STATE_SIZE) {
            return 0.0D;
        }
        double dot = 0.0D;
        double firstMagnitude = 0.0D;
        double secondMagnitude = 0.0D;
        for (int i = 0; i < STATE_SIZE; i++) {
            dot += first[i] * second[i];
            firstMagnitude += first[i] * first[i];
            secondMagnitude += second[i] * second[i];
        }
        if (firstMagnitude <= 1.0E-9D || secondMagnitude <= 1.0E-9D) return 0.0D;
        return clamp(dot / Math.sqrt(firstMagnitude * secondMagnitude), -1.0D, 1.0D);
    }

    private static byte[] pack(float[] values) {
        ByteBuffer buffer = ByteBuffer.allocate(values.length * Float.BYTES).order(ByteOrder.LITTLE_ENDIAN);
        for (float value : values) buffer.putFloat(Float.isFinite(value) ? value : 0.0F);
        return buffer.array();
    }

    private static float[] unpack(byte[] bytes) {
        if (bytes == null || bytes.length != STATE_SIZE * Float.BYTES) return null;
        ByteBuffer buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        float[] result = new float[STATE_SIZE];
        for (int i = 0; i < STATE_SIZE; i++) {
            float value = buffer.getFloat();
            result[i] = Float.isFinite(value) ? value : 0.0F;
        }
        return result;
    }

    private static int clampAction(int action) {
        return Math.max(0, Math.min(BasalGangliaSystem.ACTION_COUNT - 1, action));
    }

    private static String round(double value) {
        return Double.toString(Math.round(value * 1000.0D) / 1000.0D);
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

    public record Recall(Episode episode, double similarity) {
    }

    public record Episode(
            float[] state,
            int action,
            String actionName,
            String goalKey,
            WorldVector position,
            WorldVector target,
            String dimension,
            long actionTick,
            long outcomeTick,
            double reward,
            double predictionError,
            boolean success,
            String outcome
    ) {
        public Episode {
            state = state.clone();
        }

        @Override
        public float[] state() {
            return this.state.clone();
        }
    }

    private static final class PendingEpisode {
        private final float[] state;
        private final int action;
        private final String actionName;
        private final String goalKey;
        private final WorldVector target;
        private final WorldVector position;
        private final float health;
        private final int food;
        private final double inventoryProgress;
        private final long tick;
        private final String dimension;
        private double rewardSum;
        private double predictionErrorSum;
        private int outcomeUpdates;
        private boolean failed;
        private WorldVector lastPosition;
        private float lastHealth;
        private int lastFood;
        private double lastInventoryProgress;
        private long lastObservedTick;

        private PendingEpisode(
                float[] state,
                int action,
                String actionName,
                String goalKey,
                WorldVector target,
                WorldVector position,
                float health,
                int food,
                double inventoryProgress,
                long tick,
                String dimension
        ) {
            this.state = state.clone();
            this.action = action;
            this.actionName = actionName;
            this.goalKey = goalKey;
            this.target = target;
            this.position = position;
            this.health = health;
            this.food = food;
            this.inventoryProgress = inventoryProgress;
            this.tick = tick;
            this.dimension = dimension;
            this.lastPosition = position;
            this.lastHealth = health;
            this.lastFood = food;
            this.lastInventoryProgress = inventoryProgress;
            this.lastObservedTick = tick;
        }
    }
}