package dev.xine.friend.brain;

import com.google.gson.Gson;
import dev.xine.friend.motor.InputFrame;
import dev.xine.friend.lifecycle.AgentWorldData;
import dev.xine.friend.motor.ReactionDelayModel;
import dev.xine.friend.motor.ReactionKind;
import dev.xine.friend.motor.ReactionScheduler;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import dev.xine.friend.network.HumanActionPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerLevel;

import java.util.Optional;
import java.util.List;
import java.util.Set;
import java.util.UUID;

public final class FriendBrain {
    private static final Gson GSON = new Gson();
    private static final long NANOS_PER_GAME_TICK = 50_000_000L;

    private final MemorySystem memory = new MemorySystem();
    private final WorldMemory worldMemory = new WorldMemory();
    private final AttentionSystem attention = new AttentionSystem();
    private final MotivationSystem motivations = new MotivationSystem();
    private final RelationshipSystem relationships = new RelationshipSystem();
    private final NeuralPolicy neuralPolicy = new NeuralPolicy();
    private final HumanBehaviorModel humanBehaviorModel;
    private final WorldSkillMemory worldSkillMemory = new WorldSkillMemory();
    private final SurvivalTaskController survivalTaskController = new SurvivalTaskController();
    private final StructureKnowledge structureKnowledge = new StructureKnowledge();
    private final MinecraftKnowledgeBase minecraftKnowledgeBase = new MinecraftKnowledgeBase();
    private final SelfModel selfModel = new SelfModel();
    private final CognitiveWorkspace cognitiveWorkspace = new CognitiveWorkspace();
    private final NeuromodulatorSystem neuromodulators = new NeuromodulatorSystem();
    private final BasalGangliaSystem basalGanglia = new BasalGangliaSystem();
    private final CerebellarForwardModel cerebellum = new CerebellarForwardModel();
    private final EpisodicMemory episodicMemory = new EpisodicMemory();
    private final GoalSelector goalSelector;
    private final Planner planner = new Planner();
    private final PlanExecutor executor = new PlanExecutor();
    private final WorkingMemory workingMemory = new WorkingMemory();
    private final ProgressMonitor progressMonitor = new ProgressMonitor();
    private final ThreatEscapeController escapeController = new ThreatEscapeController();
    private final ReactionScheduler reactions;

    private Goal currentGoal;
    private Plan currentPlan;
    private long playerEngagementLastConfirmedTick = Long.MIN_VALUE;
    private PerceptionFrame lastFrame;
    private MotivationState lastMotivation;
    private NeuralPolicy.NeuralDecision lastNeuralDecision;
    private Optional<EntityObservation> lastFocus = Optional.empty();
    private Set<UUID> lastNewlyObserved = Set.of();
    private Goal lastCandidate;
    private MotorCommand lastPlannedCommand = MotorCommand.idle("Not evaluated");
    private MotorCommand lastFinalCommand = MotorCommand.idle("Not evaluated");
    private boolean lastWaitingForReaction;
    private String lastPlayerReleaseReason = "none";
    private UUID recentDamagerId;
    private long lastDamageTick = Long.MIN_VALUE;
    private float lastDamageAmount;
    private SelfModel.SelfSnapshot lastSelfSnapshot;
    private boolean previousActionFailed;

    public FriendBrain(long seed) {
        this.goalSelector = new GoalSelector(seed);
        this.reactions = new ReactionScheduler(new ReactionDelayModel(seed ^ 0x5DEECE66DL));
        this.humanBehaviorModel = new HumanBehaviorModel(seed);
    }

    public BrainOutput tick(PerceptionFrame frame) {
        return this.tick(frame, null);
    }

