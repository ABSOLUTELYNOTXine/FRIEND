package dev.xine.friend.brain;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.StructureTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

public final class StructureKnowledge {
    private static final int MAX_KNOWN_CHESTS = 256;
    private static final int MAX_SCANNED_CHUNKS = 512;
    private static final long STRUCTURE_SEARCH_INTERVAL = 1200L;
    private static final long CHEST_SCAN_INTERVAL = 20L;
    private static TagKey<Structure> netherFortressTag() {
        return TagKey.create(
                Registries.STRUCTURE,
                new ResourceLocation("friend", "nether_fortresses")
        );
    }
    private final Map<String, KnownStructure> structures = new LinkedHashMap<>();
    private final Map<String, KnownChest> chests = new LinkedHashMap<>();
    private final Set<String> scannedChunks = new LinkedHashSet<>();
    private long nextStructureSearchTick;
    private long nextChestScanTick;
    private long structureSearches;

    public void tick(ServerPlayer actor, ServerLevel level, long gameTick) {
        if (actor == null || level == null) return;

        if (gameTick >= this.nextChestScanTick) {
            this.scanNearbyChunks(actor, level);
            this.nextChestScanTick = gameTick + CHEST_SCAN_INTERVAL;
        }

        if (gameTick < this.nextStructureSearchTick) return;
        this.nextStructureSearchTick = gameTick + STRUCTURE_SEARCH_INTERVAL;
        this.structureSearches++;

        if (level.dimension() == Level.NETHER && !this.structures.containsKey("nether_fortress")) {
            BlockPos found = level.findNearestMapStructure(
                    netherFortressTag(),
                    actor.blockPosition(),
                    100,
                    false
            );
            this.rememberStructure("nether_fortress", level, found, gameTick);
        } else if (level.dimension() == Level.OVERWORLD
                && this.hasItem(actor, Items.ENDER_EYE)
                && !this.structures.containsKey("stronghold")) {
            BlockPos found = level.findNearestMapStructure(
                    StructureTags.EYE_OF_ENDER_LOCATED,
                    actor.blockPosition(),
                    100,
                    false
            );
            this.rememberStructure("stronghold", level, found, gameTick);
        }
    }

