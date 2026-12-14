package dev.xine.friend.brain;

import com.google.gson.Gson;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

import java.util.Comparator;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

public final class NeuralPolicy {
    private static final Gson GSON = new Gson();
    private static final int INPUT_COUNT = 26;
    private static final int FIRST_LAYER_COUNT = 64;
    private static final int SECOND_LAYER_COUNT = 64;
    private static final int LEGACY_NEURON_COUNT = 24;
    private static final int OUTPUT_COUNT = 8;

    private final float[][] dendrites = new float[FIRST_LAYER_COUNT][INPUT_COUNT];
    private final float[][] recurrentSynapses = new float[FIRST_LAYER_COUNT][FIRST_LAYER_COUNT];
    private final float[][] associativeSynapses = new float[SECOND_LAYER_COUNT][FIRST_LAYER_COUNT];
    private final float[][] axons = new float[OUTPUT_COUNT][SECOND_LAYER_COUNT];
    private final float[] membrane = new float[FIRST_LAYER_COUNT];
    private final float[] lastInput = new float[INPUT_COUNT];
    private final float[] lastPreviousMembrane = new float[FIRST_LAYER_COUNT];
    private final float[] lastFirstInputPotential = new float[FIRST_LAYER_COUNT];
    private final float[] lastFirstRecurrentPotential = new float[FIRST_LAYER_COUNT];
    private final float[] lastFirstCandidate = new float[FIRST_LAYER_COUNT];
    private final float[] lastFirstGate = new float[FIRST_LAYER_COUNT];
    private final float[] lastSecondPotential = new float[SECOND_LAYER_COUNT];
    private final float[] lastSecondActivation = new float[SECOND_LAYER_COUNT];
    private final float[] lastOutputPotential = new float[OUTPUT_COUNT];
    private final float[] lastOutputActivation = new float[OUTPUT_COUNT];
    private long lastEvaluationTick = -1L;

    private static final String[] INPUT_NAMES = {
            "hostile_proximity", "health_deficit", "player_looking_at_friend",
            "player_near", "player_present", "player_distance_falloff", "player_peripheral",
            "player_familiarity", "player_avoidance", "social_motivation", "curiosity_motivation",
            "fatigue_motivation", "new_entity_observed", "passive_entity_proximity",
            "front_block", "left_block", "right_block", "on_ground", "in_water", "night",
            "raining", "focus_direction_x", "focus_direction_z", "focus_distance",
            "nearby_entity_density", "competence_motivation"
    };

    private static final String[] OUTPUT_NAMES = {
            "safety", "social", "curiosity", "gaze", "movement", "obstacle_avoidance",
            "caution", "jump"
    };

    public NeuralPolicy() {
        this.configureSensoryNeurons();
        this.configureExpandedSensoryNeurons();
        this.configureRecurrentConnections();
        this.configureAssociativeConnections();
        this.configureOutputConnections();
    }

    public static int[] hiddenLayerSizes() {
        return new int[]{FIRST_LAYER_COUNT, SECOND_LAYER_COUNT};
    }

