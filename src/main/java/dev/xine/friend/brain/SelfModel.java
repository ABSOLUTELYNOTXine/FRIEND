package dev.xine.friend.brain;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.DiggerItem;
import net.minecraft.world.phys.Vec3;

public final class SelfModel {
    private static final double POSITION_SMOOTHING = 0.18D;
    private WorldVector predictedPosition;
    private WorldVector estimatedVelocity = WorldVector.ZERO;
    private String dimension = "";
    private float health = 20.0F;
    private float previousHealth = 20.0F;
    private int food = 20;
    private int previousFood = 20;
    private float armor;
    private float fallDistance;
    private float healthTrend;
    private float hungerTrend;
    private double movementCapacity = 0.25D;
    private double bodyIntegrity = 1.0D;
    private double energyReserve = 1.0D;
    private long observations;
    private long modelUpdates;
    private long lastUpdateTick = Long.MIN_VALUE;

    public SelfSnapshot update(PerceptionFrame frame, ServerPlayer actor) {
        if (frame == null) {
            return this.snapshot(false, false, false, false, false);
        }

        Vec3 actualVelocity = actor == null ? Vec3.ZERO : actor.getDeltaMovement();
        WorldVector velocity = new WorldVector(
                actualVelocity.x,
                actualVelocity.y,
                actualVelocity.z
        );
        if (this.predictedPosition != null && this.dimension.equals(frame.self().dimension())) {
            WorldVector observedVelocity = frame.self().position().subtract(this.predictedPosition);
            this.estimatedVelocity = new WorldVector(
                    this.estimatedVelocity.x() * (1.0D - POSITION_SMOOTHING)
                            + observedVelocity.x() * POSITION_SMOOTHING,
                    this.estimatedVelocity.y() * (1.0D - POSITION_SMOOTHING)
                            + observedVelocity.y() * POSITION_SMOOTHING,
                    this.estimatedVelocity.z() * (1.0D - POSITION_SMOOTHING)
                            + observedVelocity.z() * POSITION_SMOOTHING
            );
        } else {
            this.estimatedVelocity = velocity;
        }

        this.predictedPosition = frame.self().position();
        this.dimension = frame.self().dimension();
        this.previousHealth = this.health;
        this.health = actor == null ? frame.self().health() : actor.getHealth();
        this.previousFood = this.food;
        this.food = actor == null ? 20 : actor.getFoodData().getFoodLevel();
        this.armor = actor == null ? 0.0F : actor.getArmorValue();
        this.fallDistance = actor == null ? 0.0F : actor.fallDistance;

        float healthDelta = this.health - this.previousHealth;
        int foodDelta = this.food - this.previousFood;
        this.healthTrend = this.healthTrend * 0.78F + healthDelta * 0.22F;
        this.hungerTrend = this.hungerTrend * 0.78F + foodDelta * 0.22F;

        double horizontalSpeed = Math.sqrt(
                this.estimatedVelocity.x() * this.estimatedVelocity.x()
                        + this.estimatedVelocity.z() * this.estimatedVelocity.z()
        );
        this.movementCapacity = clamp(
                this.movementCapacity * 0.94D + Math.min(1.0D, horizontalSpeed / 0.22D) * 0.06D
        );
        this.bodyIntegrity = clamp(this.health / 20.0D);
        this.energyReserve = clamp((this.food + 1.0D) / 20.0D);
        this.observations++;
        if (this.lastUpdateTick != frame.gameTick()) {
            this.modelUpdates++;
            this.lastUpdateTick = frame.gameTick();
        }

        boolean hasFood = false;
        boolean hasTool = false;
        boolean hasWeapon = false;
        boolean hasShield = false;
        boolean hasLight = false;
        if (actor != null) {
            for (int slot = 0; slot < actor.getInventory().getContainerSize(); slot++) {
                ItemStack stack = actor.getInventory().getItem(slot);
                if (stack.isEmpty()) continue;
                hasFood |= stack.isEdible();
                hasTool |= stack.getItem() instanceof DiggerItem;
                hasWeapon |= stack.is(Items.WOODEN_SWORD) || stack.is(Items.STONE_SWORD)
                        || stack.is(Items.IRON_SWORD) || stack.is(Items.GOLDEN_SWORD)
                        || stack.is(Items.DIAMOND_SWORD) || stack.is(Items.NETHERITE_SWORD)
                        || stack.is(Items.WOODEN_AXE) || stack.is(Items.STONE_AXE)
                        || stack.is(Items.IRON_AXE) || stack.is(Items.DIAMOND_AXE)
                        || stack.is(Items.NETHERITE_AXE);
                hasShield |= stack.is(Items.SHIELD);
                hasLight |= stack.is(Items.TORCH) || stack.is(Items.SOUL_TORCH)
                        || stack.is(Items.LANTERN) || stack.is(Items.SOUL_LANTERN);
            }
        }
        return this.snapshot(hasFood, hasTool, hasWeapon, hasShield, hasLight);
    }

    public SelfSnapshot snapshot(
            boolean hasFood,
            boolean hasTool,
            boolean hasWeapon,
            boolean hasShield,
            boolean hasLight
    ) {
        double hungerNeed = clamp((16.0D - this.food) / 16.0D);
        double injuryNeed = clamp((14.0D - this.health) / 14.0D);
        double fallRisk = clamp(this.fallDistance / 6.0D);
        double speed = Math.sqrt(
                this.estimatedVelocity.x() * this.estimatedVelocity.x()
                        + this.estimatedVelocity.z() * this.estimatedVelocity.z()
        );
        return new SelfSnapshot(
                this.predictedPosition,
                this.estimatedVelocity,
                this.dimension,
                this.health,
                this.food,
                this.armor,
                hungerNeed,
                injuryNeed,
                fallRisk,
                speed,
                this.movementCapacity,
                this.healthTrend,
                this.hungerTrend,
                hasFood,
                hasTool,
                hasWeapon,
                hasShield,
                hasLight,
                this.bodyIntegrity,
                this.energyReserve,
                this.observations,
                this.modelUpdates
        );
    }

