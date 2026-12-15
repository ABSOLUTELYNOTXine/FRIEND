package dev.xine.friend.entity;

import com.mojang.logging.LogUtils;
import dev.xine.friend.brain.BrainOutput;
import dev.xine.friend.brain.FriendBrain;
import dev.xine.friend.brain.MinecraftPerception;
import dev.xine.friend.lifecycle.FriendConnection;
import dev.xine.friend.lifecycle.AgentWorldData;
import dev.xine.friend.motor.InputFrame;
import dev.xine.friend.motor.PlayerMotor;
import dev.xine.friend.network.HumanActionPacket;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.protocol.game.ClientboundSetCarriedItemPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;

import java.util.Objects;
import java.util.List;
import java.util.UUID;
import java.nio.file.Files;
import java.nio.file.Path;
import java.io.IOException;
import net.minecraftforge.fml.loading.FMLPaths;

public final class FriendPlayer extends ServerPlayer {
    private static final Logger LOGGER = LogUtils.getLogger();

    private final PlayerMotor playerMotor = new PlayerMotor();
    private final FriendConnection friendConnection = new FriendConnection();
    private final UUID agentId;

    private FriendBrain brain;
    private boolean jumpWasPressed;
    private BrainOutput lastBrainOutput;
    private InputFrame lastInput = InputFrame.IDLE;
    private String lastDecisionSignature = "";
    private Vec3 previousTracePosition;
    private long lastTraceTick = Long.MIN_VALUE;
    private long lastStallWarningTick = Long.MIN_VALUE;
    private long lastPhysicsTraceTick = Long.MIN_VALUE;
    private String lastPerceptionDiagnostics = "{\"available\":false}";
    private boolean respawnScheduled;
    private long lastDeferredMovementTick = Long.MIN_VALUE;
    private float pendingForwardInput;
    private float pendingStrafeInput;
    private BlockPos activeMiningTarget;
    private float activeMiningProgress;
    private long lastMiningSwingTick = Long.MIN_VALUE;
    private long lastMiningDiagnosticTick = Long.MIN_VALUE;
    private long lastUseActionTick = Long.MIN_VALUE;

    public FriendPlayer(MinecraftServer server, ServerLevel level, com.mojang.authlib.GameProfile profile) {
        super(server, level, profile);
        this.agentId = profile.getId();
        this.brain = new FriendBrain(this.agentId.getMostSignificantBits());
        this.loadExternalBehaviorPolicy();
        this.applySurvivalPhysicsDefaults();
        this.refreshDimensions();
    }

    public UUID getAgentId() {
        return this.agentId;
    }

    public FriendConnection getFriendConnection() {
        return this.friendConnection;
    }

    public BrainOutput getLastBrainOutput() {
        return this.lastBrainOutput;
    }

    public InputFrame getLastInput() {
        return this.lastInput;
    }

    public FriendBrain getFriendBrain() {
        return this.brain;
    }

    public void learnFromHuman(MinecraftPerception.CaptureResult perception, HumanActionPacket sample, ServerPlayer demonstrator) {
        this.learnFromHuman(perception, sample, demonstrator, List.of());
    }

    public void learnFromHuman(
            MinecraftPerception.CaptureResult perception,
            HumanActionPacket sample,
            ServerPlayer demonstrator,
            List<String> events
    ) {
        this.brain.learnFromHuman(perception, demonstrator, sample, events);
    }

    public void applySurvivalPhysicsDefaults() {
        this.setGameMode(GameType.SURVIVAL);
        this.setInvulnerable(false);
        this.setNoGravity(false);
        this.noPhysics = false;
        this.getAbilities().invulnerable = false;
        this.getAbilities().mayfly = false;
        this.getAbilities().flying = false;
        this.getAbilities().mayBuild = true;
        this.getAbilities().setWalkingSpeed(0.1F);
        this.getAbilities().setFlyingSpeed(0.05F);
        this.onUpdateAbilities();
    }

    @Override
    public EntityDimensions getDimensions(Pose pose) {
        return EntityDimensions.fixed(0.6F, 1.95F);
    }

    public void tickFriendConnection() {
        this.friendConnection.tick();
    }

