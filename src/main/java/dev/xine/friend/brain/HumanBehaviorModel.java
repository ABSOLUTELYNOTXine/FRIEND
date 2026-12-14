package dev.xine.friend.brain;

import dev.xine.friend.network.HumanActionPacket;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.SplittableRandom;

public final class HumanBehaviorModel {
    public static final int INPUT_COUNT = 34;
    public static final int FIRST_LAYER_COUNT = 64;
    public static final int SECOND_LAYER_COUNT = 64;
    public static final int OUTPUT_COUNT = 13;
    public static final long MIN_GAMEPLAY_SAMPLES_FOR_INFLUENCE = 2500L;
    private static final int REPLAY_CAPACITY = 512;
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

    private long trainingSamples;
    private long inventorySamples;
    private long gameplaySamples;
    private float lastLoss;
    private float averageLoss;
    private boolean externalWeightsLoaded;
    private int externalWeightsHash;
    private float[] latestInput;
    private float[] latestTarget;
    private boolean[] latestMask;

    private static final String[] INPUT_NAMES = {
            "health_ratio", "hunger_ratio", "armor_ratio", "grounded",
            "in_water", "horizontal_speed", "vertical_speed", "yaw_sin",
            "yaw_cos", "pitch", "hostile_proximity", "player_proximity",
            "passive_proximity", "player_looking_at_friend", "target_direction_x",
            "target_direction_z", "front_obstacle", "left_obstacle", "right_obstacle",
            "entity_density", "night", "raining", "inventory_screen", "container_screen",
            "inventory_occupancy", "selected_hotbar_slot", "held_item_count",
            "cursor_item_count", "inventory_changed", "last_mouse_button",
            "mouse_x", "mouse_y", "menu_slot_count", "held_item_durability"
    };

    private static final String[] OUTPUT_NAMES = {
            "move_forward", "move_strafe", "jump", "sneak", "sprint",
            "attack", "use", "inventory_open", "container_open",
            "inventory_left_click", "inventory_right_click",
            "look_yaw_delta", "look_pitch_delta"
    };

    public HumanBehaviorModel(long seed) {
        this.random = new SplittableRandom(seed ^ 0xD1B54A32D192ED03L);
        this.initializeWeights();
    }

