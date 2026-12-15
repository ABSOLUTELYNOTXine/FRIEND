package dev.xine.friend.brain;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

public final class EpisodicMemory {
    private static final int CAPACITY = 512;
    private static final int STATE_SIZE = BasalGangliaSystem.STATE_SIZE;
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
        this.pending = new PendingEpisode(
                state.clone(),
                action,
                actionName == null ? "UNKNOWN" : actionName,
                goal == null ? "" : goal.key(),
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
        if (this.pending == null || self == null || gameTick <= this.pending.tick()) return;

        double displacement = this.pending.position().distanceTo(self.position());
        double healthDelta = self.health() - this.pending.health();
        int foodDelta = self.food() - this.pending.food();
        double inventoryDelta = self.inventoryProgress() - this.pending.inventoryProgress();
        String outcome = "move=" + round(displacement)
                + ";health=" + round(healthDelta)
                + ";food=" + foodDelta
                + ";capability=" + round(inventoryDelta)
                + ";td=" + round(predictionError)
                + ";failed=" + planFailed;

        Episode episode = new Episode(
                this.pending.state(),
                this.pending.action(),
                this.pending.actionName(),
                this.pending.goalKey(),
                this.pending.position(),
                this.pending.target(),
                this.pending.dimension(),
                this.pending.tick(),
                gameTick,
                clamp(reward, -1.0D, 1.0D),
                clamp(predictionError, -1.0D, 1.0D),
                !planFailed && reward > 0.015D,
                outcome
        );
        this.episodes.addLast(episode);
        while (this.episodes.size() > CAPACITY) this.episodes.removeFirst();
        this.storedEpisodes++;
        if (episode.success()) this.positiveOutcomes++;
        else this.negativeOutcomes++;
        this.pending = null;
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
        root.putInt("Version", 1);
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
            entry.putByteArray("State", pack(this.pending.state()));
            entry.putInt("Action", this.pending.action());
            entry.putString("ActionName", this.pending.actionName());
            entry.putString("GoalKey", this.pending.goalKey());
            entry.putDouble("X", this.pending.position().x());
            entry.putDouble("Y", this.pending.position().y());
            entry.putDouble("Z", this.pending.position().z());
            if (this.pending.target() != null) {
                entry.putBoolean("HasTarget", true);
                entry.putDouble("TargetX", this.pending.target().x());
                entry.putDouble("TargetY", this.pending.target().y());
                entry.putDouble("TargetZ", this.pending.target().z());
            }
            entry.putFloat("Health", this.pending.health());
            entry.putInt("Food", this.pending.food());
            entry.putDouble("InventoryProgress", this.pending.inventoryProgress());
            entry.putLong("Tick", this.pending.tick());
            entry.putString("Dimension", this.pending.dimension());
            root.put("Pending", entry);
        }
        return root;
    }

    public void loadState(CompoundTag root) {
        this.episodes.clear();
        this.pending = null;
        if (root == null || root.getInt("Version") != 1) return;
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
                WorldVector target = entry.getBoolean("HasTarget")
                        ? new WorldVector(
                                entry.getDouble("TargetX"), entry.getDouble("TargetY"), entry.getDouble("TargetZ")
                        )
                        : null;
                this.pending = new PendingEpisode(
                        state,
                        clampAction(entry.getInt("Action")),
                        entry.getString("ActionName"),
                        entry.getString("GoalKey"),
                        target,
                        new WorldVector(entry.getDouble("X"), entry.getDouble("Y"), entry.getDouble("Z")),
                        entry.getFloat("Health"),
                        Math.max(0, Math.min(20, entry.getInt("Food"))),
                        clamp(entry.getDouble("InventoryProgress"), 0.0D, 1.0D),
                        entry.getLong("Tick"),
                        entry.getString("Dimension")
                );
            }
        }
    }

    public String diagnosticsJson() {
        return "{\"episodes\":" + this.episodes.size()
                + ",\"stored\":" + this.storedEpisodes
                + ",\"recalled\":" + this.recalledEpisodes
                + ",\"positive\":" + this.positiveOutcomes
                + ",\"negative\":" + this.negativeOutcomes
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

    private record PendingEpisode(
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
        private PendingEpisode {
            state = state.clone();
        }
    }
}