    public void applyDeferredMovement(long serverTick) {
        if (this.isDemonstrationFrozen()) {
            this.lastDeferredMovementTick = serverTick;
            this.holdForDemonstration();
            return;
        }
        if (this.isRemoved() || !this.isAlive() || this.isPassenger() || this.respawnScheduled
                || this.lastDeferredMovementTick == serverTick) {
            return;
        }
        this.lastDeferredMovementTick = serverTick;

        boolean sprintAllowed = this.lastInput.sprint()
                && this.pendingForwardInput > 0.45F
                && !this.lastInput.sneak()
                && !this.isInWater()
                && !this.isUsingItem()
                && this.canSprint();
        this.setShiftKeyDown(this.lastInput.sneak());
        this.setSprinting(sprintAllowed);

        Vec3 before = this.position();
        Vec3 requestedInput = new Vec3(this.pendingStrafeInput, 0.0D, this.pendingForwardInput);
        this.travel(requestedInput);
        Vec3 after = this.position();
        Vec3 velocity = this.getDeltaMovement();

        if (this.lastPhysicsTraceTick == Long.MIN_VALUE
                || serverTick - this.lastPhysicsTraceTick >= 20L) {
            LOGGER.info(
                    "[FRIEND_PHYSICS] name={} tick={} input=({},{}) sprintRequested={} sprinting={} walkSpeed={} speed={} velocity=({},{},{}) appliedDelta=({},{},{}) grounded={} inWater={} usingItem={} hunger={} horizontalCollision={} verticalCollision={}",
                    this.getGameProfile().getName(),
                    serverTick,
                    round(this.pendingForwardInput),
                    round(this.pendingStrafeInput),
                    this.lastInput.sprint(),
                    this.isSprinting(),
                    round(this.getAbilities().getWalkingSpeed()),
                    round(this.getSpeed()),
                    round(velocity.x),
                    round(velocity.y),
                    round(velocity.z),
                    round(after.x - before.x),
                    round(after.y - before.y),
                    round(after.z - before.z),
                    this.onGround(),
                    this.isInWater(),
                    this.isUsingItem(),
                    this.getFoodData().getFoodLevel(),
                    this.horizontalCollision,
                    this.verticalCollision
            );
            this.lastPhysicsTraceTick = serverTick;
        }
    }


    @Override
    public boolean canBeCollidedWith() {
        return this.isAlive() && !this.isSpectator() && !this.isRemoved();
    }

    @Override
    protected void checkFallDamage(double y, boolean onGround, BlockState state, BlockPos pos) {
        this.doCheckFallDamage(0.0D, y, 0.0D, onGround);
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (this.respawnScheduled) {
            LOGGER.info(
                    "[FRIEND_DAMAGE_BLOCKED] name={} reason=respawn_pending source={} amount={}",
                    this.getGameProfile().getName(),
                    source.getMsgId(),
                    amount
            );
            return false;
        }
        float healthBefore = this.getHealth();
        boolean accepted = super.hurt(source, amount);
        if (accepted && (this.getHealth() < healthBefore || this.respawnScheduled)) {
            net.minecraft.world.entity.Entity attacker = source.getEntity();
            this.brain.reportDamage(
                    attacker == null ? null : attacker.getUUID(),
                    attacker == null ? this.getX() : attacker.getX(),
                    attacker == null ? this.getY() : attacker.getY(),
                    attacker == null ? this.getZ() : attacker.getZ(),
                    this.getX(),
                    this.getY(),
                    this.getZ(),
                    this.respawnScheduled ? healthBefore : healthBefore - this.getHealth(),
                    this.level().getGameTime()
            );
        }
        LOGGER.info(
                "[FRIEND_DAMAGE] name={} source={} amount={} accepted={} health={}->{} alive={} invulnerable={} sourceImmune={} respawnPending={} spectator={}",
                this.getGameProfile().getName(),
                source.getMsgId(),
                amount,
                accepted,
                healthBefore,
                this.getHealth(),
                this.isAlive(),
                this.isInvulnerable(),
                this.isInvulnerableTo(source),
                this.respawnScheduled,
                this.isSpectator()
        );
        return accepted;
    }

