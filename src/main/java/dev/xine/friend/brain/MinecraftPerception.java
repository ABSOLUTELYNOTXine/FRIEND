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
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

public final class MinecraftPerception {
    private static final Gson GSON = new Gson();
    private static final double PERCEPTION_RADIUS = 38.0D;
    private static final double MAX_VIEW_YAW = 90.0D;
    private static final double MAX_VIEW_PITCH = 60.0D;
    private static final double BLOCK_RAY_DISTANCE = 24.0D;
    private static final float[] RAY_YAW_OFFSETS = {
            -72.0F, -54.0F, -36.0F, -18.0F, 0.0F, 18.0F, 36.0F, 54.0F, 72.0F
    };
    private static final float[] RAY_PITCH_OFFSETS = {
            -45.0F, -30.0F, -15.0F, 0.0F, 15.0F, 30.0F, 45.0F
    };

    public static PerceptionFrame capture(ServerPlayer self, ServerLevel level) {
        return captureInternal(self, level, false, Float.NaN, Float.NaN).frame();
    }

    public static CaptureResult captureFast(ServerPlayer self, ServerLevel level) {
        return captureInternal(self, level, false, Float.NaN, Float.NaN);
    }

    public static CaptureResult captureDetailed(ServerPlayer self, ServerLevel level) {
        return captureInternal(self, level, true, Float.NaN, Float.NaN);
    }

    public static CaptureResult captureDetailed(
            ServerPlayer self,
            ServerLevel level,
            float cameraYaw,
            float cameraPitch
    ) {
        return captureInternal(self, level, true, cameraYaw, cameraPitch);
    }

