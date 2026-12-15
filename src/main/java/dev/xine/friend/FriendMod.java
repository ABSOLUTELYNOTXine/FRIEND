package dev.xine.friend;

import dev.xine.friend.network.FriendNetwork;
import net.minecraftforge.common.world.ForgeChunkManager;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;

import java.util.List;
import java.util.UUID;

@Mod(FriendMod.MOD_ID)
public final class FriendMod {
    public static final String MOD_ID = "friend";

    public FriendMod() {
        FriendNetwork.register();
        FMLJavaModLoadingContext.get().getModEventBus().addListener(this::commonSetup);
    }

    private void commonSetup(FMLCommonSetupEvent event) {
        event.enqueueWork(() -> ForgeChunkManager.setForcedChunkLoadingCallback(
                MOD_ID,
                (level, ticketHelper) -> {
                    for (UUID owner : List.copyOf(ticketHelper.getEntityTickets().keySet())) {
                        ticketHelper.removeAllTickets(owner);
                    }
                }
        ));
    }
}