    @Override
    public void die(DamageSource source) {
        if (this.respawnScheduled) {
            return;
        }

        MinecraftServer server = this.getServer();
        if (server == null) {
            super.die(source);
            return;
        }

        long now = this.level().getGameTime();
        long respawnTick = now + 100L;
        AgentWorldData.get(server).scheduleRespawn(this.createRespawnSnapshot(), respawnTick);
        this.respawnScheduled = true;
        this.setHealth(1.0F);
        this.setNoGravity(true);
        this.setDeltaMovement(Vec3.ZERO);
        this.zza = 0.0F;
        this.xxa = 0.0F;
        this.level().broadcastEntityEvent(this, (byte) 3);
        LOGGER.info(
                "[FRIEND_DEATH] name={} tick={} respawnAt={} delayTicks=100 preservedInventory=true preservedBrain=true mode=downed",
                this.getGameProfile().getName(),
                now,
                respawnTick
        );
    }

    public boolean isRespawnPending() {
        return this.respawnScheduled;
    }

    public void restorePendingRespawnState() {
        this.respawnScheduled = true;
        this.setHealth(1.0F);
        this.setNoGravity(true);
        this.setDeltaMovement(Vec3.ZERO);
        this.zza = 0.0F;
        this.xxa = 0.0F;
        LOGGER.info("[FRIEND_RESPAWN] name={} result=pending_state_restored_after_server_reload",
                this.getGameProfile().getName());
    }

    public void completeScheduledRespawn(CompoundTag snapshot, BlockPos position, float yaw) {
        this.restoreRespawnSnapshot(snapshot);
        this.moveTo(position.getX() + 0.5D, position.getY(), position.getZ() + 0.5D, yaw, 0.0F);
        this.setYRot(yaw);
        this.setYHeadRot(yaw);
        this.setYBodyRot(yaw);
        this.setXRot(0.0F);
        this.setDeltaMovement(Vec3.ZERO);
        this.fallDistance = 0.0F;
        this.setNoGravity(false);
        this.respawnScheduled = false;
        this.jumpWasPressed = false;
        this.applySurvivalPhysicsDefaults();
        this.playerMotor.reset(yaw, yaw, 0.0F);
    }

    public CompoundTag createRespawnSnapshot() {
        CompoundTag snapshot = new CompoundTag();
        snapshot.put("Brain", this.brain.saveState());
        snapshot.putInt("SelectedSlot", this.getInventory().selected);
        ListTag items = new ListTag();
        for (int slot = 0; slot < this.getInventory().getContainerSize(); slot++) {
            net.minecraft.world.item.ItemStack stack = this.getInventory().getItem(slot);
            if (stack.isEmpty()) continue;
            CompoundTag item = new CompoundTag();
            item.putByte("Slot", (byte) slot);
            stack.save(item);
            items.add(item);
        }
        snapshot.put("Inventory", items);
        return snapshot;
    }

    public void restoreRespawnSnapshot(CompoundTag snapshot) {
        this.brain = new FriendBrain(this.agentId.getMostSignificantBits());
        if (snapshot.contains("Brain", Tag.TAG_COMPOUND)) {
            this.brain.loadState(snapshot.getCompound("Brain"));
        }

        this.getInventory().clearContent();
        ListTag items = snapshot.getList("Inventory", Tag.TAG_COMPOUND);
        for (int i = 0; i < items.size(); i++) {
            CompoundTag item = items.getCompound(i);
            int slot = item.getByte("Slot") & 255;
            if (slot < this.getInventory().getContainerSize()) {
                this.getInventory().setItem(slot, net.minecraft.world.item.ItemStack.of(item));
            }
        }
        this.getInventory().selected = Math.max(0, Math.min(8, snapshot.getInt("SelectedSlot")));
        this.getInventory().setChanged();
        this.setHealth(this.getMaxHealth());
        this.loadExternalBehaviorPolicy();
    }

