package dev.xine.friend.entity;

import dev.xine.friend.brain.BrainOutput;
import dev.xine.friend.brain.FriendBrain;
import dev.xine.friend.brain.MinecraftPerception;
import dev.xine.friend.motor.InputFrame;
import dev.xine.friend.motor.PlayerMotor;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import java.util.UUID;

public final class SilentPlayerEntity extends PathfinderMob {
    private final PlayerMotor playerMotor = new PlayerMotor();
    private InputFrame inputFrame = InputFrame.IDLE;
    private FriendBrain brain;
    private boolean jumpWasPressed;
    private boolean externalInputActive;
    private UUID agentId;

    public SilentPlayerEntity(EntityType<? extends PathfinderMob> entityType, Level level) {
        super(entityType, level);
        this.agentId = UUID.randomUUID();
        this.brain = new FriendBrain(this.agentId.getMostSignificantBits());
        this.setCustomName(Component.literal("Steve"));
        this.setCustomNameVisible(false);
        this.setPersistenceRequired();
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Mob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 20.0D)
                .add(Attributes.MOVEMENT_SPEED, 0.1D)
                .add(Attributes.KNOCKBACK_RESISTANCE, 0.0D);
    }

    public void setAgentId(UUID agentId) {
        this.agentId = agentId;
        this.brain = new FriendBrain(agentId.getMostSignificantBits());
    }

    public UUID getAgentId() {
        return agentId;
    }

    public void submitInput(InputFrame inputFrame) {
        this.inputFrame = inputFrame == null ? InputFrame.IDLE : inputFrame;
        this.externalInputActive = true;
    }

    public void resumeAutonomy() {
        this.externalInputActive = false;
        this.inputFrame = InputFrame.IDLE;
    }

    @Override
    protected void registerGoals() {
    }

    @Override
    public void aiStep() {
        PlayerMotor.Output output = null;
        InputFrame frame = this.inputFrame;

        if (!this.level().isClientSide) {
            if (!this.externalInputActive && this.level() instanceof ServerLevel serverLevel) {
                BrainOutput brainOutput = this.brain.tick(MinecraftPerception.capture(this, serverLevel));
                frame = brainOutput.inputFrame();
                this.inputFrame = frame;
                if (brainOutput.hasLookTarget()) {
                    this.playerMotor.setLookTarget(brainOutput.lookYaw(), brainOutput.lookPitch());
                }
            }

            output = this.playerMotor.tick(
                    this.getYHeadRot(),
                    this.getYRot(),
                    this.getXRot(),
                    frame,
                    1.0F / 20.0F
            );

            this.setYRot(output.cameraYaw());
            this.setYHeadRot(output.cameraYaw());
            this.setSprinting(frame.sprint());
            this.setShiftKeyDown(frame.sneak());

            if (frame.jump() && !this.jumpWasPressed && this.onGround()) {
                this.jumpFromGround();
            }

            this.jumpWasPressed = frame.jump();
        }

        super.aiStep();

        if (!this.level().isClientSide && output != null) {
            this.inputFrame = frame.withoutMouseDeltas();
            this.setYRot(output.cameraYaw());
            this.setYHeadRot(output.cameraYaw());
            this.setYBodyRot(output.bodyYaw());
            this.setXRot(output.pitch());
        }
    }

    @Override
    public void travel(Vec3 travelVector) {
        if (!this.level().isClientSide) {
            super.travel(new Vec3(this.inputFrame.strafe(), 0.0D, this.inputFrame.forward()));
            return;
        }
        super.travel(travelVector);
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        if (this.agentId != null) {
            tag.putUUID("FriendAgentId", this.agentId);
        }
        tag.put("FriendBrain", this.brain.saveState());
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        if (tag.hasUUID("FriendAgentId")) {
            this.agentId = tag.getUUID("FriendAgentId");
        }
        this.brain = new FriendBrain(this.agentId.getMostSignificantBits());
        if (tag.contains("FriendBrain", Tag.TAG_COMPOUND)) {
            this.brain.loadState(tag.getCompound("FriendBrain"));
        }
    }
}