    public NeuralDecision evaluate(
            PerceptionFrame frame,
            MotivationState motivation,
            Optional<EntityObservation> focus,
            Set<UUID> newlyObserved,
            RelationshipSystem relationships
    ) {
        float[] input = this.encode(frame, motivation, focus, newlyObserved, relationships);
        float[] previous = this.membrane.clone();
        System.arraycopy(input, 0, this.lastInput, 0, INPUT_COUNT);
        System.arraycopy(previous, 0, this.lastPreviousMembrane, 0, FIRST_LAYER_COUNT);
        this.lastEvaluationTick = frame.gameTick();

        for (int neuron = 0; neuron < FIRST_LAYER_COUNT; neuron++) {
            double sensoryPotential = 0.0D;
            double recurrentPotential = 0.0D;
            for (int signal = 0; signal < INPUT_COUNT; signal++) {
                sensoryPotential += this.dendrites[neuron][signal] * input[signal];
            }
            for (int source = 0; source < FIRST_LAYER_COUNT; source++) {
                recurrentPotential += this.recurrentSynapses[neuron][source] * previous[source];
            }
            double potential = sensoryPotential + recurrentPotential;

            this.lastFirstInputPotential[neuron] = (float) sensoryPotential;
            this.lastFirstRecurrentPotential[neuron] = (float) recurrentPotential;
            float candidate = (float) Math.tanh(potential);
            float gate = sigmoid(0.85F + Math.abs(candidate) * 0.35F);
            this.lastFirstCandidate[neuron] = candidate;
            this.lastFirstGate[neuron] = gate;
            this.membrane[neuron] = clamp(
                    previous[neuron] * (1.0F - gate) + candidate * gate,
                    -1.0F,
                    1.0F
            );
        }

        float[] cognitiveLayer = new float[SECOND_LAYER_COUNT];
        for (int neuron = 0; neuron < SECOND_LAYER_COUNT; neuron++) {
            double potential = 0.0D;
            for (int source = 0; source < FIRST_LAYER_COUNT; source++) {
                potential += this.associativeSynapses[neuron][source] * this.membrane[source];
            }
            this.lastSecondPotential[neuron] = (float) potential;
            cognitiveLayer[neuron] = (float) Math.tanh(potential);
            this.lastSecondActivation[neuron] = cognitiveLayer[neuron];
        }

        float[] output = new float[OUTPUT_COUNT];
        for (int action = 0; action < OUTPUT_COUNT; action++) {
            double potential = 0.0D;
            for (int neuron = 0; neuron < SECOND_LAYER_COUNT; neuron++) {
                potential += this.axons[action][neuron] * cognitiveLayer[neuron];
            }
            this.lastOutputPotential[action] = (float) potential;
            output[action] = sigmoid((float) potential);
            this.lastOutputActivation[action] = output[action];
        }

        float preferredSide = input[15] > input[16] ? 1.0F : -1.0F;
        return new NeuralDecision(
                output[0],
                output[1],
                output[2],
                output[3],
                output[4],
                output[5],
                output[6],
                output[7],
                preferredSide
        );
    }

