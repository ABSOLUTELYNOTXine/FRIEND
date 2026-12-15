package dev.xine.friend.brain;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class CognitiveWorkspace {
    public static final int BROADCAST_CAPACITY = 7;
    private static final int MEMORY_CAPACITY = 64;
    private static final long CONTENT_LIFETIME = 160L;
    private final Map<String, Content> contents = new LinkedHashMap<>();
    private List<Content> broadcast = List.of();
    private long currentTick = Long.MIN_VALUE;
    private long broadcastCount;
    private long competitionCount;

    public void beginTick(long gameTick) {
        if (this.currentTick != Long.MIN_VALUE && gameTick < this.currentTick) {
            this.contents.clear();
            this.broadcast = List.of();
        }

        long elapsed = this.currentTick == Long.MIN_VALUE
                ? 1L
                : Math.max(1L, gameTick - this.currentTick);
        this.currentTick = gameTick;
        double decay = Math.pow(0.965D, Math.min(40L, elapsed));
        this.contents.replaceAll((key, content) -> content.withActivation(content.activation() * decay));
        this.contents.values().removeIf(content ->
                gameTick - content.lastActivatedTick() > CONTENT_LIFETIME
                        || content.activation() < 0.015D
        );
        this.broadcast = List.of();
    }

    public void publish(
            ContentType type,
            String key,
            UUID subjectId,
            WorldVector position,
            double salience,
            double confidence,
            double urgency,
            String evidence
    ) {
        if (type == null || key == null || key.isBlank()) return;
        String id = type.name() + ":" + key;
        Content previous = this.contents.get(id);
        double boundedSalience = clamp(salience);
        double boundedConfidence = clamp(confidence);
        double boundedUrgency = clamp(urgency);
        double previousActivation = previous == null ? 0.0D : previous.activation();
        long firstActivated = previous == null ? this.currentTick : previous.firstActivatedTick();
        double activation = clamp(previousActivation * 0.58D
                + boundedSalience * (0.32D + boundedUrgency * 0.22D));
        if (previous == null) activation = Math.max(activation, boundedSalience * 0.72D);

        this.contents.put(id, new Content(
                id,
                type,
                key,
                subjectId,
                position,
                activation,
                boundedConfidence,
                boundedUrgency,
                firstActivated,
                this.currentTick,
                evidence == null ? "" : evidence
        ));
        this.competitionCount++;
        this.trim();
    }

    public List<Content> competeAndBroadcast() {
        this.broadcast = this.contents.values().stream()
                .sorted(Comparator.comparingDouble(Content::competitionScore).reversed())
                .limit(BROADCAST_CAPACITY)
                .toList();
        this.broadcastCount++;
        return this.broadcast;
    }

    public double activation(ContentType type) {
        if (type == null) return 0.0D;
        return this.broadcast.stream()
                .filter(content -> content.type() == type)
                .mapToDouble(Content::activation)
                .max()
                .orElse(0.0D);
    }

    public double activationForEntity(UUID entityId) {
        if (entityId == null) return 0.0D;
        return this.broadcast.stream()
                .filter(content -> entityId.equals(content.subjectId()))
                .mapToDouble(Content::competitionScore)
                .max()
                .orElse(0.0D);
    }

    public Content dominantContent() {
        return this.broadcast.isEmpty() ? null : this.broadcast.get(0);
    }

    public List<Content> broadcast() {
        return this.broadcast;
    }

    public long broadcastCount() {
        return this.broadcastCount;
    }

    public long competitionCount() {
        return this.competitionCount;
    }

    public String diagnosticsJson() {
        StringBuilder json = new StringBuilder(1024);
        json.append("{\"tick\":").append(this.currentTick)
                .append(",\"stored\":").append(this.contents.size())
                .append(",\"broadcastCount\":").append(this.broadcastCount)
                .append(",\"competitionCount\":").append(this.competitionCount)
                .append(",\"broadcast\":[");
        for (int i = 0; i < this.broadcast.size(); i++) {
            Content content = this.broadcast.get(i);
            if (i > 0) json.append(',');
            json.append("{\"type\":\"").append(content.type().name())
                    .append("\",\"key\":\"").append(escape(content.key()))
                    .append("\",\"activation\":").append(content.activation())
                    .append(",\"confidence\":").append(content.confidence())
                    .append(",\"urgency\":").append(content.urgency())
                    .append(",\"evidence\":\"").append(escape(content.evidence())).append("\"}");
        }
        return json.append("]}").toString();
    }

    public CompoundTag saveState() {
        CompoundTag root = new CompoundTag();
        root.putInt("Version", 1);
        root.putLong("CurrentTick", this.currentTick);
        root.putLong("BroadcastCount", this.broadcastCount);
        root.putLong("CompetitionCount", this.competitionCount);
        ListTag entries = new ListTag();
        for (Content content : this.contents.values()) {
            CompoundTag entry = new CompoundTag();
            entry.putString("Id", content.id());
            entry.putString("Type", content.type().name());
            entry.putString("Key", content.key());
            if (content.subjectId() != null) entry.putUUID("Subject", content.subjectId());
            if (content.position() != null) {
                entry.putBoolean("HasPosition", true);
                entry.putDouble("X", content.position().x());
                entry.putDouble("Y", content.position().y());
                entry.putDouble("Z", content.position().z());
            }
            entry.putDouble("Activation", content.activation());
            entry.putDouble("Confidence", content.confidence());
            entry.putDouble("Urgency", content.urgency());
            entry.putLong("FirstTick", content.firstActivatedTick());
            entry.putLong("LastTick", content.lastActivatedTick());
            entry.putString("Evidence", content.evidence());
            entries.add(entry);
        }
        root.put("Contents", entries);
        return root;
    }

    public void loadState(CompoundTag root) {
        this.contents.clear();
        this.broadcast = List.of();
        if (root == null || root.getInt("Version") != 1) return;
        this.currentTick = root.getLong("CurrentTick");
        this.broadcastCount = Math.max(0L, root.getLong("BroadcastCount"));
        this.competitionCount = Math.max(0L, root.getLong("CompetitionCount"));
        ListTag entries = root.getList("Contents", Tag.TAG_COMPOUND);
        for (int i = Math.max(0, entries.size() - MEMORY_CAPACITY); i < entries.size(); i++) {
            CompoundTag entry = entries.getCompound(i);
            try {
                ContentType type = ContentType.valueOf(entry.getString("Type"));
                WorldVector position = entry.getBoolean("HasPosition")
                        ? new WorldVector(entry.getDouble("X"), entry.getDouble("Y"), entry.getDouble("Z"))
                        : null;
                Content content = new Content(
                        entry.getString("Id"),
                        type,
                        entry.getString("Key"),
                        entry.hasUUID("Subject") ? entry.getUUID("Subject") : null,
                        position,
                        clamp(entry.getDouble("Activation")),
                        clamp(entry.getDouble("Confidence")),
                        clamp(entry.getDouble("Urgency")),
                        entry.getLong("FirstTick"),
                        entry.getLong("LastTick"),
                        entry.getString("Evidence")
                );
                if (!content.id().isBlank()) this.contents.put(content.id(), content);
            } catch (IllegalArgumentException ignored) {
            }
        }
        this.competeAndBroadcast();
    }

    private void trim() {
        if (this.contents.size() <= MEMORY_CAPACITY) return;
        List<String> weakest = this.contents.values().stream()
                .sorted(Comparator.comparingDouble(Content::competitionScore))
                .limit(this.contents.size() - MEMORY_CAPACITY)
                .map(Content::id)
                .toList();
        weakest.forEach(this.contents::remove);
    }

    private static double clamp(double value) {
        if (!Double.isFinite(value)) return 0.0D;
        return Math.max(0.0D, Math.min(1.0D, value));
    }

    private static String escape(String value) {
        return value.replace("\\", "\\\\").replace("\"", "\\\"")
                .replace("\n", " ").replace("\r", " ");
    }

    public enum ContentType {
        THREAT,
        BODY_NEED,
        NOVELTY,
        SOCIAL_CUE,
        TASK_CONTEXT,
        OBSTACLE,
        MEMORY_RECALL,
        PREDICTION_ERROR,
        ACTIVE_INTENTION,
        SELF_STATE,
        SEMANTIC_KNOWLEDGE
    }

    public record Content(
            String id,
            ContentType type,
            String key,
            UUID subjectId,
            WorldVector position,
            double activation,
            double confidence,
            double urgency,
            long firstActivatedTick,
            long lastActivatedTick,
            String evidence
    ) {
        double competitionScore() {
            double persistence = Math.min(0.12D, Math.max(0L, lastActivatedTick - firstActivatedTick) * 0.0005D);
            return clamp(activation * (0.45D + confidence * 0.35D + urgency * 0.20D) + persistence);
        }

        Content withActivation(double nextActivation) {
            return new Content(
                    id, type, key, subjectId, position, clamp(nextActivation),
                    confidence, urgency, firstActivatedTick, lastActivatedTick, evidence
            );
        }
    }
}