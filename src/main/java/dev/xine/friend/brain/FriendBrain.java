package dev.xine.friend.brain;

import dev.xine.friend.motor.InputFrame;
import dev.xine.friend.motor.ReactionDelayModel;
import dev.xine.friend.motor.ReactionKind;
import dev.xine.friend.motor.ReactionScheduler;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;

public final class FriendBrain {
    private static final long NANOS_PER_GAME_TICK = 50_000_000L;

    private final MemorySystem memory = new MemorySystem();
    private final AttentionSystem attention = new AttentionSystem();
    private final MotivationSystem motivations = new MotivationSystem();
    private final GoalSelector goalSelector;
    private final Planner planner = new Planner();
    private final PlanExecutor executor = new PlanExecutor();
    private final WorkingMemory workingMemory = new WorkingMemory();
    private final ProgressMonitor progressMonitor = new ProgressMonitor();
    private final ReactionScheduler reactions;

    private Goal currentGoal;
    private Plan currentPlan;

    public FriendBrain(long seed) {
        this.goalSelector = new GoalSelector(seed);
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
        MotivationState motivation = this.motivations.update(frame, newlyObserved);
        Optional<EntityObservation> focus = this.attention.select(frame, newlyObserved);
        this.workingMemory.updateFocus(focus);

        Goal candidate = this.goalSelector.select(
                frame, motivation, newlyObserved, this.currentGoal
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
        MotorCommand command = execution.command();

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
                command.description()
        );
    }

    public Optional<String> currentGoalName() {
        return Optional.ofNullable(this.currentGoal).map(goal -> goal.type().name());
    }

    public int rememberedEntityCount() {
        return this.memory.knownEntities(Long.MAX_VALUE - 24000L).size();
    }

    public int recentEpisodeCount() {
        return this.memory.recentEpisodes().size();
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
