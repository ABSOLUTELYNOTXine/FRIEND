package dev.xine.friend.client.renderer;

import dev.xine.friend.entity.SilentPlayerEntity;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.MobRenderer;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.resources.ResourceLocation;

public final class SilentPlayerRenderer extends MobRenderer<SilentPlayerEntity, PlayerModel<SilentPlayerEntity>> {
    public SilentPlayerRenderer(EntityRendererProvider.Context context) {
        super(context, new PlayerModel<>(context.bakeLayer(ModelLayers.PLAYER), false), 0.5F);
    }

    @Override
    public ResourceLocation getTextureLocation(SilentPlayerEntity entity) {
        return DefaultPlayerSkin.getDefaultSkin();
    }
}
