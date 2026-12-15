package dev.xine.friend.brain;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;

public final class ThreatEscapeController {
    private static final long MINIMUM_ESCAPE_TICKS = 50L;
    private static final long DAMAGE_ESCAPE_TICKS = 80L;
    private static final long DAMAGE_DIRECTION_MEMORY_TICKS = 100L;
    private static final double NORMAL_THREAT_RANGE = 14.0D;
    private static final double LOW_HEALTH_THREAT_RANGE = 20.0D;
    private static final int HEADING_SECTORS = 24;

    private long escapeUntilTick = Long.MIN_VALUE;
    private long lastDamageTick = Long.MIN_VALUE;
    private WorldVector lastDamageSource;
    private float lastHeadingYaw = Float.NaN;
    private int lastThreatCount;
    private double lastThreatPressure;

    public void recordDamage(WorldVector attackerPosition, long gameTick) {
        if (attackerPosition == null) {
            return;
        }

        this.lastDamageSource = attackerPosition;
        this.lastDamageTick = gameTick;
        this.escapeUntilTick = Math.max(
                this.escapeUntilTick,
                gameTick + DAMAGE_ESCAPE_TICKS
        );
    }

    public Optional<Decision> update(PerceptionFrame frame, ServerPlayer actor) {
        if (frame == null) {
            return Optional.empty();
        }

        double threatRange = frame.self().healthRatio() <= 0.35F
                ? LOW_HEALTH_THREAT_RANGE
                : NORMAL_THREAT_RANGE;
        List<EntityObservation> threats = frame.entities().stream()
                .filter(entity -> entity.visible()
                        && entity.kind() == EntityKind.HOSTILE
                        && entity.distance() <= threatRange)
                .sorted(Comparator.comparingDouble(EntityObservation::distance))
                .toList();

        if (!threats.isEmpty()) {
            this.escapeUntilTick = Math.max(
                    this.escapeUntilTick,
                    frame.gameTick() + MINIMUM_ESCAPE_TICKS
            );
        }

        if (frame.self().healthRatio() <= 0.20F) {
            this.escapeUntilTick = Math.max(
                    this.escapeUntilTick,
                    frame.gameTick() + MINIMUM_ESCAPE_TICKS
            );
        }

        if (frame.gameTick() > this.escapeUntilTick) {
            this.lastThreatCount = 0;
            this.lastThreatPressure = 0.0D;
            return Optional.empty();
        }

        WorldVector away = WorldVector.ZERO;
        double pressure = 0.0D;
        for (EntityObservation threat : threats) {
            WorldVector fromThreat = frame.self().position()
                    .subtract(threat.position())
                    .normalizeHorizontal();
            double distanceWeight = 1.0D / (1.0D + threat.distance() * 0.12D);
            double closingSpeed = Math.max(
                    0.0D,
                    threat.velocity().x() * fromThreat.x()
                            + threat.velocity().z() * fromThreat.z()
            );
            double weight = distanceWeight * (1.0D + Math.min(1.2D, closingSpeed * 2.0D));
            away = away.add(fromThreat.scale(weight));
            pressure += weight;
        }

        if (this.lastDamageSource != null
                && frame.gameTick() >= this.lastDamageTick
                && frame.gameTick() - this.lastDamageTick <= DAMAGE_DIRECTION_MEMORY_TICKS) {
            WorldVector damageDirection = frame.self().position()
                    .subtract(this.lastDamageSource)
                    .normalizeHorizontal();
            away = away.add(damageDirection.scale(1.5D));
        }

        if (away.horizontalLength() < 0.001D && actor != null) {
            var velocity = actor.getDeltaMovement();
            away = new WorldVector(velocity.x, 0.0D, velocity.z).normalizeHorizontal();
        }

        float heading = this.chooseHeading(frame, actor, threats, away);
        this.lastHeadingYaw = heading;
        this.lastThreatCount = threats.size();
        this.lastThreatPressure = pressure;
        return Optional.of(new Decision(heading, threats.size(), pressure));
    }

