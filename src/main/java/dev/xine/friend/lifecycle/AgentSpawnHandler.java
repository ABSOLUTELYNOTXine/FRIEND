package dev.xine.friend.lifecycle;

import dev.xine.friend.FriendMod;
import dev.xine.friend.entity.SilentPlayerEntity;
import dev.xine.friend.registry.ModEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.Optional;
import java.util.UUID;

@Mod.EventBusSubscriber(modid = FriendMod.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class AgentSpawnHandler {
    @SubscribeEvent
    public static void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }

        MinecraftServer server = player.getServer();
        if (server == null) {
            return;
        }

        AgentWorldData worldData = AgentWorldData.get(server);
        if (worldData.isInitialized()) {
            return;
        }

        ServerLevel level = player.serverLevel();
        Optional<BlockPos> safePosition = SafeSpawnFinder.find(level, player);
        if (safePosition.isEmpty()) {
            return;
        }

        BlockPos position = safePosition.get();
        SilentPlayerEntity agent = ModEntities.SILENT_PLAYER.get().create(level);
        if (agent == null) {
            return;
        }

        UUID agentId = worldData.getAgentId();
        agent.setAgentId(agentId);

        double dx = player.getX() - (position.getX() + 0.5D);
        double dz = player.getZ() - (position.getZ() + 0.5D);
        float yaw = (float) (Mth.atan2(-dx, dz) * Mth.RAD_TO_DEG);

        agent.moveTo(position.getX() + 0.5D, position.getY(), position.getZ() + 0.5D, yaw, 0.0F);
        agent.setYHeadRot(yaw);
        agent.setYBodyRot(yaw);

        if (level.addFreshEntity(agent)) {
            worldData.markInitialized(agent.getUUID(), level.dimension().location().toString());
        } else {
            agent.remove(Entity.RemovalReason.DISCARDED);
        }
    }

    private AgentSpawnHandler() {
    }
}