    @Override
    public void aiStep() {
        if (!this.level().isClientSide && this.respawnScheduled) {
            this.setDeltaMovement(Vec3.ZERO);
            this.zza = 0.0F;
            this.xxa = 0.0F;
            super.aiStep();
            return;
        }

        if (!this.level().isClientSide && this.isDemonstrationFrozen()) {
            this.holdForDemonstration();
            super.aiStep();
            this.setYBodyRot(this.getYRot());
            return;
        }

        if (!this.level().isClientSide && this.level() instanceof ServerLevel serverLevel) {
            MinecraftPerception.CaptureResult perception = MinecraftPerception.captureFast(this, serverLevel);
            BrainOutput brainOutput = this.brain.tick(perception.frame(), this);
            InputFrame input = brainOutput.inputFrame();
            this.lastBrainOutput = brainOutput;
            this.lastInput = input;

            if (this.getInventory().selected != input.selectedSlot()) {
                this.getInventory().selected = input.selectedSlot();
                this.connection.send(new ClientboundSetCarriedItemPacket(input.selectedSlot()));
                this.inventoryMenu.broadcastChanges();
            }

            if (brainOutput.hasLookTarget()) {
                this.playerMotor.setLookTarget(brainOutput.lookYaw(), brainOutput.lookPitch());
            } else {
                this.playerMotor.clearLookTarget(this.getYHeadRot());
            }
            if (brainOutput.hasMovementTarget()) {
                this.playerMotor.setMovementTarget(
                        brainOutput.movementYaw(),
                        "ESCAPE".equals(brainOutput.activeGoal())
                );
            }

            PlayerMotor.Output output = this.playerMotor.tick(
                    this.getYHeadRot(),
                    this.getYRot(),
                    this.getXRot(),
                    input,
                    1.0F / 20.0F
            );

            this.pendingForwardInput = output.forwardInput();
            this.pendingStrafeInput = output.strafeInput();
            this.zza = this.pendingForwardInput;
            this.xxa = this.pendingStrafeInput;
            this.setYRot(output.bodyYaw());
            this.setYHeadRot(output.cameraYaw());
            this.setYBodyRot(output.bodyYaw());
            this.setXRot(output.pitch());
            this.setShiftKeyDown(input.sneak());

            boolean sprintAllowed = input.sprint()
                    && output.forwardInput() > 0.45F
                    && !input.sneak()
                    && !this.isInWater()
                    && !this.isUsingItem()
                    && this.canSprint();
            this.setSprinting(sprintAllowed);

            if (input.jump() && !this.jumpWasPressed && this.onGround()) {
                this.jumpFromGround();
            }
            this.jumpWasPressed = input.jump();

            super.aiStep();
            this.applyLearnedActions(input, serverLevel);

            if (sprintAllowed && this.canSprint() && !this.isInWater()
                    && !this.isUsingItem() && !input.sneak() && !this.isSprinting()) {
                this.setSprinting(true);
            }
            return;
        }

        super.aiStep();

        if (!this.level().isClientSide) {
            this.setYBodyRot(this.getYRot());
        }
    }

    private boolean isDemonstrationFrozen() {
        MinecraftServer server = this.getServer();
        return server != null && AgentWorldData.get(server).isDemonstrationActive(server);
    }

    private void holdForDemonstration() {
        this.pendingForwardInput = 0.0F;
        this.pendingStrafeInput = 0.0F;
        this.zza = 0.0F;
        this.xxa = 0.0F;
        this.lastInput = InputFrame.IDLE;
        this.setSprinting(false);
        this.setShiftKeyDown(false);
        Vec3 velocity = this.getDeltaMovement();
        this.setDeltaMovement(0.0D, this.onGround() ? 0.0D : velocity.y, 0.0D);
    }

    private void applyLearnedActions(InputFrame input, ServerLevel level) {
        if (input.attack()) {
            this.applyLearnedAttack(level);
        } else {
            this.resetLearnedMining(level);
        }

        if (input.use() && !this.isUsingItem()
                && (this.lastUseActionTick == Long.MIN_VALUE
                || level.getGameTime() - this.lastUseActionTick >= 4L)) {
            this.applyLearnedUse(level);
            this.lastUseActionTick = level.getGameTime();
        }
    }

