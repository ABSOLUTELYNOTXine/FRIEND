package dev.xine.friend.lifecycle;

import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.Property;
import com.mojang.logging.LogUtils;
import dev.xine.friend.FriendMod;
import dev.xine.friend.entity.FriendPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoRemovePacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.slf4j.Logger;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Mod.EventBusSubscriber(modid = FriendMod.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class AgentSpawnHandler {
    private static final Logger LOGGER = LogUtils.getLogger();

    @SubscribeEvent
    public static void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)
                || player instanceof FriendPlayer) {
            return;
        }

        MinecraftServer server = player.getServer();
        if (server == null) {
            return;
        }

        AgentWorldData worldData = AgentWorldData.get(server);
        worldData.setTrainingOwner(player.getUUID());
        UUID agentId = worldData.getAgentId();
        if (server.getPlayerList().getPlayer(agentId) != null) {
            return;
        }

        ServerLevel level = player.serverLevel();
        Optional<BlockPos> safePosition = SafeSpawnFinder.find(level, player);
        if (safePosition.isEmpty()) {
            LOGGER.warn("[FRIEND_SPAWN] No safe location found for the agent near {}", player.getGameProfile().getName());
            return;
        }

        BlockPos position = safePosition.get();
        String playerName = worldData.getOrCreatePlayerName(server);
        GameProfile profile = new GameProfile(agentId, playerName);
        worldData.applyCachedSkin(profile);

        FriendPlayer agent = new FriendPlayer(server, level, profile);
        float yaw = (float) Math.toDegrees(Math.atan2(
                -(player.getX() - (position.getX() + 0.5D)),
                player.getZ() - (position.getZ() + 0.5D)
        ));
        agent.moveTo(position.getX() + 0.5D, position.getY(), position.getZ() + 0.5D, yaw, 0.0F);
        agent.setYHeadRot(yaw);
        agent.setYBodyRot(yaw);

        server.getPlayerList().placeNewPlayer(agent.getFriendConnection(), agent);

        agent.moveTo(position.getX() + 0.5D, position.getY(), position.getZ() + 0.5D, yaw, 0.0F);
        agent.setYHeadRot(yaw);
        agent.setYBodyRot(yaw);
        agent.applySurvivalPhysicsDefaults();
        worldData.markInitialized(agent.getUUID(), level.dimension().location().toString());

        LOGGER.info(
                "[FRIEND_SPAWN] name={} uuid={} dimension={} position=({}, {}, {}) gameMode=SURVIVAL cachedSkin={} connection={}",
                playerName,
                agentId,
                level.dimension().location(),
                position.getX() + 0.5D,
                position.getY(),
                position.getZ() + 0.5D,
                worldData.hasCachedSkin(),
                agent.getFriendConnection().isConnected()
        );

        if (!worldData.hasCachedSkin()) {
            requestSkin(server, worldData, agent, "");
        }
    }

    public static void respawnDeadFriend(MinecraftServer server, FriendPlayer dead, long serverTick) {
        AgentWorldData worldData = AgentWorldData.get(server);
        if (!worldData.isRespawnDue(serverTick)) {
            return;
        }

        ServerLevel level = dead.serverLevel();
        Optional<BlockPos> safePosition = SafeSpawnFinder.find(level, dead);
        if (safePosition.isEmpty()) {
            ServerPlayer owner = worldData.getTrainingOwnerId() == null
                    ? null
                    : server.getPlayerList().getPlayer(worldData.getTrainingOwnerId());
            if (owner != null && owner.serverLevel() == level) {
                safePosition = SafeSpawnFinder.find(level, owner);
            }
        }
        if (safePosition.isEmpty()) {
            worldData.delayRespawn(serverTick + 20L);
            LOGGER.warn("[FRIEND_RESPAWN] name={} result=postponed reason=no_safe_loaded_position retryTicks=20",
                    dead.getGameProfile().getName());
            return;
        }

        BlockPos position = safePosition.get();
        String previousSkin = worldData.getSkinSource();
        GameProfile profile = new GameProfile(dead.getUUID(), dead.getGameProfile().getName());
        worldData.applyCachedSkin(profile);
        FriendPlayer replacement = new FriendPlayer(server, level, profile);
        CompoundTag snapshot = worldData.consumeRespawnSnapshot();
        replacement.restoreRespawnSnapshot(snapshot);

        float yaw = dead.getYHeadRot();
        server.getPlayerList().remove(dead);
        server.getPlayerList().placeNewPlayer(replacement.getFriendConnection(), replacement);
        replacement.moveTo(position.getX() + 0.5D, position.getY(), position.getZ() + 0.5D, yaw, 0.0F);
        replacement.setYHeadRot(yaw);
        replacement.setYBodyRot(yaw);
        replacement.applySurvivalPhysicsDefaults();
        worldData.markInitialized(replacement.getUUID(), level.dimension().location().toString());

        LOGGER.info(
                "[FRIEND_RESPAWN] name={} result=spawned position=({},{},{}) inventoryRestored={} brainRestored=true",
                replacement.getGameProfile().getName(),
                position.getX() + 0.5D,
                position.getY(),
                position.getZ() + 0.5D,
                !snapshot.getList("Inventory", Tag.TAG_COMPOUND).isEmpty()
        );
        requestSkin(server, worldData, replacement, previousSkin);
    }

    private static void requestSkin(
            MinecraftServer server,
            AgentWorldData worldData,
            FriendPlayer agent,
            String excludedSource
    ) {
        SkinProfileFetcher.fetchRandom(agent.getAgentId().getLeastSignificantBits(), excludedSource)
                .whenComplete((skin, error) -> server.execute(() -> {
                    if (error != null) {
                        LOGGER.warn("[FRIEND_SKIN] Could not fetch a skin for {}: {}", agent.getGameProfile().getName(), error.toString());
                        return;
                    }
                    if (skin == null) {
                        LOGGER.info("[FRIEND_SKIN] No public profile found in the configured pool; keeping the default Steve skin");
                        return;
                    }
                    if (server.getPlayerList().getPlayer(agent.getAgentId()) != agent) {
                        return;
                    }

                    agent.getGameProfile().getProperties().removeAll("textures");
                    agent.getGameProfile().getProperties().put(
                            "textures",
                            new Property("textures", skin.value(), skin.signature())
                    );
                    worldData.saveSkinProfile(skin.sourceName(), skin.value(), skin.signature());

                    PlayerList playerList = server.getPlayerList();
                    playerList.broadcastAll(new ClientboundPlayerInfoRemovePacket(List.of(agent.getUUID())));
                    playerList.broadcastAll(ClientboundPlayerInfoUpdatePacket.createPlayerInitializing(List.of(agent)));

                    LOGGER.info(
                            "[FRIEND_SKIN] name={} source={} result=applied signedProfile=true",
                            agent.getGameProfile().getName(),
                            skin.sourceName()
                    );
                }));
    }

    private AgentSpawnHandler() {
    }
}