    public BrainOutput tick(PerceptionFrame frame, ServerPlayer actor) {
        if (this.currentPlan != null && this.currentPlan.isFinished()) {
            this.currentPlan = null;
            this.currentGoal = null;
            this.playerEngagementLastConfirmedTick = Long.MIN_VALUE;
            this.progressMonitor.reset();
        }
        if (this.currentGoal != null && this.currentGoal.isExpired(frame.gameTick())) {
            this.currentPlan = null;
            this.currentGoal = null;
            this.playerEngagementLastConfirmedTick = Long.MIN_VALUE;
            this.reactions.clear();
            this.progressMonitor.reset();
        }

        this.cognitiveWorkspace.beginTick(frame.gameTick());
        this.lastSelfSnapshot = this.selfModel.update(frame, actor);
        double sensoryPredictionError = this.cerebellum.observeOutcome(
                this.lastSelfSnapshot, frame.gameTick()
        );
        Set<UUID> newlyObserved = this.memory.update(frame);
        this.worldMemory.update(frame.blocks(), frame.gameTick());
        if (actor != null && actor.level() instanceof ServerLevel serverLevel) {
            this.structureKnowledge.tick(actor, serverLevel, frame.gameTick());
            this.minecraftKnowledgeBase.tick(serverLevel, frame.gameTick());
        }
        this.worldSkillMemory.attachMinecraftKnowledge(this.minecraftKnowledgeBase);
        this.relationships.update(frame);
        NeuromodulatorSystem.NeuromodulatorState previousNeuromodulators = this.neuromodulators.snapshot();
        MotivationState motivation = this.motivations.update(
                frame, newlyObserved, this.lastSelfSnapshot, previousNeuromodulators
        );
        this.publishSensoryContents(frame, actor, newlyObserved, motivation, this.lastSelfSnapshot);
        this.cognitiveWorkspace.competeAndBroadcast();
        double rewardPredictionError = this.basalGanglia.observeOutcome(
                frame,
                this.lastSelfSnapshot,
                newlyObserved.size(),
                this.previousActionFailed,
                motivation,
                this.cognitiveWorkspace,
                previousNeuromodulators
        );
        this.episodicMemory.observeOutcome(
                this.lastSelfSnapshot,
                frame.gameTick(),
                this.basalGanglia.lastReward(),
                rewardPredictionError,
                this.previousActionFailed
        );
        this.previousActionFailed = false;
        NeuromodulatorSystem.NeuromodulatorState currentNeuromodulators = this.neuromodulators.update(
                rewardPredictionError,
                this.cognitiveWorkspace.activation(CognitiveWorkspace.ContentType.NOVELTY),
                Math.max(
                        this.cognitiveWorkspace.activation(CognitiveWorkspace.ContentType.OBSTACLE),
                        Math.max(
                                this.cognitiveWorkspace.activation(CognitiveWorkspace.ContentType.MEMORY_RECALL),
                                sensoryPredictionError
                        )
                ),
                this.cognitiveWorkspace.activation(CognitiveWorkspace.ContentType.THREAT)
        );
        if (Math.max(Math.abs(rewardPredictionError), sensoryPredictionError) > 0.12D) {
            this.cognitiveWorkspace.publish(
                    CognitiveWorkspace.ContentType.PREDICTION_ERROR,
                    "reward:" + frame.gameTick(),
                    null,
                    null,
                    Math.abs(rewardPredictionError),
                    0.92D,
                    Math.abs(rewardPredictionError),
                    "reward_prediction_error=" + rewardPredictionError
                            + ";motor_prediction_error=" + sensoryPredictionError
            );
            this.cognitiveWorkspace.competeAndBroadcast();
        }
        Optional<EntityObservation> focus = this.attention.select(
                frame, newlyObserved, this.cognitiveWorkspace
        )
                .filter(entity -> entity.kind() != EntityKind.PLAYER);
        this.workingMemory.updateFocus(focus);
        NeuralPolicy.NeuralDecision neural = this.neuralPolicy.evaluate(
                frame, motivation, focus, newlyObserved, this.relationships
        );

        Optional<ThreatEscapeController.Decision> escapeDecision =
                this.escapeController.update(frame, actor);
        Goal candidate = this.goalSelector.select(
                frame, motivation, newlyObserved, this.currentGoal, this.relationships, neural
        ).orElse(null);
        if (escapeDecision.isPresent()) {
            WorldVector direction = ThreatEscapeController.directionForYaw(
                    escapeDecision.get().heading()
            );
            candidate = new Goal(
                    GoalType.ESCAPE,
                    null,
                    frame.self().position().add(direction.scale(12.0D)),
                    100,
                    frame.gameTick() + 2L,
                    "Continuously choosing an open route away from nearby threats"
            );
        } else if (this.currentGoal != null && this.currentGoal.type() == GoalType.ESCAPE) {
            this.currentGoal = null;
            this.currentPlan = null;
            this.progressMonitor.reset();
        }

        float[] actionSelectionState = this.basalGanglia.encodeState(
                frame, this.lastSelfSnapshot, motivation, this.cognitiveWorkspace, currentNeuromodulators
        );
        List<EpisodicMemory.Recall> recalledEpisodes =
                this.episodicMemory.recallSimilar(actionSelectionState, 3);
        for (EpisodicMemory.Recall recall : recalledEpisodes) {
            EpisodicMemory.Episode episode = recall.episode();
            this.cognitiveWorkspace.publish(
                    CognitiveWorkspace.ContentType.MEMORY_RECALL,
                    "episode:" + episode.actionTick() + ":" + episode.actionName(),
                    null,
                    episode.target(),
                    recall.similarity(),
                    0.92D,
                    episode.success() ? 0.03D : 0.32D,
                    episode.actionName() + " reward=" + episode.reward()
                            + " success=" + episode.success() + " " + episode.outcome()
            );
        }
        if (!recalledEpisodes.isEmpty()) {
            this.cognitiveWorkspace.competeAndBroadcast();
            actionSelectionState = this.basalGanglia.encodeState(
                    frame, this.lastSelfSnapshot, motivation, this.cognitiveWorkspace, currentNeuromodulators
            );
        }
        double[] episodicActionBias = this.episodicMemory.actionRewardBias(actionSelectionState);
        candidate = this.basalGanglia.selectGoal(
                candidate, this.currentGoal, actionSelectionState, episodicActionBias
        );

        this.lastFrame = frame;
        this.lastMotivation = motivation;
        this.lastNeuralDecision = neural;
        this.lastFocus = focus;
        this.lastNewlyObserved = Set.copyOf(newlyObserved);
        this.lastCandidate = candidate;
        if (candidate != null) {
            this.cognitiveWorkspace.publish(
                    CognitiveWorkspace.ContentType.ACTIVE_INTENTION,
                    candidate.key(),
                    candidate.targetEntityId(),
                    candidate.targetPosition(),
                    0.72D,
                    0.85D,
                    candidate.type() == GoalType.ESCAPE ? 1.0D : 0.18D,
                    candidate.rationale()
            );
        }
        this.cognitiveWorkspace.competeAndBroadcast();
        this.lastPlayerReleaseReason = this.updatePlayerEngagement(frame, motivation, neural, actor);

        boolean waitingForReaction = false;
        if (candidate == null) {
            this.reactions.clear();
        } else {
            Optional<ReactionScheduler.ScheduledReaction> pendingBefore = this.reactions.getPending();
            if (pendingBefore.isPresent()
                    && !pendingBefore.get().eventKey().equals(candidate.key())) {
                this.reactions.clear();
            }

            boolean sameGoal = this.currentGoal != null
                    && candidate.key().equals(this.currentGoal.key());
            boolean canReplaceCurrentGoal = this.currentGoal == null
                    || sameGoal
                    || candidate.priority() > this.currentGoal.priority();

            if (!sameGoal && canReplaceCurrentGoal) {
                if (candidate.type() == GoalType.ESCAPE
                        || candidate.type() == GoalType.EXPLORE
                        || candidate.type() == GoalType.IDLE) {
                    this.reactions.clear();
                    this.activate(candidate, frame.gameTick());
                } else if (this.reactions.getPending().isEmpty()) {
                    this.scheduleCandidate(candidate, focus, frame);
                }
            }

            Optional<ReactionScheduler.ScheduledReaction> pending = this.reactions.getPending();
            if (pending.isPresent() && pending.get().eventKey().equals(candidate.key())) {
                Optional<ReactionScheduler.ScheduledReaction> ready = this.reactions.pollReady(
                        frame.gameTick() * NANOS_PER_GAME_TICK
                );
                if (ready.isPresent()) {
                    if (canReplaceCurrentGoal && !sameGoal) {
                        this.activate(candidate, frame.gameTick());
                    }
                } else {
                    waitingForReaction = canReplaceCurrentGoal && !sameGoal;
                }
            }
        }

        PlanExecution execution = this.executor.execute(this.currentPlan, frame, focus);
        this.lastPlannedCommand = execution.command();
        MotorCommand command = this.neuralPolicy.modulate(
                execution.command(), neural, frame.self()
        );
        if (execution.failed()) {
            this.previousActionFailed = true;
            this.memory.recordEvent(
                    frame.gameTick(),
                    "PLAN_FAILED",
                    this.currentGoal == null ? null : this.currentGoal.targetEntityId(),
                    command.description()
            );
            this.currentPlan = null;
            this.currentGoal = null;
            this.playerEngagementLastConfirmedTick = Long.MIN_VALUE;
            this.progressMonitor.reset();
            command = MotorCommand.idle("The current plan failed; reconsidering the situation");
        }

        boolean survivalTaskActive = false;
        if (actor != null) {
            ServerPlayer demonstrator = findTrainingDemonstrator(actor);
            Optional<MotorCommand> survivalCommand = this.survivalTaskController.tick(
                    actor,
                    demonstrator,
                    frame,
                    this.worldSkillMemory,
                    escapeDecision.isEmpty()
            );
            if (survivalCommand.isPresent()) {
                command = survivalCommand.get();
                survivalTaskActive = true;
            }
        }

        if (escapeDecision.isEmpty()) {
            command = this.humanBehaviorModel.applyLearnedMovement(command, frame, actor, true);
        } else {
            command = this.escapeController.toCommand(frame, escapeDecision.get());
        }

        WorldVector progressTarget = this.currentGoal == null ? null : this.currentGoal.targetPosition();
        if (this.currentGoal != null && this.currentGoal.targetEntityId() != null) {
            progressTarget = frame.entities().stream()
                    .filter(entity -> entity.id().equals(this.currentGoal.targetEntityId()) && entity.visible())
                    .map(EntityObservation::position)
                    .findFirst()
                    .orElse(progressTarget);
        }

        if (survivalTaskActive) this.progressMonitor.reset();
        boolean stuck = !survivalTaskActive && this.progressMonitor.update(
                frame.gameTick(),
                this.currentGoal == null ? null : this.currentGoal.key(),
                frame.self().position(),
                progressTarget,
                command.forward() > 0.1F
        );

        if (stuck && this.currentPlan != null) {
            this.previousActionFailed = true;
            this.currentPlan.fail();
            this.memory.recordEvent(
                    frame.gameTick(),
                    "BLOCKED",
                    this.currentGoal == null ? null : this.currentGoal.targetEntityId(),
                    "Movement made no measurable progress; the plan was abandoned"
            );
            this.currentPlan = null;
            this.currentGoal = null;
            this.progressMonitor.reset();
            command = MotorCommand.idle("Movement stalled; reconsidering the route");
        }

        if (escapeDecision.isPresent()) {
            command = this.escapeController.toCommand(frame, escapeDecision.get());
        }

        double cognitiveLoad = Math.min(
                1.0D,
                0.18D + frame.entities().size() * 0.035D + (this.currentPlan == null ? 0.0D : 0.22D)
        );
        this.workingMemory.updateDecision(this.currentGoal, command.description(), cognitiveLoad);
        this.lastFinalCommand = command;
        this.lastWaitingForReaction = waitingForReaction;

        boolean escaping = escapeDecision.isPresent();
        int selectedSlot = actor == null ? 0 : actor.getInventory().selected;
        if (actor != null && !escaping && !survivalTaskActive) {
            selectedSlot = this.humanBehaviorModel.predictSelectedHotbarSlot(frame, actor);
        }
        boolean attackTargetInReach = frame.entities().stream().anyMatch(entity ->
                entity.visible()
                        && entity.distance() <= 5.0D
                        && (entity.kind() == EntityKind.HOSTILE
                        || (entity.kind() == EntityKind.PASSIVE
                        && actor != null
                        && actor.getFoodData().getFoodLevel() <= 12))
        );
        boolean canEat = actor != null
                && actor.getMainHandItem().isEdible()
                && actor.getFoodData().getFoodLevel() < 20;
        boolean hasUsableBlockTarget = frame.blocks().stream().anyMatch(block ->
                block.centerRay() && block.hit() && block.distance() <= 5.0D
        );
        InputFrame input = new InputFrame(
                command.forward(), command.strafe(), command.jump(), command.sneak(), command.sprint(),
                !escaping && attackTargetInReach && this.humanBehaviorModel.predictedAttack(),
                !escaping && (canEat || hasUsableBlockTarget) && this.humanBehaviorModel.predictedUse(),
                selectedSlot,
                0.0F,
                0.0F
        );

        this.cerebellum.rememberDecision(
                actionSelectionState,
                command,
                this.lastSelfSnapshot,
                frame.gameTick()
        );
        int selectedAction = BasalGangliaSystem.actionIndexFor(
                this.currentGoal, command, survivalTaskActive
        );
        this.episodicMemory.rememberDecision(
                actionSelectionState,
                selectedAction,
                BasalGangliaSystem.actionName(selectedAction),
                this.currentGoal,
                this.lastSelfSnapshot,
                frame.gameTick()
        );
        this.basalGanglia.rememberDecision(
                frame,
                this.lastSelfSnapshot,
                motivation,
                this.cognitiveWorkspace,
                this.neuromodulators.snapshot(),
                this.currentGoal,
                command,
                survivalTaskActive
        );

        return new BrainOutput(
                input,
                command.hasLookTarget(),
                command.lookYaw(),
                command.lookPitch(),
                escapeDecision.isPresent() ? GoalType.ESCAPE.name()
                        : this.currentGoal == null ? null : this.currentGoal.type().name(),
                focus.map(EntityObservation::id).orElse(null),
                waitingForReaction,
                command.description(),
                command.hasMovementTarget(),
                command.movementYaw(),
                command.hasBodyYawTarget(),
                command.bodyYawTarget()
        );
    }

