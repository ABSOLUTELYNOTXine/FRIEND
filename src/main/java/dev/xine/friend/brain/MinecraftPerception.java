package dev.xine.friend.brain;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class MinecraftPerception {
    private static final double PERCEPTION_RADIUS = 38.0D;

    public static PerceptionFrame capture(ServerPlayer self, ServerLevel level) {
        List<EntityObservation> observations = new ArrayList<>();
        for (Entity entity : level.getEntitiesOfClass(
                Entity.class,
                self.getBoundingBox().inflate(PERCEPTION_RADIUS),
                candidate -> candidate != self && candidate.isAlive()
        )) {
            double dx = entity.getX() - self.getX();
            double dz = entity.getZ() - self.getZ();
            double horizontalDistance = Math.max(0.001D, Math.sqrt(dx * dx + dz * dz));
            float targetYaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
            double yawDifference = Math.abs(Mth.wrapDegrees(targetYaw - self.getYHeadRot()));

            double verticalDifference = entity.getY() + entity.getEyeHeight() * 0.75D
                    - (self.getY() + self.getEyeHeight());
            float targetPitch = (float) -Math.toDegrees(Math.atan2(verticalDifference, horizontalDistance));
            double pitchDifference = Math.abs(Mth.wrapDegrees(targetPitch - self.getXRot()));

            if (yawDifference > 105.0D || pitchDifference > 65.0D || !self.hasLineOfSight(entity)) {
                continue;
            }
            boolean peripheral = yawDifference > 55.0D || pitchDifference > 40.0D;

            EntityKind kind;
            if (entity instanceof Player) {
                kind = EntityKind.PLAYER;
            } else if (entity instanceof Monster) {
                kind = EntityKind.HOSTILE;
            } else if (entity instanceof Animal) {
                kind = EntityKind.PASSIVE;
            } else {
                kind = EntityKind.OTHER;
            }

            boolean lookingAtSelf = false;
            if (entity instanceof Player observingPlayer) {
                Vec3 directionToSelf = self.getEyePosition()
                        .subtract(observingPlayer.getEyePosition())
                        .normalize();
                lookingAtSelf = observingPlayer.getLookAngle().dot(directionToSelf) > 0.86D;
            }

            observations.add(new EntityObservation(
                    entity.getUUID(),
                    BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).toString(),
                    entity.getName().getString(),
                    kind,
                    new WorldVector(entity.getX(), entity.getY(), entity.getZ()),
                    new WorldVector(
                            entity.getDeltaMovement().x,
                            entity.getDeltaMovement().y,
                            entity.getDeltaMovement().z
                    ),
                    entity.distanceTo(self),
                    true,
                    peripheral,
                    lookingAtSelf,
                    level.getGameTime()
            ));
        }

        List<BlockObservation> blockObservations = captureVisibleBlocks(self, level);
        return new PerceptionFrame(
                level.getGameTime(),
                new SelfState(
                        new WorldVector(self.getX(), self.getY(), self.getZ()),
                        self.getYRot(),
                        self.getXRot(),
                        self.getHealth(),
                        self.getMaxHealth(),
                        self.onGround(),
                        self.isInWater(),
                        level.dimension().location().toString()
                ),
                observations,
                blockObservations,
                new EnvironmentState(level.getDayTime(), level.isRaining(), level.isThundering())
        );
    }

    private static List<BlockObservation> captureVisibleBlocks(
            ServerPlayer self,
            ServerLevel level
    ) {
        Vec3 eye = self.getEyePosition();
        float[][] rayOffsets = {
                {0.0F, 0.0F},
                {-22.0F, 0.0F},
                {22.0F, 0.0F},
                {-45.0F, 5.0F},
                {45.0F, 5.0F},
                {-68.0F, 0.0F},
                {68.0F, 0.0F},
                {0.0F, -18.0F}
        };
        Map<Long, BlockObservation> observed = new LinkedHashMap<>();

        for (float[] offset : rayOffsets) {
            Vec3 direction = viewVector(
                    self.getYHeadRot() + offset[0],
                    self.getXRot() + offset[1]
            );
            Vec3 end = eye.add(direction.scale(12.0D));
            HitResult hit = level.clip(new ClipContext(
                    eye,
                    end,
                    ClipContext.Block.COLLIDER,
                    ClipContext.Fluid.NONE,
                    self
            ));

            if (!(hit instanceof BlockHitResult blockHit) || hit.getType() != HitResult.Type.BLOCK) {
                continue;
            }

            BlockPos position = blockHit.getBlockPos();
            var state = level.getBlockState(position);
            if (state.isAir()) {
                continue;
            }

            long packedPosition = position.asLong();
            observed.putIfAbsent(packedPosition, new BlockObservation(
                    packedPosition,
                    BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString(),
                    eye.distanceTo(blockHit.getLocation()),
                    level.getGameTime()
            ));
        }

        return List.copyOf(observed.values());
    }

    private static Vec3 viewVector(float yaw, float pitch) {
        float yawRadians = -yaw * Mth.DEG_TO_RAD - (float) Math.PI;
        float pitchRadians = -pitch * Mth.DEG_TO_RAD;
        float horizontalScale = -Mth.cos(pitchRadians);
        return new Vec3(
                Mth.sin(yawRadians) * horizontalScale,
                Mth.sin(pitchRadians),
                Mth.cos(yawRadians) * horizontalScale
        );
    }

    private MinecraftPerception() {
    }
}
