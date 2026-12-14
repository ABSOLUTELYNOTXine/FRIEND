package dev.xine.friend.brain;

import dev.xine.friend.motor.InputFrame;
import dev.xine.friend.motor.ReactionDelayModel;
import dev.xine.friend.motor.ReactionKind;
import dev.xine.friend.motor.ReactionScheduler;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;

public final class FriendBrain {
    private static final long NANOS_PER_GAME_TICK = 50_000_000L;

    private final MemorySystem memory = new MemorySystem();
    private final WorldMemory worldMemory = new WorldMemory();
    private final AttentionSystem attention = new AttentionSystem();
    private final MotivationSystem motivations = new MotivationSystem();
    private final RelationshipSystem relationships = new RelationshipSystem();
    private final NeuralPolicy neuralPolicy = new NeuralPolicy();
    private final GoalSelector goalSelector;
    private final Planner planner = new Planner();
    private final PlanExecutor executor = new PlanExecutor();
    private final WorkingMemory workingMemory = new WorkingMemory();
    private final ProgressMonitor progressMonitor = new ProgressMonitor();
    private final AmbientGazeSystem ambientGaze;
    private final ReactionScheduler reactions;

    private Goal currentGoal;
    private Plan currentPlan;

    public FriendBrain(long seed) {
        this.goalSelector = new GoalSelector(seed);
        this.ambientGaze = new AmbientGazeSystem(seed ^ 0xA0761D6478BD642FL);
        this.reactions = new ReactionScheduler(new ReactionDelayModel(seed ^ 0x5DEECE66DL));
    }

