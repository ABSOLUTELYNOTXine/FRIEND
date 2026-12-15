package dev.xine.friend.lifecycle;

import dev.xine.friend.FriendMod;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.event.entity.living.LivingEntityUseItemEvent;
import net.minecraftforge.event.entity.player.PlayerContainerEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(modid = FriendMod.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class PlayerActionEventRecorder {
    @SubscribeEvent(priority = EventPriority.MONITOR)
    public static void onLeftClickBlock(PlayerInteractEvent.LeftClickBlock event) {
        if (event.isCanceled() || !(event.getEntity() instanceof ServerPlayer player)) return;
        BlockPos pos = event.getPos();
        String block = blockId(player, pos);
        ItemStack held = player.getItemInHand(event.getHand());
        HumanTrainingManager.recordEvent(
                player,
                "BLOCK_LEFT_CLICK",
                block,
                itemId(held),
                pos.getX(),
                pos.getY(),
                pos.getZ(),
                "hand=" + event.getHand() + " face=" + event.getFace()
        );
    }

    @SubscribeEvent(priority = EventPriority.MONITOR)
    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (event.isCanceled() || !(event.getEntity() instanceof ServerPlayer player)) return;
        BlockPos pos = event.getPos();
        String block = blockId(player, pos);
        ItemStack held = player.getItemInHand(event.getHand());
        HumanTrainingManager.recordEvent(
                player,
                "BLOCK_RIGHT_CLICK",
                block,
                itemId(held),
                pos.getX(),
                pos.getY(),
                pos.getZ(),
                "hand=" + event.getHand() + " face=" + event.getFace()
        );
    }

    @SubscribeEvent(priority = EventPriority.MONITOR)
    public static void onRightClickItem(PlayerInteractEvent.RightClickItem event) {
        if (event.isCanceled() || !(event.getEntity() instanceof ServerPlayer player)) return;
        ItemStack held = player.getItemInHand(event.getHand());
        BlockPos pos = player.blockPosition();
        HumanTrainingManager.recordEvent(
                player,
                "ITEM_RIGHT_CLICK",
                "",
                itemId(held),
                pos.getX(),
                pos.getY(),
                pos.getZ(),
                "hand=" + event.getHand()
        );
    }

    @SubscribeEvent(priority = EventPriority.MONITOR)
    public static void onEntityInteract(PlayerInteractEvent.EntityInteract event) {
        if (event.isCanceled() || !(event.getEntity() instanceof ServerPlayer player)) return;
        Entity target = event.getTarget();
        HumanTrainingManager.recordEvent(
                player,
                "ENTITY_INTERACT",
                entityId(target),
                itemId(player.getItemInHand(event.getHand())),
                target.blockPosition().getX(),
                target.blockPosition().getY(),
                target.blockPosition().getZ(),
                "hand=" + event.getHand()
        );
    }

    @SubscribeEvent(priority = EventPriority.MONITOR)
    public static void onEntityInteractSpecific(PlayerInteractEvent.EntityInteractSpecific event) {
        if (event.isCanceled() || !(event.getEntity() instanceof ServerPlayer player)) return;
        Entity target = event.getTarget();
        HumanTrainingManager.recordEvent(
                player,
                "ENTITY_INTERACT_SPECIFIC",
                entityId(target),
                itemId(player.getItemInHand(event.getHand())),
                target.blockPosition().getX(),
                target.blockPosition().getY(),
                target.blockPosition().getZ(),
                "hand=" + event.getHand()
        );
    }

    @SubscribeEvent(priority = EventPriority.MONITOR)
    public static void onUseStart(LivingEntityUseItemEvent.Start event) {
        recordItemUse(event, "ITEM_USE_START");
    }

    @SubscribeEvent(priority = EventPriority.MONITOR)
    public static void onUseFinish(LivingEntityUseItemEvent.Finish event) {
        recordItemUse(event, "ITEM_USE_FINISH");
    }

    @SubscribeEvent(priority = EventPriority.MONITOR)
    public static void onUseStop(LivingEntityUseItemEvent.Stop event) {
        recordItemUse(event, "ITEM_USE_STOP");
    }

    @SubscribeEvent(priority = EventPriority.MONITOR)
    public static void onLivingHurt(LivingHurtEvent event) {
        if (!(event.getSource().getEntity() instanceof ServerPlayer player)) return;
        Entity target = event.getEntity();
        HumanTrainingManager.recordEvent(
                player,
                "COMBAT_HIT",
                entityId(target),
                itemId(player.getMainHandItem()),
                target.blockPosition().getX(),
                target.blockPosition().getY(),
                target.blockPosition().getZ(),
                "damage=" + event.getAmount() + " source=" + event.getSource().getMsgId()
        );
    }

    @SubscribeEvent(priority = EventPriority.MONITOR)
    public static void onLivingDeath(LivingDeathEvent event) {
        if (!(event.getSource().getEntity() instanceof ServerPlayer player)) return;
        Entity target = event.getEntity();
        HumanTrainingManager.recordEvent(
                player,
                "ENTITY_KILL",
                entityId(target),
                itemId(player.getMainHandItem()),
                target.blockPosition().getX(),
                target.blockPosition().getY(),
                target.blockPosition().getZ(),
                "source=" + event.getSource().getMsgId()
        );
    }

    @SubscribeEvent(priority = EventPriority.MONITOR)
    public static void onContainerOpen(PlayerContainerEvent.Open event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        BlockPos pos = player.blockPosition();
        HumanTrainingManager.recordEvent(
                player,
                "CONTAINER_OPEN",
                event.getContainer().getClass().getName(),
                itemId(player.getMainHandItem()),
                pos.getX(),
                pos.getY(),
                pos.getZ(),
                "menuClass=" + event.getContainer().getClass().getSimpleName()
                        + " slots=" + event.getContainer().slots.size()
        );
    }

    @SubscribeEvent(priority = EventPriority.MONITOR)
    public static void onContainerClose(PlayerContainerEvent.Close event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        BlockPos pos = player.blockPosition();
        HumanTrainingManager.recordEvent(
                player,
                "CONTAINER_CLOSE",
                event.getContainer().getClass().getName(),
                itemId(player.getMainHandItem()),
                pos.getX(),
                pos.getY(),
                pos.getZ(),
                "menuClass=" + event.getContainer().getClass().getSimpleName()
                        + " slots=" + event.getContainer().slots.size()
        );
    }

    @SubscribeEvent(priority = EventPriority.MONITOR)
    public static void onDimensionChange(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        BlockPos pos = player.blockPosition();
        HumanTrainingManager.recordEvent(
                player,
                "DIMENSION_CHANGE",
                event.getTo().location().toString(),
                "",
                pos.getX(),
                pos.getY(),
                pos.getZ(),
                "from=" + event.getFrom().location()
        );
    }

    private static void recordItemUse(LivingEntityUseItemEvent event, String action) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        BlockPos pos = player.blockPosition();
        HumanTrainingManager.recordEvent(
                player,
                action,
                "",
                itemId(event.getItem()),
                pos.getX(),
                pos.getY(),
                pos.getZ(),
                "remainingDuration=" + event.getDuration()
        );
    }

    private static String blockId(ServerPlayer player, BlockPos pos) {
        return BuiltInRegistries.BLOCK.getKey(player.serverLevel().getBlockState(pos).getBlock()).toString();
    }

    private static String entityId(Entity entity) {
        return BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).toString();
    }

    private static String itemId(ItemStack stack) {
        return stack == null || stack.isEmpty()
                ? ""
                : BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
    }

    private PlayerActionEventRecorder() {
    }
}
