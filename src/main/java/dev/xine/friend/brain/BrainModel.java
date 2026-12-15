package dev.xine.friend.brain;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.SplittableRandom;
import java.util.UUID;

record WorldVector(double x, double y, double z) {
    static final WorldVector ZERO = new WorldVector(0.0D, 0.0D, 0.0D);

    WorldVector add(WorldVector other) {
        return new WorldVector(this.x + other.x, this.y + other.y, this.z + other.z);
    }

    WorldVector subtract(WorldVector other) {
        return new WorldVector(this.x - other.x, this.y - other.y, this.z - other.z);
    }

    WorldVector scale(double factor) {
        return new WorldVector(this.x * factor, this.y * factor, this.z * factor);
    }

    double length() {
        return Math.sqrt(this.x * this.x + this.y * this.y + this.z * this.z);
    }

    double horizontalLength() {
        return Math.sqrt(this.x * this.x + this.z * this.z);
    }

    double distanceTo(WorldVector other) {
        return this.subtract(other).length();
    }

    double horizontalDistanceTo(WorldVector other) {
        return this.subtract(other).horizontalLength();
    }

    WorldVector normalizeHorizontal() {
        double length = this.horizontalLength();
        if (length < 1.0E-8D) {
            return ZERO;
        }
        return new WorldVector(this.x / length, 0.0D, this.z / length);
    }
}

record SelfState(
        WorldVector position,
        float yaw,
        float pitch,
        float health,
        float maximumHealth,
        boolean onGround,
        boolean inWater,
        String dimension
) {
    SelfState {
        position = position == null ? WorldVector.ZERO : position;
        dimension = dimension == null ? "unknown" : dimension;
        maximumHealth = Math.max(1.0F, maximumHealth);
    }

    float healthRatio() {
        return Math.max(0.0F, Math.min(1.0F, this.health / this.maximumHealth));
    }
}

enum EntityKind {
    PLAYER,
    HOSTILE,
    PASSIVE,
    OTHER
}

record EntityObservation(
        UUID id,
        String typeId,
        String displayName,
        EntityKind kind,
        WorldVector position,
        WorldVector velocity,
        double distance,
        boolean visible,
        boolean peripheral,
        boolean lookingAtSelf,
        long observedAtTick,
        String itemId,
        int itemCount
) {
    EntityObservation(
            UUID id,
            String typeId,
            String displayName,
            EntityKind kind,
            WorldVector position,
            WorldVector velocity,
            double distance,
            boolean visible,
            boolean peripheral,
            boolean lookingAtSelf,
            long observedAtTick
    ) {
        this(id, typeId, displayName, kind, position, velocity, distance, visible,
                peripheral, lookingAtSelf, observedAtTick, "", 0);
    }

    EntityObservation {
        if (id == null) {
            throw new IllegalArgumentException("Entity observation requires an id");
        }
        typeId = typeId == null ? "unknown" : typeId;
        displayName = displayName == null ? typeId : displayName;
        kind = kind == null ? EntityKind.OTHER : kind;
        itemId = itemId == null ? "" : itemId;
        itemCount = Math.max(0, itemCount);
        position = position == null ? WorldVector.ZERO : position;
        velocity = velocity == null ? WorldVector.ZERO : velocity;
        distance = Math.max(0.0D, distance);
    }
}

record EnvironmentState(long dayTime, boolean raining, boolean thundering) {
    static final EnvironmentState EMPTY = new EnvironmentState(0L, false, false);

    boolean isNight() {
        long normalized = Math.floorMod(this.dayTime, 24000L);
        return normalized >= 13000L && normalized < 23000L;
    }
}

record BlockObservation(
        long packedPosition,
        String blockId,
        double distance,
        long observedAtTick,
        float yawOffset,
        float pitchOffset,
        int faceX,
        int faceY,
        int faceZ,
        boolean centerRay,
        boolean hit,
        float destroySpeed,
        boolean requiresCorrectTool,
        boolean solid,
        boolean fluid,
        int blockLight
) {
    BlockObservation(long packedPosition, String blockId, double distance, long observedAtTick) {
        this(packedPosition, blockId, distance, observedAtTick,
                0.0F, 0.0F, 0, 0, 0, false, true, 0.0F, false, false, false, 0);
    }

    BlockObservation {
        blockId = blockId == null ? "unknown" : blockId;
        distance = Math.max(0.0D, distance);
        destroySpeed = Float.isFinite(destroySpeed) ? destroySpeed : 0.0F;
        blockLight = Math.max(0, Math.min(15, blockLight));
    }
}

record BlockMemory(
        long packedPosition,
        String blockId,
        long firstSeenTick,
        long lastSeenTick,
        int observationCount
) {
    double confidenceAt(long gameTick) {
        long age = Math.max(0L, gameTick - this.lastSeenTick());
        return Math.max(0.0D, 1.0D - age / 12000.0D);
    }
}

record PerceptionFrame(
        long gameTick,
        SelfState self,
        List<EntityObservation> entities,
        List<BlockObservation> blocks,
        EnvironmentState environment
) {
    PerceptionFrame {
        if (self == null) {
            throw new IllegalArgumentException("A perception frame requires self state");
        }
        entities = List.copyOf(entities == null ? List.of() : entities);
        blocks = List.copyOf(blocks == null ? List.of() : blocks);
        environment = environment == null ? EnvironmentState.EMPTY : environment;
    }
}

final class WorldMemory {
    private static final int MAX_BLOCKS = 512;
    private static final long BLOCK_MEMORY_TTL = 12000L;
    private final Map<Long, BlockMemory> blocks = new HashMap<>();

