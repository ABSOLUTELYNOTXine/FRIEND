package dev.xine.friend.brain;

import dev.xine.friend.entity.SilentPlayerEntity;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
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
            if (!self.hasLineOfSight(entity)) {
                continue;
            }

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