    private void publishSensoryContents(
            PerceptionFrame frame,
            ServerPlayer actor,
            Set<UUID> newlyObserved,
            MotivationState motivation,
            SelfModel.SelfSnapshot self
    ) {
        for (EntityObservation entity : frame.entities()) {
            if (!entity.visible()) continue;
            List<MinecraftKnowledgeBase.SemanticFact> entityFacts =
                    this.minecraftKnowledgeBase.factsAbout(entity.typeId());
            for (int factIndex = 0; factIndex < Math.min(2, entityFacts.size()); factIndex++) {
                MinecraftKnowledgeBase.SemanticFact fact = entityFacts.get(factIndex);
                this.cognitiveWorkspace.publish(
                        CognitiveWorkspace.ContentType.SEMANTIC_KNOWLEDGE,
                        fact.subject() + ":" + fact.relation() + ":" + fact.object(),
                        entity.id(),
                        entity.position(),
                        0.34D,
                        0.98D,
                        0.02D,
                        fact.relation() + "=" + fact.object()
                );
            }

            if (entity.kind() == EntityKind.HOSTILE) {
                double proximity = Math.max(0.0D, 1.0D - entity.distance() / 20.0D);
                this.cognitiveWorkspace.publish(
                        CognitiveWorkspace.ContentType.THREAT,
                        entity.typeId() + ":" + entity.id(),
                        entity.id(),
                        entity.position(),
                        proximity,
                        0.92D,
                        Math.max(0.1D, 1.0D - entity.distance() / 12.0D),
                        "visible_hostile"
                );
            }

            if (newlyObserved.contains(entity.id())) {
                this.cognitiveWorkspace.publish(
                        CognitiveWorkspace.ContentType.NOVELTY,
                        entity.typeId() + ":" + entity.id(),
                        entity.id(),
                        entity.position(),
                        entity.kind() == EntityKind.HOSTILE ? 0.4D : 0.82D,
                        0.86D,
                        0.12D,
                        "first_direct_observation"
                );
            }

            if (entity.kind() == EntityKind.PLAYER && entity.lookingAtSelf()) {
                this.cognitiveWorkspace.publish(
                        CognitiveWorkspace.ContentType.SOCIAL_CUE,
                        entity.id().toString(),
                        entity.id(),
                        entity.position(),
                        0.64D,
                        0.8D,
                        0.16D,
                        "player_attention_detected"
                );
            }
        }

        BlockObservation nearestObstacle = frame.blocks().stream()
                .filter(BlockObservation::hit)
                .filter(BlockObservation::solid)
                .filter(BlockObservation::centerRay)
                .filter(block -> block.distance() <= 4.0D)
                .min(java.util.Comparator.comparingDouble(BlockObservation::distance))
                .orElse(null);
        if (nearestObstacle != null) {
            List<MinecraftKnowledgeBase.SemanticFact> blockFacts =
                    this.minecraftKnowledgeBase.factsAbout(nearestObstacle.blockId());
            for (int factIndex = 0; factIndex < Math.min(4, blockFacts.size()); factIndex++) {
                MinecraftKnowledgeBase.SemanticFact fact = blockFacts.get(factIndex);
                this.cognitiveWorkspace.publish(
                        CognitiveWorkspace.ContentType.SEMANTIC_KNOWLEDGE,
                        fact.subject() + ":" + fact.relation() + ":" + fact.object(),
                        null,
                        null,
                        0.42D,
                        0.99D,
                        0.04D,
                        fact.relation() + "=" + fact.object()
                );
            }
            this.cognitiveWorkspace.publish(
                    CognitiveWorkspace.ContentType.OBSTACLE,
                    nearestObstacle.blockId() + ":" + nearestObstacle.packedPosition(),
                    null,
                    new WorldVector(
                            net.minecraft.core.BlockPos.of(nearestObstacle.packedPosition()).getX() + 0.5D,
                            net.minecraft.core.BlockPos.of(nearestObstacle.packedPosition()).getY() + 0.5D,
                            net.minecraft.core.BlockPos.of(nearestObstacle.packedPosition()).getZ() + 0.5D
                    ),
                    Math.max(0.0D, 1.0D - nearestObstacle.distance() / 4.0D),
                    0.96D,
                    Math.max(0.0D, 1.0D - nearestObstacle.distance() / 2.5D),
                    "center_view_ray_blocking_path"
            );
        }

        if (self.hungerNeed() > 0.05D) {
            this.cognitiveWorkspace.publish(
                    CognitiveWorkspace.ContentType.BODY_NEED,
                    "hunger",
                    null,
                    null,
                    self.hungerNeed(),
                    0.98D,
                    self.hungerNeed(),
                    "food_level_and_energy_reserve"
            );
        }
        if (self.injuryNeed() > 0.04D) {
            this.cognitiveWorkspace.publish(
                    CognitiveWorkspace.ContentType.BODY_NEED,
                    "injury",
                    null,
                    null,
                    self.injuryNeed(),
                    0.98D,
                    Math.max(self.injuryNeed(), self.fallRisk()),
                    "health_and_fall_risk"
            );
        }

        if (actor != null) {
            if (!actor.getMainHandItem().isEmpty()) {
                String heldItemId = net.minecraft.core.registries.BuiltInRegistries.ITEM
                        .getKey(actor.getMainHandItem().getItem()).toString();
                List<MinecraftKnowledgeBase.SemanticFact> heldItemFacts =
                        this.minecraftKnowledgeBase.factsAbout(heldItemId);
                for (int factIndex = 0; factIndex < Math.min(3, heldItemFacts.size()); factIndex++) {
                    MinecraftKnowledgeBase.SemanticFact fact = heldItemFacts.get(factIndex);
                    this.cognitiveWorkspace.publish(
                            CognitiveWorkspace.ContentType.SEMANTIC_KNOWLEDGE,
                            fact.subject() + ":" + fact.relation() + ":" + fact.object(),
                            null,
                            frame.self().position(),
                            0.38D,
                            0.98D,
                            0.02D,
                            fact.relation() + "=" + fact.object()
                    );
                }
            }
            String stage = MinecraftCompletionPlanner.stage(actor);
            this.cognitiveWorkspace.publish(
                    CognitiveWorkspace.ContentType.TASK_CONTEXT,
                    "survival_stage:" + stage,
                    null,
                    null,
                    0.36D,
                    0.8D,
                    0.08D,
                    "inventory_and_recipe_dependency_context"
            );
        }

        List<MemoryEvent> episodes = this.memory.recentEpisodes();
        if (!episodes.isEmpty()) {
            MemoryEvent latest = episodes.get(episodes.size() - 1);
            long age = Math.max(0L, frame.gameTick() - latest.tick());
            if (age <= 80L) {
                this.cognitiveWorkspace.publish(
                        CognitiveWorkspace.ContentType.MEMORY_RECALL,
                        latest.kind() + ":" + latest.tick(),
                        latest.subjectId(),
                        null,
                        Math.max(0.0D, 1.0D - age / 80.0D),
                        0.78D,
                        latest.kind().equals("DAMAGED") || latest.kind().equals("BLOCKED") ? 0.7D : 0.12D,
                        latest.detail()
                );
            }
        }
    }