    void update(List<BlockObservation> observations, long gameTick) {
        for (BlockObservation observation : observations) {
            if (!observation.hit()) continue;
            BlockMemory previous = this.blocks.get(observation.packedPosition());
            if (previous != null && previous.lastSeenTick() == gameTick) continue;
            this.blocks.put(observation.packedPosition(), new BlockMemory(
                    observation.packedPosition(),
                    observation.blockId(),
                    previous == null ? observation.observedAtTick() : previous.firstSeenTick(),
                    observation.observedAtTick(),
                    previous == null ? 1 : previous.observationCount() + 1
            ));
        }

        this.blocks.values().removeIf(memory ->
                gameTick - memory.lastSeenTick() > BLOCK_MEMORY_TTL
        );

        if (this.blocks.size() > MAX_BLOCKS) {
            this.blocks.values().stream()
                    .sorted((first, second) -> Long.compare(
                            first.lastSeenTick(),
                            second.lastSeenTick()
                    ))
                    .limit(this.blocks.size() - MAX_BLOCKS)
                    .map(BlockMemory::packedPosition)
                    .toList()
                    .forEach(this.blocks::remove);
        }
    }

    Optional<BlockMemory> get(long packedPosition) {
        return Optional.ofNullable(this.blocks.get(packedPosition));
    }

    List<BlockMemory> knownBlocks(long gameTick) {
        List<BlockMemory> result = new ArrayList<>();
        for (BlockMemory memory : this.blocks.values()) {
            if (memory.confidenceAt(gameTick) > 0.0D) {
                result.add(memory);
            }
        }
        return List.copyOf(result);
    }

    CompoundTag saveState() {
        CompoundTag root = new CompoundTag();
        ListTag entries = new ListTag();
        for (BlockMemory memory : this.blocks.values()) {
            CompoundTag entry = new CompoundTag();
            entry.putLong("Position", memory.packedPosition());
            entry.putString("Block", memory.blockId());
            entry.putLong("FirstSeen", memory.firstSeenTick());
            entry.putLong("LastSeen", memory.lastSeenTick());
            entry.putInt("Observations", memory.observationCount());
            entries.add(entry);
        }
        root.put("Blocks", entries);
        return root;
    }

    void loadState(CompoundTag root) {
        this.blocks.clear();
        ListTag entries = root.getList("Blocks", Tag.TAG_COMPOUND);
        for (int i = Math.max(0, entries.size() - MAX_BLOCKS); i < entries.size(); i++) {
            CompoundTag entry = entries.getCompound(i);
            long position = entry.getLong("Position");
            this.blocks.put(position, new BlockMemory(
                    position,
                    entry.getString("Block"),
                    entry.getLong("FirstSeen"),
                    entry.getLong("LastSeen"),
                    Math.max(1, entry.getInt("Observations"))
            ));
        }
    }
}

record EntityMemory(
        UUID id,
        String typeId,
        String displayName,
        EntityKind kind,
        WorldVector lastKnownPosition,
        long firstSeenTick,
        long lastSeenTick,
        int observationCount
) {
    double confidenceAt(long gameTick) {
        long age = Math.max(0L, gameTick - this.lastSeenTick);
        return Math.max(0.0D, 1.0D - age / 24000.0D);
    }

    boolean isRecent(long gameTick, long maximumAge) {
        return gameTick - this.lastSeenTick <= maximumAge;
    }
}

record MemoryEvent(long tick, String kind, UUID subjectId, String detail) {
}

final class MemorySystem {
    private static final long ENTITY_MEMORY_TTL = 24000L;
    private static final int MAX_EPISODES = 96;
    private final Map<UUID, EntityMemory> entities = new HashMap<>();
    private final Deque<MemoryEvent> episodes = new ArrayDeque<>();

    Set<UUID> update(PerceptionFrame frame) {
        Set<UUID> newlyObserved = new HashSet<>();
        for (EntityObservation observation : frame.entities()) {
            if (!observation.visible()) {
                continue;
            }

            EntityMemory previous = this.entities.get(observation.id());
            if (previous == null) {
                newlyObserved.add(observation.id());
                this.addEpisode(new MemoryEvent(
                        frame.gameTick(),
                        "DISCOVERED",
                        observation.id(),
                        observation.displayName() + " first entered direct perception"
                ));
                this.entities.put(observation.id(), new EntityMemory(
                        observation.id(),
                        observation.typeId(),
                        observation.displayName(),
                        observation.kind(),
                        observation.position(),
                        frame.gameTick(),
                        frame.gameTick(),
                        1
                ));
                continue;
            }

            double displacement = previous.lastKnownPosition().distanceTo(observation.position());
            if (displacement >= 4.0D && frame.gameTick() - previous.lastSeenTick() >= 5L) {
                this.addEpisode(new MemoryEvent(
                        frame.gameTick(),
                        "MOVED",
                        observation.id(),
                        observation.displayName() + " changed position"
                ));
            }

            this.entities.put(observation.id(), new EntityMemory(
                    observation.id(),
                    observation.typeId(),
                    observation.displayName(),
                    observation.kind(),
                    observation.position(),
                    previous.firstSeenTick(),
                    frame.gameTick(),
                    previous.observationCount() + 1
            ));
        }

        this.entities.values().removeIf(memory ->
                frame.gameTick() - memory.lastSeenTick() > ENTITY_MEMORY_TTL
        );
        return Set.copyOf(newlyObserved);
    }