    public void learn(PerceptionFrame frame, ServerPlayer demonstrator, HumanActionPacket sample) {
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
        } else if (screenMode == HumanActionPacket.INVENTORY
                || screenMode == HumanActionPacket.CONTAINER) {
            for (int i = 7; i <= 10; i++) mask[i] = true;
        }
        return mask;
    }

    public float[] predict(PerceptionFrame frame, ServerPlayer actor) {
        return this.forward(encode(frame, actor, null)).output();
    }

    public MotorCommand applyLearnedMovement(
            MotorCommand command,
            PerceptionFrame frame,
            ServerPlayer actor,
            boolean allowImitation
    ) {
        if (!allowImitation
                || (!this.externalWeightsLoaded
                && this.gameplaySamples < MIN_GAMEPLAY_SAMPLES_FOR_INFLUENCE)) {
            return command;
        }

        float[] prediction = this.predict(frame, actor);
        float blend = 0.18F;
        boolean hasMovementTarget = command.hasMovementTarget();

        float forward = command.forward();
        float strafe = command.strafe();
        boolean jump = command.jump();
        boolean sneak = command.sneak();
        boolean sprint = command.sprint();

        if (hasMovementTarget) {
            forward = clamp(command.forward() * (1.0F - blend) + prediction[0] * blend, -1.0F, 1.0F);
            strafe = clamp(command.strafe() * (1.0F - blend) + prediction[1] * blend, -1.0F, 1.0F);
            jump = jump || (frame.self().onGround() && prediction[2] > 0.35F);
            sneak = sneak || prediction[3] > 0.45F;
            sprint = sprint || (forward > 0.15F && prediction[4] > 0.35F);
        }

        float predictedYawDelta = clamp(prediction[11] * 90.0F, -18.0F, 18.0F) * 0.045F;
        float predictedPitchDelta = clamp(prediction[12] * 45.0F, -10.0F, 10.0F) * 0.045F;
        float baseLookYaw = command.hasLookTarget()
                ? command.lookYaw()
                : actor == null ? frame.self().yaw() : actor.getYHeadRot();
        float baseLookPitch = command.hasLookTarget()
                ? command.lookPitch()
                : actor == null ? frame.self().pitch() : actor.getXRot();
        float learnedLookYaw = wrapDegrees(baseLookYaw + predictedYawDelta);
        float learnedLookPitch = clamp(baseLookPitch + predictedPitchDelta, -90.0F, 90.0F);
        boolean learnedCameraMotion = Math.abs(predictedYawDelta) > 0.04F
                || Math.abs(predictedPitchDelta) > 0.04F;
        boolean hasLookTarget = command.hasLookTarget() || learnedCameraMotion;

        return new MotorCommand(
                forward,
                strafe,
                jump,
                sneak,
                sprint,
                hasLookTarget,
                hasLookTarget ? learnedLookYaw : command.lookYaw(),
                hasLookTarget ? learnedLookPitch : command.lookPitch(),
                command.focusEntityId(),
                command.description() + (learnedCameraMotion ? " [human camera blend]" : ""),
                hasMovementTarget,
                command.movementYaw()
        );
    }

    public long trainingSamples() {
        return this.trainingSamples;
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
        tag.putInt("Version", 1);
        tag.putLong("TrainingSamples", this.trainingSamples);
        tag.putLong("GameplaySamples", this.gameplaySamples);
        tag.putLong("InventorySamples", this.inventorySamples);
        tag.putFloat("LastLoss", this.lastLoss);
        tag.putFloat("AverageLoss", this.averageLoss);
        tag.putBoolean("ExternalWeightsLoaded", this.externalWeightsLoaded);
        tag.putInt("ExternalWeightsHash", this.externalWeightsHash);
        tag.putByteArray("Weights", this.packWeights());
        return tag;
    }

    public void loadState(CompoundTag tag) {
        if (tag.getInt("Version") != 1 || !tag.contains("Weights")) return;
        byte[] bytes = tag.getByteArray("Weights");
        if (bytes.length != this.weightByteCount()) return;

        ByteBuffer buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        this.readWeights(buffer);
        this.trainingSamples = Math.max(0L, tag.getLong("TrainingSamples"));
        this.gameplaySamples = Math.max(0L, tag.getLong("GameplaySamples"));
        this.inventorySamples = Math.max(0L, tag.getLong("InventorySamples"));
        this.lastLoss = finiteOrZero(tag.getFloat("LastLoss"));
        this.averageLoss = finiteOrZero(tag.getFloat("AverageLoss"));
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
        if (magic != 0x32424846
                || inputCount != INPUT_COUNT
                || firstLayerCount != FIRST_LAYER_COUNT
                || secondLayerCount != SECOND_LAYER_COUNT
                || outputCount != OUTPUT_COUNT
                || buffer.remaining() != this.weightByteCount()) {
            return false;
        }
        this.readWeights(buffer);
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
        json.append("{\"version\":2,\"input\":");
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

    public String diagnosticsJson() {
        return "{\"trainingSamples\":" + this.trainingSamples
                + ",\"gameplaySamples\":" + this.gameplaySamples
                + ",\"inventorySamples\":" + this.inventorySamples
                + ",\"replaySize\":" + this.replay.size()
                + ",\"lastLoss\":" + this.lastLoss
                + ",\"averageLoss\":" + this.averageLoss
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

        double yawRadians = Math.toRadians(actor == null ? frame.self().yaw() : actor.getYHeadRot());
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
            input[24] = occupied / (float) HumanActionPacket.INVENTORY_SLOT_COUNT;
            input[25] = sample.selectedSlot() / 8.0F;
            input[26] = clamp(sample.inventoryCounts()[sample.selectedSlot()] / 64.0F, 0.0F, 1.0F);
            input[27] = clamp(sample.carriedCount() / 64.0F, 0.0F, 1.0F);
            input[28] = sample.inventoryChanged() ? 1.0F : 0.0F;
            input[29] = sample.mouseButton() < 0 ? -1.0F : sample.mouseButton() / 2.0F;
            input[30] = clamp(sample.mouseX() / (float) sample.screenWidth(), 0.0F, 1.0F);
            input[31] = clamp(sample.mouseY() / (float) sample.screenHeight(), 0.0F, 1.0F);
            input[32] = clamp(sample.menuSlotCount() / 64.0F, 0.0F, 1.0F);
            input[33] = sample.inventoryDamage()[sample.selectedSlot()] > 0
                    ? clamp(sample.inventoryDamage()[sample.selectedSlot()] / 4096.0F, 0.0F, 1.0F)
                    : 0.0F;
        } else if (actor != null) {
            int occupied = 0;
            for (int i = 0; i < actor.getInventory().getContainerSize(); i++) {
                if (!actor.getInventory().getItem(i).isEmpty()) occupied++;
            }
            input[24] = occupied / (float) HumanActionPacket.INVENTORY_SLOT_COUNT;
            input[25] = actor.getInventory().selected / 8.0F;
            ItemStack held = actor.getMainHandItem();
            input[26] = clamp(held.getCount() / 64.0F, 0.0F, 1.0F);
            input[27] = actor.containerMenu.getCarried().isEmpty()
                    ? 0.0F
                    : clamp(actor.containerMenu.getCarried().getCount() / 64.0F, 0.0F, 1.0F);
            input[32] = clamp(actor.containerMenu.slots.size() / 64.0F, 0.0F, 1.0F);
            input[33] = held.isDamageableItem()
                    ? clamp((held.getMaxDamage() - held.getDamageValue()) / 4096.0F, 0.0F, 1.0F)
                    : 0.0F;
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
            loss += error * error;
            outputDelta[output] = 2.0F * error * (1.0F - pass.output()[output] * pass.output()[output]);
            activeOutputs++;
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