    private static ServerPlayer findTrainingDemonstrator(ServerPlayer actor) {
        if (actor == null || actor.getServer() == null) return null;
        UUID ownerId = AgentWorldData.get(actor.getServer()).getTrainingOwnerId();
        if (ownerId == null) return null;
        ServerPlayer owner = actor.getServer().getPlayerList().getPlayer(ownerId);
        return owner != null
                && owner.serverLevel() == actor.serverLevel()
                && !MinecraftPerception.isIgnoredPlayer(owner) ? owner : null;
    }

    public void learnFromHuman(MinecraftPerception.CaptureResult perception, ServerPlayer demonstrator, HumanActionPacket sample) {
        this.learnFromHuman(perception, demonstrator, sample, List.of());
    }

    public void learnFromHuman(
            MinecraftPerception.CaptureResult perception,
            ServerPlayer demonstrator,
            HumanActionPacket sample,
            List<String> events
    ) {
        this.humanBehaviorModel.learn(perception.frame(), demonstrator, sample, events);
        this.worldSkillMemory.observeDemonstratorFrame(demonstrator, perception.frame());
    }

    public void recordDemonstratedBlockBreak(
            String blockId,
            net.minecraft.world.level.block.state.BlockState state,
            long tick,
            net.minecraft.core.BlockPos pos,
            ServerPlayer player
    ) {
        this.worldSkillMemory.recordBlockBreak(blockId, state, tick, pos, player);
    }