    void recordEvent(long tick, String kind, UUID subjectId, String detail) {
        this.addEpisode(new MemoryEvent(tick, kind, subjectId, detail));
    }

    Optional<EntityMemory> getEntity(UUID id) {
        return Optional.ofNullable(this.entities.get(id));
    }

    boolean hasSeen(UUID id) {
        return this.entities.containsKey(id);
    }

    List<EntityMemory> knownEntities(long gameTick) {
        List<EntityMemory> result = new ArrayList<>();
        for (EntityMemory memory : this.entities.values()) {
            if (memory.confidenceAt(gameTick) > 0.0D) {
                result.add(memory);
            }
        }
        return List.copyOf(result);
    }

    List<MemoryEvent> recentEpisodes() {
        return List.copyOf(this.episodes);
    }

    CompoundTag saveState() {
        CompoundTag root = new CompoundTag();
        ListTag entityList = new ListTag();
        for (EntityMemory memory : this.entities.values()) {
            CompoundTag entry = new CompoundTag();
            entry.putUUID("Id", memory.id());
            entry.putString("Type", memory.typeId());
            entry.putString("Name", memory.displayName());
            entry.putString("Kind", memory.kind().name());
            entry.putDouble("X", memory.lastKnownPosition().x());
            entry.putDouble("Y", memory.lastKnownPosition().y());
            entry.putDouble("Z", memory.lastKnownPosition().z());
            entry.putLong("FirstSeen", memory.firstSeenTick());
            entry.putLong("LastSeen", memory.lastSeenTick());
            entry.putInt("Observations", memory.observationCount());
            entityList.add(entry);
        }
        root.put("Entities", entityList);

        ListTag episodeList = new ListTag();
        for (MemoryEvent episode : this.episodes) {
            CompoundTag entry = new CompoundTag();
            entry.putLong("Tick", episode.tick());
            entry.putString("Kind", episode.kind());
            if (episode.subjectId() != null) {
                entry.putUUID("Subject", episode.subjectId());
            }
            entry.putString("Detail", episode.detail());
            episodeList.add(entry);
        }
        root.put("Episodes", episodeList);
        return root;
    }

    void loadState(CompoundTag root) {
        this.entities.clear();
        this.episodes.clear();

        ListTag entityList = root.getList("Entities", Tag.TAG_COMPOUND);
        for (int i = 0; i < entityList.size(); i++) {
            CompoundTag entry = entityList.getCompound(i);
            if (!entry.hasUUID("Id")) {
                continue;
            }
            EntityKind kind;
            try {
                kind = EntityKind.valueOf(entry.getString("Kind"));
            } catch (IllegalArgumentException exception) {
                kind = EntityKind.OTHER;
            }
            UUID id = entry.getUUID("Id");
            this.entities.put(id, new EntityMemory(
                    id,
                    entry.getString("Type"),
                    entry.getString("Name"),
                    kind,
                    new WorldVector(
                            entry.getDouble("X"),
                            entry.getDouble("Y"),
                            entry.getDouble("Z")
                    ),
                    entry.getLong("FirstSeen"),
                    entry.getLong("LastSeen"),
                    Math.max(1, entry.getInt("Observations"))
            ));
        }

        ListTag episodeList = root.getList("Episodes", Tag.TAG_COMPOUND);
        for (int i = Math.max(0, episodeList.size() - MAX_EPISODES); i < episodeList.size(); i++) {
            CompoundTag entry = episodeList.getCompound(i);
            this.episodes.addLast(new MemoryEvent(
                    entry.getLong("Tick"),
                    entry.getString("Kind"),
                    entry.hasUUID("Subject") ? entry.getUUID("Subject") : null,
                    entry.getString("Detail")
            ));
        }
    }

    private void addEpisode(MemoryEvent event) {
        this.episodes.addLast(event);
        while (this.episodes.size() > MAX_EPISODES) {
            this.episodes.removeFirst();
        }
    }
}

final class AttentionSystem {
    private UUID focusId;

    CompoundTag saveState() {
        CompoundTag tag = new CompoundTag();
        if (this.focusId != null) {
            tag.putUUID("FocusId", this.focusId);
        }
        return tag;
    }

    void loadState(CompoundTag tag) {
        this.focusId = tag.hasUUID("FocusId") ? tag.getUUID("FocusId") : null;
    }

    Optional<EntityObservation> select(
            PerceptionFrame frame,
            Set<UUID> newlyObserved
    ) {
        return this.select(frame, newlyObserved, null);
    }

    Optional<EntityObservation> select(
            PerceptionFrame frame,
            Set<UUID> newlyObserved,
            CognitiveWorkspace workspace
    ) {
        EntityObservation best = null;
        double bestScore = Double.NEGATIVE_INFINITY;
        EntityObservation previousFocus = null;
        double previousFocusScore = Double.NEGATIVE_INFINITY;

        for (EntityObservation observation : frame.entities()) {
            if (!observation.visible()) {
                continue;
            }

            double score = this.score(
                    observation,
                    newlyObserved.contains(observation.id()),
                    workspace == null ? 0.0D : workspace.activationForEntity(observation.id())
            );
            if (observation.id().equals(this.focusId)) {
                previousFocus = observation;
                previousFocusScore = score;
            }

            if (score > bestScore) {
                best = observation;
                bestScore = score;
            }
        }

        if (previousFocus != null && best != null
                && !previousFocus.id().equals(best.id())
                && previousFocusScore + 0.65D >= bestScore) {
            best = previousFocus;
        }

        this.focusId = best == null ? null : best.id();
        return Optional.ofNullable(best);
    }