    private void applyLearnedAttack(ServerLevel level) {
        Vec3 eye = this.getEyePosition();
        Vec3 look = this.getLookAngle();
        Vec3 end = eye.add(look.scale(5.0D));
        HitResult blockHit = level.clip(new ClipContext(
                eye,
                end,
                ClipContext.Block.OUTLINE,
                ClipContext.Fluid.NONE,
                this
        ));
        double reachSquared = blockHit.getType() == HitResult.Type.BLOCK
                ? eye.distanceToSqr(blockHit.getLocation())
                : 25.0D;
        EntityHitResult entityHit = ProjectileUtil.getEntityHitResult(
                this,
                eye,
                end,
                this.getBoundingBox().expandTowards(look.scale(5.0D)).inflate(1.0D),
                candidate -> candidate != this && candidate.isPickable() && !candidate.isSpectator(),
                reachSquared
        );

        if (entityHit != null
                && (blockHit.getType() != HitResult.Type.BLOCK
                || eye.distanceToSqr(entityHit.getLocation()) < eye.distanceToSqr(blockHit.getLocation()))) {
            LOGGER.debug(
                    "[FRIEND_MINING] tick={} result=entity_target entity={} distance={} yaw={} pitch={}",
                    level.getGameTime(),
                    entityHit.getEntity().getType(),
                    round(eye.distanceTo(entityHit.getLocation())),
                    round(this.getYHeadRot()),
                    round(this.getXRot())
            );
            this.resetLearnedMining(level);
            if (this.getAttackStrengthScale(0.5F) >= 0.95F) {
                Entity target = entityHit.getEntity();
                this.swing(InteractionHand.MAIN_HAND);
                this.attack(target);
            }
            return;
        }

        if (!(blockHit instanceof BlockHitResult block)
                || block.getType() != HitResult.Type.BLOCK) {
            if (this.lastMiningDiagnosticTick == Long.MIN_VALUE
                    || level.getGameTime() - this.lastMiningDiagnosticTick >= 20L) {
                LOGGER.debug(
                        "[FRIEND_MINING] tick={} result=no_block_target hitType={} yaw={} pitch={} reach=5.0",
                        level.getGameTime(),
                        blockHit.getType(),
                        round(this.getYHeadRot()),
                        round(this.getXRot())
                );
                this.lastMiningDiagnosticTick = level.getGameTime();
            }
            this.resetLearnedMining(level);
            return;
        }

        BlockPos position = block.getBlockPos();
        BlockState state = level.getBlockState(position);
        if (state.isAir() || state.getDestroySpeed(level, position) < 0.0F) {
            this.resetLearnedMining(level);
            return;
        }

        if (!position.equals(this.activeMiningTarget)) {
            this.resetLearnedMining(level);
            this.activeMiningTarget = position.immutable();
            LOGGER.debug(
                    "[FRIEND_MINING] tick={} result=target_locked pos=({}, {}, {}) block={} tool={} yaw={} pitch={}",
                    level.getGameTime(),
                    position.getX(),
                    position.getY(),
                    position.getZ(),
                    net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(state.getBlock()),
                    net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(this.getMainHandItem().getItem()),
                    round(this.getYHeadRot()),
                    round(this.getXRot())
            );
        }

        if (this.lastMiningSwingTick == Long.MIN_VALUE
                || level.getGameTime() - this.lastMiningSwingTick >= 5L) {
            this.swing(InteractionHand.MAIN_HAND);
            this.lastMiningSwingTick = level.getGameTime();
        }

        float progress = state.getDestroyProgress(this, level, position);
        if (!Float.isFinite(progress) || progress <= 0.0F) {
            if (this.lastMiningDiagnosticTick == Long.MIN_VALUE
                    || level.getGameTime() - this.lastMiningDiagnosticTick >= 20L) {
                LOGGER.debug(
                        "[FRIEND_MINING] tick={} result=zero_progress pos={} block={} hardness={} tool={} yaw={} pitch={}",
                        level.getGameTime(),
                        position,
                        net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(state.getBlock()),
                        round(state.getDestroySpeed(level, position)),
                        net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(this.getMainHandItem().getItem()),
                        round(this.getYHeadRot()),
                        round(this.getXRot())
                );
                this.lastMiningDiagnosticTick = level.getGameTime();
            }
            return;
        }
        this.activeMiningProgress = Math.min(1.0F, this.activeMiningProgress + progress);
        if (this.lastMiningDiagnosticTick == Long.MIN_VALUE
                || level.getGameTime() - this.lastMiningDiagnosticTick >= 20L) {
            LOGGER.debug(
                    "[FRIEND_MINING] tick={} result=progress pos={} block={} perTick={} total={} tool={} yaw={} pitch={}",
                    level.getGameTime(),
                    position,
                    net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(state.getBlock()),
                    round(progress),
                    round(this.activeMiningProgress),
                    net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(this.getMainHandItem().getItem()),
                    round(this.getYHeadRot()),
                    round(this.getXRot())
            );
            this.lastMiningDiagnosticTick = level.getGameTime();
        }
        level.destroyBlockProgress(this.getId(), position,
                Math.max(0, Math.min(9, (int) (this.activeMiningProgress * 10.0F))));

        if (this.activeMiningProgress >= 1.0F) {
            LOGGER.debug(
                    "[FRIEND_MINING] tick={} result=break_complete pos={} block={}",
                    level.getGameTime(),
                    position,
                    net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(state.getBlock())
            );
            this.gameMode.destroyBlock(position);
            level.destroyBlockProgress(this.getId(), position, -1);
            this.activeMiningTarget = null;
            this.activeMiningProgress = 0.0F;
        }
    }

