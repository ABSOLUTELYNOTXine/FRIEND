package dev.xine.friend.network;

import net.minecraft.network.FriendlyByteBuf;

import java.util.Arrays;

public final class HumanActionPacket {
    public static final int INVENTORY_SLOT_COUNT = 41;
    public static final int GAME = 0;
    public static final int INVENTORY = 1;
    public static final int CONTAINER = 2;
    public static final int CHAT = 3;
    public static final int OTHER_SCREEN = 4;
    public static final int KEY_DROP = 1;
    public static final int KEY_SWAP_OFFHAND = 1 << 1;
    public static final int KEY_INVENTORY = 1 << 2;
    public static final int KEY_CHAT = 1 << 3;
    public static final int KEY_PICK_BLOCK = 1 << 4;
    public static final int KEY_PLAYER_LIST = 1 << 5;
    public static final int KEY_PERSPECTIVE = 1 << 6;

    private final int sequence;
    private final long clientTick;
    private final float forward;
    private final float strafe;
    private final boolean jump;
    private final boolean sneak;
    private final boolean sprint;
    private final boolean attack;
    private final boolean use;
    private final float yaw;
    private final float pitch;
    private final float yawDelta;
    private final float pitchDelta;
    private final int previousSelectedSlot;
    private final int selectedSlot;
    private final int screenMode;
    private final int screenWidth;
    private final int screenHeight;
    private final int mouseButton;
    private final int mouseX;
    private final int mouseY;
    private final int carriedCount;
    private final String carriedItem;
    private final int menuSlotCount;
    private final String[] inventoryItems;
    private final int[] inventoryCounts;
    private final int[] inventoryDamage;
    private final boolean inventoryChanged;
    private final int keyMask;

    public HumanActionPacket(
            int sequence,
            long clientTick,
            float forward,
            float strafe,
            boolean jump,
            boolean sneak,
            boolean sprint,
            boolean attack,
            boolean use,
            float yaw,
            float pitch,
            float yawDelta,
            float pitchDelta,
            int previousSelectedSlot,
            int selectedSlot,
            int screenMode,
            int screenWidth,
            int screenHeight,
            int mouseButton,
            int mouseX,
            int mouseY,
            int carriedCount,
            String carriedItem,
            int menuSlotCount,
            String[] inventoryItems,
            int[] inventoryCounts,
            int[] inventoryDamage,
            boolean inventoryChanged,
            int keyMask
    ) {
        this.sequence = sequence;
        this.clientTick = clientTick;
        this.forward = clamp(forward);
        this.strafe = clamp(strafe);
        this.jump = jump;
        this.sneak = sneak;
        this.sprint = sprint;
        this.attack = attack;
        this.use = use;
        this.yaw = wrapDegrees(yaw);
        this.pitch = Math.max(-90.0F, Math.min(90.0F, pitch));
        this.yawDelta = Math.max(-180.0F, Math.min(180.0F, yawDelta));
        this.pitchDelta = Math.max(-90.0F, Math.min(90.0F, pitchDelta));
        this.previousSelectedSlot = Math.max(0, Math.min(8, previousSelectedSlot));
        this.selectedSlot = Math.max(0, Math.min(8, selectedSlot));
        this.screenMode = screenMode >= GAME && screenMode <= OTHER_SCREEN ? screenMode : OTHER_SCREEN;
        this.screenWidth = Math.max(1, screenWidth);
        this.screenHeight = Math.max(1, screenHeight);
        this.mouseButton = mouseButton >= 0 && mouseButton <= 2 ? mouseButton : -1;
        this.mouseX = Math.max(0, mouseX);
        this.mouseY = Math.max(0, mouseY);
        this.carriedCount = Math.max(0, Math.min(127, carriedCount));
        this.carriedItem = carriedItem == null ? "" : carriedItem.substring(0, Math.min(256, carriedItem.length()));
        this.menuSlotCount = Math.max(0, Math.min(256, menuSlotCount));
        this.inventoryItems = normalizeStrings(inventoryItems);
        this.inventoryCounts = normalizeInts(inventoryCounts);
        this.inventoryDamage = normalizeInts(inventoryDamage);
        this.inventoryChanged = inventoryChanged;
        this.keyMask = keyMask & 0x7F;
    }

    public void encode(FriendlyByteBuf buffer) {
        buffer.writeVarInt(this.sequence);
        buffer.writeLong(this.clientTick);
        buffer.writeFloat(this.forward);
        buffer.writeFloat(this.strafe);
        buffer.writeBoolean(this.jump);
        buffer.writeBoolean(this.sneak);
        buffer.writeBoolean(this.sprint);
        buffer.writeBoolean(this.attack);
        buffer.writeBoolean(this.use);
        buffer.writeFloat(this.yaw);
        buffer.writeFloat(this.pitch);
        buffer.writeFloat(this.yawDelta);
        buffer.writeFloat(this.pitchDelta);
        buffer.writeByte(this.previousSelectedSlot);
        buffer.writeByte(this.selectedSlot);
        buffer.writeByte(this.screenMode);
        buffer.writeVarInt(this.screenWidth);
        buffer.writeVarInt(this.screenHeight);
        buffer.writeByte(this.mouseButton);
        buffer.writeVarInt(this.mouseX);
        buffer.writeVarInt(this.mouseY);
        buffer.writeByte(this.carriedCount);
        buffer.writeUtf(this.carriedItem, 256);
        buffer.writeVarInt(this.menuSlotCount);
        buffer.writeBoolean(this.inventoryChanged);
        buffer.writeVarInt(this.keyMask);
        for (int i = 0; i < INVENTORY_SLOT_COUNT; i++) {
            buffer.writeUtf(this.inventoryItems[i], 256);
            buffer.writeByte(this.inventoryCounts[i]);
            buffer.writeVarInt(this.inventoryDamage[i]);
        }
    }

