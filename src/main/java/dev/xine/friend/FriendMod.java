package dev.xine.friend;

import dev.xine.friend.registry.ModEntities;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;

@Mod(FriendMod.MOD_ID)
public final class FriendMod {
    public static final String MOD_ID = "friend";

    public FriendMod() {
        IEventBus modEventBus = FMLJavaModLoadingContext.get().getModEventBus();
        ModEntities.ENTITY_TYPES.register(modEventBus);
    }
}