    private double score(EntityObservation observation, boolean novel, double workspaceActivation) {
        double score = switch (observation.kind()) {
            case HOSTILE -> 3.2D;
            case PLAYER -> 2.4D;
            case PASSIVE -> 1.25D;
            case OTHER -> 0.7D;
        };
        score += 2.0D / (1.0D + observation.distance() * 0.12D);
        if (novel) {
            score += observation.peripheral() ? 0.55D : 1.55D;
        }
        if (observation.peripheral()) {
            score *= 0.62D;
        }
        if (observation.kind() == EntityKind.HOSTILE && observation.distance() < 8.0D) {
            score += 3.0D;
        }
        if (observation.id().equals(this.focusId)) {
            score += 0.55D;
        }
        score += Math.max(0.0D, Math.min(1.0D, workspaceActivation)) * 3.5D;
        return score;
    }
}

record MotivationState(
        double safety,
        double social,
        double curiosity,
        double fatigue,
        double competence
) {
    MotivationState {
        safety = clamp(safety);
        social = clamp(social);
        curiosity = clamp(curiosity);
        fatigue = clamp(fatigue);
        competence = clamp(competence);
    }

    private static double clamp(double value) {
        return Math.max(0.0D, Math.min(1.0D, value));
    }
}

final class MotivationSystem {
    private double social = 0.28D;
    private double curiosity = 0.55D;
    private double fatigue = 0.08D;
    private double competence = 0.42D;
    private WorldVector previousPosition;

    CompoundTag saveState() {
        CompoundTag tag = new CompoundTag();
        tag.putDouble("Social", this.social);
        tag.putDouble("Curiosity", this.curiosity);
        tag.putDouble("Fatigue", this.fatigue);
        tag.putDouble("Competence", this.competence);
        if (this.previousPosition != null) {
            tag.putBoolean("HasPreviousPosition", true);
            tag.putDouble("PreviousX", this.previousPosition.x());
            tag.putDouble("PreviousY", this.previousPosition.y());
            tag.putDouble("PreviousZ", this.previousPosition.z());
        }
        return tag;
    }

    void loadState(CompoundTag tag) {
        this.social = clamp(tag.getDouble("Social"));
        this.curiosity = clamp(tag.getDouble("Curiosity"));
        this.fatigue = clamp(tag.getDouble("Fatigue"));
        this.competence = clamp(tag.getDouble("Competence"));
        this.previousPosition = tag.getBoolean("HasPreviousPosition")
                ? new WorldVector(
                        tag.getDouble("PreviousX"),
                        tag.getDouble("PreviousY"),
                        tag.getDouble("PreviousZ")
                )
                : null;
    }

    MotivationState update(PerceptionFrame frame, Set<UUID> newlyObserved) {
        return this.update(frame, newlyObserved, null);
    }

    MotivationState update(
            PerceptionFrame frame,
            Set<UUID> newlyObserved,
            SelfModel.SelfSnapshot self
    ) {
        return this.update(frame, newlyObserved, self, null);
    }

    MotivationState update(
            PerceptionFrame frame,
            Set<UUID> newlyObserved,
            SelfModel.SelfSnapshot self,
            NeuromodulatorSystem.NeuromodulatorState neuromodulators
    ) {
        int nearbyThreats = 0;
        boolean nearbyPlayer = false;
        for (EntityObservation observation : frame.entities()) {
            if (!observation.visible()) {
                continue;
            }
            if (observation.kind() == EntityKind.HOSTILE && observation.distance() < 12.0D) {
                nearbyThreats++;
            }
            if (observation.kind() == EntityKind.PLAYER && observation.distance() < 14.0D) {
                nearbyPlayer = true;
            }
        }

        double healthDeficit = 1.0D - frame.self().healthRatio();
        double bodilyRisk = self == null ? 0.0D
                : Math.max(self.injuryNeed() * 0.72D, self.fallRisk() * 0.9D);
        double hungerRisk = self == null ? 0.0D : self.hungerNeed() * 0.38D;
        double arousalRisk = neuromodulators == null ? 0.0D
                : neuromodulators.norepinephrine() * 0.28D;
        double safety = Math.max(
                Math.max(
                        Math.max(healthDeficit * 0.85D, Math.min(1.0D, nearbyThreats * 0.42D)),
                        Math.max(bodilyRisk, hungerRisk)
                ),
                arousalRisk
        );
        this.social = clamp(this.social + (nearbyPlayer ? -0.018D : 0.0007D));
        double acetylcholine = neuromodulators == null ? 0.0D : neuromodulators.acetylcholine();
        double dopamine = neuromodulators == null ? 0.0D : neuromodulators.dopamineTone();
        this.curiosity = clamp(
                this.curiosity + newlyObserved.size() * 0.12D
                        + acetylcholine * 0.0012D + dopamine * 0.0004D - 0.00035D
        );

        if (this.previousPosition != null
                && this.previousPosition.distanceTo(frame.self().position()) > 0.025D) {
            this.fatigue = clamp(this.fatigue + 0.0009D);
        } else {
            this.fatigue = clamp(this.fatigue - 0.0011D);
        }
        if (self != null) {
            double arousal = neuromodulators == null ? 0.0D : neuromodulators.norepinephrine();
            double patience = neuromodulators == null ? 0.5D : neuromodulators.serotonin();
            this.fatigue = clamp(
                    this.fatigue * 0.92D + self.hungerNeed() * 0.08D
                            + arousal * 0.0006D - patience * 0.00025D
            );
        }
        this.previousPosition = frame.self().position();
        if (neuromodulators != null && neuromodulators.dopaminePredictionError() > 0.0D) {
            this.competence = clamp(
                    this.competence + neuromodulators.dopaminePredictionError() * 0.0008D
            );
        } else if (!newlyObserved.isEmpty()) {
            this.competence = clamp(this.competence + Math.min(0.006D, newlyObserved.size() * 0.0005D));
        } else {
            this.competence = clamp(this.competence - 0.00002D);
        }

        return new MotivationState(safety, this.social, this.curiosity, this.fatigue, this.competence);
    }

