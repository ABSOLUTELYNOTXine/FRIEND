package dev.xine.friend.lifecycle;

import com.mojang.authlib.GameProfile;
import dev.xine.friend.FriendMod;
import dev.xine.friend.entity.FriendPlayer;
import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.core.BlockPos;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.Optional;
import java.util.UUID;

@Mod.EventBusSubscriber(modid = FriendMod.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class AgentSpawnHandler {
    private static final String PLAYER_NAME = "Steve";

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
        UUID agentId = worldData.getAgentId();
        if (server.getPlayerList().getPlayer(agentId) != null) {
            return;
        }

        ServerLevel level = player.serverLevel();
        Optional<BlockPos> safePosition = SafeSpawnFinder.find(level, player);
        if (safePosition.isEmpty()) {
            return;
        }

        BlockPos position = safePosition.get();
        GameProfile profile = new GameProfile(agentId, PLAYER_NAME);
        FriendPlayer agent = new FriendPlayer(server, level, profile);

        float yaw = (float) Math.toDegrees(Math.atan2(
                -(player.getX() - (position.getX() + 0.5D)),
                player.getZ() - (position.getZ() + 0.5D)
        ));
        agent.moveTo(position.getX() + 0.5D, position.getY(), position.getZ() + 0.5D, yaw, 0.0F);
        agent.setYHeadRot(yaw);
        agent.setYBodyRot(yaw);

        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        server.getPlayerList().placeNewPlayer(connection, agent);

        agent.moveTo(position.getX() + 0.5D, position.getY(), position.getZ() + 0.5D, yaw, 0.0F);
        agent.setYHeadRot(yaw);
        agent.setYBodyRot(yaw);
        worldData.markInitialized(agent.getUUID(), level.dimension().location().toString());
    }

    private AgentSpawnHandler() {
    }
}