    public String debugTraceJson() {
        if (this.lastEvaluationTick < 0L) {
            return "{\"available\":false}";
        }

        StringBuilder json = new StringBuilder(48000);
        json.append("{\"available\":true,\"tick\":").append(this.lastEvaluationTick)
                .append(",\"topology\":{\"input\":").append(INPUT_COUNT)
                .append(",\"hidden1\":").append(FIRST_LAYER_COUNT)
                .append(",\"hidden2\":").append(SECOND_LAYER_COUNT)
                .append(",\"output\":").append(OUTPUT_COUNT).append("},\"inputs\":[");
        for (int input = 0; input < INPUT_COUNT; input++) {
            if (input > 0) json.append(',');
            json.append("{\"id\":").append(input).append(",\"name\":")
                    .append(GSON.toJson(INPUT_NAMES[input]))
                    .append(",\"value\":").append(jsonNumber(this.lastInput[input])).append('}');
        }

        json.append("],\"layer1\":[");
        for (int neuron = 0; neuron < FIRST_LAYER_COUNT; neuron++) {
            if (neuron > 0) json.append(',');
            json.append("{\"id\":").append(neuron)
                    .append(",\"sensoryPotential\":").append(jsonNumber(this.lastFirstInputPotential[neuron]))
                    .append(",\"recurrentPotential\":").append(jsonNumber(this.lastFirstRecurrentPotential[neuron]))
                    .append(",\"totalPotential\":").append(jsonNumber(this.lastFirstInputPotential[neuron] + this.lastFirstRecurrentPotential[neuron]))
                    .append(",\"previousMembrane\":").append(jsonNumber(this.lastPreviousMembrane[neuron]))
                    .append(",\"candidate\":").append(jsonNumber(this.lastFirstCandidate[neuron]))
                    .append(",\"gate\":").append(jsonNumber(this.lastFirstGate[neuron]))
                    .append(",\"activation\":").append(jsonNumber(this.membrane[neuron]))
                    .append(",\"active\":").append(Math.abs(this.membrane[neuron]) > 0.05F)
                    .append(",\"sensoryConnections\":[");
            boolean first = true;
            for (int input = 0; input < INPUT_COUNT; input++) {
                float weight = this.dendrites[neuron][input];
                if (weight == 0.0F) continue;
                if (!first) json.append(',');
                first = false;
                json.append("{\"input\":").append(input).append(",\"name\":")
                        .append(GSON.toJson(INPUT_NAMES[input]))
                        .append(",\"value\":").append(jsonNumber(this.lastInput[input]))
                        .append(",\"weight\":").append(jsonNumber(weight))
                        .append(",\"contribution\":").append(jsonNumber(weight * this.lastInput[input])).append('}');
            }
            json.append("],\"recurrentConnections\":[");
            first = true;
            for (int source = 0; source < FIRST_LAYER_COUNT; source++) {
                float weight = this.recurrentSynapses[neuron][source];
                if (weight == 0.0F) continue;
                if (!first) json.append(',');
                first = false;
                json.append("{\"sourceNeuron\":").append(source)
                        .append(",\"previousActivation\":").append(jsonNumber(this.lastPreviousMembrane[source]))
                        .append(",\"weight\":").append(jsonNumber(weight))
                        .append(",\"contribution\":").append(jsonNumber(weight * this.lastPreviousMembrane[source])).append('}');
            }
            json.append("]}");
        }

        json.append("],\"layer2\":[");
        for (int neuron = 0; neuron < SECOND_LAYER_COUNT; neuron++) {
            if (neuron > 0) json.append(',');
            json.append("{\"id\":").append(neuron)
                    .append(",\"potential\":").append(jsonNumber(this.lastSecondPotential[neuron]))
                    .append(",\"activation\":").append(jsonNumber(this.lastSecondActivation[neuron]))
                    .append(",\"active\":").append(Math.abs(this.lastSecondActivation[neuron]) > 0.05F)
                    .append(",\"incoming\":[");
            boolean first = true;
            for (int source = 0; source < FIRST_LAYER_COUNT; source++) {
                float weight = this.associativeSynapses[neuron][source];
                if (weight == 0.0F) continue;
                if (!first) json.append(',');
                first = false;
                json.append("{\"sourceNeuron\":").append(source)
                        .append(",\"sourceActivation\":").append(jsonNumber(this.membrane[source]))
                        .append(",\"weight\":").append(jsonNumber(weight))
                        .append(",\"contribution\":").append(jsonNumber(weight * this.membrane[source])).append('}');
            }
            json.append("]}");
        }

        json.append("],\"outputs\":[");
        for (int action = 0; action < OUTPUT_COUNT; action++) {
            if (action > 0) json.append(',');
            json.append("{\"id\":").append(action).append(",\"name\":")
                    .append(GSON.toJson(OUTPUT_NAMES[action]))
                    .append(",\"potential\":").append(jsonNumber(this.lastOutputPotential[action]))
                    .append(",\"activation\":").append(jsonNumber(this.lastOutputActivation[action]))
                    .append(",\"incoming\":[");
            boolean first = true;
            for (int source = 0; source < SECOND_LAYER_COUNT; source++) {
                float weight = this.axons[action][source];
                if (weight == 0.0F) continue;
                if (!first) json.append(',');
                first = false;
                json.append("{\"sourceNeuron\":").append(source)
                        .append(",\"sourceActivation\":").append(jsonNumber(this.lastSecondActivation[source]))
                        .append(",\"weight\":").append(jsonNumber(weight))
                        .append(",\"contribution\":").append(jsonNumber(weight * this.lastSecondActivation[source])).append('}');
            }
            json.append("]}");
        }
        json.append("]}");
        return json.toString();
    }

    private static String jsonNumber(double value) {
        return Double.isFinite(value) ? Double.toString(value) : "null";
    }

    public MotorCommand modulate(MotorCommand command, NeuralDecision decision, SelfState self) {
        float forward = command.forward();
        float strafe = command.strafe();
        boolean jump = command.jump();

        if (Math.abs(forward) > 0.001F || Math.abs(strafe) > 0.001F) {
            float gait = 0.62F + decision.movementDrive() * 0.38F;
            forward *= gait;
            strafe *= gait;
        }

        if (forward > 0.1F && decision.obstacleDrive() > 0.58F) {
            strafe = decision.preferredSide() * (0.42F + decision.obstacleDrive() * 0.28F);
            forward *= 0.72F;
            jump = self.onGround() && decision.jumpDrive() > 0.78F;
        }

        return new MotorCommand(
                forward,
                strafe,
                jump,
                command.sneak(),
                command.sprint() && decision.movementDrive() > 0.48F,
                command.hasLookTarget(),
                command.lookYaw(),
                command.lookPitch(),
                command.focusEntityId(),
                command.description(),
                command.hasMovementTarget(),
                command.movementYaw()
        );
    }

