package dev.xine.friend.brain;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.protocol.game.ClientboundSetCarriedItemPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.nbt.CompoundTag;
import com.mojang.logging.LogUtils;
import org.slf4j.Logger;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

public final class SurvivalTaskController {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int MIN_BLUEPRINT_BLOCKS = 12;
    private static final int MAX_BLUEPRINT_BLOCKS = 128;

    private final ObstacleAvoidanceController obstacleAvoidance = new ObstacleAvoidanceController();
    private BlockPos miningTarget;
    private long miningStartedAt = Long.MIN_VALUE;
    private long lastSwingTick = Long.MIN_VALUE;
    private long nextMiningScanTick = Long.MIN_VALUE;
    private float miningDamage;
    private String miningBlockId = "";
    private String miningPurpose = "";
    private boolean miningMetricOpen;
    private WorldSkillMemory miningSkillMemory;

    private BlockPos buildOrigin;
    private String activeBuildSignature = "";
    private String completedBuildSignature = "";
    private long lastPlacementTick = Long.MIN_VALUE;
    private UUID pickupTargetId;
    private UUID ignoredPickupId;
    private double pickupBestDistance = Double.POSITIVE_INFINITY;
    private long pickupLastProgressTick = Long.MIN_VALUE;
    private long ignoredPickupUntil = Long.MIN_VALUE;
    private boolean climbActive;
    private double climbTargetX;
    private double climbTargetY;
    private double climbTargetZ;
    private double climbBestY;
    private long climbLastProgressTick = Long.MIN_VALUE;
    private long climbLastPlacementTick = Long.MIN_VALUE;
    private int climbPlacedBlocks;

    public Optional<MotorCommand> tick(
            ServerPlayer actor,
            ServerPlayer demonstrator,
            PerceptionFrame frame,
            WorldSkillMemory skills,
            boolean allowWork
    ) {
        if (!allowWork || !(actor.level() instanceof ServerLevel level)) {
            this.resetMining();
            this.resetPickupTracking();
            this.resetClimb();
            this.obstacleAvoidance.reset();
            return Optional.empty();
        }

        if (this.miningTarget != null && "CLEAR_PATH".equals(this.miningPurpose)) {
            Optional<MotorCommand> clearRoute = this.tickMining(actor, demonstrator, frame, skills, level);
            if (clearRoute.isPresent()) return clearRoute;
        }

        Optional<MotorCommand> climb = this.tickPillarClimb(actor, frame, skills, level);
        if (climb.isPresent()) return climb;

        Optional<MotorCommand> pickup = this.tickUsefulPickup(
                actor, demonstrator, frame, skills, level
        );
        if (pickup.isPresent()) {
            this.resetMining();
            return pickup;
        }

        if (skills.craftOneAffordableRecipe(actor, frame.gameTick())) {
            this.resetMining();
            return Optional.of(MotorCommand.idle(
                    "Crafted " + skills.lastAutocraftOutput() + " using a vanilla recipe"
            ));
        }

        Optional<MotorCommand> stationPlacement =
                this.tickCraftingStationPlacement(actor, frame, skills, level);
        if (stationPlacement.isPresent()) {
            this.resetMining();
            return stationPlacement;
        }

        List<WorldSkillMemory.BlueprintBlock> blueprint = skills.latestBlueprint();
        if (blueprint.size() >= MIN_BLUEPRINT_BLOCKS && blueprint.size() <= MAX_BLUEPRINT_BLOCKS) {
            Optional<MotorCommand> build = this.tickBlueprintBuild(
                    actor, demonstrator, frame, skills, level, blueprint
            );
            if (build.isPresent()) return build;
        } else {
            this.buildOrigin = null;
            this.activeBuildSignature = "";
        }

        return this.tickMining(actor, demonstrator, frame, skills, level);
    }

    private Optional<MotorCommand> tickUsefulPickup(
            ServerPlayer actor,
            ServerPlayer demonstrator,
            PerceptionFrame frame,
            WorldSkillMemory skills,
            ServerLevel level
    ) {
        if (this.ignoredPickupId != null && frame.gameTick() >= this.ignoredPickupUntil) {
            this.ignoredPickupId = null;
            this.ignoredPickupUntil = Long.MIN_VALUE;
        }

        EntityObservation target = frame.entities().stream()
                .filter(entity -> !entity.itemId().isBlank())
                .filter(entity -> entity.itemCount() > 0)
                .filter(entity -> shouldApproachItemPickup(
                        entity.visible(),
                        !skills.itemPickupPurpose(actor, entity.itemId()).isBlank(),
                        entity.distance()
                ))
                .filter(entity -> this.ignoredPickupId == null || !this.ignoredPickupId.equals(entity.id()))
                .filter(entity -> demonstrator == null
                        || demonstrator.distanceToSqr(
                        new Vec3(entity.position().x(), entity.position().y(), entity.position().z())
                ) >= 2.25D)
                .min(Comparator.comparingDouble(EntityObservation::distance))
                .orElse(null);
        if (target == null) {
            this.resetPickupTracking();
            return Optional.empty();
        }

        if (!target.id().equals(this.pickupTargetId)) {
            this.pickupTargetId = target.id();
            this.pickupBestDistance = target.distance();
            this.pickupLastProgressTick = frame.gameTick();
        } else if (target.distance() < this.pickupBestDistance - 0.15D) {
            this.pickupBestDistance = target.distance();
            this.pickupLastProgressTick = frame.gameTick();
        } else if (frame.gameTick() - this.pickupLastProgressTick > 80L) {
            this.ignoredPickupId = target.id();
            this.ignoredPickupUntil = frame.gameTick() + 200L;
            this.resetPickupTracking();
            LOGGER.debug("[FRIEND_PICKUP] item={} result=path_abandoned reason=no_progress",
                    target.itemId());
            return Optional.empty();
        }

        String purpose = skills.itemPickupPurpose(actor, target.itemId());
        LOGGER.info("[FRIEND_PICKUP] item={} count={} purpose={} distance={} result=selected",
                target.itemId(), target.itemCount(), purpose, target.distance());
        return Optional.of(this.moveToward(
                actor, demonstrator, level, skills, frame,
                target.position().x(),
                target.position().y(),
                target.position().z(),
                "Collecting " + target.itemId() + " because " + purpose,
                true
        ));
    }

    static boolean shouldApproachItemPickup(boolean visible, boolean useful, double distance) {
        return visible && useful && distance > 0.85D && distance <= 12.0D;
    }

    private void resetPickupTracking() {
        this.pickupTargetId = null;
        this.pickupBestDistance = Double.POSITIVE_INFINITY;
        this.pickupLastProgressTick = Long.MIN_VALUE;
    }