    public void recordDemonstratedBlockPlace(String blockId, String itemId, long tick, int x, int y, int z) {
        this.worldSkillMemory.recordBlockPlace(blockId, itemId, tick, x, y, z);
    }

    public void recordDemonstratedCraft(
            String outputId,
            int outputCount,
            java.util.Map<String, Integer> ingredients,
            int gridSize,
            long tick
    ) {
        this.worldSkillMemory.recordCraft(outputId, outputCount, ingredients, gridSize, tick);
    }

    public void recordDemonstratedSmelt(String outputId, int count, long tick) {
        this.worldSkillMemory.recordSmelt(outputId, count, tick);
    }

    public void recordDemonstratedPickup(String itemId, int count, long tick, int x, int y, int z) {
        this.worldSkillMemory.recordPickup(itemId, count, tick, x, y, z);
    }

    public String worldSkillSummary() {
        return this.worldSkillMemory.summary();
    }

    public String latestTrainingExampleJson() {
        return this.humanBehaviorModel.latestTrainingExampleJson();
    }

    public boolean externalPolicyLoaded() {
        return this.humanBehaviorModel.externalWeightsLoaded();
    }

    public int externalPolicyHash() {
        return this.humanBehaviorModel.externalWeightsHash();
    }

    public boolean loadExternalBehaviorWeights(byte[] bytes) {
        return this.humanBehaviorModel.loadExternalWeights(bytes);
    }

    public long learnedDemonstrationCount() {
        return this.humanBehaviorModel.trainingSamples();
    }

    public long learnedGameplaySampleCount() {
        return this.humanBehaviorModel.gameplaySamples();
    }

    public long learnedInventorySampleCount() {
        return this.humanBehaviorModel.inventorySamples();
    }

    public long learnedHotbarSampleCount() {
        return this.humanBehaviorModel.hotbarSamples();
    }

    public long learnedHotbarSwitchSampleCount() {
        return this.humanBehaviorModel.hotbarSwitchSamples();
    }

    public float learnedTrainingLoss() {
        return this.humanBehaviorModel.averageLoss();
    }

    public long learnedTemporalActionSamples() {
        return this.humanBehaviorModel.temporalActionSamples();
    }

    public long learnedTemporalGameplaySamples() {
        return this.humanBehaviorModel.temporalGameplaySamples();
    }

    public long learnedTemporalTransitionSamples() {
        return this.humanBehaviorModel.temporalTransitionSamples();
    }

    public float learnedTemporalActionLoss() {
        return this.humanBehaviorModel.temporalActionLoss();
    }

    public float learnedTemporalPredictionLoss() {
        return this.humanBehaviorModel.temporalPredictionLoss();
    }

    public void reportDamage(
            UUID attackerId,
            double attackerX,
            double attackerY,
            double attackerZ,
            double selfX,
            double selfY,
            double selfZ,
            float amount,
            long gameTick
    ) {
        this.lastDamageTick = gameTick;
        this.lastDamageAmount = Math.max(0.0F, amount);
        this.recentDamagerId = attackerId;
        if (attackerId != null) {
            this.escapeController.recordDamage(
                    new WorldVector(attackerX, attackerY, attackerZ),
                    gameTick
            );
            this.relationships.recordInteraction(attackerId, -0.08D, 0.22D, gameTick);
        }
        this.currentGoal = null;
        this.currentPlan = null;
        this.reactions.clear();
        this.progressMonitor.reset();
        this.memory.recordEvent(
                gameTick,
                "DAMAGED",
                attackerId,
                "Received " + amount + " damage; evaluating a response"
        );
    }

    public String neuralDiagnosticsJson() {
        return this.neuralPolicy.debugTraceJson();
    }

    public String temporalDiagnosticsJson() {
        return this.humanBehaviorModel.temporalDiagnosticsJson();
    }