    private void applyLearnedUse(ServerLevel level) {
        Vec3 eye = this.getEyePosition();
        Vec3 end = eye.add(this.getLookAngle().scale(5.0D));
        HitResult hit = level.clip(new ClipContext(
                eye,
                end,
                ClipContext.Block.OUTLINE,
                ClipContext.Fluid.ANY,
                this
        ));
        ItemStack held = this.getMainHandItem();
        if (hit instanceof BlockHitResult blockHit && blockHit.getType() == HitResult.Type.BLOCK) {
            InteractionResult result = this.gameMode.useItemOn(
                    this,
                    level,
                    held,
                    InteractionHand.MAIN_HAND,
                    blockHit
            );
            if (result.consumesAction()) return;
        }
        if (!held.isEmpty()) {
            this.gameMode.useItem(this, level, held, InteractionHand.MAIN_HAND);
        }
    }

    private void resetLearnedMining(ServerLevel level) {
        if (this.activeMiningTarget != null) {
            level.destroyBlockProgress(this.getId(), this.activeMiningTarget, -1);
        }
        this.activeMiningTarget = null;
        this.activeMiningProgress = 0.0F;
        this.lastMiningSwingTick = Long.MIN_VALUE;
    }

    public void traceDiagnostics(long serverTick) {
        if (this.isRemoved() || serverTick == this.lastTraceTick) {
            return;
        }

        String goal = this.lastBrainOutput == null ? "none" : String.valueOf(this.lastBrainOutput.activeGoal());
        String decision = this.lastBrainOutput == null ? "no-brain-output" : this.lastBrainOutput.internalDecision();
        String focus = this.lastBrainOutput == null || this.lastBrainOutput.focusEntityId() == null
                ? "none"
                : this.lastBrainOutput.focusEntityId().toString();
        String signature = goal + "|" + decision + "|" + focus;

        if (!Objects.equals(signature, this.lastDecisionSignature)) {
            LOGGER.info(
                    "[FRIEND_DECISION] name={} tick={} goal={} focus={} waitingForReaction={} reason={} moveTarget={} moveYaw={} inputForward={} inputStrafe={} jump={} sneak={} sprint={} attack={} use={} yaw={} pitch={}",
                    this.getGameProfile().getName(),
                    serverTick,
                    goal,
                    focus,
                    this.lastBrainOutput != null && this.lastBrainOutput.waitingForReaction(),
                    decision,
                    this.lastBrainOutput != null && this.lastBrainOutput.hasMovementTarget(),
                    this.lastBrainOutput == null ? 0.0F : this.lastBrainOutput.movementYaw(),
                    this.lastInput.forward(),
                    this.lastInput.strafe(),
                    this.lastInput.jump(),
                    this.lastInput.sneak(),
                    this.lastInput.sprint(),
                    this.lastInput.attack(),
                    this.lastInput.use(),
                    round(this.getYHeadRot()),
                    round(this.getXRot())
            );
            this.lastDecisionSignature = signature;
        }

        if (this.lastTraceTick != Long.MIN_VALUE && serverTick - this.lastTraceTick < 100L) {
            return;
        }

        Vec3 position = this.position();
        Vec3 velocity = this.getDeltaMovement();
        double moved = this.previousTracePosition == null ? 0.0D : this.previousTracePosition.distanceTo(position);
        boolean tryingToMove = Math.abs(this.lastInput.forward()) > 0.08F
                || Math.abs(this.lastInput.strafe()) > 0.08F;
        String listener = this.friendConnection.getPacketListener() == null
                ? "none"
                : this.friendConnection.getPacketListener().getClass().getSimpleName();

        LOGGER.info(
                "[FRIEND_TRACE] name={} tick={} pos=({},{},{}) velocity=({},{},{}) moved100={} goal={} action={} input=({},{}) jump={} sneakInput={} sprintInput={} attack={} use={} headYaw={} pitch={} sprinting={} grounded={} fallDistance={} noGravity={} noPhysics={} hCollision={} vCollision={} health={} hurtTime={} pickable={} spectator={} connectionOpen={} listener={}",
                this.getGameProfile().getName(),
                serverTick,
                round(position.x),
                round(position.y),
                round(position.z),
                round(velocity.x),
                round(velocity.y),
                round(velocity.z),
                round(moved),
                goal,
                decision,
                round(this.lastInput.forward()),
                round(this.lastInput.strafe()),
                this.lastInput.jump(),
                this.lastInput.sneak(),
                this.lastInput.sprint(),
                this.lastInput.attack(),
                this.lastInput.use(),
                round(this.getYHeadRot()),
                round(this.getXRot()),
                this.isSprinting(),
                this.onGround(),
                round(this.fallDistance),
                this.isNoGravity(),
                this.noPhysics,
                this.horizontalCollision,
                this.verticalCollision,
                round(this.getHealth()),
                this.hurtTime,
                this.canBeCollidedWith(),
                this.isSpectator(),
                this.friendConnection.isConnected(),
                listener
        );

        if (tryingToMove && moved < 0.015D && this.onGround()
                && serverTick - this.lastStallWarningTick >= 80L) {
            LOGGER.warn(
                    "[FRIEND_MOTION_STALLED] name={} tick={} forward={} strafe={} horizontalCollision={} verticalCollision={} pos=({},{},{})",
                    this.getGameProfile().getName(),
                    serverTick,
                    this.lastInput.forward(),
                    this.lastInput.strafe(),
                    this.horizontalCollision,
                    this.verticalCollision,
                    round(position.x),
                    round(position.y),
                    round(position.z)
            );
            this.lastStallWarningTick = serverTick;
        }

        this.previousTracePosition = position;
        this.lastTraceTick = serverTick;

        if (LOGGER.isDebugEnabled() && this.level() instanceof ServerLevel serverLevel) {
            this.lastPerceptionDiagnostics = MinecraftPerception.captureDetailed(this, serverLevel).diagnosticsJson();
            LOGGER.debug("[FRIEND_PERCEPTION_JSON] {}", this.lastPerceptionDiagnostics);
            LOGGER.debug("[FRIEND_COGNITION_JSON] {}", this.brain.cognitionDiagnosticsJson());
            LOGGER.debug("[FRIEND_NEURAL_JSON] {}", this.brain.neuralDiagnosticsJson());
            LOGGER.debug("[FRIEND_TEMPORAL_JSON] {}", this.brain.temporalDiagnosticsJson());
        }
    }