    private Optional<MotorCommand> tickCraftingStationPlacement(
            ServerPlayer actor,
            PerceptionFrame frame,
            WorldSkillMemory skills,
            ServerLevel level
    ) {
        Item stationItem;
        Block expectedBlock;
        String stationName;

        if (skills.needsCraftingTablePlacement(actor)) {
            stationItem = Items.CRAFTING_TABLE;
            expectedBlock = Blocks.CRAFTING_TABLE;
            stationName = "crafting_table";
        } else if (skills.needsFurnacePlacement(actor)) {
            stationItem = Items.FURNACE;
            expectedBlock = Blocks.FURNACE;
            stationName = "furnace";
        } else {
            return Optional.empty();
        }

        int inventorySlot = findInventoryItem(actor, stationItem);
        if (inventorySlot < 0) return Optional.empty();

        SupportHit support = findAdjacentStationSupport(actor, level);
        if (support == null) {
            LOGGER.debug("[FRIEND_STATION] station={} result=no_safe_adjacent_surface", stationName);
            return Optional.empty();
        }

        int hotbarSlot = inventorySlot;
        if (inventorySlot >= 9) {
            hotbarSlot = findEmptyHotbarSlot(actor);
            if (hotbarSlot < 0) hotbarSlot = actor.getInventory().selected;
            if (!swapInventorySlotIntoHotbar(actor, inventorySlot, hotbarSlot)) {
                LOGGER.warn("[FRIEND_STATION] station={} result=inventory_swap_failed", stationName);
                return Optional.empty();
            }
        }

        selectHotbarSlot(actor, hotbarSlot);
        ItemStack held = actor.getMainHandItem();
        if (held.isEmpty() || held.getItem() != stationItem) return Optional.empty();

        BlockHitResult hit = new BlockHitResult(
                Vec3.atCenterOf(support.position()).add(0.0D, 0.5D, 0.0D),
                Direction.UP,
                support.position(),
                false
        );
        skills.recordAgentPlacementAttempt();
        var result = held.useOn(new UseOnContext(actor, InteractionHand.MAIN_HAND, hit));
        BlockPos target = support.position().above();
        boolean placed = level.getBlockState(target).is(expectedBlock);
        skills.recordAgentPlacementResult(placed);
        if (result.consumesAction() && placed) {
            actor.swing(InteractionHand.MAIN_HAND);
            actor.inventoryMenu.broadcastChanges();
            LOGGER.info(
                    "[FRIEND_STATION] station={} result=placed position=({}, {}, {})",
                    stationName,
                    target.getX(),
                    target.getY(),
                    target.getZ()
            );
            return Optional.of(MotorCommand.idle(
                    "Placed the " + stationName.replace('_', ' ') + " at a usable workstation"
            ));
        }

        LOGGER.warn(
                "[FRIEND_STATION] station={} result=placement_failed target={} held={}",
                stationName,
                target,
                BuiltInRegistries.ITEM.getKey(held.getItem())
        );
        return Optional.of(MotorCommand.idle("Adjusting the workstation placement"));
    }

    private static int findInventoryItem(ServerPlayer actor, Item item) {
        for (int slot = 0; slot < 36; slot++) {
            ItemStack stack = actor.getInventory().getItem(slot);
            if (!stack.isEmpty() && stack.getItem() == item) return slot;
        }
        return -1;
    }