    public static HumanActionPacket decode(FriendlyByteBuf buffer) {
        int sequence = buffer.readVarInt();
        long clientTick = buffer.readLong();
        float forward = buffer.readFloat();
        float strafe = buffer.readFloat();
        boolean jump = buffer.readBoolean();
        boolean sneak = buffer.readBoolean();
        boolean sprint = buffer.readBoolean();
        boolean attack = buffer.readBoolean();
        boolean use = buffer.readBoolean();
        float yaw = buffer.readFloat();
        float pitch = buffer.readFloat();
        float yawDelta = buffer.readFloat();
        float pitchDelta = buffer.readFloat();
        int previousSelectedSlot = buffer.readUnsignedByte();
        int selectedSlot = buffer.readUnsignedByte();
        int screenMode = buffer.readUnsignedByte();
        int screenWidth = buffer.readVarInt();
        int screenHeight = buffer.readVarInt();
        int mouseButton = buffer.readByte();
        int mouseX = buffer.readVarInt();
        int mouseY = buffer.readVarInt();
        int carriedCount = buffer.readUnsignedByte();
        String carriedItem = buffer.readUtf(256);
        int menuSlotCount = buffer.readVarInt();
        boolean inventoryChanged = buffer.readBoolean();
        int keyMask = buffer.readVarInt();
        String[] inventoryItems = new String[INVENTORY_SLOT_COUNT];
        int[] inventoryCounts = new int[INVENTORY_SLOT_COUNT];
        int[] inventoryDamage = new int[INVENTORY_SLOT_COUNT];
        for (int i = 0; i < INVENTORY_SLOT_COUNT; i++) {
            inventoryItems[i] = buffer.readUtf(256);
            inventoryCounts[i] = buffer.readUnsignedByte();
            inventoryDamage[i] = buffer.readVarInt();
        }

        return new HumanActionPacket(
                sequence, clientTick, forward, strafe, jump, sneak, sprint, attack, use,
                yaw, pitch, yawDelta, pitchDelta, previousSelectedSlot, selectedSlot, screenMode,
                screenWidth, screenHeight, mouseButton, mouseX, mouseY,
                carriedCount, carriedItem, menuSlotCount,
                inventoryItems, inventoryCounts, inventoryDamage, inventoryChanged, keyMask
        );
    }

    public int sequence() { return this.sequence; }
    public long clientTick() { return this.clientTick; }
    public float forward() { return this.forward; }
    public float strafe() { return this.strafe; }
    public boolean jump() { return this.jump; }
    public boolean sneak() { return this.sneak; }
    public boolean sprint() { return this.sprint; }
    public boolean attack() { return this.attack; }
    public boolean use() { return this.use; }
    public float yaw() { return this.yaw; }
    public float pitch() { return this.pitch; }
    public float yawDelta() { return this.yawDelta; }
    public float pitchDelta() { return this.pitchDelta; }
    public int previousSelectedSlot() { return this.previousSelectedSlot; }
    public int selectedSlot() { return this.selectedSlot; }
    public int screenMode() { return this.screenMode; }
    public int screenWidth() { return this.screenWidth; }
    public int screenHeight() { return this.screenHeight; }
    public int mouseButton() { return this.mouseButton; }
    public int mouseX() { return this.mouseX; }
    public int mouseY() { return this.mouseY; }
    public int carriedCount() { return this.carriedCount; }
    public String carriedItem() { return this.carriedItem; }
    public int menuSlotCount() { return this.menuSlotCount; }
    public String[] inventoryItems() { return Arrays.copyOf(this.inventoryItems, this.inventoryItems.length); }
    public int[] inventoryCounts() { return Arrays.copyOf(this.inventoryCounts, this.inventoryCounts.length); }
    public int[] inventoryDamage() { return Arrays.copyOf(this.inventoryDamage, this.inventoryDamage.length); }
    public boolean inventoryChanged() { return this.inventoryChanged; }
    public int keyMask() { return this.keyMask; }
    public boolean keyPressed(int mask) { return (this.keyMask & mask) != 0; }

    public String screenName() {
        return switch (this.screenMode) {
            case INVENTORY -> "INVENTORY";
            case CONTAINER -> "CONTAINER";
            case CHAT -> "CHAT";
            case OTHER_SCREEN -> "OTHER_SCREEN";
            default -> "GAME";
        };
    }

    private static String[] normalizeStrings(String[] values) {
        String[] result = new String[INVENTORY_SLOT_COUNT];
        for (int i = 0; i < result.length; i++) {
            String value = values != null && i < values.length ? values[i] : "";
            result[i] = value == null ? "" : value.substring(0, Math.min(256, value.length()));
        }
        return result;
    }

    private static int[] normalizeInts(int[] values) {
        int[] result = new int[INVENTORY_SLOT_COUNT];
        for (int i = 0; i < result.length; i++) {
            result[i] = values != null && i < values.length ? Math.max(0, values[i]) : 0;
        }
        return result;
    }

    private static float clamp(float value) {
        if (!Float.isFinite(value)) return 0.0F;
        return Math.max(-1.0F, Math.min(1.0F, value));
    }

    private static float wrapDegrees(float degrees) {
        if (!Float.isFinite(degrees)) return 0.0F;
        float wrapped = degrees % 360.0F;
        if (wrapped >= 180.0F) wrapped -= 360.0F;
        if (wrapped < -180.0F) wrapped += 360.0F;
        return wrapped;
    }
}