    private static double clamp(double value) {
        return Math.max(0.0D, Math.min(1.0D, value));
    }
}

enum GoalType {
    ESCAPE,
    APPROACH_PLAYER,
    SOCIALIZE,
    OBSERVE,
    EXPLORE,
    IDLE
}

record Goal(
        GoalType type,
        UUID targetEntityId,
        WorldVector targetPosition,
        int priority,
        long expiresAtTick,
        String rationale
) {
    Goal {
        if (type == null) {
            throw new IllegalArgumentException("Goal type is required");
        }
        rationale = rationale == null ? "" : rationale;
    }

    String key() {
        if (this.type == GoalType.ESCAPE) {
            return this.type.name();
        }
        if (this.targetEntityId != null) {
            return this.type.name() + ":" + this.targetEntityId;
        }
        if (this.targetPosition != null) {
            long x = Math.round(this.targetPosition.x());
            long y = Math.round(this.targetPosition.y());
            long z = Math.round(this.targetPosition.z());
            return this.type.name() + ":" + x + ":" + y + ":" + z;
        }
        return this.type.name();
    }

    boolean isExpired(long gameTick) {
        return gameTick > this.expiresAtTick;
    }
}

final class GoalSelector {
    private final long seed;
    private long nextWanderTick = -1L;

    GoalSelector(long seed) {
        this.seed = seed;
    }

    long nextWanderTick() {
        return this.nextWanderTick;
    }

    CompoundTag saveState() {
        CompoundTag tag = new CompoundTag();
        tag.putLong("NextWanderTick", this.nextWanderTick);
        return tag;
    }

    void loadState(CompoundTag tag) {
        this.nextWanderTick = tag.getLong("NextWanderTick");
    }

    static boolean isPlayerEngaged(
            EntityObservation player,
            PerceptionFrame frame,
            MotivationState motivation,
            RelationshipSystem relationships,
            NeuralPolicy.NeuralDecision neural
    ) {
        if (player == null || !player.visible() || player.kind() != EntityKind.PLAYER
                || player.distance() >= 20.0D
                || relationships.avoidance(player.id()) >= 0.85D) {
            return false;
        }

        if (player.lookingAtSelf()) {
            return true;
        }

        if (isPlayerMovingAway(frame.self(), player)) {
            return false;
        }

        boolean nearbySocialContact = player.distance() <= 6.0D
                && neural.socialDrive() > 0.48F;
        boolean familiarSocialContact = player.distance() <= 14.0D
                && relationships.familiarity(player.id()) > 0.15D
                && neural.socialDrive() > 0.72F;
        return nearbySocialContact || familiarSocialContact;
    }

    static boolean isPlayerMovingAway(SelfState self, EntityObservation player) {
        WorldVector away = player.position().subtract(self.position()).normalizeHorizontal();
        double outwardSpeed = player.velocity().x() * away.x() + player.velocity().z() * away.z();
        return outwardSpeed > 0.025D;
    }

    Optional<Goal> select(
            PerceptionFrame frame,
            MotivationState motivation,
            Set<UUID> newlyObserved,
            Goal currentGoal,
            RelationshipSystem relationships,
            NeuralPolicy.NeuralDecision neural
    ) {
        SelfState self = frame.self();
        List<EntityObservation> entities = frame.entities();

        Optional<EntityObservation> novelEntity = entities.stream()
                .filter(entity -> entity.visible()
                        && entity.kind() != EntityKind.HOSTILE
                        && entity.kind() != EntityKind.PLAYER
                        && newlyObserved.contains(entity.id()))
                .filter(entity -> entity.distance() < 16.0D)
                .min(Comparator.comparingDouble(EntityObservation::distance));

        if (novelEntity.isPresent() && neural.curiosityDrive() > 0.55F) {
            EntityObservation target = novelEntity.get();
            return Optional.of(new Goal(
                    GoalType.OBSERVE, target.id(), target.position(), 29, frame.gameTick() + 90L,
                    "A previously unknown visible entity attracted attention"
            ));
        }

        if (currentGoal != null
                && currentGoal.type() == GoalType.EXPLORE
                && !currentGoal.isExpired(frame.gameTick())) {
            return Optional.of(currentGoal);
        }

        SplittableRandom random = new SplittableRandom(
                this.seed ^ (frame.gameTick() * 0x9E3779B97F4A7C15L)
        );
        if (this.nextWanderTick < 0L) {
            this.nextWanderTick = frame.gameTick() + 60L + random.nextLong(65L);
        }

        if (frame.gameTick() >= this.nextWanderTick) {
            this.nextWanderTick = frame.gameTick() + 160L + random.nextLong(220L);
            double angle = random.nextDouble(0.0D, Math.PI * 2.0D);
            double radius = random.nextDouble(12.0D, 18.0D);
            WorldVector target = self.position().add(new WorldVector(
                    Math.cos(angle) * radius, 0.0D, Math.sin(angle) * radius
            ));
            return Optional.of(new Goal(
                    GoalType.EXPLORE, null, target, 12, frame.gameTick() + 180L,
                    "The immediate situation is quiet; taking a short, unhurried walk"
            ));
        }

        return Optional.of(new Goal(
                GoalType.IDLE, null, null, 1, frame.gameTick() + 80L,
                "No immediate task is worth interrupting the current pause"
        ));
    }
}

