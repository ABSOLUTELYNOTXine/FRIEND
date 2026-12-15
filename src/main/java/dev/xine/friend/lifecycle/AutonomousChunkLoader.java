package dev.xine.friend.lifecycle;

import dev.xine.friend.FriendMod;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraftforge.common.world.ForgeChunkManager;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public final class AutonomousChunkLoader {
    private static final int VIEW_RADIUS_CHUNKS = 1;
    private static final int MAX_FORCED_CHUNKS = 9;
    private static final long UPDATE_INTERVAL_TICKS = 20L;
    private static final Map<UUID, Lease> LEASES = new HashMap<>();

    public static void tick(ServerLevel level, ServerPlayer agent) {
        if (level == null || agent == null || !agent.isAlive()) return;

        long gameTime = level.getGameTime();
        UUID owner = agent.getUUID();
        Lease previous = LEASES.get(owner);
        String dimension = level.dimension().location().toString();
        if (previous != null
                && previous.dimension.equals(dimension)
                && gameTime - previous.lastUpdate < UPDATE_INTERVAL_TICKS) {
            return;
        }

        ChunkPos center = agent.chunkPosition();
        Set<ChunkPos> desired = new HashSet<>();
        desired.add(center);
        for (int radius = 1; radius <= VIEW_RADIUS_CHUNKS; radius++) {
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != radius) continue;
                    desired.add(new ChunkPos(center.x + dx, center.z + dz));
                }
            }
        }

        if (desired.size() > MAX_FORCED_CHUNKS) {
            throw new IllegalStateException("Autonomous chunk limit exceeded");
        }

        if (previous != null && previous.level != level) {
            release(previous, owner);
            previous = null;
        }

        Set<ChunkPos> active = previous == null ? new HashSet<>() : new HashSet<>(previous.chunks);
        for (ChunkPos chunk : desired) {
            if (active.contains(chunk)) continue;
            if (ForgeChunkManager.forceChunk(
                    level,
                    FriendMod.MOD_ID,
                    owner,
                    chunk.x,
                    chunk.z,
                    true,
                    false
            )) {
                active.add(chunk);
            }
        }

        if (previous != null) {
            for (ChunkPos chunk : previous.chunks) {
                if (desired.contains(chunk)) continue;
                ForgeChunkManager.forceChunk(
                        previous.level,
                        FriendMod.MOD_ID,
                        owner,
                        chunk.x,
                        chunk.z,
                        false,
                        false
                );
                active.remove(chunk);
            }
        }

        LEASES.put(owner, new Lease(level, dimension, active, gameTime));
    }

    public static void release(UUID owner) {
        Lease lease = LEASES.remove(owner);
        if (lease != null) release(lease, owner);
    }

    public static void releaseAll(MinecraftServer server) {
        for (Map.Entry<UUID, Lease> entry : Map.copyOf(LEASES).entrySet()) {
            release(entry.getValue(), entry.getKey());
        }
        LEASES.clear();
    }

    private static void release(Lease lease, UUID owner) {
        for (ChunkPos chunk : lease.chunks) {
            ForgeChunkManager.forceChunk(
                    lease.level,
                    FriendMod.MOD_ID,
                    owner,
                    chunk.x,
                    chunk.z,
                    false,
                    false
            );
        }
    }

    private record Lease(ServerLevel level, String dimension, Set<ChunkPos> chunks, long lastUpdate) {
        private Lease {
            chunks = Set.copyOf(chunks);
        }
    }

    private AutonomousChunkLoader() {
    }
}