    private static double round(double value) {
        return Math.round(value * 1000.0D) / 1000.0D;
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putUUID("FriendAgentId", this.agentId);
        tag.put("FriendBrain", this.brain.saveState());
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        this.brain = new FriendBrain(this.agentId.getMostSignificantBits());
        if (tag.contains("FriendBrain", Tag.TAG_COMPOUND)) {
            this.brain.loadState(tag.getCompound("FriendBrain"));
        }
        this.loadExternalBehaviorPolicy();
    }

    private void loadExternalBehaviorPolicy() {
        Path file = FMLPaths.CONFIGDIR.get().resolve("friend").resolve("human-policy.bin");
        if (!Files.isRegularFile(file)) return;
        try {
            byte[] bytes = Files.readAllBytes(file);
            if (this.brain.externalPolicyLoaded()
                    && this.brain.externalPolicyHash() == java.util.Arrays.hashCode(bytes)) {
                return;
            }
            boolean loaded = this.brain.loadExternalBehaviorWeights(bytes);
            if (loaded) {
                LOGGER.info("[FRIEND_POLICY] source={} result=external_weights_loaded",
                        file.toAbsolutePath());
            } else {
                LOGGER.warn("[FRIEND_POLICY] source={} result=invalid_format",
                        file.toAbsolutePath());
            }
        } catch (IOException exception) {
            LOGGER.warn("[FRIEND_POLICY] source={} result=read_failed message={}",
                    file.toAbsolutePath(), exception.getMessage());
        }
    }
}