enum PlanStepType {
    MOVE_TO,
    LOOK_AT_ENTITY,
    WAIT
}

record PlanStep(
        PlanStepType type,
        UUID targetEntityId,
        WorldVector targetPosition,
        double stopDistance,
        int durationTicks
) {
    PlanStep {
        if (type == null) {
            throw new IllegalArgumentException("Plan step type is required");
        }
        stopDistance = Math.max(0.0D, stopDistance);
        durationTicks = Math.max(1, durationTicks);
    }

    static PlanStep moveTo(WorldVector position, UUID entityId, double stopDistance) {
        return new PlanStep(PlanStepType.MOVE_TO, entityId, position, stopDistance, 1);
    }

    static PlanStep lookAt(UUID entityId, int durationTicks) {
        return new PlanStep(PlanStepType.LOOK_AT_ENTITY, entityId, null, 0.0D, durationTicks);
    }

    static PlanStep waitFor(int durationTicks) {
        return new PlanStep(PlanStepType.WAIT, null, null, 0.0D, durationTicks);
    }
}

enum PlanStatus {
    RUNNING,
    COMPLETE,
    FAILED
}

final class Plan {
    private final Goal goal;
    private final List<PlanStep> steps;
    private int currentStepIndex;
    private int currentStepTicks;
    private PlanStatus status = PlanStatus.RUNNING;

    Plan(Goal goal, List<PlanStep> steps) {
        this.goal = goal;
        this.steps = List.copyOf(steps);
        if (this.steps.isEmpty()) {
            this.status = PlanStatus.COMPLETE;
        }
    }

    Goal goal() {
        return this.goal;
    }

    PlanStep currentStep() {
        if (this.status != PlanStatus.RUNNING || this.currentStepIndex >= this.steps.size()) {
            return null;
        }
        return this.steps.get(this.currentStepIndex);
    }

    void advance() {
        if (this.status != PlanStatus.RUNNING) {
            return;
        }
        this.currentStepIndex++;
        this.currentStepTicks = 0;
        if (this.currentStepIndex >= this.steps.size()) {
            this.status = PlanStatus.COMPLETE;
        }
    }

    int tickCurrentStep() {
        return ++this.currentStepTicks;
    }

    void fail() {
        this.status = PlanStatus.FAILED;
    }

    boolean isFinished() {
        return this.status != PlanStatus.RUNNING;
    }
}

final class Planner {
    Plan createPlan(Goal goal) {
        List<PlanStep> steps = new ArrayList<>();
        switch (goal.type()) {
            case ESCAPE -> {
                steps.add(PlanStep.moveTo(goal.targetPosition(), null, 1.5D));
                steps.add(PlanStep.waitFor(20));
            }
            case APPROACH_PLAYER -> {
                steps.add(PlanStep.moveTo(goal.targetPosition(), goal.targetEntityId(), 3.5D));
                steps.add(PlanStep.lookAt(goal.targetEntityId(), 28));
                steps.add(PlanStep.waitFor(45));
            }
            case SOCIALIZE -> {
                steps.add(PlanStep.lookAt(goal.targetEntityId(), 35));
                steps.add(PlanStep.waitFor(55));
            }
            case OBSERVE -> {
                steps.add(PlanStep.lookAt(goal.targetEntityId(), 25));
                steps.add(PlanStep.waitFor(35));
            }
            case EXPLORE -> {
                steps.add(PlanStep.moveTo(goal.targetPosition(), null, 1.5D));
                steps.add(PlanStep.waitFor(30));
            }
            case IDLE -> steps.add(PlanStep.waitFor(40));
        }
        return new Plan(goal, steps);
    }
}

record MotorCommand(
        float forward,
        float strafe,
        boolean jump,
        boolean sneak,
        boolean sprint,
        boolean hasLookTarget,
        float lookYaw,
        float lookPitch,
        UUID focusEntityId,
        String description,
        boolean hasMovementTarget,
        float movementYaw,
        boolean hasBodyYawTarget,
        float bodyYawTarget
) {
    MotorCommand(
            float forward,
            float strafe,
            boolean jump,
            boolean sneak,
            boolean sprint,
            boolean hasLookTarget,
            float lookYaw,
            float lookPitch,
            UUID focusEntityId,
            String description,
            boolean hasMovementTarget,
            float movementYaw
    ) {
        this(forward, strafe, jump, sneak, sprint, hasLookTarget, lookYaw, lookPitch,
                focusEntityId, description, hasMovementTarget, movementYaw,
                hasMovementTarget, movementYaw);
    }

    MotorCommand {
        forward = clamp(forward);
        strafe = clamp(strafe);
        lookPitch = Math.max(-90.0F, Math.min(90.0F, lookPitch));
        bodyYawTarget = dev.xine.friend.motor.AngularMotionController.wrapDegrees(bodyYawTarget);
        description = description == null ? "" : description;
    }

    static MotorCommand aimAt(float yaw, float pitch, String description) {
        return new MotorCommand(
                0.0F, 0.0F, false, false, false,
                true, yaw, pitch, null, description,
                false, 0.0F, true, yaw
        );
    }

    static MotorCommand idle(String description) {
        return new MotorCommand(0.0F, 0.0F, false, false, false,
                false, 0.0F, 0.0F, null, description, false, 0.0F,
                false, 0.0F);
    }

    private static float clamp(float value) {
        return Math.max(-1.0F, Math.min(1.0F, value));
    }
}