    public MotorCommand toCommand(PerceptionFrame frame, Decision decision) {
        boolean sprint = frame.self().onGround() && !frame.self().inWater();
        return new MotorCommand(
                1.0F,
                0.0F,
                false,
                false,
                sprint,
                false,
                0.0F,
                0.0F,
                null,
                "Escaping danger along the clearest route",
                true,
                decision.heading()
        );
    }

    private float chooseHeading(
            PerceptionFrame frame,
            ServerPlayer actor,
            List<EntityObservation> threats,
            WorldVector away
    ) {
        WorldVector preferred = away.normalizeHorizontal();
        if (preferred.horizontalLength() < 0.001D && Float.isFinite(this.lastHeadingYaw)) {
            preferred = directionForYaw(this.lastHeadingYaw);
        }
        if (preferred.horizontalLength() < 0.001D) {
            preferred = directionForYaw(frame.self().yaw());
        }

        WorldVector previous = Float.isFinite(this.lastHeadingYaw)
                ? directionForYaw(this.lastHeadingYaw)
                : preferred;
        double bestScore = Double.NEGATIVE_INFINITY;
        float bestYaw = frame.self().yaw();

        for (int sector = 0; sector < HEADING_SECTORS; sector++) {
            float yaw = wrapDegrees(frame.self().yaw() + sector * (360.0F / HEADING_SECTORS));
            WorldVector direction = directionForYaw(yaw);
            double score = (direction.x() * preferred.x() + direction.z() * preferred.z()) * 5.0D;
            WorldVector destination = frame.self().position().add(direction.scale(6.0D));

            for (EntityObservation threat : threats) {
                WorldVector predictedThreat = threat.position().add(threat.velocity().scale(6.0D));
                double currentDistance = frame.self().position().distanceTo(threat.position());
                double futureDistance = destination.distanceTo(predictedThreat);
                double weight = 1.0D / (1.0D + threat.distance() * 0.12D);
                score += Math.max(-6.0D, Math.min(6.0D, futureDistance - currentDistance))
                        * 0.22D * weight;
            }

            if (this.lastDamageSource != null
                    && frame.gameTick() >= this.lastDamageTick
                    && frame.gameTick() - this.lastDamageTick <= DAMAGE_DIRECTION_MEMORY_TICKS) {
                double currentDamageDistance = frame.self().position().distanceTo(this.lastDamageSource);
                double futureDamageDistance = destination.distanceTo(this.lastDamageSource);
                score += (futureDamageDistance - currentDamageDistance) * 0.28D;
            }

            score += (direction.x() * previous.x() + direction.z() * previous.z()) * 0.65D;
            score -= observedObstaclePenalty(frame, direction);
            if (actor != null) {
                score -= worldPathPenalty(frame, actor, direction);
            }

            if (score > bestScore) {
                bestScore = score;
                bestYaw = yaw;
            }
        }

        return wrapDegrees(bestYaw);
    }

    private static double observedObstaclePenalty(PerceptionFrame frame, WorldVector direction) {
        double penalty = 0.0D;
        double rightX = direction.z();
        double rightZ = -direction.x();
        for (BlockObservation block : frame.blocks()) {
            BlockPos position = BlockPos.of(block.packedPosition());
            double verticalDifference = Math.abs(
                    position.getY() + 0.5D - (frame.self().position().y() + 0.9D)
            );
            if (verticalDifference > 1.8D) {
                continue;
            }

            double dx = position.getX() + 0.5D - frame.self().position().x();
            double dz = position.getZ() + 0.5D - frame.self().position().z();
            double forward = dx * direction.x() + dz * direction.z();
            double lateral = Math.abs(dx * rightX + dz * rightZ);
            if (forward > 0.2D && forward < 4.5D && lateral < 1.0D) {
                penalty += (1.0D - forward / 4.5D) * (1.0D - lateral) * 1.8D;
            }
        }
        return penalty;
    }