    public String cognitionDiagnosticsJson() {
        if (this.lastFrame == null) {
            return "{\"available\":false}";
        }

        StringBuilder json = new StringBuilder(12000);
        json.append("{\"available\":true,\"tick\":").append(this.lastFrame.gameTick())
                .append(",\"knowledge\":").append(this.minecraftKnowledgeBase.diagnosticsJson())
                .append(",\"knownChests\":").append(this.structureKnowledge.knownChestCount())
                .append(",\"knownStructures\":").append(this.structureKnowledge.knownStructureCount())
                .append(",\"selfModel\":").append(this.selfModel.diagnosticsJson(this.lastSelfSnapshot))
                .append(",\"cognitiveWorkspace\":").append(this.cognitiveWorkspace.diagnosticsJson())
                .append(",\"neuromodulators\":").append(this.neuromodulators.diagnosticsJson())
                .append(",\"basalGanglia\":").append(this.basalGanglia.diagnosticsJson())
                .append(",\"cerebellum\":").append(this.cerebellum.diagnosticsJson())
                .append(",\"episodicMemory\":").append(this.episodicMemory.diagnosticsJson())
                .append(",\"self\":{\"position\":[")
                .append(this.lastFrame.self().position().x()).append(',')
                .append(this.lastFrame.self().position().y()).append(',')
                .append(this.lastFrame.self().position().z()).append("],\"yaw\":")
                .append(this.lastFrame.self().yaw()).append(",\"pitch\":")
                .append(this.lastFrame.self().pitch()).append(",\"health\":")
                .append(this.lastFrame.self().health()).append(",\"onGround\":")
                .append(this.lastFrame.self().onGround()).append("},\"motivation\":");
        if (this.lastMotivation == null) {
            json.append("null");
        } else {
            json.append("{\"safety\":").append(this.lastMotivation.safety())
                    .append(",\"social\":").append(this.lastMotivation.social())
                    .append(",\"curiosity\":").append(this.lastMotivation.curiosity())
                    .append(",\"fatigue\":").append(this.lastMotivation.fatigue())
                    .append(",\"competence\":").append(this.lastMotivation.competence()).append('}');
        }

        json.append(",\"entities\":[");
        for (int i = 0; i < this.lastFrame.entities().size(); i++) {
            EntityObservation entity = this.lastFrame.entities().get(i);
            if (i > 0) json.append(',');
            json.append("{\"id\":").append(GSON.toJson(entity.id().toString()))
                    .append(",\"name\":").append(GSON.toJson(entity.displayName()))
                    .append(",\"type\":").append(GSON.toJson(entity.typeId()))
                    .append(",\"kind\":").append(GSON.toJson(entity.kind().name()))
                    .append(",\"distance\":").append(entity.distance())
                    .append(",\"position\":[")
                    .append(entity.position().x()).append(',')
                    .append(entity.position().y()).append(',')
                    .append(entity.position().z()).append("],\"velocity\":[")
                    .append(entity.velocity().x()).append(',')
                    .append(entity.velocity().y()).append(',')
                    .append(entity.velocity().z()).append("],\"peripheral\":")
                    .append(entity.peripheral()).append(",\"lookingAtFriend\":")
                    .append(entity.lookingAtSelf())
                    .append(",\"itemId\":").append(GSON.toJson(entity.itemId()))
                    .append(",\"itemCount\":").append(entity.itemCount());
            if (entity.kind() == EntityKind.PLAYER) {
                json.append(",\"familiarity\":").append(this.relationships.familiarity(entity.id()))
                        .append(",\"trust\":").append(this.relationships.trust(entity.id()))
                        .append(",\"avoidance\":").append(this.relationships.avoidance(entity.id()))
                        .append(",\"movingAway\":").append(GoalSelector.isPlayerMovingAway(this.lastFrame.self(), entity))
                        .append(",\"eligibleForSocialGoal\":").append(
                                this.lastMotivation != null && this.lastNeuralDecision != null
                                        && GoalSelector.isPlayerEngaged(
                                                entity, this.lastFrame, this.lastMotivation,
                                                this.relationships, this.lastNeuralDecision
                                        )
                        );
            }
            json.append('}');
        }

        json.append("],\"newlyObserved\":[");
        int seen = 0;
        for (UUID id : this.lastNewlyObserved) {
            if (seen++ > 0) json.append(',');
            json.append(GSON.toJson(id.toString()));
        }
        json.append("],\"focus\":");
        if (this.lastFocus.isPresent()) {
            EntityObservation focus = this.lastFocus.get();
            json.append("{\"id\":").append(GSON.toJson(focus.id().toString()))
                    .append(",\"name\":").append(GSON.toJson(focus.displayName()))
                    .append(",\"kind\":").append(GSON.toJson(focus.kind().name()))
                    .append(",\"distance\":").append(focus.distance()).append('}');
        } else {
            json.append("null");
        }

        json.append(",\"candidateGoal\":");
        appendGoalJson(json, this.lastCandidate);
        json.append(",\"activeGoal\":");
        appendGoalJson(json, this.currentGoal);
        json.append(",\"wander\":{\"nextTick\":")
                .append(this.goalSelector.nextWanderTick())
                .append(",\"ticksUntil\":")
                .append(Math.max(0L, this.goalSelector.nextWanderTick() - this.lastFrame.gameTick()))
                .append('}');
        json.append(",\"playerEngagement\":{\"lastConfirmedTick\":")
                .append(this.playerEngagementLastConfirmedTick)
                .append(",\"releaseReason\":").append(GSON.toJson(this.lastPlayerReleaseReason))
                .append("},\"reactionPending\":").append(this.lastWaitingForReaction)
                .append(",\"planStep\":");
        PlanStep step = this.currentPlan == null ? null : this.currentPlan.currentStep();
        if (step == null) {
            json.append("null");
        } else {
            json.append("{\"type\":").append(GSON.toJson(step.type().name()))
                    .append(",\"targetEntity\":");
            if (step.targetEntityId() == null) json.append("null");
            else json.append(GSON.toJson(step.targetEntityId().toString()));
            json.append(",\"durationTicks\":").append(step.durationTicks()).append('}');
        }

        json.append(",\"neuralDecision\":");
        if (this.lastNeuralDecision == null) {
            json.append("null");
        } else {
            json.append("{\"safety\":").append(this.lastNeuralDecision.safetyDrive())
                    .append(",\"social\":").append(this.lastNeuralDecision.socialDrive())
                    .append(",\"curiosity\":").append(this.lastNeuralDecision.curiosityDrive())
                    .append(",\"gaze\":").append(this.lastNeuralDecision.gazeDrive())
                    .append(",\"movement\":").append(this.lastNeuralDecision.movementDrive())
                    .append(",\"obstacleAvoidance\":").append(this.lastNeuralDecision.obstacleDrive())
                    .append(",\"caution\":").append(this.lastNeuralDecision.cautionDrive())
                    .append(",\"jump\":").append(this.lastNeuralDecision.jumpDrive())
                    .append(",\"preferredSide\":").append(this.lastNeuralDecision.preferredSide()).append('}');
        }

        json.append(",\"humanLearning\":").append(this.humanBehaviorModel.diagnosticsJson());
        json.append(",\"escape\":").append(this.escapeController.diagnosticsJson());
        json.append(",\"lastDamage\":{\"tick\":").append(this.lastDamageTick)
                .append(",\"amount\":").append(this.lastDamageAmount)
                .append(",\"attacker\":");
        if (this.recentDamagerId == null) json.append("null");
        else json.append(GSON.toJson(this.recentDamagerId.toString()));
        json.append("}");
        json.append(",\"plannedCommand\":");
        appendCommandJson(json, this.lastPlannedCommand);
        json.append(",\"finalCommand\":");
        appendCommandJson(json, this.lastFinalCommand);
        json.append('}');
        return json.toString();
    }

