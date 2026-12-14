package dev.xine.friend.client;

import dev.xine.friend.FriendMod;
import dev.xine.friend.client.renderer.SilentPlayerRenderer;
import dev.xine.friend.registry.ModEntities;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(modid = FriendMod.MOD_ID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class ClientModEvents {
    @SubscribeEvent
    public static void registerRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(ModEntities.SILENT_PLAYER.get(), SilentPlayerRenderer::new);
    }

    private ClientModEvents() {
    }
}