    public CompoundTag saveState() {
        CompoundTag tag = new CompoundTag();
        tag.putInt("NeuralArchitectureVersion", 2);
        for (int i = 0; i < FIRST_LAYER_COUNT; i++) {
            tag.putFloat("LayerOneNeuron" + i, this.membrane[i]);
        }
        return tag;
    }

    public void loadState(CompoundTag tag) {
        boolean hasCurrentState = tag.contains("LayerOneNeuron0", Tag.TAG_FLOAT);
        for (int i = 0; i < FIRST_LAYER_COUNT; i++) {
            float state = 0.0F;
            if (hasCurrentState) {
                state = tag.getFloat("LayerOneNeuron" + i);
            } else if (i < LEGACY_NEURON_COUNT) {
                state = tag.getFloat("Neuron" + i);
            }
            this.membrane[i] = clamp(state, -1.0F, 1.0F);
        }
    }

    private float[] encode(
            PerceptionFrame frame,
            MotivationState motivation,
            Optional<EntityObservation> focus,
            Set<UUID> newlyObserved,
            RelationshipSystem relationships
    ) {
        float[] input = new float[INPUT_COUNT];
        EntityObservation player = frame.entities().stream()
                .filter(entity -> entity.visible() && entity.kind() == EntityKind.PLAYER)
                .min(Comparator.comparingDouble(EntityObservation::distance))
                .orElse(null);
        EntityObservation hostile = frame.entities().stream()
                .filter(entity -> entity.visible() && entity.kind() == EntityKind.HOSTILE)
                .min(Comparator.comparingDouble(EntityObservation::distance))
                .orElse(null);
        EntityObservation passive = frame.entities().stream()
                .filter(entity -> entity.visible() && entity.kind() == EntityKind.PASSIVE)
                .min(Comparator.comparingDouble(EntityObservation::distance))
                .orElse(null);

        input[0] = hostile == null ? 0.0F : closeness(hostile.distance(), 12.0D);
        input[1] = 1.0F - frame.self().healthRatio();
        input[2] = player != null && player.lookingAtSelf() ? 1.0F : 0.0F;
        input[3] = player == null ? 0.0F : closeness(player.distance(), 9.0D);
        input[4] = player == null ? 0.0F : 1.0F;
        input[5] = player == null ? 1.0F : closeness(player.distance(), 32.0D);
        input[6] = player != null && player.peripheral() ? 1.0F : 0.0F;
        input[7] = player == null ? 0.0F : (float) relationships.familiarity(player.id());
        input[8] = player == null ? 0.0F : (float) relationships.avoidance(player.id());
        input[9] = (float) motivation.social();
        input[10] = (float) motivation.curiosity();
        input[11] = (float) motivation.fatigue();
        input[12] = newlyObserved.isEmpty() ? 0.0F : 1.0F;
        input[13] = passive == null ? 0.0F : closeness(passive.distance(), 14.0D);

        float frontBlock = 0.0F;
        float leftBlock = 0.0F;
        float rightBlock = 0.0F;
        double yawRadians = Math.toRadians(frame.self().yaw());
        double forwardX = -Math.sin(yawRadians);
        double forwardZ = Math.cos(yawRadians);
        double rightX = Math.cos(yawRadians);
        double rightZ = Math.sin(yawRadians);
        for (BlockObservation observation : frame.blocks()) {
            BlockPos position = BlockPos.of(observation.packedPosition());
            double dx = position.getX() + 0.5D - frame.self().position().x();
            double dz = position.getZ() + 0.5D - frame.self().position().z();
            double forward = dx * forwardX + dz * forwardZ;
            double side = dx * rightX + dz * rightZ;
            if (forward > 0.1D && forward < 4.5D && Math.abs(side) < 1.6D) {
                frontBlock = Math.max(frontBlock, closeness(forward, 4.5D));
            }
            if (forward > 0.0D && forward < 4.0D && side < -0.25D) {
                leftBlock = Math.max(leftBlock, closeness(Math.abs(side) + forward * 0.25D, 4.0D));
            }
            if (forward > 0.0D && forward < 4.0D && side > 0.25D) {
                rightBlock = Math.max(rightBlock, closeness(Math.abs(side) + forward * 0.25D, 4.0D));
            }
        }
        input[14] = frontBlock;
        input[15] = leftBlock;
        input[16] = rightBlock;
        input[17] = frame.self().onGround() ? 1.0F : 0.0F;
        input[18] = frame.self().inWater() ? 1.0F : 0.0F;
        input[19] = frame.environment().isNight() ? 1.0F : 0.0F;
        input[20] = frame.environment().raining() ? 1.0F : 0.0F;

        EntityObservation target = focus.orElse(player != null ? player : hostile);
        if (target != null) {
            WorldVector relative = target.position().subtract(frame.self().position()).normalizeHorizontal();
            input[21] = (float) relative.x();
            input[22] = (float) relative.z();
            input[23] = closeness(target.distance(), 24.0D);
        }

        input[24] = Math.min(1.0F, frame.entities().size() / 8.0F);
        input[25] = (float) motivation.competence();
        return input;
    }

