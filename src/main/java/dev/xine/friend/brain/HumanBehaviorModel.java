package dev.xine.friend.brain;

import dev.xine.friend.network.HumanActionPacket;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.DiggerItem;
import net.minecraft.world.item.BlockItem;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.SplittableRandom;

public final class HumanBehaviorModel {
    private static final int BASE_INPUT_COUNT = 34;
    private static final int HOTBAR_FEATURES_PER_SLOT = 6;
    private static final int HOTBAR_FEATURE_START = BASE_INPUT_COUNT;
    private static final int HOTBAR_OUTPUT_START = 13;
    public static final int HOLD_HOTBAR_OUTPUT = 22;
    public static final int INPUT_COUNT = BASE_INPUT_COUNT + 9 * HOTBAR_FEATURES_PER_SLOT;
    public static final int FIRST_LAYER_COUNT = 256;
    public static final int SECOND_LAYER_COUNT = 256;
    private static final int LEGACY_LAYER_COUNT = 64;
    public static final int OUTPUT_COUNT = 23;
    public static final long MIN_GAMEPLAY_SAMPLES_FOR_INFLUENCE = 2500L;
    private static final int REPLAY_CAPACITY = 4096;
    private static final float LEARNING_RATE = 0.00045F;
    private static final float MAX_GRADIENT = 1.5F;

    private final float[][] firstWeights = new float[FIRST_LAYER_COUNT][INPUT_COUNT];
    private final float[] firstBias = new float[FIRST_LAYER_COUNT];
    private final float[][] secondWeights = new float[SECOND_LAYER_COUNT][FIRST_LAYER_COUNT];
    private final float[] secondBias = new float[SECOND_LAYER_COUNT];
    private final float[][] outputWeights = new float[OUTPUT_COUNT][SECOND_LAYER_COUNT];
    private final float[] outputBias = new float[OUTPUT_COUNT];
    private final ArrayDeque<TrainingExample> replay = new ArrayDeque<>();
    private final SplittableRandom random;
    private final TemporalPolicy temporalPolicy;

    private long trainingSamples;
    private long inventorySamples;
    private long gameplaySamples;
    private long hotbarSamples;
    private long hotbarSwitchSamples;
    private float lastLoss;
    private float averageLoss;
    private float smoothedLookYawDelta;
    private float smoothedLookPitchDelta;
    private boolean externalWeightsLoaded;
    private int externalWeightsHash;
    private float[] latestInput;
    private float[] latestTarget;
    private boolean[] latestMask;

    private static final String[] INPUT_NAMES = createInputNames();
    private static final String[] OUTPUT_NAMES = createOutputNames();

    private static String[] createInputNames() {
        String[] base = {
                "health_ratio", "hunger_ratio", "armor_ratio", "grounded",
                "in_water", "horizontal_speed", "vertical_speed", "yaw_sin",
                "yaw_cos", "pitch", "hostile_proximity", "player_proximity",
                "passive_proximity", "player_looking_at_friend", "target_direction_x",
                "target_direction_z", "front_obstacle", "left_obstacle", "right_obstacle",
                "entity_density", "night", "raining", "inventory_screen", "container_screen",
                "inventory_occupancy", "previous_hotbar_slot", "previous_item_count",
                "cursor_item_count", "inventory_changed", "last_mouse_button",
                "mouse_x", "mouse_y", "menu_slot_count", "previous_item_durability"
        };
        String[] names = new String[INPUT_COUNT];
        System.arraycopy(base, 0, names, 0, base.length);
        String[] features = {"present", "count", "durability", "tool", "food", "block"};
        for (int slot = 0; slot < 9; slot++) {
            for (int feature = 0; feature < HOTBAR_FEATURES_PER_SLOT; feature++) {
                names[HOTBAR_FEATURE_START + slot * HOTBAR_FEATURES_PER_SLOT + feature] =
                        "hotbar_" + slot + "_" + features[feature];
            }
        }
        return names;
    }

    private static String[] createOutputNames() {
        String[] base = {
                "move_forward", "move_strafe", "jump", "sneak", "sprint",
                "attack", "use", "inventory_open", "container_open",
                "inventory_left_click", "inventory_right_click",
                "look_yaw_delta", "look_pitch_delta"
        };
        String[] names = new String[OUTPUT_COUNT];
        System.arraycopy(base, 0, names, 0, base.length);
        for (int slot = 0; slot < 9; slot++) {
            names[HOTBAR_OUTPUT_START + slot] = "select_hotbar_" + slot;
        }
        names[HOLD_HOTBAR_OUTPUT] = "hold_hotbar_slot";
        return names;
    }

    public HumanBehaviorModel(long seed) {
        this.random = new SplittableRandom(seed ^ 0xD1B54A32D192ED03L);
        this.temporalPolicy = new TemporalPolicy(seed);
        this.initializeWeights();
    }

    public void learn(PerceptionFrame frame, ServerPlayer demonstrator, HumanActionPacket sample) {
        this.learn(frame, demonstrator, sample, List.of());
    }