    private static double worldPathPenalty(
            PerceptionFrame frame,
            ServerPlayer actor,
            WorldVector direction
    ) {
        Level level = actor.level();
        AABB bounds = actor.getBoundingBox();
        double penalty = 0.0D;
        double[] samples = {0.9D, 1.8D, 2.8D, 3.8D};

        for (double distance : samples) {
            double dx = direction.x() * distance;
            double dz = direction.z() * distance;
            AABB futureBounds = bounds.move(dx, 0.0D, dz);
            if (!level.noCollision(actor, futureBounds)) {
                penalty += (4.6D - distance) * 0.75D;
            }

            if (!frame.self().inWater()) {
                BlockPos support = BlockPos.containing(
                        actor.getX() + dx,
                        actor.getY() - 0.08D,
                        actor.getZ() + dz
                );
                if (level.getBlockState(support).getCollisionShape(level, support).isEmpty()) {
                    penalty += 0.95D;
                }
            }
        }

        return penalty;
    }

    static WorldVector directionForYaw(float yaw) {
        double radians = Math.toRadians(yaw);
        return new WorldVector(-Math.sin(radians), 0.0D, Math.cos(radians));
    }

    private static float wrapDegrees(float value) {
        float wrapped = value % 360.0F;
        if (wrapped >= 180.0F) {
            wrapped -= 360.0F;
        }
        if (wrapped < -180.0F) {
            wrapped += 360.0F;
        }
        return wrapped;
    }

    public CompoundTag saveState() {
        CompoundTag tag = new CompoundTag();
        tag.putLong("EscapeUntilTick", this.escapeUntilTick);
        tag.putLong("LastDamageTick", this.lastDamageTick);
        tag.putInt("LastThreatCount", this.lastThreatCount);
        tag.putDouble("LastThreatPressure", this.lastThreatPressure);
        if (this.lastDamageSource != null) {
            tag.putBoolean("HasDamageSource", true);
            tag.putDouble("DamageSourceX", this.lastDamageSource.x());
            tag.putDouble("DamageSourceY", this.lastDamageSource.y());
            tag.putDouble("DamageSourceZ", this.lastDamageSource.z());
        }
        if (Float.isFinite(this.lastHeadingYaw)) {
            tag.putBoolean("HasLastHeading", true);
            tag.putFloat("LastHeadingYaw", this.lastHeadingYaw);
        }
        return tag;
    }

    public void loadState(CompoundTag tag) {
        if (tag == null) {
            return;
        }

        this.escapeUntilTick = tag.contains("EscapeUntilTick")
                ? tag.getLong("EscapeUntilTick") : Long.MIN_VALUE;
        this.lastDamageTick = tag.contains("LastDamageTick")
                ? tag.getLong("LastDamageTick") : Long.MIN_VALUE;
        this.lastThreatCount = Math.max(0, tag.getInt("LastThreatCount"));
        this.lastThreatPressure = Math.max(0.0D, tag.getDouble("LastThreatPressure"));
        this.lastDamageSource = tag.getBoolean("HasDamageSource")
                ? new WorldVector(
                        tag.getDouble("DamageSourceX"),
                        tag.getDouble("DamageSourceY"),
                        tag.getDouble("DamageSourceZ")
                )
                : null;
        this.lastHeadingYaw = tag.getBoolean("HasLastHeading")
                ? wrapDegrees(tag.getFloat("LastHeadingYaw")) : Float.NaN;
    }

    public String diagnosticsJson() {
        return "{\"untilTick\":" + this.escapeUntilTick
                + ",\"lastDamageTick\":" + this.lastDamageTick
                + ",\"threatCount\":" + this.lastThreatCount
                + ",\"threatPressure\":" + this.lastThreatPressure
                + ",\"heading\":" + (Float.isFinite(this.lastHeadingYaw)
                    ? this.lastHeadingYaw : 0.0F)
                + "}";
    }

    public record Decision(float heading, int threatCount, double pressure) {
    }
}
