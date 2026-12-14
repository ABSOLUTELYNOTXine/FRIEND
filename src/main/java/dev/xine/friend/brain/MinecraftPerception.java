package dev.xine.friend.brain;

import dev.xine.friend.entity.SilentPlayerEntity;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;

import java.util.ArrayList;
import java.util.List;

public final class MinecraftPerception {
    private static final double PERCEPTION_RADIUS = 24.0D;

    public static PerceptionFrame capture(SilentPlayerEntity self, ServerLevel level) {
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
                    level.getGameTime()
            ));
        }

        return new PerceptionFrame(
                level.getGameTime(),
                new SelfState(
                        new WorldVector(self.getX(), self.getY(), self.getZ()),
                        self.getYHeadRot(),
                        self.getXRot(),
                        self.getHealth(),
                        self.getMaxHealth(),
                        self.onGround(),
                        self.isInWater(),
                        level.dimension().location().toString()
                ),
                observations,
                new EnvironmentState(level.getDayTime(), level.isRaining(), level.isThundering())
        );
    }

    private MinecraftPerception() {
    }
}