    public void learn(
            PerceptionFrame frame,
            ServerPlayer demonstrator,
            HumanActionPacket sample,
            List<String> events
    ) {
        this.temporalPolicy.observeDemonstration(frame, demonstrator, sample, events);
        float[] input = encode(frame, demonstrator, sample);
        float[] target = new float[OUTPUT_COUNT];
        boolean[] mask = outputMaskForScreenMode(sample.screenMode());
        int screenMode = sample.screenMode();

        if (screenMode == HumanActionPacket.GAME) {
            target[0] = sample.forward();
            target[1] = sample.strafe();
            target[2] = binary(sample.jump());
            target[3] = binary(sample.sneak());
            target[4] = binary(sample.sprint());
            target[5] = binary(sample.attack());
            target[6] = binary(sample.use());
            target[11] = clamp(sample.yawDelta() / 90.0F, -1.0F, 1.0F);
            target[12] = clamp(sample.pitchDelta() / 45.0F, -1.0F, 1.0F);
            target[hotbarTargetIndex(sample.previousSelectedSlot(), sample.selectedSlot())] = 1.0F;
            this.hotbarSamples++;
            if (sample.previousSelectedSlot() != sample.selectedSlot()) {
                this.hotbarSwitchSamples++;
            }
            this.gameplaySamples++;
        } else if (screenMode == HumanActionPacket.INVENTORY
                || screenMode == HumanActionPacket.CONTAINER) {
            target[7] = binary(screenMode == HumanActionPacket.INVENTORY);
            target[8] = binary(screenMode == HumanActionPacket.CONTAINER);
            target[9] = binary(sample.mouseButton() == 0);
            target[10] = binary(sample.mouseButton() == 1);
            this.inventorySamples++;
        } else {
            return;
        }

        this.latestInput = input.clone();
        this.latestTarget = target.clone();
        this.latestMask = mask.clone();
        TrainingExample example = new TrainingExample(input, target, mask);
        this.remember(example);
        float currentLoss = this.trainOne(example);
        if (this.replay.size() > 1) {
            TrainingExample replayed = this.randomReplayExample();
            currentLoss = (currentLoss + this.trainOne(replayed)) * 0.5F;
        }

        this.trainingSamples++;
        this.lastLoss = currentLoss;
        this.averageLoss = this.trainingSamples == 1L
                ? currentLoss
                : this.averageLoss * 0.995F + currentLoss * 0.005F;
    }

    static boolean[] outputMaskForScreenMode(int screenMode) {
        boolean[] mask = new boolean[OUTPUT_COUNT];
        if (screenMode == HumanActionPacket.GAME) {
            for (int i = 0; i <= 6; i++) mask[i] = true;
            mask[11] = true;
            mask[12] = true;
            for (int i = HOTBAR_OUTPUT_START; i <= HOLD_HOTBAR_OUTPUT; i++) {
                mask[i] = true;
            }
        } else if (screenMode == HumanActionPacket.INVENTORY
                || screenMode == HumanActionPacket.CONTAINER) {
            for (int i = 7; i <= 10; i++) mask[i] = true;
        }
        return mask;
    }

    public float[] predict(PerceptionFrame frame, ServerPlayer actor) {
        return this.forward(encode(frame, actor, null)).output();
    }

    public int predictSelectedHotbarSlot(PerceptionFrame frame, ServerPlayer actor) {
        if (actor != null && this.temporalPolicy.isReady()) {
            return this.temporalPolicy.selectedHotbarSlot(actor.getInventory().selected);
        }
        if (actor == null
                || (!this.externalWeightsLoaded
                && this.gameplaySamples < MIN_GAMEPLAY_SAMPLES_FOR_INFLUENCE)) {
            return actor == null ? 0 : actor.getInventory().selected;
        }
        float[] prediction = this.predict(frame, actor);
        int bestSlot = -1;
        float bestScore = Float.NEGATIVE_INFINITY;
        for (int slot = 0; slot < 9; slot++) {
            float score = prediction[HOTBAR_OUTPUT_START + slot];
            if (score > bestScore) {
                bestScore = score;
                bestSlot = slot;
            }
        }
        float holdScore = prediction[HOLD_HOTBAR_OUTPUT];
        if (bestSlot < 0 || bestScore < 0.35F || bestScore < holdScore + 0.18F) {
            return actor.getInventory().selected;
        }
        return bestSlot;
    }

    static int hotbarTargetIndex(int previousSlot, int selectedSlot) {
        int previous = Math.max(0, Math.min(8, previousSlot));
        int selected = Math.max(0, Math.min(8, selectedSlot));
        return previous == selected ? HOLD_HOTBAR_OUTPUT : HOTBAR_OUTPUT_START + selected;
    }

    public long hotbarSamples() {
        return this.hotbarSamples;
    }

    public long hotbarSwitchSamples() {
        return this.hotbarSwitchSamples;
    }