    public BrainOutput tick(PerceptionFrame frame) {
        if (this.currentPlan != null && this.currentPlan.isFinished()) {
            this.currentPlan = null;
            this.currentGoal = null;
            this.progressMonitor.reset();
        }
        if (this.currentGoal != null && this.currentGoal.isExpired(frame.gameTick())) {
            this.currentPlan = null;
            this.currentGoal = null;
            this.reactions.clear();
            this.progressMonitor.reset();
        }

        Set<UUID> newlyObserved = this.memory.update(frame);
        this.worldMemory.update(frame.blocks(), frame.gameTick());
        this.relationships.update(frame);
        MotivationState motivation = this.motivations.update(frame, newlyObserved);
        Optional<EntityObservation> focus = this.attention.select(frame, newlyObserved);
        this.workingMemory.updateFocus(focus);
        NeuralPolicy.NeuralDecision neural = this.neuralPolicy.evaluate(
                frame, motivation, focus, newlyObserved, this.relationships
        );

        Goal candidate = this.goalSelector.select(
                frame, motivation, newlyObserved, this.currentGoal, this.relationships, neural
        ).orElse(null);

        boolean waitingForReaction = false;
        if (candidate != null) {
            if (candidate.type() == GoalType.ESCAPE) {
                if (this.currentGoal == null || !candidate.key().equals(this.currentGoal.key())) {
                    this.activate(candidate);
                }
            } else if (this.currentGoal == null) {
                this.scheduleCandidate(candidate, focus, frame);
            } else if (!candidate.key().equals(this.currentGoal.key())
                    && candidate.priority() > this.currentGoal.priority()) {
                this.scheduleCandidate(candidate, focus, frame);
            }

            Optional<ReactionScheduler.ScheduledReaction> pending = this.reactions.getPending();
            if (pending.isPresent()) {
                if (pending.get().eventKey().equals(candidate.key())) {
                    Optional<ReactionScheduler.ScheduledReaction> ready = this.reactions.pollReady(
                            frame.gameTick() * NANOS_PER_GAME_TICK
                    );
                    if (ready.isPresent()) {
                        this.activate(candidate);
                    } else {
                        waitingForReaction = true;
                    }
                } else if (this.currentGoal == null) {
                    waitingForReaction = true;
                }
            }
        }

        PlanExecution execution = this.executor.execute(this.currentPlan, frame, focus);
        MotorCommand command = this.neuralPolicy.modulate(
                execution.command(), neural, frame.self()
        );

        if (execution.failed()) {
            this.memory.recordEvent(
                    frame.gameTick(),
                    "PLAN_FAILED",
                    this.currentGoal == null ? null : this.currentGoal.targetEntityId(),
                    command.description()
            );
            this.currentPlan = null;
            this.currentGoal = null;
            this.progressMonitor.reset();
            command = MotorCommand.idle("The current plan failed; reconsidering the situation");
        }

        boolean attentionEngaged = command.hasLookTarget();
        Optional<GazeTarget> ambientTarget = this.ambientGaze.update(frame, attentionEngaged);
        if (!command.hasLookTarget() && ambientTarget.isPresent()) {
            GazeTarget gaze = ambientTarget.get();
            command = new MotorCommand(
                    command.forward(),
                    command.strafe(),
                    command.jump(),
                    command.sneak(),
                    command.sprint(),
                    true,
                    gaze.yaw(),
                    gaze.pitch(),
                    null,
                    "Briefly scanning the surroundings",
                    command.hasMovementTarget(),
                    command.movementYaw()
            );
        }

        WorldVector progressTarget = this.currentGoal == null ? null : this.currentGoal.targetPosition();
        if (this.currentGoal != null && this.currentGoal.targetEntityId() != null) {
            progressTarget = frame.entities().stream()
                    .filter(entity -> entity.id().equals(this.currentGoal.targetEntityId()) && entity.visible())
                    .map(EntityObservation::position)
                    .findFirst()
                    .orElse(progressTarget);
        }

        boolean stuck = this.progressMonitor.update(
                frame.gameTick(),
                this.currentGoal == null ? null : this.currentGoal.key(),
                frame.self().position(),
                progressTarget,
                command.forward() > 0.1F
        );

        if (stuck && this.currentPlan != null) {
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

        double cognitiveLoad = Math.min(
                1.0D,
                0.18D + frame.entities().size() * 0.035D + (this.currentPlan == null ? 0.0D : 0.22D)
        );
        this.workingMemory.updateDecision(this.currentGoal, command.description(), cognitiveLoad);

        InputFrame input = new InputFrame(
                command.forward(), command.strafe(), command.jump(), command.sneak(), command.sprint(),
                false, false, 0, 0.0F, 0.0F
        );

        return new BrainOutput(
                input,
                command.hasLookTarget(),
                command.lookYaw(),
                command.lookPitch(),
                this.currentGoal == null ? null : this.currentGoal.type().name(),
                focus.map(EntityObservation::id).orElse(null),
                waitingForReaction,
                command.description(),
                command.hasMovementTarget(),
                command.movementYaw()
        );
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
        root.put("AmbientGaze", this.ambientGaze.saveState());
        root.put("NeuralPolicy", this.neuralPolicy.saveState());
        root.put("GoalSelector", this.goalSelector.saveState());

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
        if (root.contains("AmbientGaze", Tag.TAG_COMPOUND)) {
            this.ambientGaze.loadState(root.getCompound("AmbientGaze"));
        }
        if (root.contains("NeuralPolicy", Tag.TAG_COMPOUND)) {
            this.neuralPolicy.loadState(root.getCompound("NeuralPolicy"));
        }
        if (root.contains("GoalSelector", Tag.TAG_COMPOUND)) {
            this.goalSelector.loadState(root.getCompound("GoalSelector"));
        }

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
                this.currentGoal = new Goal(
                        type,
                        targetEntity,
                        targetPosition,
                        goal.getInt("Priority"),
                        goal.getLong("ExpiresAt"),
                        goal.getString("Rationale")
                );
                this.currentPlan = this.planner.createPlan(this.currentGoal);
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

    private void activate(Goal goal) {
        this.currentGoal = goal;
        this.currentPlan = this.planner.createPlan(goal);
        this.progressMonitor.reset();
        this.reactions.clear();
    }
}
