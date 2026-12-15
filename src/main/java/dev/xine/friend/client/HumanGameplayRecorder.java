package dev.xine.friend.client;

import dev.xine.friend.FriendMod;
import dev.xine.friend.network.FriendNetwork;
import dev.xine.friend.network.HumanActionPacket;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.util.Mth;

import java.util.Arrays;

@Mod.EventBusSubscriber(modid = FriendMod.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class HumanGameplayRecorder {
    private static final int SAMPLE_INTERVAL_TICKS = 1;
    private static int clientTicks;
    private static int sequence;
    private static boolean jumpPressedSinceLastSample;
    private static float previousYaw;
    private static float previousPitch;
    private static boolean hasPreviousRotation;
    private static int previousInventoryHash;
    private static boolean hasPreviousInventoryHash;
    private static int previousSampledSelectedSlot = -1;
    private static int lastMouseButton = -1;
    private static int lastMouseX;
    private static int lastMouseY;
    private static long lastMouseTick = Long.MIN_VALUE;

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;

        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.getConnection() == null) {
            reset();
            return;
        }

        clientTicks++;
        int screenMode = screenMode(minecraft);
        if (screenMode == HumanActionPacket.GAME && minecraft.options.keyJump.isDown()) {
            jumpPressedSinceLastSample = true;
        } else if (screenMode != HumanActionPacket.GAME) {
            jumpPressedSinceLastSample = false;
        }
        if (clientTicks % SAMPLE_INTERVAL_TICKS != 0) return;

        var player = minecraft.player;
        float forward = 0.0F;
        float strafe = 0.0F;
        boolean jump = false;
        boolean sneak = false;
        boolean sprint = false;
        boolean attack = false;
        boolean use = false;
        if (screenMode == HumanActionPacket.GAME) {
            forward = (minecraft.options.keyUp.isDown() ? 1.0F : 0.0F)
                    - (minecraft.options.keyDown.isDown() ? 1.0F : 0.0F);
            strafe = (minecraft.options.keyRight.isDown() ? 1.0F : 0.0F)
                    - (minecraft.options.keyLeft.isDown() ? 1.0F : 0.0F);
            jump = jumpPressedSinceLastSample;
            sneak = minecraft.options.keyShift.isDown();
            sprint = minecraft.options.keySprint.isDown() || player.isSprinting();
            attack = minecraft.options.keyAttack.isDown();
            use = minecraft.options.keyUse.isDown();
        }

        float yaw = player.getYRot();
        float pitch = player.getXRot();
        float yawDelta = hasPreviousRotation ? Mth.wrapDegrees(yaw - previousYaw) : 0.0F;
        float pitchDelta = hasPreviousRotation ? pitch - previousPitch : 0.0F;
        previousYaw = yaw;
        previousPitch = pitch;
        hasPreviousRotation = true;

        Inventory inventory = player.getInventory();
        String[] itemIds = new String[HumanActionPacket.INVENTORY_SLOT_COUNT];
        int[] itemCounts = new int[HumanActionPacket.INVENTORY_SLOT_COUNT];
        int[] itemDamage = new int[HumanActionPacket.INVENTORY_SLOT_COUNT];
        for (int slot = 0; slot < HumanActionPacket.INVENTORY_SLOT_COUNT; slot++) {
            ItemStack stack = inventory.getItem(slot);
            if (stack.isEmpty()) {
                itemIds[slot] = "";
                continue;
            }
            itemIds[slot] = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
            itemCounts[slot] = stack.getCount();
            itemDamage[slot] = stack.isDamageableItem()
                    ? Math.max(0, stack.getMaxDamage() - stack.getDamageValue())
                    : 0;
        }

        int inventoryHash = 31 * Arrays.hashCode(itemIds) + Arrays.hashCode(itemCounts);
        boolean inventoryChanged = hasPreviousInventoryHash && inventoryHash != previousInventoryHash;
        previousInventoryHash = inventoryHash;
        hasPreviousInventoryHash = true;

        ItemStack carried = player.containerMenu.getCarried();
        String carriedItem = carried.isEmpty()
                ? ""
                : BuiltInRegistries.ITEM.getKey(carried.getItem()).toString();
        int mouseButton = -1;
        int mouseX = 0;
        int mouseY = 0;
        if (lastMouseTick >= clientTicks - SAMPLE_INTERVAL_TICKS) {
            mouseButton = lastMouseButton;
            mouseX = lastMouseX;
            mouseY = lastMouseY;
        }
        lastMouseButton = -1;

        int keyMask = 0;
        if (minecraft.options.keyDrop.isDown()) keyMask |= HumanActionPacket.KEY_DROP;
        if (minecraft.options.keySwapOffhand.isDown()) keyMask |= HumanActionPacket.KEY_SWAP_OFFHAND;
        if (minecraft.options.keyInventory.isDown()) keyMask |= HumanActionPacket.KEY_INVENTORY;
        if (minecraft.options.keyChat.isDown()) keyMask |= HumanActionPacket.KEY_CHAT;
        if (minecraft.options.keyPickItem.isDown()) keyMask |= HumanActionPacket.KEY_PICK_BLOCK;
        if (minecraft.options.keyPlayerList.isDown()) keyMask |= HumanActionPacket.KEY_PLAYER_LIST;
        if (minecraft.options.keyTogglePerspective.isDown()) keyMask |= HumanActionPacket.KEY_PERSPECTIVE;

        FriendNetwork.sendToServer(new HumanActionPacket(
                ++sequence,
                clientTicks,
                forward,
                strafe,
                jump,
                sneak,
                sprint,
                attack,
                use,
                yaw,
                pitch,
                yawDelta,
                pitchDelta,
                previousSampledSelectedSlot < 0 ? inventory.selected : previousSampledSelectedSlot,
                inventory.selected,
                screenMode,
                minecraft.getWindow().getGuiScaledWidth(),
                minecraft.getWindow().getGuiScaledHeight(),
                mouseButton,
                mouseX,
                mouseY,
                carried.getCount(),
                carriedItem,
                player.containerMenu.slots.size(),
                itemIds,
                itemCounts,
                itemDamage,
                inventoryChanged,
                keyMask
        ));
        previousSampledSelectedSlot = inventory.selected;
        jumpPressedSinceLastSample = false;
    }

    @SubscribeEvent
    public static void onContainerMousePressed(ScreenEvent.MouseButtonPressed.Pre event) {
        if (!(event.getScreen() instanceof AbstractContainerScreen<?>)) return;
        lastMouseButton = event.getButton();
        lastMouseX = (int) Math.round(event.getMouseX());
        lastMouseY = (int) Math.round(event.getMouseY());
        lastMouseTick = clientTicks;
    }

    private static int screenMode(Minecraft minecraft) {
        if (minecraft.screen == null) return HumanActionPacket.GAME;
        if (minecraft.screen instanceof ChatScreen) return HumanActionPacket.CHAT;
        if (minecraft.screen instanceof InventoryScreen) return HumanActionPacket.INVENTORY;
        if (minecraft.screen instanceof AbstractContainerScreen<?>) return HumanActionPacket.CONTAINER;
        return HumanActionPacket.OTHER_SCREEN;
    }

    private static void reset() {
        hasPreviousRotation = false;
        hasPreviousInventoryHash = false;
        previousSampledSelectedSlot = -1;
        jumpPressedSinceLastSample = false;
        lastMouseButton = -1;
        lastMouseTick = Long.MIN_VALUE;
    }

    private HumanGameplayRecorder() {
    }
}