    private static SupportHit findAdjacentStationSupport(ServerPlayer actor, ServerLevel level) {
        BlockPos center = actor.blockPosition();
        for (int radius = 1; radius <= 3; radius++) {
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != radius) continue;
                    for (int dy = 0; dy >= -1; dy--) {
                        BlockPos target = center.offset(dx, dy, dz);
                        if (!level.isEmptyBlock(target)) continue;
                        BlockPos below = target.below();
                        if (level.getBlockState(below).isSolidRender(level, below)) {
                            return new SupportHit(below, Direction.UP);
                        }
                    }
                }
            }
        }
        return null;
    }

    private Optional<MotorCommand> tickBlueprintBuild(
            ServerPlayer actor,
            ServerPlayer demonstrator,
            PerceptionFrame frame,
            WorldSkillMemory skills,
            ServerLevel level,
            List<WorldSkillMemory.BlueprintBlock> blueprint
    ) {
        String signature = blueprintSignature(blueprint);
        if (signature.equals(this.completedBuildSignature)) {
            this.buildOrigin = null;
            this.activeBuildSignature = "";
            return Optional.empty();
        }

        if (!skills.hasMaterialsForBlueprint(actor, blueprint)) {
            this.buildOrigin = null;
            this.activeBuildSignature = "";
            return Optional.empty();
        }

        if (!signature.equals(this.activeBuildSignature) || this.buildOrigin == null) {
            this.buildOrigin = this.findBuildOrigin(actor, demonstrator, level, blueprint);
            this.activeBuildSignature = signature;
            if (this.buildOrigin == null) return Optional.empty();
        }

        if (this.lastPlacementTick != Long.MIN_VALUE && frame.gameTick() - this.lastPlacementTick < 3L) {
            return Optional.of(MotorCommand.idle("Continuing a learned construction pattern"));
        }

        for (WorldSkillMemory.BlueprintBlock block : blueprint) {
            BlockPos target = this.buildOrigin.offset(block.dx(), block.dy(), block.dz());
            String currentId = BuiltInRegistries.BLOCK.getKey(level.getBlockState(target).getBlock()).toString();
            if (currentId.equals(block.blockId())) continue;
            if (!level.isEmptyBlock(target)) {
                this.buildOrigin = null;
                this.activeBuildSignature = "";
                return Optional.empty();
            }

            String itemId = skills.itemForPlacedBlock(block.blockId());
            int slot = findHotbarItem(actor, itemId);
            if (slot < 0) {
                this.buildOrigin = null;
                this.activeBuildSignature = "";
                return Optional.empty();
            }

            SupportHit support = findSupport(level, target);
            if (support == null) {
                return Optional.of(this.moveToward(
                        actor, demonstrator, level, skills, frame,
                        target.getX() + 0.5D, target.getY() + 0.5D, target.getZ() + 0.5D,
                        "Finding a place to continue the learned base",
                        true
                ));
            }

            double distance = actor.distanceToSqr(Vec3.atCenterOf(support.position()));
            if (distance > 20.25D) {
                return Optional.of(this.moveToward(
                        actor, demonstrator, level, skills, frame,
                        target.getX() + 0.5D, target.getY() + 0.5D, target.getZ() + 0.5D,
                        "Moving to the next block in a learned base",
                        true
                ));
            }

            selectHotbarSlot(actor, slot);
            ItemStack held = actor.getMainHandItem();
            BlockHitResult hit = new BlockHitResult(
                    Vec3.atCenterOf(support.position()),
                    support.face(),
                    support.position(),
                    false
            );
            skills.recordAgentPlacementAttempt();
            var result = held.useOn(new UseOnContext(actor, InteractionHand.MAIN_HAND, hit));
            String placedId = BuiltInRegistries.BLOCK.getKey(level.getBlockState(target).getBlock()).toString();
            boolean placedExpectedBlock = placedId.equals(block.blockId());
            skills.recordAgentPlacementResult(placedExpectedBlock);
            if (result.consumesAction() && placedExpectedBlock) {
                actor.swing(InteractionHand.MAIN_HAND);
                actor.inventoryMenu.broadcastChanges();
                this.lastPlacementTick = frame.gameTick();
                return Optional.of(new MotorCommand(
                        0.0F, 0.0F, false, false, false,
                        true,
                        yawTo(frame.self().position(), target.getX() + 0.5D, target.getZ() + 0.5D),
                        pitchTo(frame.self().position(), target.getX() + 0.5D, target.getY() + 0.5D, target.getZ() + 0.5D),
                        null,
                        "Placing a block from a demonstrated construction pattern",
                        false,
                        0.0F
                ));
            }
            return Optional.of(MotorCommand.idle("Adjusting the placement angle for a learned build"));
        }

        this.completedBuildSignature = signature;
        this.buildOrigin = null;
        this.activeBuildSignature = "";
        return Optional.of(MotorCommand.idle("Finished constructing a copy of the observed base"));
    }

    private BlockPos findBuildOrigin(
            ServerPlayer actor,
            ServerPlayer demonstrator,
            ServerLevel level,
            List<WorldSkillMemory.BlueprintBlock> blueprint
    ) {
        BlockPos center = actor.blockPosition();
        for (int radius = 8; radius <= 18; radius += 2) {
            for (int direction = 0; direction < 24; direction++) {
                double angle = direction * (Math.PI * 2.0D / 24.0D);
                int x = center.getX() + (int) Math.round(Math.cos(angle) * radius);
                int z = center.getZ() + (int) Math.round(Math.sin(angle) * radius);
                int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
                BlockPos origin = new BlockPos(x, y, z);
                if (demonstrator != null
                        && demonstrator.distanceToSqr(Vec3.atCenterOf(origin)) < 144.0D) {
                    continue;
                }
                if (this.isBuildSiteValid(level, origin, blueprint)) return origin;
            }
        }
        return null;
    }

    private boolean isBuildSiteValid(
            ServerLevel level,
            BlockPos origin,
            List<WorldSkillMemory.BlueprintBlock> blueprint
    ) {
        Set<Long> blueprintPositions = new HashSet<>();
        for (WorldSkillMemory.BlueprintBlock block : blueprint) {
            blueprintPositions.add(origin.offset(block.dx(), block.dy(), block.dz()).asLong());
        }
        for (WorldSkillMemory.BlueprintBlock block : blueprint) {
            BlockPos target = origin.offset(block.dx(), block.dy(), block.dz());
            if (!level.isEmptyBlock(target)) return false;
            BlockPos below = target.below();
            boolean lowerBlueprintBlock = blueprintPositions.contains(below.asLong());
            if (!lowerBlueprintBlock && !level.getBlockState(below).isSolidRender(level, below)) {
                return false;
            }
        }
        return true;
    }

    private Optional<MotorCommand> tickMining(
            ServerPlayer actor,
            ServerPlayer demonstrator,
            PerceptionFrame frame,
            WorldSkillMemory skills,
            ServerLevel level
    ) {
        if (this.miningTarget != null) {
            BlockState activeState = level.getBlockState(this.miningTarget);
            String activeId = activeState.isAir()
                    ? ""
                    : BuiltInRegistries.BLOCK.getKey(activeState.getBlock()).toString();
            if (activeState.isAir()
                    || activeState.getDestroySpeed(level, this.miningTarget) < 0.0F
                    || (!this.miningBlockId.isEmpty() && !this.miningBlockId.equals(activeId))
                    || (this.miningStartedAt != Long.MIN_VALUE
                    && frame.gameTick() - this.miningStartedAt > 600L)) {
                level.destroyBlockProgress(actor.getId(), this.miningTarget, -1);
                this.resetMining();
            }
        }

        if (this.miningTarget == null) {
            if (frame.gameTick() < this.nextMiningScanTick) {
                return Optional.empty();
            }
            this.miningTarget = this.findMiningTarget(actor, demonstrator, frame, skills, level);
            this.nextMiningScanTick = frame.gameTick() + 20L;
            this.miningStartedAt = Long.MIN_VALUE;
            this.miningDamage = 0.0F;
            this.miningBlockId = "";
            if (this.miningTarget == null) {
                return Optional.empty();
            }
            BlockState selected = level.getBlockState(this.miningTarget);
            this.miningBlockId = BuiltInRegistries.BLOCK.getKey(selected.getBlock()).toString();
            if (this.miningPurpose.isBlank()) this.miningPurpose = "RESOURCE";
            LOGGER.info("[FRIEND_MINING] target={} block={} purpose={} result=selected",
                    this.miningTarget, this.miningBlockId, this.miningPurpose);
        }

        BlockPos target = this.miningTarget;
        BlockState state = level.getBlockState(target);
        if (state.isAir() || state.getDestroySpeed(level, target) < 0.0F) {
            level.destroyBlockProgress(actor.getId(), target, -1);
            this.resetMining();
            return Optional.empty();
        }

        String blockId = BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
        if (!blockId.equals(this.miningBlockId)) {
            level.destroyBlockProgress(actor.getId(), target, -1);
            this.resetMining();
            return Optional.empty();
        }

        if (!equipLearnedTool(actor, skills.preferredToolFor(blockId), state)) {
            level.destroyBlockProgress(actor.getId(), target, -1);
            this.resetMining();
            return Optional.empty();
        }

        Vec3 targetCenter = Vec3.atCenterOf(target);
        double distance = actor.getEyePosition().distanceTo(targetCenter);
        if (distance > 4.55D) {
            return Optional.of(this.moveToward(
                    actor, demonstrator, level, skills, frame,
                    targetCenter.x, targetCenter.y, targetCenter.z,
                    "Approaching a resource block learned from the player",
                    true
            ));
        }

        float targetYaw = yawTo(frame.self().position(), targetCenter.x, targetCenter.z);
        float targetPitch = pitchTo(
                frame.self().position(), targetCenter.x, targetCenter.y, targetCenter.z
        );
        float headYawError = Math.abs(Mth.wrapDegrees(targetYaw - actor.getYHeadRot()));
        float bodyYawError = Math.abs(Mth.wrapDegrees(targetYaw - actor.getYRot()));
        float pitchError = Math.abs(Mth.wrapDegrees(targetPitch - actor.getXRot()));
        if (headYawError > 6.0F || bodyYawError > 4.0F || pitchError > 6.0F) {
            return Optional.of(MotorCommand.aimAt(
                    targetYaw,
                    targetPitch,
                    "Aligning head, body and interaction ray with the selected mining block"
            ));
        }

        HitResult gazeHit = traceCurrentGaze(actor, level, 5.0D);
        if (!(gazeHit instanceof BlockHitResult blockHit) || !blockHit.getBlockPos().equals(target)) {
            level.destroyBlockProgress(actor.getId(), target, -1);
            this.resetMining();
            this.nextMiningScanTick = frame.gameTick() + 10L;
            LOGGER.debug("[FRIEND_MINING] target={} result=not_under_crosshair", target);
            return Optional.empty();
        }

        if (this.miningStartedAt == Long.MIN_VALUE) {
            this.miningStartedAt = frame.gameTick();
            this.miningDamage = 0.0F;
            skills.recordAgentMiningAttempt();
            this.miningMetricOpen = true;
            this.miningSkillMemory = skills;
        }

        if (this.lastSwingTick == Long.MIN_VALUE || frame.gameTick() - this.lastSwingTick >= 5L) {
            actor.swing(InteractionHand.MAIN_HAND);
            this.lastSwingTick = frame.gameTick();
        }

        float damagePerTick = state.getDestroyProgress(actor, level, target);
        if (!Float.isFinite(damagePerTick) || damagePerTick <= 0.0F) {
            level.destroyBlockProgress(actor.getId(), target, -1);
            LOGGER.info("[FRIEND_MINING] target={} block={} result=unbreakable_with_current_tool tool={}",
                    target, blockId, BuiltInRegistries.ITEM.getKey(actor.getMainHandItem().getItem()));
            this.resetMining();
            this.nextMiningScanTick = frame.gameTick() + 40L;
            return Optional.empty();
        }

        this.miningDamage = Math.min(1.0F, this.miningDamage + damagePerTick);
        int destroyStage = Mth.clamp((int) (this.miningDamage * 10.0F), 0, 9);
        level.destroyBlockProgress(actor.getId(), target, destroyStage);

        if (this.miningDamage >= 1.0F) {
            ItemStack tool = actor.getMainHandItem();
            boolean destroyed = actor.gameMode.destroyBlock(target);
            level.destroyBlockProgress(actor.getId(), target, -1);
            LOGGER.info("[FRIEND_MINING] target={} block={} purpose={} result={} ticks={} tool={}",
                    target,
                    blockId,
                    this.miningPurpose,
                    destroyed ? "broken" : "failed",
                    frame.gameTick() - this.miningStartedAt,
                    BuiltInRegistries.ITEM.getKey(tool.getItem()));
            skills.recordAgentMiningResult(destroyed);
            this.miningMetricOpen = false;
            this.miningSkillMemory = null;
            this.resetMining();
            this.nextMiningScanTick = frame.gameTick() + 12L;
            return Optional.of(MotorCommand.idle(
                    destroyed
                            ? ("CLEAR_PATH".equals(this.miningPurpose)
                            ? "Removed a solid block obstructing the selected route"
                            : "Finished mining a demonstrated resource block")
                            : "Mining attempt failed; checking the world again"
            ));
        }

        return Optional.of(new MotorCommand(
                0.0F, 0.0F, false, false, false,
                true,
                yawTo(frame.self().position(), targetCenter.x, targetCenter.z),
                pitchTo(frame.self().position(), targetCenter.x, targetCenter.y, targetCenter.z),
                null,
                "Mining a resource with a demonstrated tool choice",
                false,
                0.0F
        ));
    }

    static boolean isWithinMiningVerticalWindow(int targetY, int playerY) {
        int difference = targetY - playerY;
        return difference >= -8 && difference <= 3;
    }

    private BlockPos findMiningTarget(
            ServerPlayer actor,
            ServerPlayer demonstrator,
            PerceptionFrame frame,
            WorldSkillMemory skills,
            ServerLevel level
    ) {
        List<String> knownBlocks = skills.miningTargetsForCurrentNeeds(actor);
        boolean discoverVanillaDrops = skills.needsProgressionDropDiscovery(actor);
        if (knownBlocks.isEmpty() && !discoverVanillaDrops) return null;
        Set<String> known = Set.copyOf(knownBlocks);
        Map<BlockState, Boolean> usefulDropCache = new HashMap<>();
        BlockPos center = actor.blockPosition();
        BlockPos best = null;
        double bestScore = Double.POSITIVE_INFINITY;
        for (BlockPos mutable : BlockPos.betweenClosed(
                center.offset(-10, -8, -10),
                center.offset(10, 3, 10)
        )) {
            BlockPos pos = mutable.immutable();
            if (!isWithinMiningVerticalWindow(pos.getY(), center.getY())) continue;
            BlockState state = level.getBlockState(pos);
            if (state.isAir() || state.getDestroySpeed(level, pos) < 0.0F) continue;
            String blockId = BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
            boolean demonstratedDrop = known.contains(blockId);
            boolean vanillaProgressionDrop = discoverVanillaDrops
                    && usefulDropCache.computeIfAbsent(
                            state,
                            ignored -> skills.blockDropsNeededForProgression(actor, level, state, pos)
                    );
            if ((!demonstratedDrop && !vanillaProgressionDrop)
                    || skills.wasRecentlyPlacedAt(pos.asLong())) continue;
            double distanceSq = actor.distanceToSqr(Vec3.atCenterOf(pos));
            if (distanceSq > 144.0D) continue;
            if (demonstrator != null && demonstrator.distanceToSqr(Vec3.atCenterOf(pos)) < 16.0D) continue;

            Vec3 eye = actor.getEyePosition();
            Vec3 target = Vec3.atCenterOf(pos);
            Vec3 difference = target.subtract(eye);
            double horizontalDistance = Math.max(0.001D, difference.horizontalDistance());
            float targetYaw = (float) Math.toDegrees(Math.atan2(-difference.x, difference.z));
            float targetPitch = (float) -Math.toDegrees(Math.atan2(difference.y, horizontalDistance));
            float yawDifference = Math.abs(Mth.wrapDegrees(targetYaw - actor.getYHeadRot()));
            float pitchDifference = Math.abs(Mth.wrapDegrees(targetPitch - actor.getXRot()));
            if (yawDifference > 65.0F || pitchDifference > 45.0F) continue;

            HitResult sight = level.clip(new ClipContext(
                    eye, target, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, actor
            ));
            if (!(sight instanceof BlockHitResult blockHit) || !blockHit.getBlockPos().equals(pos)) continue;
            String dimension = level.dimension().location().toString();
            String biome = level.getBiome(pos).unwrapKey()
                    .map(key -> key.location().toString())
                    .orElse("unknown");
            int blockLight = level.getBrightness(LightLayer.BLOCK, pos);
            boolean raining = level.isRainingAt(pos);
            double contextMatch = skills.miningContextSimilarity(
                    blockId,
                    dimension,
                    biome,
                    pos.getY() - center.getY(),
                    level.getDayTime(),
                    blockLight,
                    raining
            );
            double score = Math.sqrt(distanceSq)
                    + yawDifference * 0.045D
                    + pitchDifference * 0.025D
                    - contextMatch * 1.5D;
            if (score < bestScore) {
                bestScore = score;
                best = pos;
            }
        }
        return best;
    }

    private MotorCommand moveToward(
            ServerPlayer actor,
            ServerPlayer demonstrator,
            ServerLevel level,
            WorldSkillMemory skills,
            PerceptionFrame frame,
            double targetX,
            double targetY,
            double targetZ,
            String description,
            boolean allowRouteClearing
    ) {
        WorldVector difference = new WorldVector(
                targetX - frame.self().position().x(),
                targetY - frame.self().position().y(),
                targetZ - frame.self().position().z()
        );
        double horizontal = Math.max(0.1D, difference.horizontalLength());

        if (allowRouteClearing && this.miningTarget == null) {
            BlockPos obstacle = this.findRouteObstacle(
                    actor, demonstrator, level, skills, targetX, targetZ
            );
            if (obstacle != null) {
                BlockState state = level.getBlockState(obstacle);
                this.miningTarget = obstacle;
                this.miningBlockId = BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
                this.miningPurpose = "CLEAR_PATH";
                this.miningStartedAt = Long.MIN_VALUE;
                this.miningDamage = 0.0F;
                this.miningMetricOpen = false;
                Vec3 center = Vec3.atCenterOf(obstacle);
                float obstacleYaw = yawTo(frame.self().position(), center.x, center.z);
                float yawError = Mth.wrapDegrees(obstacleYaw - frame.self().yaw());
                float forward = Math.abs(yawError) <= 70.0F ? 0.48F : 0.0F;
                float strafe = Math.abs(yawError) > 18.0F && Math.abs(yawError) <= 70.0F
                        ? Math.copySign(0.12F, yawError) : 0.0F;
                LOGGER.info("[FRIEND_ROUTE] obstacle={} block={} result=clear_path",
                        obstacle, this.miningBlockId);
                return new MotorCommand(
                        forward, strafe, false, false, false,
                        true, obstacleYaw, pitchTo(
                        frame.self().position(), center.x, center.y, center.z
                ), null, "Approaching a solid block that obstructs the chosen route",
                        true, obstacleYaw
                );
            }
        }

        float targetYaw = (float) Math.toDegrees(Math.atan2(-difference.x(), difference.z()));
        float desiredYaw = this.obstacleAvoidance.steer(
                frame.self(), frame.blocks(), targetYaw,
                new WorldVector(targetX, targetY, targetZ)
        );
        float yawError = Mth.wrapDegrees(desiredYaw - frame.self().yaw());
        float absoluteYaw = Math.abs(yawError);
        float forward = absoluteYaw < 78.0F ? 0.88F : absoluteYaw < 115.0F ? 0.18F : 0.0F;
        float strafe = absoluteYaw > 18.0F && absoluteYaw < 72.0F
                ? Math.copySign(0.20F, yawError)
                : 0.0F;
        boolean jump = absoluteYaw < 65.0F && difference.y() > 0.8D && frame.self().onGround();
        if (shouldStartPillarClimb(
                difference.y(),
                horizontal,
                frame.self().inWater(),
                findPillarBlockSlot(actor, level, actor.blockPosition().below()) >= 0
        )) {
            if (!this.climbActive
                    || Math.hypot(this.climbTargetX - targetX, this.climbTargetZ - targetZ) > 2.0D
                    || targetY > this.climbTargetY + 1.2D) {
                this.climbActive = true;
                this.climbTargetX = targetX;
                this.climbTargetY = targetY;
                this.climbTargetZ = targetZ;
                this.climbBestY = actor.getY();
                this.climbLastProgressTick = frame.gameTick();
                this.climbLastPlacementTick = Long.MIN_VALUE;
                this.climbPlacedBlocks = 0;
                LOGGER.info("[FRIEND_CLIMB] target=({}, {}, {}) result=started",
                        targetX, targetY, targetZ);
            }
        }
        float pitch = (float) -Math.toDegrees(Math.atan2(difference.y(), horizontal));
        boolean sprint = forward > 0.6F
                && horizontal > 6.0D
                && (frame.self().onGround() || frame.self().inWater());
        return new MotorCommand(
                forward,
                strafe,
                jump,
                false,
                sprint,
                true,
                desiredYaw,
                pitch,
                null,
                description,
                true,
                desiredYaw
        );
    }

    private BlockPos findRouteObstacle(
            ServerPlayer actor,
            ServerPlayer demonstrator,
            ServerLevel level,
            WorldSkillMemory skills,
            double targetX,
            double targetZ
    ) {
        double directionX = targetX - actor.getX();
        double directionZ = targetZ - actor.getZ();
        double totalDistance = Math.sqrt(directionX * directionX + directionZ * directionZ);
        if (totalDistance < 1.4D) return null;
        directionX /= totalDistance;
        directionZ /= totalDistance;

        double scanDistance = Math.min(4.0D, totalDistance - 0.75D);
        int baseY = actor.blockPosition().getY();
        Set<Long> checked = new HashSet<>();
        for (double distance = 0.8D; distance <= scanDistance; distance += 0.4D) {
            int x = Mth.floor(actor.getX() + directionX * distance);
            int z = Mth.floor(actor.getZ() + directionZ * distance);
            for (int y = baseY; y <= baseY + 1; y++) {
                BlockPos pos = new BlockPos(x, y, z);
                if (!checked.add(pos.asLong())) continue;
                if (Math.hypot(targetX - (pos.getX() + 0.5D), targetZ - (pos.getZ() + 0.5D)) < 0.75D) {
                    continue;
                }
                if (demonstrator != null && demonstrator.distanceToSqr(Vec3.atCenterOf(pos)) < 9.0D) {
                    continue;
                }
                if (skills.wasRecentlyPlacedAt(pos.asLong())) continue;
                BlockState state = level.getBlockState(pos);
                if (state.isAir()
                        || state.getDestroySpeed(level, pos) < 0.0F
                        || state.getCollisionShape(level, pos).isEmpty()) {
                    continue;
                }
                if (state.requiresCorrectToolForDrops() && !hasCorrectTool(actor, state)) continue;
                return pos;
            }
        }
        return null;
    }

    private static boolean hasCorrectTool(ServerPlayer actor, BlockState state) {
        for (int slot = 0; slot < 36; slot++) {
            ItemStack stack = actor.getInventory().getItem(slot);
            if (!stack.isEmpty() && stack.isCorrectToolForDrops(state)) return true;
        }
        return false;
    }

    static boolean shouldStartPillarClimb(
            double verticalDifference,
            double horizontalDistance,
            boolean inWater,
            boolean hasBuildingBlock
    ) {
        return verticalDifference > 1.55D
                && horizontalDistance <= 4.5D
                && !inWater
                && hasBuildingBlock;
    }

    static boolean shouldPlacePillarBlock(
            double playerFeetY,
            int targetBlockY,
            boolean targetIsAir,
            boolean hasSupport,
            boolean intersectsPlayer
    ) {
        return targetIsAir
                && hasSupport
                && !intersectsPlayer
                && playerFeetY >= targetBlockY + 1.06D;
    }

    private Optional<MotorCommand> tickPillarClimb(
            ServerPlayer actor,
            PerceptionFrame frame,
            WorldSkillMemory skills,
            ServerLevel level
    ) {
        if (!this.climbActive) return Optional.empty();
        if (frame.self().inWater() || actor.isPassenger() || !actor.isAlive()) {
            this.resetClimb();
            return Optional.empty();
        }

        double horizontal = Math.hypot(this.climbTargetX - actor.getX(), this.climbTargetZ - actor.getZ());
        if (actor.getY() >= this.climbTargetY - 1.0D && horizontal <= 2.2D) {
            LOGGER.info("[FRIEND_CLIMB] result=height_reached placed={}", this.climbPlacedBlocks);
            this.resetClimb();
            return Optional.empty();
        }
        if (this.climbPlacedBlocks >= 8
                || frame.gameTick() - this.climbLastProgressTick > 100L) {
            LOGGER.warn("[FRIEND_CLIMB] result=abandoned placed={} reason={}",
                    this.climbPlacedBlocks,
                    this.climbPlacedBlocks >= 8 ? "block_limit" : "no_vertical_progress");
            this.resetClimb();
            return Optional.empty();
        }
        if (actor.getY() > this.climbBestY + 0.14D) {
            this.climbBestY = actor.getY();
            this.climbLastProgressTick = frame.gameTick();
        }
        if (horizontal > 2.4D) return Optional.empty();

        if (actor.onGround()) {
            float yaw = yawTo(frame.self().position(), this.climbTargetX, this.climbTargetZ);
            return Optional.of(new MotorCommand(
                    0.0F, 0.0F, true, false, false,
                    false, yaw, 0.0F, null,
                    "Jumping to raise the next support block beneath itself",
                    false, 0.0F
            ));
        }

        BlockPos target = actor.blockPosition().below();
        double playerFeetY = actor.getBoundingBox().minY;
        boolean intersectsPlayer = playerFeetY < target.getY() + 1.0D + 0.001D;
        SupportHit support = level.isEmptyBlock(target) ? findSupport(level, target) : null;
        boolean canPlace = shouldPlacePillarBlock(
                playerFeetY,
                target.getY(),
                level.isEmptyBlock(target),
                support != null,
                intersectsPlayer
        );
        if (!canPlace) {
            return Optional.of(MotorCommand.idle("Rising until there is room to place a support block"));
        }
        if (this.climbLastPlacementTick != Long.MIN_VALUE
                && frame.gameTick() - this.climbLastPlacementTick < 3L) {
            return Optional.of(MotorCommand.idle("Maintaining the climb jump"));
        }

        int inventorySlot = findPillarBlockSlot(actor, level, target);
        if (inventorySlot < 0) {
            LOGGER.warn("[FRIEND_CLIMB] result=abandoned reason=no_solid_blocks");
            this.resetClimb();
            return Optional.empty();
        }
        int hotbarSlot = inventorySlot;
        if (inventorySlot >= 9) {
            hotbarSlot = findEmptyHotbarSlot(actor);
            if (hotbarSlot < 0) hotbarSlot = actor.getInventory().selected;
            if (!swapInventorySlotIntoHotbar(actor, inventorySlot, hotbarSlot)) {
                this.resetClimb();
                return Optional.empty();
            }
        }
        selectHotbarSlot(actor, hotbarSlot);
        ItemStack held = actor.getMainHandItem();
        Block block = Block.byItem(held.getItem());
        if (held.isEmpty() || block == Blocks.AIR) {
            this.resetClimb();
            return Optional.empty();
        }

        BlockHitResult hit = new BlockHitResult(
                Vec3.atCenterOf(support.position()).add(
                        support.face().getStepX() * 0.5D,
                        support.face().getStepY() * 0.5D,
                        support.face().getStepZ() * 0.5D
                ),
                support.face(),
                support.position(),
                false
        );
        skills.recordAgentPlacementAttempt();
        var result = held.useOn(new UseOnContext(actor, InteractionHand.MAIN_HAND, hit));
        boolean placed = level.getBlockState(target).getBlock() == block;
        skills.recordAgentPlacementResult(placed);
        if (result.consumesAction() && placed) {
            actor.swing(InteractionHand.MAIN_HAND);
            actor.inventoryMenu.broadcastChanges();
            this.climbPlacedBlocks++;
            this.climbLastPlacementTick = frame.gameTick();
            LOGGER.info("[FRIEND_CLIMB] block={} position={} height={} placed={}",
                    BuiltInRegistries.BLOCK.getKey(block), target, actor.getY(), this.climbPlacedBlocks);
            return Optional.of(MotorCommand.idle("Placed a solid support block beneath itself"));
        }

        LOGGER.warn("[FRIEND_CLIMB] result=placement_failed target={} block={}",
                target, BuiltInRegistries.BLOCK.getKey(block));
        this.resetClimb();
        return Optional.empty();
    }

    private static int findPillarBlockSlot(ServerPlayer actor, ServerLevel level, BlockPos target) {
        int bestSlot = -1;
        int bestScore = Integer.MIN_VALUE;
        for (int slot = 0; slot < 36; slot++) {
            ItemStack stack = actor.getInventory().getItem(slot);
            if (stack.isEmpty()) continue;
            Block block = Block.byItem(stack.getItem());
            if (block == Blocks.AIR || block instanceof FallingBlock) continue;
            BlockState state = block.defaultBlockState();
            if (!state.isSolidRender(level, target)) continue;
            String blockId = BuiltInRegistries.BLOCK.getKey(block).toString();
            if (WorldSkillMemory.isResourceBlockId(blockId)
                    || blockId.contains("chest")
                    || blockId.equals("minecraft:crafting_table")
                    || blockId.equals("minecraft:furnace")) {
                continue;
            }
            int score = stack.getCount() + (slot < 9 ? 64 : 0);
            if (score > bestScore) {
                bestScore = score;
                bestSlot = slot;
            }
        }
        return bestSlot;
    }

    private void resetClimb() {
        this.climbActive = false;
        this.climbTargetX = 0.0D;
        this.climbTargetY = 0.0D;
        this.climbTargetZ = 0.0D;
        this.climbBestY = 0.0D;
        this.climbLastProgressTick = Long.MIN_VALUE;
        this.climbLastPlacementTick = Long.MIN_VALUE;
        this.climbPlacedBlocks = 0;
    }

    static boolean isEffectiveMiningTool(ItemStack stack, BlockState state) {
        return stack != null && !stack.isEmpty()
                && isEffectiveMiningTool(
                        state.requiresCorrectToolForDrops(),
                        stack.isCorrectToolForDrops(state),
                        stack.getDestroySpeed(state)
                );
    }

    static boolean isEffectiveMiningTool(
            boolean requiresCorrectTool,
            boolean correctTool,
            float destroySpeed
    ) {
        if (requiresCorrectTool) return correctTool;
        return destroySpeed > 1.01F;
    }

    private static boolean equipLearnedTool(ServerPlayer actor, String learnedTool, BlockState state) {
        int bestInventorySlot = -1;
        float bestScore = Float.NEGATIVE_INFINITY;

        for (int slot = 0; slot < 36; slot++) {
            ItemStack stack = actor.getInventory().getItem(slot);
            if (!isEffectiveMiningTool(stack, state)) continue;

            String itemId = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
            float score = stack.getDestroySpeed(state);
            if (!learnedTool.isBlank() && learnedTool.equals(itemId)) {
                score += 0.05F;
            }
            if (score > bestScore) {
                bestScore = score;
                bestInventorySlot = slot;
            }
        }

        if (bestInventorySlot >= 0) {
            int hotbarSlot;
            if (bestInventorySlot < 9) {
                hotbarSlot = bestInventorySlot;
            } else {
                hotbarSlot = findEmptyHotbarSlot(actor);
                if (hotbarSlot < 0) hotbarSlot = actor.getInventory().selected;
                if (!swapInventorySlotIntoHotbar(actor, bestInventorySlot, hotbarSlot)) {
                    return false;
                }
                if (!isEffectiveMiningTool(actor.getInventory().getItem(hotbarSlot), state)) {
                    return false;
                }
            }

            selectHotbarSlot(actor, hotbarSlot);
            actor.inventoryMenu.broadcastChanges();
            LOGGER.debug(
                    "[FRIEND_TOOL] block={} result=equipped tool={} inventorySlot={} hotbarSlot={}",
                    BuiltInRegistries.BLOCK.getKey(state.getBlock()),
                    BuiltInRegistries.ITEM.getKey(actor.getMainHandItem().getItem()),
                    bestInventorySlot,
                    hotbarSlot
            );
            return true;
        }

        if (state.requiresCorrectToolForDrops()) {
            LOGGER.debug(
                    "[FRIEND_TOOL] block={} result=missing_required_tool",
                    BuiltInRegistries.BLOCK.getKey(state.getBlock())
            );
            return false;
        }

        int emptyHotbarSlot = findEmptyHotbarSlot(actor);
        if (emptyHotbarSlot >= 0) {
            selectHotbarSlot(actor, emptyHotbarSlot);
            return true;
        }

        int emptyMainSlot = -1;
        for (int slot = 9; slot < 36; slot++) {
            if (actor.getInventory().getItem(slot).isEmpty()) {
                emptyMainSlot = slot;
                break;
            }
        }
        if (emptyMainSlot < 0) {
            LOGGER.debug(
                    "[FRIEND_TOOL] block={} result=no_empty_hand_slot",
                    BuiltInRegistries.BLOCK.getKey(state.getBlock())
            );
            return false;
        }

        int selectedSlot = actor.getInventory().selected;
        if (!swapInventorySlotIntoHotbar(actor, emptyMainSlot, selectedSlot)) {
            return false;
        }
        selectHotbarSlot(actor, selectedSlot);
        actor.inventoryMenu.broadcastChanges();
        return actor.getInventory().getItem(selectedSlot).isEmpty();
    }

    private static int findEmptyHotbarSlot(ServerPlayer actor) {
        for (int slot = 0; slot < 9; slot++) {
            if (actor.getInventory().getItem(slot).isEmpty()) return slot;
        }
        return -1;
    }

    private static boolean swapInventorySlotIntoHotbar(
            ServerPlayer actor,
            int inventorySlot,
            int hotbarSlot
    ) {
        for (int menuSlotId = 0; menuSlotId < actor.inventoryMenu.slots.size(); menuSlotId++) {
            Slot menuSlot = actor.inventoryMenu.getSlot(menuSlotId);
            if (menuSlot.container == actor.getInventory()
                    && menuSlot.getContainerSlot() == inventorySlot) {
                actor.inventoryMenu.clicked(menuSlotId, hotbarSlot, ClickType.SWAP, actor);
                actor.inventoryMenu.broadcastChanges();
                return true;
            }
        }
        return false;
    }

    private static int findHotbarItem(ServerPlayer actor, String itemId) {
        for (int slot = 0; slot < 9; slot++) {
            ItemStack stack = actor.getInventory().getItem(slot);
            if (!stack.isEmpty()
                    && BuiltInRegistries.ITEM.getKey(stack.getItem()).toString().equals(itemId)) {
                return slot;
            }
        }
        return -1;
    }

    private static void selectHotbarSlot(ServerPlayer actor, int slot) {
        if (slot < 0 || slot > 8 || actor.getInventory().selected == slot) return;
        actor.getInventory().selected = slot;
        actor.connection.send(new ClientboundSetCarriedItemPacket(slot));
    }

    private static SupportHit findSupport(ServerLevel level, BlockPos target) {
        for (Direction face : Direction.values()) {
            BlockPos support = target.relative(face.getOpposite());
            if (level.getBlockState(support).isSolidRender(level, support)) {
                return new SupportHit(support, face);
            }
        }
        return null;
    }

    private static HitResult traceCurrentGaze(ServerPlayer actor, ServerLevel level, double reach) {
        double yaw = Math.toRadians(actor.getYHeadRot());
        double pitch = Math.toRadians(actor.getXRot());
        double horizontal = Math.cos(pitch);
        Vec3 direction = new Vec3(
                -Math.sin(yaw) * horizontal,
                -Math.sin(pitch),
                Math.cos(yaw) * horizontal
        ).normalize();
        Vec3 eye = actor.getEyePosition();
        return level.clip(new ClipContext(
                eye,
                eye.add(direction.scale(reach)),
                ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE,
                actor
        ));
    }

    private static float yawTo(WorldVector self, double targetX, double targetZ) {
        return (float) Math.toDegrees(Math.atan2(
                -(targetX - self.x()),
                targetZ - self.z()
        ));
    }

    private static float pitchTo(WorldVector self, double targetX, double targetY, double targetZ) {
        double dx = targetX - self.x();
        double dy = targetY - self.y() - 1.4D;
        double dz = targetZ - self.z();
        return (float) -Math.toDegrees(Math.atan2(dy, Math.max(0.1D, Math.sqrt(dx * dx + dz * dz))));
    }

    private static String blueprintSignature(List<WorldSkillMemory.BlueprintBlock> blueprint) {
        StringBuilder signature = new StringBuilder();
        for (WorldSkillMemory.BlueprintBlock block : blueprint) {
            signature.append(block.blockId()).append('@')
                    .append(block.dx()).append(',')
                    .append(block.dy()).append(',')
                    .append(block.dz()).append(';');
        }
        return signature.toString();
    }

    private void resetMining() {
        if (this.miningMetricOpen && this.miningSkillMemory != null) {
            this.miningSkillMemory.recordAgentMiningResult(false);
        }
        this.miningMetricOpen = false;
        this.miningSkillMemory = null;
        this.miningTarget = null;
        this.miningStartedAt = Long.MIN_VALUE;
        this.miningDamage = 0.0F;
        this.miningBlockId = "";
        this.miningPurpose = "";
    }

    public CompoundTag saveState() {
        CompoundTag tag = new CompoundTag();
        if (this.miningTarget != null) tag.putLong("MiningTarget", this.miningTarget.asLong());
        tag.putLong("MiningStartedAt", this.miningStartedAt);
        tag.putLong("LastSwingTick", this.lastSwingTick);
        tag.putLong("NextMiningScanTick", this.nextMiningScanTick);
        tag.putBoolean("MiningMetricOpen", false);
        if (this.buildOrigin != null) tag.putLong("BuildOrigin", this.buildOrigin.asLong());
        tag.putString("ActiveBuildSignature", this.activeBuildSignature);
        tag.putString("CompletedBuildSignature", this.completedBuildSignature);
        tag.putLong("LastPlacementTick", this.lastPlacementTick);
        tag.putBoolean("ClimbActive", this.climbActive);
        tag.putDouble("ClimbTargetX", this.climbTargetX);
        tag.putDouble("ClimbTargetY", this.climbTargetY);
        tag.putDouble("ClimbTargetZ", this.climbTargetZ);
        tag.putDouble("ClimbBestY", this.climbBestY);
        tag.putLong("ClimbLastProgressTick", this.climbLastProgressTick);
        tag.putLong("ClimbLastPlacementTick", this.climbLastPlacementTick);
        tag.putInt("ClimbPlacedBlocks", this.climbPlacedBlocks);
        if (this.pickupTargetId != null) tag.putUUID("PickupTargetId", this.pickupTargetId);
        if (this.ignoredPickupId != null) tag.putUUID("IgnoredPickupId", this.ignoredPickupId);
        tag.putDouble("PickupBestDistance", this.pickupBestDistance);
        tag.putLong("PickupLastProgressTick", this.pickupLastProgressTick);
        tag.putLong("IgnoredPickupUntil", this.ignoredPickupUntil);
        return tag;
    }

    public void loadState(CompoundTag tag) {
        this.miningTarget = tag.contains("MiningTarget") ? BlockPos.of(tag.getLong("MiningTarget")) : null;
        this.miningStartedAt = tag.getLong("MiningStartedAt");
        this.lastSwingTick = tag.getLong("LastSwingTick");
        this.nextMiningScanTick = tag.getLong("NextMiningScanTick");
        this.miningMetricOpen = false;
        this.miningSkillMemory = null;
        this.buildOrigin = tag.contains("BuildOrigin") ? BlockPos.of(tag.getLong("BuildOrigin")) : null;
        this.activeBuildSignature = tag.getString("ActiveBuildSignature");
        this.completedBuildSignature = tag.getString("CompletedBuildSignature");
        this.lastPlacementTick = tag.getLong("LastPlacementTick");
        this.climbActive = tag.getBoolean("ClimbActive");
        this.climbTargetX = tag.getDouble("ClimbTargetX");
        this.climbTargetY = tag.getDouble("ClimbTargetY");
        this.climbTargetZ = tag.getDouble("ClimbTargetZ");
        this.climbBestY = tag.getDouble("ClimbBestY");
        this.climbLastProgressTick = tag.getLong("ClimbLastProgressTick");
        this.climbLastPlacementTick = tag.getLong("ClimbLastPlacementTick");
        this.climbPlacedBlocks = Math.max(0, Math.min(8, tag.getInt("ClimbPlacedBlocks")));
        this.pickupTargetId = tag.hasUUID("PickupTargetId") ? tag.getUUID("PickupTargetId") : null;
        this.ignoredPickupId = tag.hasUUID("IgnoredPickupId") ? tag.getUUID("IgnoredPickupId") : null;
        this.pickupBestDistance = tag.contains("PickupBestDistance")
                ? tag.getDouble("PickupBestDistance") : Double.POSITIVE_INFINITY;
        this.pickupLastProgressTick = tag.contains("PickupLastProgressTick")
                ? tag.getLong("PickupLastProgressTick") : Long.MIN_VALUE;
        this.ignoredPickupUntil = tag.contains("IgnoredPickupUntil")
                ? tag.getLong("IgnoredPickupUntil") : Long.MIN_VALUE;
    }

    private record SupportHit(BlockPos position, Direction face) {
    }
}
