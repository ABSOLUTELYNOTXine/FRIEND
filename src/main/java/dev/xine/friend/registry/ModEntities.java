package dev.xine.friend.registry;

import dev.xine.friend.FriendMod;
import dev.xine.friend.entity.SilentPlayerEntity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

public final class ModEntities {
    public static final DeferredRegister<EntityType<?>> ENTITY_TYPES =
            DeferredRegister.create(ForgeRegistries.ENTITY_TYPES, FriendMod.MOD_ID);

    public static final RegistryObject<EntityType<SilentPlayerEntity>> SILENT_PLAYER =
            ENTITY_TYPES.register("silent_player", () ->
                    EntityType.Builder.<SilentPlayerEntity>of(SilentPlayerEntity::new, MobCategory.MISC)
                            .sized(0.6F, 1.8F)
                            .clientTrackingRange(10)
                            .updateInterval(2)
                            .build("silent_player"));

    private ModEntities() {
    }
}
