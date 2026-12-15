package dev.xine.friend.lifecycle;

import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.Property;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.server.level.ServerPlayer;

import java.util.UUID;
import java.util.SplittableRandom;

public final class AgentWorldData extends SavedData {
    private static final String DATA_NAME = "friend_agent";

    private UUID agentId = createAgentId();
    private UUID bodyId;
    private String dimension = "";
    private boolean initialized;
    private String playerName = "";
    private String skinSource = "";
    private String skinValue = "";
    private String skinSignature = "";
    private UUID trainingOwnerId;
    private boolean trainingEnabled = true;
    private long recordedTrainingSamples;
    private CompoundTag pendingRespawnSnapshot = new CompoundTag();
    private long respawnAtTick = -1L;
    private boolean sleepRuleManaged;

    private static UUID createAgentId() {
        UUID generated = UUID.randomUUID();
        return new UUID(generated.getMostSignificantBits(), generated.getLeastSignificantBits() & ~1L);
    }

    public static AgentWorldData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(
                AgentWorldData::load,
                AgentWorldData::new,
                DATA_NAME
        );
    }

    public static AgentWorldData load(CompoundTag tag) {
        AgentWorldData data = new AgentWorldData();

        if (tag.hasUUID("AgentId")) {
            UUID savedId = tag.getUUID("AgentId");
            data.agentId = new UUID(savedId.getMostSignificantBits(), savedId.getLeastSignificantBits() & ~1L);
        }

        if (tag.hasUUID("BodyId")) {
            data.bodyId = tag.getUUID("BodyId");
        }

        data.dimension = tag.getString("Dimension");
        data.initialized = tag.getBoolean("Initialized");
        data.playerName = tag.getString("PlayerName");
        data.skinSource = tag.getString("SkinSource");
        data.skinValue = tag.getString("SkinValue");
        data.skinSignature = tag.getString("SkinSignature");
        data.trainingOwnerId = tag.hasUUID("TrainingOwnerId") ? tag.getUUID("TrainingOwnerId") : null;
        data.trainingEnabled = !tag.contains("TrainingEnabled") || tag.getBoolean("TrainingEnabled");
        data.recordedTrainingSamples = Math.max(0L, tag.getLong("RecordedTrainingSamples"));
        data.pendingRespawnSnapshot = tag.contains("PendingRespawnSnapshot")
                ? tag.getCompound("PendingRespawnSnapshot").copy()
                : new CompoundTag();
        data.respawnAtTick = tag.getLong("RespawnAtTick");
        data.sleepRuleManaged = tag.getBoolean("SleepRuleManaged");
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        tag.putUUID("AgentId", this.agentId);
        if (this.bodyId != null) {
            tag.putUUID("BodyId", this.bodyId);
        }
        tag.putString("Dimension", this.dimension);
        tag.putBoolean("Initialized", this.initialized);
        tag.putString("PlayerName", this.playerName);
        tag.putString("SkinSource", this.skinSource);
        tag.putString("SkinValue", this.skinValue);
        tag.putString("SkinSignature", this.skinSignature);
        if (this.trainingOwnerId != null) tag.putUUID("TrainingOwnerId", this.trainingOwnerId);
        tag.putBoolean("TrainingEnabled", this.trainingEnabled);
        tag.putLong("RecordedTrainingSamples", this.recordedTrainingSamples);
        if (!this.pendingRespawnSnapshot.isEmpty()) {
            tag.put("PendingRespawnSnapshot", this.pendingRespawnSnapshot.copy());
        }
        tag.putLong("RespawnAtTick", this.respawnAtTick);
        tag.putBoolean("SleepRuleManaged", this.sleepRuleManaged);
        return tag;
    }

    public boolean isSleepRuleManaged() {
        return this.sleepRuleManaged;
    }

    public void markSleepRuleManaged() {
        if (!this.sleepRuleManaged) {
            this.sleepRuleManaged = true;
            this.setDirty();
        }
    }

    public void scheduleRespawn(CompoundTag snapshot, long tick) {
        this.pendingRespawnSnapshot = snapshot == null ? new CompoundTag() : snapshot.copy();
        this.respawnAtTick = Math.max(0L, tick);
        this.setDirty();
    }

    public boolean isRespawnDue(long tick) {
        return this.respawnAtTick >= 0L && tick >= this.respawnAtTick;
    }

    public boolean hasPendingRespawn() {
        return this.respawnAtTick >= 0L && !this.pendingRespawnSnapshot.isEmpty();
    }

    public void delayRespawn(long tick) {
        this.respawnAtTick = Math.max(0L, tick);
        this.setDirty();
    }

    public CompoundTag consumeRespawnSnapshot() {
        CompoundTag snapshot = this.pendingRespawnSnapshot.copy();
        this.pendingRespawnSnapshot = new CompoundTag();
        this.respawnAtTick = -1L;
        this.setDirty();
        return snapshot;
    }

    public UUID getTrainingOwnerId() {
        return this.trainingOwnerId;
    }

    public boolean isTrainingOwner(UUID playerId) {
        return this.trainingOwnerId != null && this.trainingOwnerId.equals(playerId);
    }

    public void setTrainingOwner(UUID playerId) {
        if (this.trainingOwnerId == null && playerId != null) {
            this.trainingOwnerId = playerId;
            this.setDirty();
        }
    }

    public void assignTrainingOwner(UUID playerId) {
        if (playerId == null || playerId.equals(this.trainingOwnerId)) return;
        this.trainingOwnerId = playerId;
        this.setDirty();
    }

    public boolean isTrainingEnabled() {
        return this.trainingEnabled;
    }

    public boolean isDemonstrationActive(MinecraftServer server) {
        return this.trainingEnabled
                && this.trainingOwnerId != null
                && server != null
                && server.getPlayerList().getPlayer(this.trainingOwnerId) != null;
    }

    public void setTrainingEnabled(boolean enabled) {
        if (this.trainingEnabled != enabled) {
            this.trainingEnabled = enabled;
            this.setDirty();
        }
    }

    public long getRecordedTrainingSamples() {
        return this.recordedTrainingSamples;
    }

    public void recordTrainingSample() {
        this.recordedTrainingSamples++;
        if (this.recordedTrainingSamples % 25L == 0L) {
            this.setDirty();
        }
    }

    public UUID getAgentId() {
        return this.agentId;
    }

    public UUID getBodyId() {
        return this.bodyId;
    }

    public String getDimension() {
        return this.dimension;
    }

    public boolean isInitialized() {
        return this.initialized;
    }

    public String getOrCreatePlayerName(MinecraftServer server) {
        if (!this.playerName.isBlank() && !this.isNameTaken(server, this.playerName)) {
            return this.playerName;
        }

        String[] first = {
                "Oak", "Mossy", "River", "Blue", "Rusty", "Cloud", "Silver", "Birch",
                "Maple", "Pixel", "Quiet", "Golden", "Frost", "Sunny", "Copper", "Autumn"
        };
        String[] second = {
                "Fox", "Otter", "Miner", "Builder", "Panda", "Wolf", "Crafter", "Raven",
                "Scout", "Bunny", "Toast", "Druid", "Noodle", "Hopper", "Sparrow", "Golem"
        };
        SplittableRandom random = new SplittableRandom(
                this.agentId.getMostSignificantBits() ^ Long.rotateLeft(this.agentId.getLeastSignificantBits(), 13)
        );

        for (int attempt = 0; attempt < 512; attempt++) {
            String candidate = first[random.nextInt(first.length)] + second[random.nextInt(second.length)];
            if (candidate.length() <= 16 && !this.isNameTaken(server, candidate)) {
                this.playerName = candidate;
                this.setDirty();
                return candidate;
            }
        }

        throw new IllegalStateException("Could not reserve a FRIEND player name");
    }

    private boolean isNameTaken(MinecraftServer server, String name) {
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (!player.getUUID().equals(this.agentId)
                    && player.getGameProfile().getName().equalsIgnoreCase(name)) {
                return true;
            }
        }
        return false;
    }

    public void applyCachedSkin(GameProfile profile) {
        if (!this.skinValue.isBlank() && !this.skinSignature.isBlank()) {
            profile.getProperties().put("textures", new Property("textures", this.skinValue, this.skinSignature));
        }
    }

    public boolean hasCachedSkin() {
        return !this.skinValue.isBlank() && !this.skinSignature.isBlank();
    }

    public String getSkinSource() {
        return this.skinSource;
    }

    public void saveSkinProfile(String source, String value, String signature) {
        this.skinSource = source == null ? "" : source;
        this.skinValue = value == null ? "" : value;
        this.skinSignature = signature == null ? "" : signature;
        this.setDirty();
    }

    public void markInitialized(UUID bodyId, String dimension) {
        this.bodyId = bodyId;
        this.dimension = dimension;
        this.initialized = true;
        setDirty();
    }
}
