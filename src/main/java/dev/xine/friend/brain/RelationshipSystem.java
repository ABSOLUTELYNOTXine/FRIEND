package dev.xine.friend.brain;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

public final class RelationshipSystem {
    private static final int MAX_RELATIONSHIPS = 128;
    private static final long FORGET_AFTER_TICKS = 720000L;

    private final Map<UUID, PlayerRelationship> relationships = new HashMap<>();

    void update(PerceptionFrame frame) {
        for (EntityObservation observation : frame.entities()) {
            if (!observation.visible() || observation.kind() != EntityKind.PLAYER) {
                continue;
            }

            PlayerRelationship previous = this.relationships.get(observation.id());
            long deltaTicks = previous == null
                    ? 1L
                    : Math.max(1L, Math.min(20L, frame.gameTick() - previous.lastObservedTick()));
            boolean newEncounter = previous == null
                    || frame.gameTick() - previous.lastObservedTick() > 100L;

            double familiarity = previous == null ? 0.01D : previous.familiarity();
            double proximity = 1.0D / (1.0D + observation.distance() * 0.08D);
            familiarity = clamp(familiarity + 0.00012D * deltaTicks * proximity);

            this.relationships.put(observation.id(), new PlayerRelationship(
                    observation.id(),
                    observation.displayName(),
                    familiarity,
                    previous == null ? 0.5D : previous.trust(),
                    previous == null ? 0.0D : previous.avoidance(),
                    previous == null ? frame.gameTick() : previous.firstMetTick(),
                    frame.gameTick(),
                    previous == null ? 1 : previous.encounters() + (newEncounter ? 1 : 0)
            ));
        }

        this.relationships.values().removeIf(relationship ->
                frame.gameTick() - relationship.lastObservedTick() > FORGET_AFTER_TICKS
                        && relationship.familiarity() < 0.2D
        );

        if (this.relationships.size() > MAX_RELATIONSHIPS) {
            this.relationships.values().stream()
                    .sorted((first, second) -> Long.compare(
                            first.lastObservedTick(),
                            second.lastObservedTick()
                    ))
                    .limit(this.relationships.size() - MAX_RELATIONSHIPS)
                    .map(PlayerRelationship::id)
                    .toList()
                    .forEach(this.relationships::remove);
        }
    }

    Optional<PlayerRelationship> get(UUID playerId) {
        return Optional.ofNullable(this.relationships.get(playerId));
    }

    double familiarity(UUID playerId) {
        return this.get(playerId).map(PlayerRelationship::familiarity).orElse(0.0D);
    }

    double trust(UUID playerId) {
        return this.get(playerId).map(PlayerRelationship::trust).orElse(0.5D);
    }

    double avoidance(UUID playerId) {
        return this.get(playerId).map(PlayerRelationship::avoidance).orElse(0.0D);
    }

    void recordInteraction(
            UUID playerId,
            double trustChange,
            double avoidanceChange,
            long gameTick
    ) {
        PlayerRelationship previous = this.relationships.get(playerId);
        if (previous == null) {
            return;
        }

        this.relationships.put(playerId, new PlayerRelationship(
                previous.id(),
                previous.lastKnownName(),
                previous.familiarity(),
                clamp(previous.trust() + trustChange),
                clamp(previous.avoidance() + avoidanceChange),
                previous.firstMetTick(),
                gameTick,
                previous.encounters()
        ));
    }

    CompoundTag saveState() {
        CompoundTag root = new CompoundTag();
        ListTag entries = new ListTag();

        for (PlayerRelationship relationship : this.relationships.values()) {
            CompoundTag entry = new CompoundTag();
            entry.putUUID("Id", relationship.id());
            entry.putString("Name", relationship.lastKnownName());
            entry.putDouble("Familiarity", relationship.familiarity());
            entry.putDouble("Trust", relationship.trust());
            entry.putDouble("Avoidance", relationship.avoidance());
            entry.putLong("FirstMet", relationship.firstMetTick());
            entry.putLong("LastObserved", relationship.lastObservedTick());
            entry.putInt("Encounters", relationship.encounters());
            entries.add(entry);
        }

        root.put("Players", entries);
        return root;
    }

    void loadState(CompoundTag root) {
        this.relationships.clear();
        ListTag entries = root.getList("Players", Tag.TAG_COMPOUND);
        for (int i = 0; i < entries.size(); i++) {
            CompoundTag entry = entries.getCompound(i);
            if (!entry.hasUUID("Id")) {
                continue;
            }

            UUID id = entry.getUUID("Id");
            this.relationships.put(id, new PlayerRelationship(
                    id,
                    entry.getString("Name"),
                    clamp(entry.getDouble("Familiarity")),
                    clamp(entry.getDouble("Trust")),
                    clamp(entry.getDouble("Avoidance")),
                    entry.getLong("FirstMet"),
                    entry.getLong("LastObserved"),
                    Math.max(1, entry.getInt("Encounters"))
            ));
        }
    }

    private static double clamp(double value) {
        return Math.max(0.0D, Math.min(1.0D, value));
    }

    public record PlayerRelationship(
            UUID id,
            String lastKnownName,
            double familiarity,
            double trust,
            double avoidance,
            long firstMetTick,
            long lastObservedTick,
            int encounters
    ) {
    }
}