    public MotorCommand applyLearnedMovement(
            MotorCommand command,
            PerceptionFrame frame,
            ServerPlayer actor,
            boolean allowImitation
    ) {
        if (!allowImitation) {
            return command;
        }

        MotorCommand baseCommand = command;
        if (this.temporalPolicy.isReady()) {
            baseCommand = this.temporalPolicy.applyLearnedControl(command, frame, actor);
        }

        if (!this.externalWeightsLoaded
                && this.gameplaySamples < MIN_GAMEPLAY_SAMPLES_FOR_INFLUENCE) {
            return baseCommand;
        }

        float[] prediction = this.predict(frame, actor);
        float blend = 0.10F;
        boolean hasMovementTarget = baseCommand.hasMovementTarget();

        float forward = baseCommand.forward();
        float strafe = baseCommand.strafe();
        boolean jump = baseCommand.jump();
        boolean sneak = baseCommand.sneak();
        boolean sprint = baseCommand.sprint();

        if (hasMovementTarget) {
            forward = blendAxis(baseCommand.forward(), prediction[0], blend);
            strafe = blendAxis(baseCommand.strafe(), prediction[1], blend);
            boolean frontObstacle = frame.blocks().stream().anyMatch(block ->
                    block.centerRay() && block.hit() && block.solid() && block.distance() <= 2.4D
            );
            jump = jump || (frame.self().onGround() && frontObstacle && prediction[2] > 0.72F);
            sprint = sprint || (forward > 0.05F && !sneak && prediction[4] > 0.78F);
        }

        boolean canBlendLearnedGaze = !baseCommand.hasLookTarget()
                || (hasMovementTarget && baseCommand.focusEntityId() == null);
        float lookYaw = baseCommand.lookYaw();
        float lookPitch = baseCommand.lookPitch();
        boolean hasLookTarget = baseCommand.hasLookTarget();
        if (canBlendLearnedGaze) {
            float desiredYawDelta = clamp(prediction[11] * 90.0F * blend, -5.0F, 5.0F);
            float desiredPitchDelta = clamp(prediction[12] * 45.0F * blend, -2.5F, 2.5F);
            this.smoothedLookYawDelta = Mth.clamp(
                    this.smoothedLookYawDelta * 0.76F + desiredYawDelta * 0.24F,
                    -1.5F,
                    1.5F
            );
            this.smoothedLookPitchDelta = Mth.clamp(
                    this.smoothedLookPitchDelta * 0.76F + desiredPitchDelta * 0.24F,
                    -0.75F,
                    0.75F
            );
            float baseYaw = hasLookTarget ? baseCommand.lookYaw() : actor.getYHeadRot();
            float basePitch = hasLookTarget ? baseCommand.lookPitch() : actor.getXRot();
            lookYaw = Mth.wrapDegrees(baseYaw + this.smoothedLookYawDelta);
            lookPitch = Mth.clamp(basePitch + this.smoothedLookPitchDelta, -80.0F, 80.0F);
            hasLookTarget = hasLookTarget
                    || Math.abs(this.smoothedLookYawDelta) > 0.05F
                    || Math.abs(this.smoothedLookPitchDelta) > 0.05F;
        } else {
            this.smoothedLookYawDelta *= 0.65F;
            this.smoothedLookPitchDelta *= 0.65F;
        }

        return new MotorCommand(
                forward,
                strafe,
                jump,
                sneak,
                sprint,
                hasLookTarget,
                lookYaw,
                lookPitch,
                baseCommand.focusEntityId(),
                baseCommand.description() + " [256x256 motor policy]",
                hasMovementTarget,
                baseCommand.movementYaw(),
                baseCommand.hasBodyYawTarget(),
                baseCommand.bodyYawTarget()
        );
    }

    private static float blendAxis(float requested, float prediction, float blend) {
        float result = clamp(requested * (1.0F - blend) + prediction * blend, -1.0F, 1.0F);
        if (requested > 0.0F) return Math.max(0.0F, result);
        if (requested < 0.0F) return Math.min(0.0F, result);
        return 0.0F;
    }

    public long trainingSamples() {
        return this.trainingSamples;
    }

    public boolean predictedAttack() {
        return this.temporalPolicy.shouldAttack();
    }

    public boolean predictedUse() {
        return this.temporalPolicy.shouldUse();
    }

    public String temporalDiagnosticsJson() {
        return this.temporalPolicy.diagnosticsJson();
    }

    public long temporalActionSamples() {
        return this.temporalPolicy.actionSamples();
    }

    public long temporalGameplaySamples() {
        return this.temporalPolicy.gameplaySamples();
    }

    public long temporalTransitionSamples() {
        return this.temporalPolicy.transitionSamples();
    }

    public float temporalActionLoss() {
        return this.temporalPolicy.actionLoss();
    }

    public float temporalPredictionLoss() {
        return this.temporalPolicy.predictionLoss();
    }

    public long gameplaySamples() {
        return this.gameplaySamples;
    }

    public long inventorySamples() {
        return this.inventorySamples;
    }

    public float lastLoss() {
        return this.lastLoss;
    }

    public float averageLoss() {
        return this.averageLoss;
    }

    public CompoundTag saveState() {
        CompoundTag tag = new CompoundTag();
        tag.putInt("Version", 3);
        tag.putLong("TrainingSamples", this.trainingSamples);
        tag.putLong("GameplaySamples", this.gameplaySamples);
        tag.putLong("InventorySamples", this.inventorySamples);
        tag.putLong("HotbarSamples", this.hotbarSamples);
        tag.putLong("HotbarSwitchSamples", this.hotbarSwitchSamples);
        tag.putFloat("LastLoss", this.lastLoss);
        tag.putFloat("AverageLoss", this.averageLoss);
        tag.putFloat("SmoothedLookYawDelta", this.smoothedLookYawDelta);
        tag.putFloat("SmoothedLookPitchDelta", this.smoothedLookPitchDelta);
        tag.putBoolean("ExternalWeightsLoaded", this.externalWeightsLoaded);
        tag.putInt("ExternalWeightsHash", this.externalWeightsHash);
        tag.putByteArray("Weights", this.packWeights());
        tag.put("TemporalPolicy", this.temporalPolicy.saveState());
        return tag;
    }

    public void loadState(CompoundTag tag) {
        if (tag.contains("TemporalPolicy", net.minecraft.nbt.Tag.TAG_COMPOUND)) {
            this.temporalPolicy.loadState(tag.getCompound("TemporalPolicy"));
        }
        int version = tag.getInt("Version");
        if (!tag.contains("Weights")) return;
        byte[] bytes = tag.getByteArray("Weights");
        ByteBuffer buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);

        if (version == 3 && bytes.length == this.weightByteCount()) {
            this.readWeights(buffer);
        } else if (version == 2 && bytes.length == this.versionTwoWeightByteCount()) {
            this.readExpandedWeights(buffer, INPUT_COUNT, OUTPUT_COUNT);
        } else if (version == 1 && bytes.length == this.legacyWeightByteCount()) {
            this.readExpandedWeights(buffer, BASE_INPUT_COUNT, 13);
        } else {
            return;
        }