    private static CaptureResult captureInternal(
            ServerPlayer self,
            ServerLevel level,
            boolean includeDiagnostics,
            float requestedCameraYaw,
            float requestedCameraPitch
    ) {
        float cameraYaw = Float.isFinite(requestedCameraYaw)
                ? Mth.wrapDegrees(requestedCameraYaw)
                : self.getYHeadRot();
        float cameraPitch = Float.isFinite(requestedCameraPitch)
                ? Mth.clamp(requestedCameraPitch, -90.0F, 90.0F)
                : self.getXRot();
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
                    .append(",\"cameraYaw\":").append(number(cameraYaw))
                    .append(",\"cameraPitch\":").append(number(cameraPitch))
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
                candidate -> candidate != self
                        && candidate.isAlive()
                        && (!(candidate instanceof Player player) || !isIgnoredPlayer(player))
        )) {
            double dx = entity.getX() - self.getX();
            double dz = entity.getZ() - self.getZ();
            double horizontalDistance = Math.max(0.001D, Math.sqrt(dx * dx + dz * dz));
            float targetYaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
            double yawDifference = Math.abs(Mth.wrapDegrees(targetYaw - cameraYaw));

            double verticalDifference = entity.getY() + entity.getEyeHeight() * 0.75D
                    - (self.getY() + self.getEyeHeight());
            float targetPitch = (float) -Math.toDegrees(Math.atan2(verticalDifference, horizontalDistance));
            double pitchDifference = Math.abs(Mth.wrapDegrees(targetPitch - cameraPitch));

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

            String itemId = "";
            int itemCount = 0;
            if (entity instanceof ItemEntity itemEntity) {
                ItemStack stack = itemEntity.getItem();
                if (!stack.isEmpty()) {
                    itemId = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
                    itemCount = stack.getCount();
                }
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
                        level.getGameTime(),
                        itemId,
                        itemCount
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
                        .append(",\"itemId\":").append(GSON.toJson(itemId))
                        .append(",\"itemCount\":").append(itemCount)
                        .append(",\"velocity\":[")
                        .append(number(entity.getDeltaMovement().x)).append(',')
                        .append(number(entity.getDeltaMovement().y)).append(',')
                        .append(number(entity.getDeltaMovement().z)).append("]}");
            }
        }
        List<BlockObservation> blockObservations = captureVisibleBlocks(self, level, cameraYaw, cameraPitch);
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
                        .append(",\"yawOffset\":").append(number(block.yawOffset()))
                        .append(",\"pitchOffset\":").append(number(block.pitchOffset()))
                        .append(",\"centerRay\":").append(block.centerRay())
                        .append(",\"hit\":").append(block.hit())
                        .append(",\"face\":[").append(block.faceX()).append(',')
                        .append(block.faceY()).append(',').append(block.faceZ()).append(']')
                        .append(",\"destroySpeed\":").append(number(block.destroySpeed()))
                        .append(",\"requiresCorrectTool\":").append(block.requiresCorrectTool())
                        .append(",\"solid\":").append(block.solid())
                        .append(",\"fluid\":").append(block.fluid())
                        .append(",\"blockLight\":").append(block.blockLight())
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
                        cameraYaw,
                        cameraPitch,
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

    static boolean isIgnoredPlayer(Player player) {
        return player != null && shouldIgnorePlayerMode(player.isCreative(), player.isSpectator());
    }

    static boolean shouldIgnorePlayerMode(boolean creative, boolean spectator) {
        return creative || spectator;
    }

    private static String number(double value) {
        return Double.isFinite(value) ? Double.toString(value) : "null";
    }

    public record CaptureResult(PerceptionFrame frame, String diagnosticsJson) {
    }

    private static List<BlockObservation> captureVisibleBlocks(
            ServerPlayer self,
            ServerLevel level,
            float cameraYaw,
            float cameraPitch
    ) {
        Vec3 eye = self.getEyePosition();
        List<BlockObservation> observations = new ArrayList<>(
                RAY_YAW_OFFSETS.length * RAY_PITCH_OFFSETS.length
        );
        long observedAtTick = level.getGameTime();

        for (float pitchOffset : RAY_PITCH_OFFSETS) {
            for (float yawOffset : RAY_YAW_OFFSETS) {
                Vec3 direction = viewVector(
                        cameraYaw + yawOffset,
                        Mth.clamp(cameraPitch + pitchOffset, -90.0F, 90.0F)
                );
                Vec3 end = eye.add(direction.scale(BLOCK_RAY_DISTANCE));
                HitResult hit = level.clip(new ClipContext(
                        eye,
                        end,
                        ClipContext.Block.OUTLINE,
                        ClipContext.Fluid.ANY,
                        self
                ));

                boolean hitBlock = hit instanceof BlockHitResult blockHit
                        && hit.getType() == HitResult.Type.BLOCK;
                if (!hitBlock) {
                    observations.add(new BlockObservation(
                            0L,
                            "minecraft:air",
                            BLOCK_RAY_DISTANCE,
                            observedAtTick,
                            yawOffset,
                            pitchOffset,
                            0,
                            0,
                            0,
                            yawOffset == 0.0F && pitchOffset == 0.0F,
                            false,
                            0.0F,
                            false,
                            false,
                            false,
                            0
                    ));
                    continue;
                }

                BlockHitResult blockHit = (BlockHitResult) hit;
                BlockPos position = blockHit.getBlockPos();
                var state = level.getBlockState(position);
                if (state.isAir()) {
                    observations.add(new BlockObservation(
                            0L,
                            "minecraft:air",
                            BLOCK_RAY_DISTANCE,
                            observedAtTick,
                            yawOffset,
                            pitchOffset,
                            0,
                            0,
                            0,
                            yawOffset == 0.0F && pitchOffset == 0.0F,
                            false,
                            0.0F,
                            false,
                            false,
                            false,
                            0
                    ));
                    continue;
                }

                var face = blockHit.getDirection();
                observations.add(new BlockObservation(
                        position.asLong(),
                        BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString(),
                        eye.distanceTo(blockHit.getLocation()),
                        observedAtTick,
                        yawOffset,
                        pitchOffset,
                        face.getStepX(),
                        face.getStepY(),
                        face.getStepZ(),
                        yawOffset == 0.0F && pitchOffset == 0.0F,
                        true,
                        state.getDestroySpeed(level, position),
                        state.requiresCorrectToolForDrops(),
                        !state.getCollisionShape(level, position).isEmpty(),
                        !state.getFluidState().isEmpty(),
                        level.getBrightness(LightLayer.BLOCK, position)
                ));
            }
        }

        return List.copyOf(observations);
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
