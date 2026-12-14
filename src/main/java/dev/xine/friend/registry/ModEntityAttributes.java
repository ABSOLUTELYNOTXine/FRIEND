package dev.xine.friend.registry;

import dev.xine.friend.FriendMod;
import dev.xine.friend.entity.SilentPlayerEntity;
import net.minecraftforge.event.entity.EntityAttributeCreationEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(modid = FriendMod.MOD_ID, bus = Mod.EventBusSubscriber.Bus.MOD)
public final class ModEntityAttributes {
    @SubscribeEvent
    public static void registerAttributes(EntityAttributeCreationEvent event) {
        event.put(ModEntities.SILENT_PLAYER.get(), SilentPlayerEntity.createAttributes().build());
    }

    private ModEntityAttributes() {
    }
}
