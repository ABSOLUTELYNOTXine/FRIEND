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
import net.minecraft.world.level.GameRules;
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
        var sleepRule = server.getGameRules().getRule(GameRules.RULE_PLAYERS_SLEEPING_PERCENTAGE);
        if (worldData.isSleepRuleManaged() || sleepRule.get() == 100) {
            long realPlayers = server.getPlayerList().getPlayers().stream()
                    .filter(existing -> !(existing instanceof FriendPlayer))
                    .filter(existing -> !existing.isSpectator())
                    .count();
            int totalWithAgent = (int) Math.max(2L, realPlayers + 1L);
            int minimumSleepingPercentage = Math.max(1, 100 / totalWithAgent);
            sleepRule.set(minimumSleepingPercentage, server);
            worldData.markSleepRuleManaged();
            LOGGER.info("[FRIEND_SLEEP] realPlayers={} totalIncludingAgent={} threshold={}%",
                    realPlayers, totalWithAgent, minimumSleepingPercentage);
        }
        UUID agentId = worldData.getAgentId();
        ServerPlayer existingAgent = server.getPlayerList().getPlayer(agentId);
        if (existingAgent != null) {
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
        if (worldData.hasPendingRespawn()) {
            agent.restoreRespawnSnapshot(worldData.consumeRespawnSnapshot());
        }

        agent.moveTo(position.getX() + 0.5D, position.getY(), position.getZ() + 0.5D, yaw, 0.0F);
        agent.setYHeadRot(yaw);
        agent.setYBodyRot(yaw);
        agent.applySurvivalPhysicsDefaults();
        worldData.markInitialized(agent.getUUID(), level.dimension().location().toString());

        LOGGER.info(
                "[FRIEND_SPAWN] name={} uuid={} dimension={} position=({}, {}, {}) gameMode=SURVIVAL hitbox={}x{} cachedSkin={} connection={}",
                playerName,
                agentId,
                level.dimension().location(),
                position.getX() + 0.5D,
                position.getY(),
                position.getZ() + 0.5D,
                agent.getBbWidth(),
                agent.getBbHeight(),
                worldData.hasCachedSkin(),
                agent.getFriendConnection().isConnected()
        );

        if (!worldData.hasCachedSkin()) {
            requestSkin(server, worldData, agent, "");
        }
    }

    public static void respawnDeadFriend(MinecraftServer server, FriendPlayer friend, long serverTick) {
        AgentWorldData worldData = AgentWorldData.get(server);
        if (!friend.isRespawnPending() || !worldData.isRespawnDue(serverTick)) {
            return;
        }

        ServerLevel level = friend.serverLevel();
        Optional<BlockPos> safePosition = SafeSpawnFinder.find(level, friend);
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
                    friend.getGameProfile().getName());
            return;
        }

        BlockPos position = safePosition.get();
        CompoundTag snapshot = worldData.copyPendingRespawnSnapshot();
        float yaw = friend.getYHeadRot();
        GameProfile profile = new GameProfile(worldData.getAgentId(), friend.getGameProfile().getName());
        worldData.applyCachedSkin(profile);

        FriendPlayer replacement = new FriendPlayer(server, level, profile);
        replacement.moveTo(position.getX() + 0.5D, position.getY(), position.getZ() + 0.5D, yaw, 0.0F);
        replacement.setYRot(yaw);
        replacement.setYHeadRot(yaw);
        replacement.setYBodyRot(yaw);
        replacement.setXRot(0.0F);

        PlayerList playerList = server.getPlayerList();
        int oldEntityId = friend.getId();
        playerList.remove(friend);
        playerList.placeNewPlayer(replacement.getFriendConnection(), replacement);

        replacement.restoreRespawnSnapshot(snapshot);
        replacement.moveTo(position.getX() + 0.5D, position.getY(), position.getZ() + 0.5D, yaw, 0.0F);
        replacement.setYRot(yaw);
        replacement.setYHeadRot(yaw);
        replacement.setYBodyRot(yaw);
        replacement.setXRot(0.0F);
        replacement.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
        replacement.applySurvivalPhysicsDefaults();
        replacement.inventoryMenu.broadcastChanges();

        worldData.consumeRespawnSnapshot();
        worldData.markInitialized(replacement.getUUID(), level.dimension().location().toString());

        boolean inventoryRestored = !snapshot.getList("Inventory", Tag.TAG_COMPOUND).isEmpty();
        LOGGER.info(
                "[FRIEND_RESPAWN] name={} result=replaced_player oldEntityId={} newEntityId={} sameProfileUuid=true position=({},{},{}) inventoryRestored={} brainRestored=true freshConnection=true",
                replacement.getGameProfile().getName(),
                oldEntityId,
                replacement.getId(),
                position.getX() + 0.5D,
                position.getY(),
                position.getZ() + 0.5D,
                inventoryRestored
        );

        if (!worldData.hasCachedSkin()) {
            requestSkin(server, worldData, replacement, "");
        }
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
