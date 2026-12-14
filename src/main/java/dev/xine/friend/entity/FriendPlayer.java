package dev.xine.friend.entity;

import com.mojang.authlib.GameProfile;
import dev.xine.friend.brain.BrainOutput;
import dev.xine.friend.brain.FriendBrain;
import dev.xine.friend.brain.MinecraftPerception;
import dev.xine.friend.motor.InputFrame;
import dev.xine.friend.motor.PlayerMotor;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.util.UUID;

public final class FriendPlayer extends ServerPlayer {
    private final PlayerMotor playerMotor = new PlayerMotor();
    private final UUID agentId;
    private FriendBrain brain;
    private boolean jumpWasPressed;

    public FriendPlayer(MinecraftServer server, ServerLevel level, GameProfile profile) {
        super(server, level, profile);
        this.agentId = profile.getId();
        this.brain = new FriendBrain(this.agentId.getMostSignificantBits());
        this.setInvulnerable(false);
        this.setPersistenceRequired();
    }

    public UUID getAgentId() {
        return this.agentId;
    }

    @Override
    public void aiStep() {
        if (!this.level().isClientSide && this.level() instanceof ServerLevel serverLevel) {
            BrainOutput brainOutput = this.brain.tick(MinecraftPerception.capture(this, serverLevel));
            InputFrame input = brainOutput.inputFrame();

            if (brainOutput.hasLookTarget()) {
                this.playerMotor.setLookTarget(brainOutput.lookYaw(), brainOutput.lookPitch());
            }
            if (brainOutput.hasMovementTarget()) {
                this.playerMotor.setMovementTarget(brainOutput.movementYaw());
            }

            PlayerMotor.Output output = this.playerMotor.tick(
                    this.getYHeadRot(),
                    this.getYRot(),
                    this.getXRot(),
                    input,
                    1.0F / 20.0F
            );

            this.zza = output.forwardInput();
            this.xxa = output.strafeInput();
            this.setYRot(output.bodyYaw());
            this.setYHeadRot(output.cameraYaw());
            this.setYBodyRot(output.bodyYaw());
            this.setXRot(output.pitch());
            this.setSprinting(input.sprint());
            this.setShiftKeyDown(input.sneak());

            if (input.jump() && !this.jumpWasPressed && this.onGround()) {
                this.jumpFromGround();
            }
            this.jumpWasPressed = input.jump();
        }

        super.aiStep();

        if (!this.level().isClientSide) {
            this.setYBodyRot(this.getYRot());
        }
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
    }
}
