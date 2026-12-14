package dev.xine.friend.lifecycle;

import dev.xine.friend.FriendMod;
import dev.xine.friend.entity.FriendPlayer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.HashMap;
import java.util.Map;

@Mod.EventBusSubscriber(modid = FriendMod.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class DemonstrationEventRecorder {
    @SubscribeEvent(priority = EventPriority.MONITOR)
    public static void onBlockBreak(BlockEvent.BreakEvent event) {
        if (event.isCanceled() || !(event.getPlayer() instanceof ServerPlayer player)) return;
        FriendPlayer friend = trainingFriend(player);
        if (friend == null) return;
        String blockId = BuiltInRegistries.BLOCK.getKey(event.getState().getBlock()).toString();
        var pos = event.getPos();
        friend.getFriendBrain().recordDemonstratedBlockBreak(
                blockId,
                event.getState(),
                player.serverLevel().getGameTime(),
                pos,
                player
        );
        HumanTrainingManager.recordEvent(
                player, "BLOCK_BREAK", blockId, itemId(player.getMainHandItem()),
                pos.getX(), pos.getY(), pos.getZ(),
                "toolSpeed=" + player.getMainHandItem().getDestroySpeed(event.getState())
        );
    }

    @SubscribeEvent(priority = EventPriority.MONITOR)
    public static void onBlockPlace(BlockEvent.EntityPlaceEvent event) {
        if (event.isCanceled() || !(event.getEntity() instanceof ServerPlayer player)) return;
        FriendPlayer friend = trainingFriend(player);
        if (friend == null) return;
        String blockId = BuiltInRegistries.BLOCK.getKey(event.getPlacedBlock().getBlock()).toString();
        String itemId = itemId(player.getMainHandItem());
        var pos = event.getPos();
        friend.getFriendBrain().recordDemonstratedBlockPlace(
                blockId, itemId, player.serverLevel().getGameTime(), pos.getX(), pos.getY(), pos.getZ()
        );
        HumanTrainingManager.recordEvent(
                player, "BLOCK_PLACE", blockId, itemId,
                pos.getX(), pos.getY(), pos.getZ(),
                "placedState=" + event.getPlacedBlock()
        );
    }

    @SubscribeEvent(priority = EventPriority.MONITOR)
    public static void onItemCrafted(PlayerEvent.ItemCraftedEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || event.getCrafting().isEmpty()) return;
        FriendPlayer friend = trainingFriend(player);
        if (friend == null) return;
        Map<String, Integer> ingredients = new HashMap<>();
        var matrix = event.getInventory();
        for (int slot = 0; slot < matrix.getContainerSize(); slot++) {
            ItemStack stack = matrix.getItem(slot);
            if (!stack.isEmpty()) {
                ingredients.merge(itemId(stack), stack.getCount(), Integer::sum);
            }
        }
        friend.getFriendBrain().recordDemonstratedCraft(
                itemId(event.getCrafting()),
                event.getCrafting().getCount(),
                ingredients,
                matrix.getContainerSize(),
                player.serverLevel().getGameTime()
        );
        HumanTrainingManager.recordEvent(
                player, "CRAFT", itemId(event.getCrafting()), itemId(event.getCrafting()),
                player.blockPosition().getX(), player.blockPosition().getY(), player.blockPosition().getZ(),
                "count=" + event.getCrafting().getCount() + " ingredients=" + ingredients
        );
    }

    @SubscribeEvent(priority = EventPriority.MONITOR)
    public static void onItemSmelted(PlayerEvent.ItemSmeltedEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || event.getSmelting().isEmpty()) return;
        FriendPlayer friend = trainingFriend(player);
        if (friend == null) return;
        friend.getFriendBrain().recordDemonstratedSmelt(
                itemId(event.getSmelting()),
                event.getSmelting().getCount(),
                player.serverLevel().getGameTime()
        );
        HumanTrainingManager.recordEvent(
                player, "SMELT", itemId(event.getSmelting()), itemId(event.getSmelting()),
                player.blockPosition().getX(), player.blockPosition().getY(), player.blockPosition().getZ(),
                "count=" + event.getSmelting().getCount()
        );
    }

    @SubscribeEvent(priority = EventPriority.MONITOR)
    public static void onItemPickup(PlayerEvent.ItemPickupEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || event.getStack().isEmpty()) return;
        FriendPlayer friend = trainingFriend(player);
        if (friend == null) return;
        var dropPosition = event.getOriginalEntity().blockPosition();
        friend.getFriendBrain().recordDemonstratedPickup(
                itemId(event.getStack()),
                event.getStack().getCount(),
                player.serverLevel().getGameTime(),
                dropPosition.getX(), dropPosition.getY(), dropPosition.getZ()
        );
        HumanTrainingManager.recordEvent(
                player, "ITEM_PICKUP", itemId(event.getStack()), itemId(event.getStack()),
                dropPosition.getX(), dropPosition.getY(), dropPosition.getZ(),
                "count=" + event.getStack().getCount()
        );
    }

    private static FriendPlayer trainingFriend(ServerPlayer demonstrator) {
        if (demonstrator.getServer() == null) return null;
        AgentWorldData data = AgentWorldData.get(demonstrator.getServer());
        if (!data.isTrainingEnabled() || !data.isTrainingOwner(demonstrator.getUUID())) return null;
        ServerPlayer agent = demonstrator.getServer().getPlayerList().getPlayer(data.getAgentId());
        return agent instanceof FriendPlayer friend ? friend : null;
    }

    private static String itemId(ItemStack stack) {
        return stack == null || stack.isEmpty()
                ? ""
                : BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
    }

    private DemonstrationEventRecorder() {
    }
}