    private String updatePlayerEngagement(
            PerceptionFrame frame,
            MotivationState motivation,
            NeuralPolicy.NeuralDecision neural,
            ServerPlayer actor
    ) {
        if (this.currentGoal == null
                || (this.currentGoal.type() != GoalType.APPROACH_PLAYER
                && this.currentGoal.type() != GoalType.SOCIALIZE)
                || this.currentGoal.targetEntityId() == null) {
            this.playerEngagementLastConfirmedTick = Long.MIN_VALUE;
            return "not_in_player_interaction";
        }

        UUID targetPlayerId = this.currentGoal.targetEntityId();
        if (actor != null && actor.getServer() != null) {
            ServerPlayer actualPlayer = actor.getServer().getPlayerList().getPlayer(targetPlayerId);
            if (MinecraftPerception.isIgnoredPlayer(actualPlayer)) {
                this.currentGoal = null;
                this.currentPlan = null;
                this.reactions.clear();
                this.progressMonitor.reset();
                this.playerEngagementLastConfirmedTick = Long.MIN_VALUE;
                this.memory.recordEvent(
                        frame.gameTick(),
                        "PLAYER_INTERACTION_RELEASED",
                        targetPlayerId,
                        "player_entered_creative_or_spectator_mode"
                );
                return "ignored_creative_or_spectator_player";
            }
        }

        EntityObservation target = frame.entities().stream()
                .filter(entity -> entity.id().equals(this.currentGoal.targetEntityId()))
                .findFirst()
                .orElse(null);
        if (target != null && GoalSelector.isPlayerEngaged(
                target, frame, motivation, this.relationships, neural
        )) {
            this.playerEngagementLastConfirmedTick = frame.gameTick();
            return "engagement_confirmed";
        }

        if (this.playerEngagementLastConfirmedTick == Long.MIN_VALUE) {
            this.playerEngagementLastConfirmedTick = frame.gameTick();
        }
        boolean movingAway = target != null && GoalSelector.isPlayerMovingAway(frame.self(), target);
        long graceTicks = movingAway ? 8L : 12L;
        if (frame.gameTick() - this.playerEngagementLastConfirmedTick < graceTicks) {
            return movingAway ? "retreat_grace" : target == null ? "lost_view_grace" : "attention_grace";
        }

        String reason = movingAway ? "player_moving_away"
                : target == null ? "player_left_field_of_view_or_lost_line_of_sight"
                : "player_no_longer_meets_social_attention_rules";
        this.currentGoal = null;
        this.currentPlan = null;
        this.reactions.clear();
        this.progressMonitor.reset();
        this.playerEngagementLastConfirmedTick = Long.MIN_VALUE;
        this.memory.recordEvent(
                frame.gameTick(),
                "PLAYER_INTERACTION_RELEASED",
                target == null ? null : target.id(),
                reason
        );
        return reason;
    }

    private static void appendGoalJson(StringBuilder json, Goal goal) {
        if (goal == null) {
            json.append("null");
            return;
        }
        json.append("{\"type\":").append(GSON.toJson(goal.type().name()))
                .append(",\"targetEntity\":");
        if (goal.targetEntityId() == null) json.append("null");
        else json.append(GSON.toJson(goal.targetEntityId().toString()));
        json.append(",\"priority\":").append(goal.priority())
                .append(",\"expiresAt\":").append(goal.expiresAtTick())
                .append(",\"rationale\":").append(GSON.toJson(goal.rationale()));
        if (goal.targetPosition() != null) {
            json.append(",\"targetPosition\":[")
                    .append(goal.targetPosition().x()).append(',')
                    .append(goal.targetPosition().y()).append(',')
                    .append(goal.targetPosition().z()).append(']');
        }
        json.append('}');
    }

    private static void appendCommandJson(StringBuilder json, MotorCommand command) {
        json.append("{\"forward\":").append(command.forward())
                .append(",\"strafe\":").append(command.strafe())
                .append(",\"jump\":").append(command.jump())
                .append(",\"sneak\":").append(command.sneak())
                .append(",\"sprint\":").append(command.sprint())
                .append(",\"hasLookTarget\":").append(command.hasLookTarget())
                .append(",\"lookYaw\":").append(command.lookYaw())
                .append(",\"lookPitch\":").append(command.lookPitch())
                .append(",\"hasMovementTarget\":").append(command.hasMovementTarget())
                .append(",\"movementYaw\":").append(command.movementYaw())
                .append(",\"description\":").append(GSON.toJson(command.description())).append('}');
    }

    public Optional<String> currentGoalName() {
        return Optional.ofNullable(this.currentGoal).map(goal -> goal.type().name());
    }

    public int rememberedEntityCount(long gameTick) {
        return this.memory.knownEntities(gameTick).size();
    }

    public int rememberedBlockCount(long gameTick) {
        return this.worldMemory.knownBlocks(gameTick).size();
    }

    public int recentEpisodeCount() {
        return this.memory.recentEpisodes().size();
    }

    public boolean hasRememberedEntity(UUID entityId) {
        return this.memory.hasSeen(entityId);
    }

    public Optional<RelationshipSystem.PlayerRelationship> relationship(UUID playerId) {
        return this.relationships.get(playerId);
    }

    public CompoundTag saveState() {
        CompoundTag root = new CompoundTag();
        root.put("Memory", this.memory.saveState());
        root.put("WorldMemory", this.worldMemory.saveState());
        root.put("Motivations", this.motivations.saveState());
        root.put("Relationships", this.relationships.saveState());
        root.put("Attention", this.attention.saveState());
        root.put("WorkingMemory", this.workingMemory.saveState());
        root.put("EscapeController", this.escapeController.saveState());
        root.put("NeuralPolicy", this.neuralPolicy.saveState());
        root.put("GoalSelector", this.goalSelector.saveState());
        root.put("HumanBehaviorModel", this.humanBehaviorModel.saveState());
        root.put("WorldSkillMemory", this.worldSkillMemory.saveState());
        root.put("SurvivalTaskController", this.survivalTaskController.saveState());
        root.put("StructureKnowledge", this.structureKnowledge.saveState());
        root.put("SelfModel", this.selfModel.saveState());
        root.put("CognitiveWorkspace", this.cognitiveWorkspace.saveState());
        root.put("Neuromodulators", this.neuromodulators.saveState());
        root.put("BasalGanglia", this.basalGanglia.saveState());
        root.put("Cerebellum", this.cerebellum.saveState());
        root.put("EpisodicMemory", this.episodicMemory.saveState());
        root.putBoolean("PreviousActionFailed", this.previousActionFailed);
        root.putLong("PlayerEngagementLastConfirmedTick", this.playerEngagementLastConfirmedTick);
        root.putLong("LastDamageTick", this.lastDamageTick);
        root.putFloat("LastDamageAmount", this.lastDamageAmount);
        if (this.recentDamagerId != null) root.putUUID("RecentDamagerId", this.recentDamagerId);
        if (this.currentGoal != null) {
            CompoundTag goal = new CompoundTag();
            goal.putString("Type", this.currentGoal.type().name());
            goal.putInt("Priority", this.currentGoal.priority());
            goal.putLong("ExpiresAt", this.currentGoal.expiresAtTick());
            goal.putString("Rationale", this.currentGoal.rationale());
            if (this.currentGoal.targetEntityId() != null) {
                goal.putUUID("TargetEntity", this.currentGoal.targetEntityId());
            }
            if (this.currentGoal.targetPosition() != null) {
                goal.putBoolean("HasPosition", true);
                goal.putDouble("TargetX", this.currentGoal.targetPosition().x());
                goal.putDouble("TargetY", this.currentGoal.targetPosition().y());
                goal.putDouble("TargetZ", this.currentGoal.targetPosition().z());
            }
            root.put("CurrentGoal", goal);
        }
        return root;
    }