        this.trainingSamples = Math.max(0L, tag.getLong("TrainingSamples"));
        this.gameplaySamples = Math.max(0L, tag.getLong("GameplaySamples"));
        this.inventorySamples = Math.max(0L, tag.getLong("InventorySamples"));
        this.hotbarSamples = Math.max(0L, tag.getLong("HotbarSamples"));
        this.hotbarSwitchSamples = Math.max(0L, tag.getLong("HotbarSwitchSamples"));
        this.lastLoss = finiteOrZero(tag.getFloat("LastLoss"));
        this.averageLoss = finiteOrZero(tag.getFloat("AverageLoss"));
        this.smoothedLookYawDelta = clamp(tag.getFloat("SmoothedLookYawDelta"), -1.5F, 1.5F);
        this.smoothedLookPitchDelta = clamp(tag.getFloat("SmoothedLookPitchDelta"), -0.75F, 0.75F);
        this.externalWeightsLoaded = tag.getBoolean("ExternalWeightsLoaded");
        this.externalWeightsHash = tag.getInt("ExternalWeightsHash");
        this.replay.clear();
    }

    public boolean loadExternalWeights(byte[] fileBytes) {
        if (fileBytes == null || fileBytes.length < 28) return false;
        ByteBuffer buffer = ByteBuffer.wrap(fileBytes).order(ByteOrder.LITTLE_ENDIAN);
        int magic = buffer.getInt();
        int inputCount = buffer.getInt();
        int firstLayerCount = buffer.getInt();
        int secondLayerCount = buffer.getInt();
        int outputCount = buffer.getInt();
        long sourceSamples = buffer.getLong();

        if (magic == 0x33424846
                && inputCount == INPUT_COUNT
                && firstLayerCount == FIRST_LAYER_COUNT
                && secondLayerCount == SECOND_LAYER_COUNT
                && outputCount == OUTPUT_COUNT
                && buffer.remaining() == this.weightByteCount()) {
            this.readWeights(buffer);
        } else if (magic == 0x33424846
                && inputCount == INPUT_COUNT
                && firstLayerCount == LEGACY_LAYER_COUNT
                && secondLayerCount == LEGACY_LAYER_COUNT
                && outputCount == OUTPUT_COUNT
                && buffer.remaining() == this.versionTwoWeightByteCount()) {
            this.readExpandedWeights(buffer, INPUT_COUNT, OUTPUT_COUNT);
        } else if (magic == 0x32424846
                && inputCount == BASE_INPUT_COUNT
                && firstLayerCount == LEGACY_LAYER_COUNT
                && secondLayerCount == LEGACY_LAYER_COUNT
                && outputCount == 13
                && buffer.remaining() == this.legacyWeightByteCount()) {
            this.readExpandedWeights(buffer, BASE_INPUT_COUNT, 13);
        } else {
            return false;
        }

        this.externalWeightsLoaded = true;
        this.externalWeightsHash = java.util.Arrays.hashCode(fileBytes);
        this.gameplaySamples = Math.max(this.gameplaySamples, Math.max(0L, sourceSamples));
        this.replay.clear();
        return true;
    }

    public boolean externalWeightsLoaded() {
        return this.externalWeightsLoaded;
    }

    public int externalWeightsHash() {
        return this.externalWeightsHash;
    }

    public String latestTrainingExampleJson() {
        if (this.latestInput == null || this.latestTarget == null || this.latestMask == null) {
            return "{}";
        }
        StringBuilder json = new StringBuilder(1024);
        json.append("{\"version\":3,\"input\":");
        appendFloatArray(json, this.latestInput);
        json.append(",\"target\":");
        appendFloatArray(json, this.latestTarget);
        json.append(",\"mask\":[");
        for (int i = 0; i < this.latestMask.length; i++) {
            if (i > 0) json.append(',');
            json.append(this.latestMask[i]);
        }
        json.append("]}");
        return json.toString();
    }

    private static void appendFloatArray(StringBuilder json, float[] values) {
        json.append('[');
        for (int i = 0; i < values.length; i++) {
            if (i > 0) json.append(',');
            float value = Float.isFinite(values[i]) ? values[i] : 0.0F;
            json.append(value);
        }
        json.append(']');
    }

    public static int[] hiddenLayerSizes() {
        return new int[]{FIRST_LAYER_COUNT, SECOND_LAYER_COUNT};
    }

    public static long parameterCount() {
        return (long) FIRST_LAYER_COUNT * INPUT_COUNT + FIRST_LAYER_COUNT
                + (long) SECOND_LAYER_COUNT * FIRST_LAYER_COUNT + SECOND_LAYER_COUNT
                + (long) OUTPUT_COUNT * SECOND_LAYER_COUNT + OUTPUT_COUNT;
    }

    public String diagnosticsJson() {
        return "{\"parameters\":" + parameterCount()
                + ",\"hiddenLayers\":[ " + FIRST_LAYER_COUNT + "," + SECOND_LAYER_COUNT + " ]"
                + ",\"trainingSamples\":" + this.trainingSamples
                + ",\"gameplaySamples\":" + this.gameplaySamples
                + ",\"inventorySamples\":" + this.inventorySamples
                + ",\"hotbarSamples\":" + this.hotbarSamples
                + ",\"hotbarSwitchSamples\":" + this.hotbarSwitchSamples
                + ",\"replaySize\":" + this.replay.size()
                + ",\"lastLoss\":" + this.lastLoss
                + ",\"averageLoss\":" + this.averageLoss
                + ",\"temporalPolicy\":" + this.temporalPolicy.diagnosticsJson()
                + ",\"externalWeightsLoaded\":" + this.externalWeightsLoaded
                + ",\"inferenceEnabled\":" + (this.externalWeightsLoaded
                    || this.gameplaySamples >= MIN_GAMEPLAY_SAMPLES_FOR_INFLUENCE)
                + "}";
    }

    private float[] encode(PerceptionFrame frame, ServerPlayer actor, HumanActionPacket sample) {
        float[] input = new float[INPUT_COUNT];
        input[0] = frame.self().healthRatio();
        input[1] = actor == null ? 1.0F : actor.getFoodData().getFoodLevel() / 20.0F;
        input[2] = actor == null ? 0.0F : actor.getArmorValue() / 20.0F;
        input[3] = frame.self().onGround() ? 1.0F : 0.0F;
        input[4] = frame.self().inWater() ? 1.0F : 0.0F;

        if (actor != null) {
            var velocity = actor.getDeltaMovement();
            input[5] = clamp((float) velocity.horizontalDistance() / 0.35F, 0.0F, 1.0F);
            input[6] = clamp((float) velocity.y / 0.5F, -1.0F, 1.0F);
        }

        double yawRadians = Math.toRadians(frame.self().yaw());
        input[7] = (float) Math.sin(yawRadians);
        input[8] = (float) Math.cos(yawRadians);
        input[9] = clamp(frame.self().pitch() / 90.0F, -1.0F, 1.0F);

        EntityObservation hostile = nearest(frame, EntityKind.HOSTILE);
        EntityObservation player = nearest(frame, EntityKind.PLAYER);
        EntityObservation passive = nearest(frame, EntityKind.PASSIVE);
        input[10] = hostile == null ? 0.0F : closeness(hostile.distance(), 16.0D);
        input[11] = player == null ? 0.0F : closeness(player.distance(), 24.0D);
        input[12] = passive == null ? 0.0F : closeness(passive.distance(), 20.0D);
        input[13] = player != null && player.lookingAtSelf() ? 1.0F : 0.0F;

        EntityObservation target = player != null ? player : hostile != null ? hostile : passive;
        if (target != null) {
            WorldVector direction = target.position().subtract(frame.self().position()).normalizeHorizontal();
            input[14] = (float) direction.x();
            input[15] = (float) direction.z();
        }

        float[] obstacles = obstacleSignals(frame);
        input[16] = obstacles[0];
        input[17] = obstacles[1];
        input[18] = obstacles[2];
        input[19] = Math.min(1.0F, frame.entities().size() / 8.0F);
        input[20] = frame.environment().isNight() ? 1.0F : 0.0F;
        input[21] = frame.environment().raining() ? 1.0F : 0.0F;

        if (sample != null) {
            input[22] = sample.screenMode() == HumanActionPacket.INVENTORY ? 1.0F : 0.0F;
            input[23] = sample.screenMode() == HumanActionPacket.CONTAINER ? 1.0F : 0.0F;
            int occupied = 0;
            String[] items = sample.inventoryItems();
            int[] counts = sample.inventoryCounts();
            for (int i = 0; i < items.length; i++) {
                if (!items[i].isBlank() && counts[i] > 0) occupied++;
            }
            int previousSlot = sample.previousSelectedSlot();
            input[24] = occupied / (float) HumanActionPacket.INVENTORY_SLOT_COUNT;
            input[25] = previousSlot / 8.0F;
            input[26] = clamp(sample.inventoryCounts()[previousSlot] / 64.0F, 0.0F, 1.0F);
            input[27] = clamp(sample.carriedCount() / 64.0F, 0.0F, 1.0F);
            input[28] = sample.inventoryChanged() ? 1.0F : 0.0F;
            input[29] = sample.mouseButton() < 0 ? -1.0F : sample.mouseButton() / 2.0F;
            input[30] = clamp(sample.mouseX() / (float) sample.screenWidth(), 0.0F, 1.0F);
            input[31] = clamp(sample.mouseY() / (float) sample.screenHeight(), 0.0F, 1.0F);
            input[32] = clamp(sample.menuSlotCount() / 64.0F, 0.0F, 1.0F);
            input[33] = sample.inventoryDamage()[previousSlot] > 0
                    ? clamp(sample.inventoryDamage()[previousSlot] / 4096.0F, 0.0F, 1.0F)
                    : 0.0F;

            int[] damages = sample.inventoryDamage();
            for (int slot = 0; slot < 9; slot++) {
                encodeHotbarSlot(input, slot, stackFromRegistry(items[slot], counts[slot], damages[slot]));
            }
        } else if (actor != null) {
            int occupied = 0;
            for (int i = 0; i < actor.getInventory().getContainerSize(); i++) {
                if (!actor.getInventory().getItem(i).isEmpty()) occupied++;
            }
            int previousSlot = actor.getInventory().selected;
            input[24] = occupied / (float) HumanActionPacket.INVENTORY_SLOT_COUNT;
            input[25] = previousSlot / 8.0F;
            ItemStack held = actor.getInventory().getItem(previousSlot);
            input[26] = clamp(held.getCount() / 64.0F, 0.0F, 1.0F);
            input[27] = actor.containerMenu.getCarried().isEmpty()
                    ? 0.0F
                    : clamp(actor.containerMenu.getCarried().getCount() / 64.0F, 0.0F, 1.0F);
            input[32] = clamp(actor.containerMenu.slots.size() / 64.0F, 0.0F, 1.0F);
            input[33] = held.isDamageableItem()
                    ? clamp((held.getMaxDamage() - held.getDamageValue()) / 4096.0F, 0.0F, 1.0F)
                    : 0.0F;

            for (int slot = 0; slot < 9; slot++) {
                encodeHotbarSlot(input, slot, actor.getInventory().getItem(slot));
            }
        }

        return input;
    }

    private float trainOne(TrainingExample example) {
        ForwardPass pass = this.forward(example.input());
        float[] outputDelta = new float[OUTPUT_COUNT];
        float[] secondDelta = new float[SECOND_LAYER_COUNT];
        float[] firstDelta = new float[FIRST_LAYER_COUNT];
        float loss = 0.0F;
        int activeOutputs = 0;

        for (int output = 0; output < OUTPUT_COUNT; output++) {
            if (!example.mask()[output]) continue;
            float error = pass.output()[output] - example.target()[output];
            float actionWeight = output >= HOTBAR_OUTPUT_START
                    && output < HOLD_HOTBAR_OUTPUT
                    && example.target()[output] > 0.0F
                    ? 6.0F
                    : 1.0F;
            loss += error * error * actionWeight;
            outputDelta[output] = 2.0F * error * actionWeight
                    * (1.0F - pass.output()[output] * pass.output()[output]);
            activeOutputs += (int) actionWeight;
        }
        if (activeOutputs == 0) return 0.0F;

        float divisor = 1.0F / activeOutputs;
        for (int output = 0; output < OUTPUT_COUNT; output++) {
            outputDelta[output] *= divisor;
        }

        for (int neuron = 0; neuron < SECOND_LAYER_COUNT; neuron++) {
            double error = 0.0D;
            for (int output = 0; output < OUTPUT_COUNT; output++) {
                error += outputDelta[output] * this.outputWeights[output][neuron];
            }
            secondDelta[neuron] = clamp((float) error, -MAX_GRADIENT, MAX_GRADIENT)
                    * (1.0F - pass.second()[neuron] * pass.second()[neuron]);
        }

        for (int neuron = 0; neuron < FIRST_LAYER_COUNT; neuron++) {
            double error = 0.0D;
            for (int target = 0; target < SECOND_LAYER_COUNT; target++) {
                error += secondDelta[target] * this.secondWeights[target][neuron];
            }
            firstDelta[neuron] = clamp((float) error, -MAX_GRADIENT, MAX_GRADIENT)
                    * (1.0F - pass.first()[neuron] * pass.first()[neuron]);
        }

        for (int output = 0; output < OUTPUT_COUNT; output++) {
            float delta = outputDelta[output];
            this.outputBias[output] -= LEARNING_RATE * delta;
            for (int neuron = 0; neuron < SECOND_LAYER_COUNT; neuron++) {
                this.outputWeights[output][neuron] -= LEARNING_RATE * delta * pass.second()[neuron];
            }
        }

        for (int neuron = 0; neuron < SECOND_LAYER_COUNT; neuron++) {
            float delta = secondDelta[neuron];
            this.secondBias[neuron] -= LEARNING_RATE * delta;
            for (int source = 0; source < FIRST_LAYER_COUNT; source++) {
                this.secondWeights[neuron][source] -= LEARNING_RATE * delta * pass.first()[source];
            }
        }

        for (int neuron = 0; neuron < FIRST_LAYER_COUNT; neuron++) {
            float delta = firstDelta[neuron];
            this.firstBias[neuron] -= LEARNING_RATE * delta;
            for (int input = 0; input < INPUT_COUNT; input++) {
                this.firstWeights[neuron][input] -= LEARNING_RATE * delta * example.input()[input];
            }
        }

        return loss / activeOutputs;
    }

    private void remember(TrainingExample example) {
        if (this.replay.size() >= REPLAY_CAPACITY) this.replay.removeFirst();
        this.replay.addLast(example.copy());
    }

    private TrainingExample randomReplayExample() {
        int index = this.random.nextInt(this.replay.size());
        int current = 0;
        for (TrainingExample example : this.replay) {
            if (current++ == index) return example;
        }
        return this.replay.getLast();
    }

    private ForwardPass forward(float[] input) {
        float[] first = new float[FIRST_LAYER_COUNT];
        for (int neuron = 0; neuron < FIRST_LAYER_COUNT; neuron++) {
            double potential = this.firstBias[neuron];
            for (int feature = 0; feature < INPUT_COUNT; feature++) {
                potential += this.firstWeights[neuron][feature] * input[feature];
            }
            first[neuron] = (float) Math.tanh(potential);
        }

        float[] second = new float[SECOND_LAYER_COUNT];
        for (int neuron = 0; neuron < SECOND_LAYER_COUNT; neuron++) {
            double potential = this.secondBias[neuron];
            for (int source = 0; source < FIRST_LAYER_COUNT; source++) {
                potential += this.secondWeights[neuron][source] * first[source];
            }
            second[neuron] = (float) Math.tanh(potential);
        }

        float[] output = new float[OUTPUT_COUNT];
        for (int action = 0; action < OUTPUT_COUNT; action++) {
            double potential = this.outputBias[action];
            for (int source = 0; source < SECOND_LAYER_COUNT; source++) {
                potential += this.outputWeights[action][source] * second[source];
            }
            output[action] = (float) Math.tanh(potential);
        }
        return new ForwardPass(first, second, output);
    }

    private void initializeWeights() {
        float firstLimit = (float) Math.sqrt(6.0D / (INPUT_COUNT + FIRST_LAYER_COUNT));
        float secondLimit = (float) Math.sqrt(6.0D / (FIRST_LAYER_COUNT + SECOND_LAYER_COUNT));
        float outputLimit = (float) Math.sqrt(6.0D / (SECOND_LAYER_COUNT + OUTPUT_COUNT));
        for (int neuron = 0; neuron < FIRST_LAYER_COUNT; neuron++) {
            for (int input = 0; input < INPUT_COUNT; input++) {
                this.firstWeights[neuron][input] = (float) this.random.nextDouble(-firstLimit, firstLimit);
            }
        }
        for (int neuron = 0; neuron < SECOND_LAYER_COUNT; neuron++) {
            for (int source = 0; source < FIRST_LAYER_COUNT; source++) {
                this.secondWeights[neuron][source] = (float) this.random.nextDouble(-secondLimit, secondLimit);
            }
        }
        for (int action = 0; action < OUTPUT_COUNT; action++) {
            for (int source = 0; source < SECOND_LAYER_COUNT; source++) {
                this.outputWeights[action][source] = (float) this.random.nextDouble(-outputLimit, outputLimit);
            }
        }
    }

    private byte[] packWeights() {
        ByteBuffer buffer = ByteBuffer.allocate(this.weightByteCount()).order(ByteOrder.LITTLE_ENDIAN);
        for (float[] row : this.firstWeights) for (float weight : row) buffer.putFloat(weight);
        for (float value : this.firstBias) buffer.putFloat(value);
        for (float[] row : this.secondWeights) for (float weight : row) buffer.putFloat(weight);
        for (float value : this.secondBias) buffer.putFloat(value);
        for (float[] row : this.outputWeights) for (float weight : row) buffer.putFloat(weight);
        for (float value : this.outputBias) buffer.putFloat(value);
        return buffer.array();
    }

    private void readWeights(ByteBuffer buffer) {
        for (float[] row : this.firstWeights) for (int i = 0; i < row.length; i++) row[i] = finiteOrZero(buffer.getFloat());
        for (int i = 0; i < this.firstBias.length; i++) this.firstBias[i] = finiteOrZero(buffer.getFloat());
        for (float[] row : this.secondWeights) for (int i = 0; i < row.length; i++) row[i] = finiteOrZero(buffer.getFloat());
        for (int i = 0; i < this.secondBias.length; i++) this.secondBias[i] = finiteOrZero(buffer.getFloat());
        for (float[] row : this.outputWeights) for (int i = 0; i < row.length; i++) row[i] = finiteOrZero(buffer.getFloat());
        for (int i = 0; i < this.outputBias.length; i++) this.outputBias[i] = finiteOrZero(buffer.getFloat());
    }

    private int versionTwoWeightByteCount() {
        return (LEGACY_LAYER_COUNT * INPUT_COUNT + LEGACY_LAYER_COUNT
                + LEGACY_LAYER_COUNT * LEGACY_LAYER_COUNT + LEGACY_LAYER_COUNT
                + OUTPUT_COUNT * LEGACY_LAYER_COUNT + OUTPUT_COUNT) * Float.BYTES;
    }

    private int legacyWeightByteCount() {
        return (LEGACY_LAYER_COUNT * BASE_INPUT_COUNT + LEGACY_LAYER_COUNT
                + LEGACY_LAYER_COUNT * LEGACY_LAYER_COUNT + LEGACY_LAYER_COUNT
                + 13 * LEGACY_LAYER_COUNT + 13) * Float.BYTES;
    }

    private void readExpandedWeights(ByteBuffer buffer, int legacyInputCount, int legacyOutputCount) {
        float[][] oldFirstWeights = new float[LEGACY_LAYER_COUNT][legacyInputCount];
        float[] oldFirstBias = new float[LEGACY_LAYER_COUNT];
        float[][] oldSecondWeights = new float[LEGACY_LAYER_COUNT][LEGACY_LAYER_COUNT];
        float[] oldSecondBias = new float[LEGACY_LAYER_COUNT];
        float[][] oldOutputWeights = new float[legacyOutputCount][LEGACY_LAYER_COUNT];
        float[] oldOutputBias = new float[legacyOutputCount];

        for (int neuron = 0; neuron < LEGACY_LAYER_COUNT; neuron++) {
            for (int input = 0; input < legacyInputCount; input++) {
                oldFirstWeights[neuron][input] = finiteOrZero(buffer.getFloat());
            }
        }
        for (int neuron = 0; neuron < LEGACY_LAYER_COUNT; neuron++) {
            oldFirstBias[neuron] = finiteOrZero(buffer.getFloat());
        }
        for (int neuron = 0; neuron < LEGACY_LAYER_COUNT; neuron++) {
            for (int source = 0; source < LEGACY_LAYER_COUNT; source++) {
                oldSecondWeights[neuron][source] = finiteOrZero(buffer.getFloat());
            }
        }
        for (int neuron = 0; neuron < LEGACY_LAYER_COUNT; neuron++) {
            oldSecondBias[neuron] = finiteOrZero(buffer.getFloat());
        }
        for (int action = 0; action < legacyOutputCount; action++) {
            for (int source = 0; source < LEGACY_LAYER_COUNT; source++) {
                oldOutputWeights[action][source] = finiteOrZero(buffer.getFloat());
            }
        }
        for (int action = 0; action < legacyOutputCount; action++) {
            oldOutputBias[action] = finiteOrZero(buffer.getFloat());
        }

        for (int neuron = 0; neuron < LEGACY_LAYER_COUNT; neuron++) {
            System.arraycopy(oldFirstWeights[neuron], 0, this.firstWeights[neuron], 0, legacyInputCount);
            if (legacyInputCount < INPUT_COUNT) {
                java.util.Arrays.fill(
                        this.firstWeights[neuron], legacyInputCount, INPUT_COUNT, 0.0F
                );
            }
            this.firstBias[neuron] = oldFirstBias[neuron];
        }

        for (int neuron = 0; neuron < LEGACY_LAYER_COUNT; neuron++) {
            System.arraycopy(
                    oldSecondWeights[neuron], 0, this.secondWeights[neuron], 0, LEGACY_LAYER_COUNT
            );
            java.util.Arrays.fill(
                    this.secondWeights[neuron], LEGACY_LAYER_COUNT, SECOND_LAYER_COUNT, 0.0F
            );
            this.secondBias[neuron] = oldSecondBias[neuron];
        }

        for (int action = 0; action < legacyOutputCount; action++) {
            System.arraycopy(
                    oldOutputWeights[action], 0, this.outputWeights[action], 0, LEGACY_LAYER_COUNT
            );
            for (int source = LEGACY_LAYER_COUNT; source < SECOND_LAYER_COUNT; source++) {
                this.outputWeights[action][source] *= 0.10F;
            }
            this.outputBias[action] = oldOutputBias[action];
        }

        for (int action = legacyOutputCount; action < OUTPUT_COUNT; action++) {
            java.util.Arrays.fill(this.outputWeights[action], 0.0F);
            this.outputBias[action] = 0.0F;
        }
    }

    private static ItemStack stackFromRegistry(String itemId, int count, int remainingDurability) {
        if (itemId == null || itemId.isBlank() || count <= 0) return ItemStack.EMPTY;
        ResourceLocation key = ResourceLocation.tryParse(itemId);
        if (key == null) return ItemStack.EMPTY;
        var item = BuiltInRegistries.ITEM.get(key);
        if (item == Items.AIR) return ItemStack.EMPTY;

        ItemStack stack = new ItemStack(item, Math.max(1, Math.min(64, count)));
        if (stack.isDamageableItem()) {
            int remaining = Math.max(0, Math.min(stack.getMaxDamage(), remainingDurability));
            int damage = stack.getMaxDamage() - remaining;
            stack.setDamageValue(Math.max(0, Math.min(stack.getMaxDamage(), damage)));
        }
        return stack;
    }

    private static void encodeHotbarSlot(float[] input, int slot, ItemStack stack) {
        int offset = HOTBAR_FEATURE_START + slot * HOTBAR_FEATURES_PER_SLOT;
        input[offset] = stack.isEmpty() ? 0.0F : 1.0F;
        input[offset + 1] = stack.isEmpty() ? 0.0F : clamp(stack.getCount() / 64.0F, 0.0F, 1.0F);
        input[offset + 2] = stack.isDamageableItem()
                ? clamp((stack.getMaxDamage() - stack.getDamageValue()) / 4096.0F, 0.0F, 1.0F)
                : 0.0F;
        input[offset + 3] = stack.getItem() instanceof DiggerItem ? 1.0F : 0.0F;
        input[offset + 4] = stack.isEdible() ? 1.0F : 0.0F;
        input[offset + 5] = stack.getItem() instanceof BlockItem ? 1.0F : 0.0F;
    }

    private int weightByteCount() {
        return (FIRST_LAYER_COUNT * INPUT_COUNT + FIRST_LAYER_COUNT
                + SECOND_LAYER_COUNT * FIRST_LAYER_COUNT + SECOND_LAYER_COUNT
                + OUTPUT_COUNT * SECOND_LAYER_COUNT + OUTPUT_COUNT) * Float.BYTES;
    }

    private static float[] obstacleSignals(PerceptionFrame frame) {
        float front = 0.0F;
        float left = 0.0F;
        float right = 0.0F;
        double yaw = Math.toRadians(frame.self().yaw());
        double fx = -Math.sin(yaw);
        double fz = Math.cos(yaw);
        double rx = Math.cos(yaw);
        double rz = Math.sin(yaw);

        for (BlockObservation observation : frame.blocks()) {
            int x = net.minecraft.core.BlockPos.getX(observation.packedPosition());
            int z = net.minecraft.core.BlockPos.getZ(observation.packedPosition());
            double dx = x + 0.5D - frame.self().position().x();
            double dz = z + 0.5D - frame.self().position().z();
            double forward = dx * fx + dz * fz;
            double side = dx * rx + dz * rz;
            if (forward > 0.1D && forward < 4.5D && Math.abs(side) < 1.6D) {
                front = Math.max(front, closeness(forward, 4.5D));
            }
            if (forward > 0.0D && forward < 4.0D && side < -0.25D) {
                left = Math.max(left, closeness(Math.abs(side) + forward * 0.25D, 4.0D));
            }
            if (forward > 0.0D && forward < 4.0D && side > 0.25D) {
                right = Math.max(right, closeness(Math.abs(side) + forward * 0.25D, 4.0D));
            }
        }
        return new float[]{front, left, right};
    }

    private static EntityObservation nearest(PerceptionFrame frame, EntityKind kind) {
        return frame.entities().stream()
                .filter(entity -> entity.visible() && entity.kind() == kind)
                .min(java.util.Comparator.comparingDouble(EntityObservation::distance))
                .orElse(null);
    }

    private static float closeness(double distance, double radius) {
        return clamp((float) (1.0D - Math.max(0.0D, distance) / radius), 0.0F, 1.0F);
    }

    private static float binary(boolean value) {
        return value ? 1.0F : -1.0F;
    }

    private static float clamp(float value, float min, float max) {
        if (!Float.isFinite(value)) return 0.0F;
        return Math.max(min, Math.min(max, value));
    }

    private static float wrapDegrees(float degrees) {
        if (!Float.isFinite(degrees)) return 0.0F;
        float wrapped = degrees % 360.0F;
        if (wrapped >= 180.0F) wrapped -= 360.0F;
        if (wrapped < -180.0F) wrapped += 360.0F;
        return wrapped;
    }

    private static float finiteOrZero(float value) {
        return Float.isFinite(value) ? value : 0.0F;
    }

    private record ForwardPass(float[] first, float[] second, float[] output) {
    }

    private record TrainingExample(float[] input, float[] target, boolean[] mask) {
        private TrainingExample copy() {
            return new TrainingExample(
                    this.input.clone(),
                    this.target.clone(),
                    this.mask.clone()
            );
        }
    }
}