record PlanExecution(MotorCommand command, boolean completed, boolean failed) {
}

final class PlanExecutor {
    static float steerAroundVisibleObstacles(
            SelfState self,
            List<BlockObservation> blocks,
            float desiredYaw
    ) {
        double yawRadians = Math.toRadians(desiredYaw);
        double forwardX = -Math.sin(yawRadians);
        double forwardZ = Math.cos(yawRadians);
        double rightX = Math.cos(yawRadians);
        double rightZ = Math.sin(yawRadians);
        double frontPressure = 0.0D;
        double leftPressure = 0.0D;
        double rightPressure = 0.0D;

        for (BlockObservation block : blocks) {
            BlockPos position = BlockPos.of(block.packedPosition());
            double dx = position.getX() + 0.5D - self.position().x();
            double dz = position.getZ() + 0.5D - self.position().z();
            double forward = dx * forwardX + dz * forwardZ;
            double side = dx * rightX + dz * rightZ;
            if (forward <= 0.15D || forward >= 3.8D) continue;

            double proximity = Math.max(0.0D, 1.0D - forward / 3.8D);
            if (Math.abs(side) < 1.15D) {
                frontPressure = Math.max(frontPressure, proximity);
            }
            if (side < -0.25D && Math.abs(side) < 1.8D) {
                leftPressure = Math.max(leftPressure, proximity);
            }
            if (side > 0.25D && Math.abs(side) < 1.8D) {
                rightPressure = Math.max(rightPressure, proximity);
            }
        }

        if (frontPressure < 0.22D) {
            return wrapDegrees(desiredYaw);
        }
        if (leftPressure < rightPressure) {
            return wrapDegrees(desiredYaw + 52.0F);
        }
        if (rightPressure < leftPressure) {
            return wrapDegrees(desiredYaw - 52.0F);
        }
        return wrapDegrees(desiredYaw + 52.0F);
    }

    static float steerAroundVisibleObstaclesForTest(
            SelfState self,
            List<BlockObservation> blocks,
            float desiredYaw
    ) {
        return steerAroundVisibleObstacles(self, blocks, desiredYaw);
    }

    PlanExecution execute(Plan plan, PerceptionFrame frame, Optional<EntityObservation> focus) {
        if (plan == null || plan.isFinished()) {
            return new PlanExecution(MotorCommand.idle("No active plan"), true, false);
        }

        PlanStep step = plan.currentStep();
        if (step == null) {
            return new PlanExecution(MotorCommand.idle("Plan has no remaining steps"), true, false);
        }

        if (step.type() == PlanStepType.MOVE_TO) {
            return this.executeMovement(plan, step, frame);
        }

        if (step.type() == PlanStepType.LOOK_AT_ENTITY) {
            Optional<EntityObservation> target = this.findVisible(frame, step.targetEntityId());
            if (target.isEmpty()) {
                plan.advance();
                return new PlanExecution(MotorCommand.idle("Look target is no longer visible"), plan.isFinished(), false);
            }
            MotorCommand command = this.lookAt(frame.self(), target.get(), "Observing " + target.get().displayName());
            if (plan.tickCurrentStep() >= step.durationTicks()) {
                plan.advance();
            }
            return new PlanExecution(command, plan.isFinished(), false);
        }

        MotorCommand command = MotorCommand.idle("Waiting");
        if (plan.tickCurrentStep() >= step.durationTicks()) {
            plan.advance();
        }
        return new PlanExecution(command, plan.isFinished(), false);
    }

    private PlanExecution executeMovement(Plan plan, PlanStep step, PerceptionFrame frame) {
        WorldVector targetPosition = step.targetPosition();
        EntityObservation targetEntity = null;
        if (step.targetEntityId() != null) {
            Optional<EntityObservation> target = this.findVisible(frame, step.targetEntityId());
            if (target.isEmpty()) {
                plan.fail();
                return new PlanExecution(MotorCommand.idle("Movement target is no longer visible"), false, true);
            }
            targetEntity = target.get();
            targetPosition = targetEntity.position();
        }

        if (targetPosition == null) {
            plan.fail();
            return new PlanExecution(MotorCommand.idle("Movement step has no target"), false, true);
        }

        WorldVector difference = targetPosition.subtract(frame.self().position());
        double distance = difference.horizontalLength();
        if (distance <= step.stopDistance()) {
            plan.advance();
            return new PlanExecution(MotorCommand.idle("Reached the planned stopping distance"), plan.isFinished(), false);
        }

        float targetYaw = (float) Math.toDegrees(Math.atan2(-difference.x(), difference.z()));
        float desiredYaw = steerAroundVisibleObstacles(frame.self(), frame.blocks(), targetYaw);
        float yawError = wrapDegrees(desiredYaw - frame.self().yaw());
        boolean steeringAroundObstacle = Math.abs(wrapDegrees(desiredYaw - targetYaw)) > 5.0F;
        double verticalDifference = targetPosition.y() + 0.8D - frame.self().position().y() - 1.0D;
        float desiredPitch = (float) -Math.toDegrees(Math.atan2(verticalDifference, Math.max(0.1D, distance)));
        float absoluteYawError = Math.abs(yawError);
        float forward = absoluteYawError <= 65.0F ? 0.9F
                : absoluteYawError <= 108.0F ? 0.22F : 0.0F;
        if (steeringAroundObstacle && forward > 0.0F) {
            forward = Math.min(forward, 0.62F);
        }
        float strafe = absoluteYawError > 18.0F && absoluteYawError <= 72.0F
                ? Math.copySign(0.14F, yawError)
                : 0.0F;
        GoalType goalType = plan.goal().type();
        double sprintDistance = goalType == GoalType.ESCAPE ? 4.5D : 6.0D;
        boolean sprintGoal = goalType == GoalType.EXPLORE
                || goalType == GoalType.APPROACH_PLAYER
                || goalType == GoalType.ESCAPE;
        boolean sprint = sprintGoal
                && distance > sprintDistance
                && forward > 0.6F
                && (frame.self().onGround() || frame.self().inWater());

        return new PlanExecution(new MotorCommand(
                forward, strafe, false, false, sprint, true, desiredYaw, desiredPitch,
                targetEntity == null ? null : targetEntity.id(),
                plan.goal().type() == GoalType.ESCAPE
                        ? "Creating distance from danger"
                        : steeringAroundObstacle ? "Steering around a visible obstacle" : "Moving toward a chosen point",
                true, desiredYaw
        ), false, false);
    }