    public void loadState(CompoundTag root) {
        if (root.contains("Memory", Tag.TAG_COMPOUND)) {
            this.memory.loadState(root.getCompound("Memory"));
        }
        if (root.contains("WorldMemory", Tag.TAG_COMPOUND)) {
            this.worldMemory.loadState(root.getCompound("WorldMemory"));
        }
        if (root.contains("Motivations", Tag.TAG_COMPOUND)) {
            this.motivations.loadState(root.getCompound("Motivations"));
        }
        if (root.contains("Relationships", Tag.TAG_COMPOUND)) {
            this.relationships.loadState(root.getCompound("Relationships"));
        }
        if (root.contains("Attention", Tag.TAG_COMPOUND)) {
            this.attention.loadState(root.getCompound("Attention"));
        }
        if (root.contains("WorkingMemory", Tag.TAG_COMPOUND)) {
            this.workingMemory.loadState(root.getCompound("WorkingMemory"));
        }
        if (root.contains("EscapeController", Tag.TAG_COMPOUND)) {
            this.escapeController.loadState(root.getCompound("EscapeController"));
        }
        if (root.contains("NeuralPolicy", Tag.TAG_COMPOUND)) {
            this.neuralPolicy.loadState(root.getCompound("NeuralPolicy"));
        }
        if (root.contains("GoalSelector", Tag.TAG_COMPOUND)) {
            this.goalSelector.loadState(root.getCompound("GoalSelector"));
        }
        this.playerEngagementLastConfirmedTick = root.getLong("PlayerEngagementLastConfirmedTick");
        this.lastDamageTick = root.getLong("LastDamageTick");
        this.lastDamageAmount = root.getFloat("LastDamageAmount");
        this.recentDamagerId = root.hasUUID("RecentDamagerId") ? root.getUUID("RecentDamagerId") : null;
        if (root.contains("HumanBehaviorModel", Tag.TAG_COMPOUND)) {
            this.humanBehaviorModel.loadState(root.getCompound("HumanBehaviorModel"));
        }
        if (root.contains("WorldSkillMemory", Tag.TAG_COMPOUND)) {
            this.worldSkillMemory.loadState(root.getCompound("WorldSkillMemory"));
        }
        if (root.contains("SurvivalTaskController", Tag.TAG_COMPOUND)) {
            this.survivalTaskController.loadState(root.getCompound("SurvivalTaskController"));
        }
        if (root.contains("StructureKnowledge", Tag.TAG_COMPOUND)) {
            this.structureKnowledge.loadState(root.getCompound("StructureKnowledge"));
        }
        if (root.contains("SelfModel", Tag.TAG_COMPOUND)) {
            this.selfModel.loadState(root.getCompound("SelfModel"));
        }
        if (root.contains("CognitiveWorkspace", Tag.TAG_COMPOUND)) {
            this.cognitiveWorkspace.loadState(root.getCompound("CognitiveWorkspace"));
        }
        if (root.contains("Neuromodulators", Tag.TAG_COMPOUND)) {
            this.neuromodulators.loadState(root.getCompound("Neuromodulators"));
        }
        if (root.contains("BasalGanglia", Tag.TAG_COMPOUND)) {
            this.basalGanglia.loadState(root.getCompound("BasalGanglia"));
        }
        if (root.contains("Cerebellum", Tag.TAG_COMPOUND)) {
            this.cerebellum.loadState(root.getCompound("Cerebellum"));
        }
        if (root.contains("EpisodicMemory", Tag.TAG_COMPOUND)) {
            this.episodicMemory.loadState(root.getCompound("EpisodicMemory"));
        }
        this.previousActionFailed = root.getBoolean("PreviousActionFailed");
        this.minecraftKnowledgeBase.reset();

        this.currentGoal = null;
        this.currentPlan = null;
        if (root.contains("CurrentGoal", Tag.TAG_COMPOUND)) {
            CompoundTag goal = root.getCompound("CurrentGoal");
            try {
                GoalType type = GoalType.valueOf(goal.getString("Type"));
                UUID targetEntity = goal.hasUUID("TargetEntity")
                        ? goal.getUUID("TargetEntity")
                        : null;
                WorldVector targetPosition = goal.getBoolean("HasPosition")
                        ? new WorldVector(
                                goal.getDouble("TargetX"),
                                goal.getDouble("TargetY"),
                                goal.getDouble("TargetZ")
                        )
                        : null;
                boolean playerTarget = targetEntity != null
                        && this.memory.getEntity(targetEntity)
                        .map(entity -> entity.kind() == EntityKind.PLAYER)
                        .orElse(false);
                if (type != GoalType.APPROACH_PLAYER
                        && type != GoalType.SOCIALIZE
                        && !(type == GoalType.OBSERVE && playerTarget)) {
                    this.currentGoal = new Goal(
                            type,
                            targetEntity,
                            targetPosition,
                            goal.getInt("Priority"),
                            goal.getLong("ExpiresAt"),
                            goal.getString("Rationale")
                    );
                    this.currentPlan = this.planner.createPlan(this.currentGoal);
                }
            } catch (IllegalArgumentException ignored) {
                this.currentGoal = null;
                this.currentPlan = null;
            }
        }

        this.reactions.clear();
        this.progressMonitor.reset();
    }

    private void scheduleCandidate(Goal candidate, Optional<EntityObservation> focus, PerceptionFrame frame) {
        ReactionKind kind = candidate.type() == GoalType.OBSERVE
                ? ReactionKind.VISUAL_ACQUISITION
                : ReactionKind.COMPLEX_DECISION;
        float attentionLevel = focus.isPresent() ? 0.85F : 0.4F;
        float load = (float) Math.min(1.0D, 0.2D + frame.entities().size() * 0.04D);
        this.reactions.schedule(
                candidate.key(),
                kind,
                candidate.priority(),
                attentionLevel,
                load,
                frame.gameTick() * NANOS_PER_GAME_TICK
        );
    }

    private void activate(Goal goal, long gameTick) {
        this.currentGoal = goal;
        this.currentPlan = this.planner.createPlan(goal);
        this.playerEngagementLastConfirmedTick = goal.type() == GoalType.APPROACH_PLAYER
                || goal.type() == GoalType.SOCIALIZE ? gameTick : Long.MIN_VALUE;
        this.progressMonitor.reset();
        this.reactions.clear();
    }
}
