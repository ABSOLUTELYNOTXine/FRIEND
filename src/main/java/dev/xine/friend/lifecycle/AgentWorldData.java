package dev.xine.friend.lifecycle;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.UUID;

public final class AgentWorldData extends SavedData {
    private static final String DATA_NAME = "friend_agent";

    private UUID agentId = UUID.randomUUID();
    private UUID bodyId;
    private String dimension = "";
    private boolean initialized;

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
            data.agentId = tag.getUUID("AgentId");
        }

        if (tag.hasUUID("BodyId")) {
            data.bodyId = tag.getUUID("BodyId");
        }

        data.dimension = tag.getString("Dimension");
        data.initialized = tag.getBoolean("Initialized");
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
        return tag;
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

    public void markInitialized(UUID bodyId, String dimension) {
        this.bodyId = bodyId;
        this.dimension = dimension;
        this.initialized = true;
        setDirty();
    }
}