    private void configureSensoryNeurons() {
        connect(0, 0, 1.7F);
        connect(0, 1, 0.75F);
        connect(0, 14, 0.25F);

        connect(1, 2, 1.65F);
        connect(1, 3, 0.95F);
        connect(1, 7, 0.65F);
        connect(1, 8, -1.45F);
        connect(1, 9, 0.75F);

        connect(2, 10, 0.85F);
        connect(2, 11, -0.45F);
        connect(2, 12, 1.2F);
        connect(2, 13, 0.35F);

        connect(3, 4, 0.55F);
        connect(3, 5, 0.75F);
        connect(3, 21, 0.25F);
        connect(3, 22, 0.25F);
        connect(3, 23, 0.8F);
        connect(3, 25, 0.25F);

        connect(4, 14, 1.65F);
        connect(4, 15, -0.5F);
        connect(4, 16, -0.5F);
        connect(4, 17, 0.2F);

        connect(5, 11, 1.25F);
        connect(5, 18, 0.35F);
        connect(5, 20, 0.2F);

        connect(6, 12, 0.9F);
        connect(6, 10, 0.45F);
        connect(6, 19, 0.2F);

        connect(7, 4, -0.45F);
        connect(7, 5, 0.3F);
        connect(7, 10, 0.55F);
        connect(7, 24, 0.25F);

        for (int neuron = 8; neuron < LEGACY_NEURON_COUNT; neuron++) {
            int source = neuron - 8;
            connect(neuron, source, 0.34F);
            connect(neuron, (source + 7) % INPUT_COUNT, 0.12F);
        }
    }

    private void configureExpandedSensoryNeurons() {
        for (int neuron = LEGACY_NEURON_COUNT; neuron < FIRST_LAYER_COUNT; neuron++) {
            int feature = neuron - LEGACY_NEURON_COUNT;
            int primary = (feature * 7 + 3) % INPUT_COUNT;
            int secondary = (feature * 11 + 9) % INPUT_COUNT;
            int tertiary = (feature * 13 + 17) % INPUT_COUNT;

            connect(neuron, primary, feature % 2 == 0 ? 0.38F : -0.38F);
            connect(neuron, secondary, feature % 3 == 0 ? 0.24F : -0.24F);
            connect(neuron, tertiary, feature % 4 < 2 ? 0.14F : -0.14F);
        }
    }

