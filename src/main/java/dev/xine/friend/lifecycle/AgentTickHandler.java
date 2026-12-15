package dev.xine.friend.lifecycle;

import com.mojang.logging.LogUtils;
import dev.xine.friend.FriendMod;
import dev.xine.friend.entity.FriendPlayer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.slf4j.Logger;

import java.util.List;

@Mod.EventBusSubscriber(modid = FriendMod.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class AgentTickHandler {
    private static final Logger LOGGER = LogUtils.getLogger();

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }

        long serverTick = event.getServer().overworld().getGameTime();
        for (ServerPlayer player : List.copyOf(event.getServer().getPlayerList().getPlayers())) {
            if (!(player instanceof FriendPlayer friend)) {
                continue;
            }

            try {
                friend.tickFriendConnection();
                if (friend.isRespawnPending() || !friend.isAlive()) {
                    AgentSpawnHandler.respawnDeadFriend(event.getServer(), friend, serverTick);
                    continue;
                }
                friend.applyDeferredMovement(serverTick);
                AutonomousChunkLoader.tick(friend.serverLevel(), friend);
                friend.traceDiagnostics(serverTick);
            } catch (RuntimeException exception) {
                LOGGER.error(
                        "[FRIEND_CONNECTION_ERROR] name={} tick={} message={}",
                        friend.getGameProfile().getName(),
                        serverTick,
                        exception.getMessage(),
                        exception
                );
            }
        }
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        AutonomousChunkLoader.releaseAll(event.getServer());
    }

    private AgentTickHandler() {
    }
}