    private MotorCommand lookAt(SelfState self, EntityObservation target, String description) {
        WorldVector difference = target.position().subtract(self.position());
        double horizontal = Math.max(0.1D, difference.horizontalLength());
        float yaw = (float) Math.toDegrees(Math.atan2(-difference.x(), difference.z()));
        float pitch = (float) -Math.toDegrees(Math.atan2(difference.y() - 0.5D, horizontal));
        return new MotorCommand(
                0.0F, 0.0F, false, false, false, true, yaw, pitch, target.id(), description,
                false, 0.0F
        );
    }

    private Optional<EntityObservation> findVisible(PerceptionFrame frame, UUID id) {
        if (id == null) {
            return Optional.empty();
        }
        return frame.entities().stream()
                .filter(entity -> entity.visible() && entity.id().equals(id))
                .findFirst();
    }

    private static float wrapDegrees(float degrees) {
        float wrapped = degrees % 360.0F;
        if (wrapped >= 180.0F) {
            wrapped -= 360.0F;
        }
        if (wrapped < -180.0F) {
            wrapped += 360.0F;
        }
        return wrapped;
    }
}

final class WorkingMemory {
    private UUID focusId;
    private String activeGoalKey;
    private String lastDecision;
    private double cognitiveLoad;

    CompoundTag saveState() {
        CompoundTag tag = new CompoundTag();
        if (this.focusId != null) {
            tag.putUUID("FocusId", this.focusId);
        }
        if (this.activeGoalKey != null) {
            tag.putString("ActiveGoalKey", this.activeGoalKey);
        }
        if (this.lastDecision != null) {
            tag.putString("LastDecision", this.lastDecision);
        }
        tag.putDouble("CognitiveLoad", this.cognitiveLoad);
        return tag;
    }

    void loadState(CompoundTag tag) {
        this.focusId = tag.hasUUID("FocusId") ? tag.getUUID("FocusId") : null;
        this.activeGoalKey = tag.contains("ActiveGoalKey") ? tag.getString("ActiveGoalKey") : null;
        this.lastDecision = tag.contains("LastDecision") ? tag.getString("LastDecision") : null;
        this.cognitiveLoad = Math.max(0.0D, Math.min(1.0D, tag.getDouble("CognitiveLoad")));
    }

    void updateFocus(Optional<EntityObservation> focus) {
        this.focusId = focus.map(EntityObservation::id).orElse(null);
    }

    void updateDecision(Goal goal, String decision, double cognitiveLoad) {
        this.activeGoalKey = goal == null ? null : goal.key();
        this.lastDecision = decision;
        this.cognitiveLoad = Math.max(0.0D, Math.min(1.0D, cognitiveLoad));
    }

    Optional<UUID> focusId() {
        return Optional.ofNullable(this.focusId);
    }

    Optional<String> activeGoalKey() {
        return Optional.ofNullable(this.activeGoalKey);
    }

    Optional<String> lastDecision() {
        return Optional.ofNullable(this.lastDecision);
    }

    double cognitiveLoad() {
        return this.cognitiveLoad;
    }
}

final class ProgressMonitor {
    private String goalKey;
    private double previousDistance = Double.NaN;
    private long lastProgressTick;

    boolean update(
            long gameTick,
            String activeGoalKey,
            WorldVector selfPosition,
            WorldVector targetPosition,
            boolean tryingToMove
    ) {
        if (activeGoalKey == null || !activeGoalKey.equals(this.goalKey)) {
            this.goalKey = activeGoalKey;
            this.previousDistance = Double.NaN;
            this.lastProgressTick = gameTick;
        }

        if (!tryingToMove || targetPosition == null) {
            this.previousDistance = Double.NaN;
            this.lastProgressTick = gameTick;
            return false;
        }

        double distance = selfPosition.horizontalDistanceTo(targetPosition);
        if (Double.isNaN(this.previousDistance) || this.previousDistance - distance > 0.12D) {
            this.lastProgressTick = gameTick;
        }
        this.previousDistance = distance;
        return gameTick - this.lastProgressTick > 80L;
    }

    void reset() {
        this.goalKey = null;
        this.previousDistance = Double.NaN;
        this.lastProgressTick = 0L;
    }
}