    public CompoundTag saveState() {
        CompoundTag tag = new CompoundTag();
        tag.putInt("Version", 1);
        if (this.predictedPosition != null) {
            tag.putBoolean("HasPosition", true);
            tag.putDouble("X", this.predictedPosition.x());
            tag.putDouble("Y", this.predictedPosition.y());
            tag.putDouble("Z", this.predictedPosition.z());
        }
        tag.putDouble("VelocityX", this.estimatedVelocity.x());
        tag.putDouble("VelocityY", this.estimatedVelocity.y());
        tag.putDouble("VelocityZ", this.estimatedVelocity.z());
        tag.putString("Dimension", this.dimension);
        tag.putFloat("Health", this.health);
        tag.putFloat("PreviousHealth", this.previousHealth);
        tag.putInt("Food", this.food);
        tag.putInt("PreviousFood", this.previousFood);
        tag.putFloat("Armor", this.armor);
        tag.putFloat("FallDistance", this.fallDistance);
        tag.putFloat("HealthTrend", this.healthTrend);
        tag.putFloat("HungerTrend", this.hungerTrend);
        tag.putDouble("MovementCapacity", this.movementCapacity);
        tag.putDouble("BodyIntegrity", this.bodyIntegrity);
        tag.putDouble("EnergyReserve", this.energyReserve);
        tag.putLong("Observations", this.observations);
        tag.putLong("ModelUpdates", this.modelUpdates);
        tag.putLong("LastUpdateTick", this.lastUpdateTick);
        return tag;
    }

    public void loadState(CompoundTag tag) {
        if (tag == null || tag.getInt("Version") != 1) return;
        this.predictedPosition = tag.getBoolean("HasPosition")
                ? new WorldVector(tag.getDouble("X"), tag.getDouble("Y"), tag.getDouble("Z"))
                : null;
        this.estimatedVelocity = new WorldVector(
                tag.getDouble("VelocityX"), tag.getDouble("VelocityY"), tag.getDouble("VelocityZ")
        );
        this.dimension = tag.getString("Dimension");
        this.health = finite(tag.getFloat("Health"), 20.0F);
        this.previousHealth = finite(tag.getFloat("PreviousHealth"), this.health);
        this.food = Math.max(0, Math.min(20, tag.getInt("Food")));
        this.previousFood = Math.max(0, Math.min(20, tag.getInt("PreviousFood")));
        this.armor = finite(tag.getFloat("Armor"), 0.0F);
        this.fallDistance = Math.max(0.0F, finite(tag.getFloat("FallDistance"), 0.0F));
        this.healthTrend = finite(tag.getFloat("HealthTrend"), 0.0F);
        this.hungerTrend = finite(tag.getFloat("HungerTrend"), 0.0F);
        this.movementCapacity = clamp(tag.getDouble("MovementCapacity"));
        this.bodyIntegrity = clamp(tag.getDouble("BodyIntegrity"));
        this.energyReserve = clamp(tag.getDouble("EnergyReserve"));
        this.observations = Math.max(0L, tag.getLong("Observations"));
        this.modelUpdates = Math.max(0L, tag.getLong("ModelUpdates"));
        this.lastUpdateTick = tag.getLong("LastUpdateTick");
    }

    public String diagnosticsJson(SelfSnapshot snapshot) {
        if (snapshot == null) return "{\"available\":false}";
        return "{\"available\":true,\"health\":" + snapshot.health()
                + ",\"food\":" + snapshot.food()
                + ",\"armor\":" + snapshot.armor()
                + ",\"hungerNeed\":" + snapshot.hungerNeed()
                + ",\"injuryNeed\":" + snapshot.injuryNeed()
                + ",\"fallRisk\":" + snapshot.fallRisk()
                + ",\"movementCapacity\":" + snapshot.movementCapacity()
                + ",\"healthTrend\":" + snapshot.healthTrend()
                + ",\"hungerTrend\":" + snapshot.hungerTrend()
                + ",\"hasFood\":" + snapshot.hasFood()
                + ",\"hasTool\":" + snapshot.hasTool()
                + ",\"hasWeapon\":" + snapshot.hasWeapon()
                + ",\"hasShield\":" + snapshot.hasShield()
                + ",\"hasLight\":" + snapshot.hasLight()
                + ",\"observations\":" + snapshot.observations()
                + ",\"modelUpdates\":" + snapshot.modelUpdates() + "}";
    }

    private static float finite(float value, float fallback) {
        return Float.isFinite(value) ? value : fallback;
    }

    private static double clamp(double value) {
        if (!Double.isFinite(value)) return 0.0D;
        return Math.max(0.0D, Math.min(1.0D, value));
    }

    public record SelfSnapshot(
            WorldVector position,
            WorldVector velocity,
            String dimension,
            float health,
            int food,
            float armor,
            double hungerNeed,
            double injuryNeed,
            double fallRisk,
            double horizontalSpeed,
            double movementCapacity,
            float healthTrend,
            float hungerTrend,
            boolean hasFood,
            boolean hasTool,
            boolean hasWeapon,
            boolean hasShield,
            boolean hasLight,
            double bodyIntegrity,
            double energyReserve,
            long observations,
            long modelUpdates
    ) {
    }
}