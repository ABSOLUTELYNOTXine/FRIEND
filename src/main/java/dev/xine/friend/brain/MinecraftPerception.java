package dev.xine.friend.brain;

import com.google.gson.Gson;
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
    private static final Gson GSON = new Gson();
    private static final double PERCEPTION_RADIUS = 38.0D;
    private static final double MAX_VIEW_YAW = 90.0D;
    private static final double MAX_VIEW_PITCH = 60.0D;

    public static PerceptionFrame capture(ServerPlayer self, ServerLevel level) {
        return captureInternal(self, level, false).frame();
    }

    public static CaptureResult captureFast(ServerPlayer self, ServerLevel level) {
        return captureInternal(self, level, false);
    }

    public static CaptureResult captureDetailed(ServerPlayer self, ServerLevel level) {
        return captureInternal(self, level, true);
    }

    private static CaptureResult captureInternal(
            ServerPlayer self,
            ServerLevel level,
            boolean includeDiagnostics
    ) {
        List<EntityObservation> observations = new ArrayList<>();
        StringBuilder diagnostic = includeDiagnostics ? new StringBuilder(8192) : null;
        Vec3 selfVelocity = self.getDeltaMovement();
        String biomeId = level.getBiome(self.blockPosition()).unwrapKey()
                .map(key -> key.location().toString())
                .orElse("unknown");
        if (diagnostic != null) {
            diagnostic.append("{\"tick\":").append(level.getGameTime())
                    .append(",\"observer\":{\"x\":").append(number(self.getX()))
                    .append(",\"y\":").append(number(self.getY()))
                    .append(",\"z\":").append(number(self.getZ()))
                    .append(",\"headYaw\":").append(number(self.getYHeadRot()))
                    .append(",\"bodyYaw\":").append(number(self.getYRot()))
                    .append(",\"pitch\":").append(number(self.getXRot()))
                    .append(",\"velocity\":[")
                    .append(number(selfVelocity.x)).append(',')
                    .append(number(selfVelocity.y)).append(',')
                    .append(number(selfVelocity.z)).append(']')
                    .append(",\"health\":").append(number(self.getHealth()))
                    .append(",\"maxHealth\":").append(number(self.getMaxHealth()))
                    .append(",\"food\":").append(self.getFoodData().getFoodLevel())
                    .append(",\"armor\":").append(self.getArmorValue())
                    .append(",\"onGround\":").append(self.onGround())
                    .append(",\"inWater\":").append(self.isInWater())
                    .append(",\"dimension\":").append(GSON.toJson(level.dimension().location().toString()))
                    .append(",\"biome\":").append(GSON.toJson(biomeId))
                    .append(",\"maxYawDifference\":").append(number(MAX_VIEW_YAW))
                    .append(",\"maxPitchDifference\":").append(number(MAX_VIEW_PITCH))
                    .append("},\"candidates\":[");
        }
        boolean firstCandidate = true;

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

            boolean horizontalInView = yawDifference <= MAX_VIEW_YAW;
            boolean verticalInView = pitchDifference <= MAX_VIEW_PITCH;
            boolean lineOfSight = self.hasLineOfSight(entity);
            boolean visible = horizontalInView && verticalInView && lineOfSight;
            boolean playerCandidate = entity instanceof Player;
            String rejection = !horizontalInView ? "outside_horizontal_fov"
                    : !verticalInView ? "outside_vertical_fov"
                    : !lineOfSight ? "line_of_sight_blocked"
                    : "visible";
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

            if (visible || kind == EntityKind.HOSTILE) {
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
                        visible,
                        peripheral,
                        lookingAtSelf,
                        level.getGameTime()
                ));
            }

            if (diagnostic != null && (visible || playerCandidate || kind == EntityKind.HOSTILE)) {
                if (!firstCandidate) diagnostic.append(',');
                firstCandidate = false;
                diagnostic.append("{\"id\":").append(GSON.toJson(entity.getUUID().toString()))
                        .append(",\"name\":").append(GSON.toJson(entity.getName().getString()))
                        .append(",\"type\":").append(GSON.toJson(BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).toString()))
                        .append(",\"kind\":").append(GSON.toJson(kind.name()))
                        .append(",\"visible\":").append(visible)
                        .append(",\"reason\":").append(GSON.toJson(rejection))
                        .append(",\"distance\":").append(number(entity.distanceTo(self)))
                        .append(",\"yawToTarget\":").append(number(targetYaw))
                        .append(",\"yawDifference\":").append(number(yawDifference))
                        .append(",\"pitchToTarget\":").append(number(targetPitch))
                        .append(",\"pitchDifference\":").append(number(pitchDifference))
                        .append(",\"horizontalInView\":").append(horizontalInView)
                        .append(",\"verticalInView\":").append(verticalInView)
                        .append(",\"lineOfSight\":").append(lineOfSight)
                        .append(",\"peripheral\":").append(peripheral)
                        .append(",\"lookingAtFriend\":").append(lookingAtSelf)
                        .append(",\"velocity\":[")
                        .append(number(entity.getDeltaMovement().x)).append(',')
                        .append(number(entity.getDeltaMovement().y)).append(',')
                        .append(number(entity.getDeltaMovement().z)).append("]}");
            }
        }
        List<BlockObservation> blockObservations = captureVisibleBlocks(self, level);
        if (diagnostic != null) {
            diagnostic.append("],\"blocks\":[");
            for (int i = 0; i < blockObservations.size(); i++) {
                BlockObservation block = blockObservations.get(i);
                if (i > 0) diagnostic.append(',');
                diagnostic.append("{\"id\":").append(GSON.toJson(block.blockId()))
                        .append(",\"position\":[")
                        .append(BlockPos.getX(block.packedPosition())).append(',')
                        .append(BlockPos.getY(block.packedPosition())).append(',')
                        .append(BlockPos.getZ(block.packedPosition())).append(']')
                        .append(",\"distance\":").append(number(block.distance()))
                        .append(",\"observedAtTick\":").append(block.observedAtTick())
                        .append('}');
            }
            diagnostic.append("],\"environment\":{\"dayTime\":").append(level.getDayTime())
                    .append(",\"raining\":").append(level.isRaining())
                    .append(",\"thundering\":").append(level.isThundering())
                    .append("}}");
        }

        PerceptionFrame frame = new PerceptionFrame(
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
        return new CaptureResult(frame, diagnostic == null ? "" : diagnostic.toString());
    }

    static boolean passesViewCone(double yawDifference, double pitchDifference, boolean lineOfSight) {
        return lineOfSight && yawDifference <= MAX_VIEW_YAW && pitchDifference <= MAX_VIEW_PITCH;
    }

    private static String number(double value) {
        return Double.isFinite(value) ? Double.toString(value) : "null";
    }

    public record CaptureResult(PerceptionFrame frame, String diagnosticsJson) {
    }

    private static List<BlockObservation> captureVisibleBlocks(
            ServerPlayer self,
            ServerLevel level
    ) {
        Vec3 eye = self.getEyePosition();
        float[][] rayOffsets = {
                {0.0F, 0.0F},
                {-15.0F, 0.0F},
                {15.0F, 0.0F},
                {-30.0F, 0.0F},
                {30.0F, 0.0F},
                {-45.0F, 0.0F},
                {45.0F, 0.0F},
                {-60.0F, 0.0F},
                {60.0F, 0.0F},
                {-75.0F, 0.0F},
                {75.0F, 0.0F},
                {0.0F, -18.0F},
                {0.0F, 18.0F},
                {-30.0F, -18.0F},
                {30.0F, -18.0F},
                {-30.0F, 18.0F},
                {30.0F, 18.0F}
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