    private void scanNearbyChunks(ServerPlayer actor, ServerLevel level) {
        int centerX = actor.chunkPosition().x;
        int centerZ = actor.chunkPosition().z;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                int chunkX = centerX + dx;
                int chunkZ = centerZ + dz;
                String scanKey = level.dimension().location() + "|" + chunkX + "|" + chunkZ;
                if (this.scannedChunks.contains(scanKey)) continue;

                LevelChunk chunk = level.getChunkSource().getChunkNow(chunkX, chunkZ);
                if (chunk == null) continue;
                for (BlockEntity blockEntity : chunk.getBlockEntities().values()) {
                    if (!(blockEntity instanceof ChestBlockEntity)) continue;
                    BlockPos pos = blockEntity.getBlockPos().immutable();
                    String chestKey = level.dimension().location() + "|" + pos.asLong();
                    this.chests.putIfAbsent(chestKey, new KnownChest(
                            level.dimension().location().toString(),
                            pos.getX(),
                            pos.getY(),
                            pos.getZ(),
                            level.getGameTime()
                    ));
                }

                this.scannedChunks.add(scanKey);
                while (this.scannedChunks.size() > MAX_SCANNED_CHUNKS) {
                    this.scannedChunks.remove(this.scannedChunks.iterator().next());
                }
            }
        }

        while (this.chests.size() > MAX_KNOWN_CHESTS) {
            this.chests.remove(this.chests.keySet().iterator().next());
        }
    }

    private void rememberStructure(String id, ServerLevel level, BlockPos position, long tick) {
        if (position == null) return;
        this.structures.put(id, new KnownStructure(
                id,
                level.dimension().location().toString(),
                position.getX(),
                position.getY(),
                position.getZ(),
                tick
        ));
    }

    public Optional<BlockPos> structure(String id, ServerLevel level) {
        KnownStructure known = this.structures.get(id);
        if (known == null || !known.dimension().equals(level.dimension().location().toString())) {
            return Optional.empty();
        }
        return Optional.of(new BlockPos(known.x(), known.y(), known.z()));
    }

    public Optional<BlockPos> nearestKnownChest(ServerPlayer actor, double maximumDistance) {
        String dimension = actor.serverLevel().dimension().location().toString();
        return this.chests.values().stream()
                .filter(chest -> chest.dimension().equals(dimension))
                .map(chest -> new BlockPos(chest.x(), chest.y(), chest.z()))
                .filter(pos -> pos.distToCenterSqr(actor.position()) <= maximumDistance * maximumDistance)
                .min(Comparator.comparingDouble(pos -> pos.distToCenterSqr(actor.position())));
    }

    public int knownChestCount() {
        return this.chests.size();
    }

    public int knownStructureCount() {
        return this.structures.size();
    }

    public long structureSearchCount() {
        return this.structureSearches;
    }

    public CompoundTag saveState() {
        CompoundTag root = new CompoundTag();
        root.putInt("Version", 1);
        root.putLong("NextStructureSearchTick", this.nextStructureSearchTick);
        root.putLong("NextChestScanTick", this.nextChestScanTick);
        root.putLong("StructureSearches", this.structureSearches);

        CompoundTag structureTag = new CompoundTag();
        for (KnownStructure known : this.structures.values()) {
            CompoundTag entry = new CompoundTag();
            entry.putString("Dimension", known.dimension());
            entry.putInt("X", known.x());
            entry.putInt("Y", known.y());
            entry.putInt("Z", known.z());
            entry.putLong("FoundAt", known.foundAtTick());
            structureTag.put(known.id(), entry);
        }
        root.put("Structures", structureTag);

        ListTag chestList = new ListTag();
        for (KnownChest chest : this.chests.values()) {
            CompoundTag entry = new CompoundTag();
            entry.putString("Dimension", chest.dimension());
            entry.putInt("X", chest.x());
            entry.putInt("Y", chest.y());
            entry.putInt("Z", chest.z());
            entry.putLong("SeenAt", chest.seenAtTick());
            chestList.add(entry);
        }
        root.put("Chests", chestList);

        ListTag scannedList = new ListTag();
        for (String key : this.scannedChunks) {
            CompoundTag entry = new CompoundTag();
            entry.putString("Key", key);
            scannedList.add(entry);
        }
        root.put("ScannedChunks", scannedList);
        return root;
    }

    public void loadState(CompoundTag root) {
        if (root == null || root.getInt("Version") != 1) return;
        this.nextStructureSearchTick = root.getLong("NextStructureSearchTick");
        this.nextChestScanTick = root.getLong("NextChestScanTick");
        this.structureSearches = Math.max(0L, root.getLong("StructureSearches"));

        this.structures.clear();
        CompoundTag structureTag = root.getCompound("Structures");
        for (String id : structureTag.getAllKeys()) {
            CompoundTag entry = structureTag.getCompound(id);
            this.structures.put(id, new KnownStructure(
                    id,
                    entry.getString("Dimension"),
                    entry.getInt("X"),
                    entry.getInt("Y"),
                    entry.getInt("Z"),
                    entry.getLong("FoundAt")
            ));
        }

        this.chests.clear();
        ListTag chestList = root.getList("Chests", Tag.TAG_COMPOUND);
        for (int i = Math.max(0, chestList.size() - MAX_KNOWN_CHESTS); i < chestList.size(); i++) {
            CompoundTag entry = chestList.getCompound(i);
            this.chests.put(entry.getString("Dimension") + "|" + entry.getInt("X") + "|"
                            + entry.getInt("Y") + "|" + entry.getInt("Z"),
                    new KnownChest(
                            entry.getString("Dimension"),
                            entry.getInt("X"),
                            entry.getInt("Y"),
                            entry.getInt("Z"),
                            entry.getLong("SeenAt")
                    ));
        }

        this.scannedChunks.clear();
        ListTag scannedList = root.getList("ScannedChunks", Tag.TAG_COMPOUND);
        for (int i = Math.max(0, scannedList.size() - MAX_SCANNED_CHUNKS); i < scannedList.size(); i++) {
            this.scannedChunks.add(scannedList.getCompound(i).getString("Key"));
        }
    }

    private boolean hasItem(ServerPlayer player, net.minecraft.world.item.Item item) {
        Inventory inventory = player.getInventory();
        for (int slot = 0; slot < 36; slot++) {
            ItemStack stack = inventory.getItem(slot);
            if (!stack.isEmpty() && stack.is(item)) return true;
        }
        return false;
    }

    private record KnownStructure(
            String id,
            String dimension,
            int x,
            int y,
            int z,
            long foundAtTick
    ) {
    }

    private record KnownChest(String dimension, int x, int y, int z, long seenAtTick) {
    }
}