    private void configureRecurrentConnections() {
        for (int neuron = 0; neuron < FIRST_LAYER_COUNT; neuron++) {
            this.recurrentSynapses[neuron][neuron] = 0.48F;
        }
        this.recurrentSynapses[1][0] = -0.12F;
        this.recurrentSynapses[2][1] = -0.1F;
        this.recurrentSynapses[3][4] = -0.18F;
        this.recurrentSynapses[4][3] = 0.12F;
        this.recurrentSynapses[6][2] = 0.16F;
        this.recurrentSynapses[7][5] = -0.12F;

        for (int neuron = 8; neuron < LEGACY_NEURON_COUNT; neuron++) {
            this.recurrentSynapses[neuron][neuron - 1] = 0.08F;
            this.recurrentSynapses[neuron - 1][neuron] = 0.05F;
        }

        for (int neuron = LEGACY_NEURON_COUNT; neuron < FIRST_LAYER_COUNT; neuron++) {
            int coreNeuron = (neuron - LEGACY_NEURON_COUNT) % LEGACY_NEURON_COUNT;
            this.recurrentSynapses[neuron][coreNeuron] = 0.07F;
            this.recurrentSynapses[coreNeuron][neuron] = 0.04F;
        }
    }

    private void configureAssociativeConnections() {
        for (int neuron = 0; neuron < SECOND_LAYER_COUNT; neuron++) {
            this.associativeSynapses[neuron][neuron] = 0.88F;
            this.associativeSynapses[neuron][(neuron + 1) % FIRST_LAYER_COUNT] = 0.06F;
            this.associativeSynapses[neuron][(neuron + 9) % FIRST_LAYER_COUNT] = -0.035F;
        }

        for (int neuron = 0; neuron < LEGACY_NEURON_COUNT; neuron++) {
            int firstFeature = LEGACY_NEURON_COUNT + (neuron * 7) % 40;
            int secondFeature = LEGACY_NEURON_COUNT + (neuron * 13 + 3) % 40;
            this.associativeSynapses[neuron][firstFeature] += 0.12F;
            this.associativeSynapses[neuron][secondFeature] -= 0.06F;
        }

        for (int neuron = LEGACY_NEURON_COUNT; neuron < SECOND_LAYER_COUNT; neuron++) {
            int coreNeuron = (neuron - LEGACY_NEURON_COUNT) % LEGACY_NEURON_COUNT;
            this.associativeSynapses[neuron][coreNeuron] += 0.18F;
            this.associativeSynapses[neuron][(coreNeuron + 7) % LEGACY_NEURON_COUNT] += 0.08F;
        }
    }

    private void configureOutputConnections() {
        this.axons[0][0] = 1.7F;
        this.axons[0][4] = 0.2F;
        this.axons[1][1] = 1.6F;
        this.axons[1][7] = 0.25F;
        this.axons[2][2] = 1.55F;
        this.axons[2][6] = 0.45F;
        this.axons[3][1] = 0.95F;
        this.axons[3][7] = 0.3F;
        this.axons[3][5] = -0.28F;
        this.axons[4][3] = 1.45F;
        this.axons[4][5] = -0.35F;
        this.axons[5][4] = 1.55F;
        this.axons[6][4] = -0.55F;
        this.axons[6][5] = 0.8F;
        this.axons[7][0] = 0.5F;
        this.axons[7][2] = 0.5F;
        this.axons[7][5] = -0.6F;

        for (int neuron = LEGACY_NEURON_COUNT; neuron < SECOND_LAYER_COUNT; neuron++) {
            for (int action = 0; action < OUTPUT_COUNT; action++) {
                if ((neuron * 3 + action * 5) % 17 == 0) {
                    float sign = (neuron + action) % 2 == 0 ? 1.0F : -1.0F;
                    this.axons[action][neuron] = sign * 0.035F;
                }
            }
        }
    }

    private void connect(int neuron, int input, float weight) {
        this.dendrites[neuron][input] = weight;
    }

    private static float closeness(double distance, double radius) {
        return (float) Math.max(0.0D, 1.0D - Math.max(0.0D, distance) / radius);
    }

    private static float sigmoid(float value) {
        return (float) (1.0D / (1.0D + Math.exp(-Math.max(-12.0F, Math.min(12.0F, value)))));
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }

    public record NeuralDecision(
            float safetyDrive,
            float socialDrive,
            float curiosityDrive,
            float gazeDrive,
            float movementDrive,
            float obstacleDrive,
            float cautionDrive,
            float jumpDrive,
            float preferredSide
    ) {
    }
}
