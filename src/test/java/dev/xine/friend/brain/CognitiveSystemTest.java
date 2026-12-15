package dev.xine.friend.brain;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CognitiveSystemTest {
    @Test
    void hiddenLayersContainSixtyFourNeuronsEach() {
        assertEquals(64, NeuralPolicy.hiddenLayerSizes()[0]);
        assertEquals(64, NeuralPolicy.hiddenLayerSizes()[1]);
    }

    @Test
    void neuralModulationDoesNotCancelAnExplicitSprintCommand() {
        NeuralPolicy policy = new NeuralPolicy();
        NeuralPolicy.NeuralDecision lowMovementDrive = new NeuralPolicy.NeuralDecision(
                0.0F, 0.0F, 0.0F, 0.0F, 0.0F,
                0.0F, 0.0F, 0.0F, 0.0F
        );
        SelfState self = new SelfState(
                WorldVector.ZERO,
                0.0F,
                0.0F,
                20.0F,
                20.0F,
                true,
                false,
                "overworld"
        );
        MotorCommand requestedSprint = new MotorCommand(
                0.9F,
                0.0F,
                false,
                false,
                true,
                true,
                0.0F,
                0.0F,
                null,
                "test sprint",
                true,
                0.0F
        );

        MotorCommand result = policy.modulate(requestedSprint, lowMovementDrive, self);

        assertTrue(result.sprint());
    }

    @Test
    void neuralModulationDoesNotSprintWithoutForwardMotion() {
        NeuralPolicy policy = new NeuralPolicy();
        NeuralPolicy.NeuralDecision highMovementDrive = new NeuralPolicy.NeuralDecision(
                0.0F, 0.0F, 0.0F, 0.0F, 1.0F,
                0.0F, 0.0F, 0.0F, 0.0F
        );
        SelfState self = new SelfState(
                WorldVector.ZERO,
                0.0F,
                0.0F,
                20.0F,
                20.0F,
                true,
                false,
                "overworld"
        );
        MotorCommand idleSprint = new MotorCommand(
                0.0F,
                0.0F,
                false,
                false,
                true,
                false,
                0.0F,
                0.0F,
                null,
                "test",
                false,
                0.0F
        );

        MotorCommand result = policy.modulate(idleSprint, highMovementDrive, self);

        assertFalse(result.sprint());
    }

    @Test
    void legacyRecurrentStateLoadsIntoExpandedNetwork() {
        CompoundTag legacy = new CompoundTag();
        legacy.putFloat("Neuron0", 0.35F);
        legacy.putFloat("Neuron23", -0.2F);

        NeuralPolicy policy = new NeuralPolicy();
        policy.loadState(legacy);
        CompoundTag saved = policy.saveState();

        assertEquals(0.35F, saved.getFloat("LayerOneNeuron0"), 0.0001F);
        assertEquals(-0.2F, saved.getFloat("LayerOneNeuron23"), 0.0001F);
        assertEquals(0.0F, saved.getFloat("LayerOneNeuron63"), 0.0001F);
    }

    @Test
    void playerMovingAwayWithoutLookingDoesNotTriggerApproach() {
        UUID playerId = UUID.randomUUID();
        EntityObservation walkingAway = new EntityObservation(
                playerId, "minecraft:player", "Alex", EntityKind.PLAYER,
                new WorldVector(0.0D, 0.0D, 5.0D),
                new WorldVector(0.0D, 0.0D, 0.12D),
                5.0D, true, false, false, 20L
        );
        PerceptionFrame frame = frame(20L, List.of(walkingAway));
        RelationshipSystem relationships = new RelationshipSystem();
        MotivationState motivation = new MotivationState(0.0D, 0.9D, 0.2D, 0.0D, 0.5D);
        NeuralPolicy.NeuralDecision neural = new NeuralPolicy().evaluate(
                frame, motivation, Optional.empty(), Set.of(), relationships
        );
        assertFalse(GoalSelector.isPlayerEngaged(walkingAway, frame, motivation, relationships, neural));
    }

    @Test
    void playerLookingAtFriendMayStillBeApproachedWhileWalkingAway() {
        UUID playerId = UUID.randomUUID();
        EntityObservation lookingBack = new EntityObservation(
                playerId, "minecraft:player", "Alex", EntityKind.PLAYER,
                new WorldVector(0.0D, 0.0D, 5.0D),
                new WorldVector(0.0D, 0.0D, 0.12D),
                5.0D, true, false, true, 20L
        );
        PerceptionFrame frame = frame(20L, List.of(lookingBack));
        RelationshipSystem relationships = new RelationshipSystem();
        MotivationState motivation = new MotivationState(0.0D, 0.2D, 0.2D, 0.0D, 0.5D);
        NeuralPolicy.NeuralDecision neural = new NeuralPolicy().evaluate(
                frame, motivation, Optional.empty(), Set.of(), relationships
        );
        assertTrue(GoalSelector.isPlayerEngaged(lookingBack, frame, motivation, relationships, neural));
    }

    @Test
    void perceptionRequiresLineOfSightAndViewCone() {
        assertTrue(MinecraftPerception.passesViewCone(55.0D, 35.0D, true));
        assertFalse(MinecraftPerception.passesViewCone(91.0D, 0.0D, true));
        assertFalse(MinecraftPerception.passesViewCone(0.0D, 61.0D, true));
        assertFalse(MinecraftPerception.passesViewCone(0.0D, 0.0D, false));
    }

    @Test
    void creativeAndSpectatorPlayersAreExcludedFromPerception() {
        assertTrue(MinecraftPerception.shouldIgnorePlayerMode(true, false));
        assertTrue(MinecraftPerception.shouldIgnorePlayerMode(false, true));
        assertTrue(MinecraftPerception.shouldIgnorePlayerMode(true, true));
        assertFalse(MinecraftPerception.shouldIgnorePlayerMode(false, false));
    }

    @Test
    void inventorySamplesNeverTrainMovementOutputs() {
        boolean[] game = HumanBehaviorModel.outputMaskForScreenMode(
                dev.xine.friend.network.HumanActionPacket.GAME
        );
        boolean[] inventory = HumanBehaviorModel.outputMaskForScreenMode(
                dev.xine.friend.network.HumanActionPacket.INVENTORY
        );
        boolean[] container = HumanBehaviorModel.outputMaskForScreenMode(
                dev.xine.friend.network.HumanActionPacket.CONTAINER
        );
        boolean[] chat = HumanBehaviorModel.outputMaskForScreenMode(
                dev.xine.friend.network.HumanActionPacket.CHAT
        );

        assertTrue(game[0]);
        assertTrue(game[5]);
        assertTrue(game[13]);
        assertTrue(game[21]);
        assertTrue(game[22]);
        assertFalse(game[7]);
        for (int i = 0; i <= 6; i++) {
            assertFalse(inventory[i]);
            assertFalse(container[i]);
            assertFalse(chat[i]);
        }
        for (int i = 13; i <= 22; i++) {
            assertFalse(inventory[i]);
            assertFalse(container[i]);
            assertFalse(chat[i]);
        }
        for (int i = 7; i <= 10; i++) {
            assertTrue(inventory[i]);
            assertTrue(container[i]);
            assertFalse(chat[i]);
        }
    }

    @Test
    void hotbarTrainingDistinguishesSelectionFromHoldingCurrentSlot() {
        assertEquals(HumanBehaviorModel.HOLD_HOTBAR_OUTPUT,
                HumanBehaviorModel.hotbarTargetIndex(4, 4));
        assertEquals(13, HumanBehaviorModel.hotbarTargetIndex(4, 0));
        assertEquals(21, HumanBehaviorModel.hotbarTargetIndex(2, 8));
    }

    @Test
    void legacyBehaviorWeightsMigrateIntoExpandedHotbarNetwork() {
        int legacyFloatCount = 64 * 34 + 64 + 64 * 64 + 64 + 13 * 64 + 13;
        java.nio.ByteBuffer buffer = java.nio.ByteBuffer
                .allocate(legacyFloatCount * Float.BYTES)
                .order(java.nio.ByteOrder.LITTLE_ENDIAN);
        buffer.putFloat(0, 0.25F);

        CompoundTag legacy = new CompoundTag();
        legacy.putInt("Version", 1);
        legacy.putByteArray("Weights", buffer.array());

        HumanBehaviorModel model = new HumanBehaviorModel(400L);
        model.loadState(legacy);
        CompoundTag migrated = model.saveState();

        assertEquals(3, migrated.getInt("Version"));
        assertTrue(migrated.getByteArray("Weights").length > buffer.array().length);
    }

    @Test
    void learnedBehaviourNetworkUsesTwoTwoHundredFiftySixNeuronLayers() {
        assertEquals(256, HumanBehaviorModel.hiddenLayerSizes()[0]);
        assertEquals(256, HumanBehaviorModel.hiddenLayerSizes()[1]);
        assertEquals(88, HumanBehaviorModel.INPUT_COUNT);
        assertEquals(23, HumanBehaviorModel.OUTPUT_COUNT);
        assertEquals(94487L, HumanBehaviorModel.parameterCount());
    }

    @Test
    void versionTwoBehaviorWeightsMigrateIntoTwo256NeuronLayers() {
        int oldFloatCount = 64 * 88 + 64 + 64 * 64 + 64 + 23 * 64 + 23;
        java.nio.ByteBuffer buffer = java.nio.ByteBuffer
                .allocate(oldFloatCount * Float.BYTES)
                .order(java.nio.ByteOrder.LITTLE_ENDIAN);
        buffer.putFloat(0, 0.125F);

        CompoundTag oldState = new CompoundTag();
        oldState.putInt("Version", 2);
        oldState.putByteArray("Weights", buffer.array());

        HumanBehaviorModel model = new HumanBehaviorModel(401L);
        model.loadState(oldState);
        CompoundTag migrated = model.saveState();

        assertEquals(3, migrated.getInt("Version"));
        assertEquals(94487L, HumanBehaviorModel.parameterCount());
        assertTrue(migrated.getByteArray("Weights").length > buffer.array().length);
    }

    @Test
    void visibleFrontObstacleChangesPlannedHeading() {
        SelfState self = new SelfState(
                WorldVector.ZERO, 0.0F, 0.0F, 20.0F, 20.0F, true, false, "overworld"
        );
        BlockObservation front = new BlockObservation(
                new BlockPos(0, 64, 2).asLong(), "minecraft:stone", 2.0D, 10L
        );
        float steeredYaw = PlanExecutor.steerAroundVisibleObstaclesForTest(
                self, List.of(front), 0.0F
        );
        assertTrue(Math.abs(steeredYaw) > 10.0F);
    }

    @Test
    void miningToolSelectionRejectsNonToolsAndHonorsHarvestRequirements() {
        assertFalse(SurvivalTaskController.isEffectiveMiningTool(false, false, 1.0F));
        assertFalse(SurvivalTaskController.isEffectiveMiningTool(true, false, 1.0F));
        assertTrue(SurvivalTaskController.isEffectiveMiningTool(false, false, 2.0F));
        assertTrue(SurvivalTaskController.isEffectiveMiningTool(true, true, 1.0F));
        assertFalse(SurvivalTaskController.isEffectiveMiningTool(true, false, 5.0F));
    }

    @Test
    void memoryRecordsDiscoveryAndLetsConfidenceDecay() {
        MemorySystem memory = new MemorySystem();
        UUID id = UUID.randomUUID();
        EntityObservation cow = entity(id, EntityKind.PASSIVE, 5.0D);

        Set<UUID> newEntities = memory.update(frame(10L, List.of(cow)));
        memory.update(frame(12100L, List.of()));

        assertTrue(newEntities.contains(id));
        assertTrue(memory.hasSeen(id));
        assertTrue(memory.getEntity(id).orElseThrow().confidenceAt(12100L) > 0.0D);
        assertFalse(memory.getEntity(id).orElseThrow().isRecent(12100L, 100L));
        assertEquals("DISCOVERED", memory.recentEpisodes().get(0).kind());
    }

    @Test
    void miningSearchIncludesVisibleTargetsBelowTheAgentButHasABoundedWindow() {
        assertTrue(SurvivalTaskController.isWithinMiningVerticalWindow(56, 64));
        assertTrue(SurvivalTaskController.isWithinMiningVerticalWindow(64, 64));
        assertTrue(SurvivalTaskController.isWithinMiningVerticalWindow(67, 64));
        assertFalse(SurvivalTaskController.isWithinMiningVerticalWindow(55, 64));
        assertFalse(SurvivalTaskController.isWithinMiningVerticalWindow(68, 64));
    }

    @Test
    void blockBreakIntentInferenceRequiresCrossingTheOpenedBlockSpace() {
        assertTrue(WorldSkillMemory.infersClearPath(
                true, true, 1.2D, 2.1D, 0.4D, 0.1D
        ));
        assertFalse(WorldSkillMemory.infersClearPath(
                true, true, 1.2D, 0.4D, 0.2D, 0.1D
        ));
        assertFalse(WorldSkillMemory.infersClearPath(
                true, true, 1.2D, 2.1D, 2.0D, 0.1D
        ));
        assertFalse(WorldSkillMemory.infersClearPath(
                true, false, 1.2D, 2.1D, 0.4D, 0.1D
        ));
        assertFalse(WorldSkillMemory.infersClearPath(
                false, true, 1.2D, 2.1D, 0.4D, 0.1D
        ));
    }

    @Test
    void resourceRevealDetectionRecognizesOreButNotOrdinaryStone() {
        assertTrue(WorldSkillMemory.isResourceBlockId("minecraft:iron_ore"));
        assertTrue(WorldSkillMemory.isResourceBlockId("minecraft:deepslate_diamond_ore"));
        assertTrue(WorldSkillMemory.isResourceBlockId("minecraft:ancient_debris"));
        assertFalse(WorldSkillMemory.isResourceBlockId("minecraft:stone"));
        assertFalse(WorldSkillMemory.isResourceBlockId("minecraft:oak_leaves"));
    }

    @Test
    void pillarClimbRequiresAHighNearbyTargetAndSolidBlocks() {
        assertTrue(SurvivalTaskController.shouldStartPillarClimb(
                3.0D, 2.0D, false, true
        ));
        assertFalse(SurvivalTaskController.shouldStartPillarClimb(
                1.0D, 2.0D, false, true
        ));
        assertFalse(SurvivalTaskController.shouldStartPillarClimb(
                3.0D, 5.0D, false, true
        ));
        assertFalse(SurvivalTaskController.shouldStartPillarClimb(
                3.0D, 2.0D, true, true
        ));
        assertFalse(SurvivalTaskController.shouldStartPillarClimb(
                3.0D, 2.0D, false, false
        ));
    }

    @Test
    void pillarPlacementWaitsUntilThePlayerHasClearedTheTargetBlock() {
        assertTrue(SurvivalTaskController.shouldPlacePillarBlock(
                66.1D, 65, true, true, false
        ));
        assertFalse(SurvivalTaskController.shouldPlacePillarBlock(
                65.8D, 65, true, true, true
        ));
        assertFalse(SurvivalTaskController.shouldPlacePillarBlock(
                66.1D, 65, false, true, false
        ));
        assertFalse(SurvivalTaskController.shouldPlacePillarBlock(
                66.1D, 65, true, false, false
        ));
    }

    @Test
    void pickupApproachRequiresVisibleUsefulItemWithinReachableRange() {
        assertTrue(SurvivalTaskController.shouldApproachItemPickup(true, true, 3.0D));
        assertFalse(SurvivalTaskController.shouldApproachItemPickup(false, true, 3.0D));
        assertFalse(SurvivalTaskController.shouldApproachItemPickup(true, false, 3.0D));
        assertFalse(SurvivalTaskController.shouldApproachItemPickup(true, true, 0.8D));
        assertFalse(SurvivalTaskController.shouldApproachItemPickup(true, true, 13.0D));
    }

    @Test
    void learnedGazeIsConfidenceScaledAndBounded() {
        assertEquals(2.4F, TemporalPolicy.boundedGazeStep(1.0F, 3.0F, 0.8F), 0.001F);
        assertEquals(-1.5F, TemporalPolicy.boundedGazeStep(-2.0F, 3.0F, 0.5F), 0.001F);
        assertEquals(0.0F, TemporalPolicy.boundedGazeStep(1.0F, 3.0F, 0.0F), 0.001F);
    }

    @Test
    void learnedJumpRequiresGroundedObstacleAndForwardMovement() {
        assertTrue(TemporalPolicy.shouldApplyLearnedJump(
                true, true, false, false, 0.8F, true, 0.9F
        ));
        assertFalse(TemporalPolicy.shouldApplyLearnedJump(
                true, false, false, false, 0.8F, true, 0.9F
        ));
        assertFalse(TemporalPolicy.shouldApplyLearnedJump(
                true, true, true, false, 0.8F, true, 0.9F
        ));
        assertFalse(TemporalPolicy.shouldApplyLearnedJump(
                true, true, false, false, 0.8F, false, 0.9F
        ));
        assertFalse(TemporalPolicy.shouldApplyLearnedJump(
                true, true, false, false, 0.2F, true, 0.9F
        ));
    }

    @Test
    void blockBreakIntentInferenceRequiresPassingThroughTheOpenedSpace() {
        assertTrue(WorldSkillMemory.infersClearPath(
                true, true, 1.2D, 2.1D, 0.4D, 0.1D
        ));
        assertFalse(WorldSkillMemory.infersClearPath(
                true, true, 1.2D, 0.4D, 0.2D, 0.1D
        ));
        assertFalse(WorldSkillMemory.infersClearPath(
                true, true, 1.2D, 2.1D, 2.0D, 0.1D
        ));
        assertFalse(WorldSkillMemory.infersClearPath(
                true, false, 1.2D, 2.1D, 0.4D, 0.1D
        ));
    }

    @Test
    void openedResourceInferenceRecognizesOreBlocks() {
        assertTrue(WorldSkillMemory.isResourceBlockId("minecraft:iron_ore"));
        assertTrue(WorldSkillMemory.isResourceBlockId("minecraft:deepslate_diamond_ore"));
        assertTrue(WorldSkillMemory.isResourceBlockId("minecraft:ancient_debris"));
        assertFalse(WorldSkillMemory.isResourceBlockId("minecraft:stone"));
        assertFalse(WorldSkillMemory.isResourceBlockId("minecraft:oak_leaves"));
    }

    @Test
    void itemDropObservationPreservesItemIdentityAndStackCount() {
        UUID id = UUID.randomUUID();
        EntityObservation drop = new EntityObservation(
                id,
                "minecraft:item",
                "Item",
                EntityKind.OTHER,
                new WorldVector(1.0D, 2.0D, 3.0D),
                WorldVector.ZERO,
                2.0D,
                true,
                false,
                false,
                40L,
                "minecraft:oak_log",
                5
        );

        assertEquals("minecraft:oak_log", drop.itemId());
        assertEquals(5, drop.itemCount());
    }

    @Test
    void attentionPrioritisesCloseThreats() {
        AttentionSystem attention = new AttentionSystem();
        UUID cow = UUID.randomUUID();
        UUID zombie = UUID.randomUUID();
        PerceptionFrame frame = frame(20L, List.of(
                entity(cow, EntityKind.PASSIVE, 12.0D),
                entity(zombie, EntityKind.HOSTILE, 4.0D)
        ));

        assertEquals(zombie, attention.select(frame, Set.of()).orElseThrow().id());
    }

    @Test
    void nearbyHostileStartsDedicatedEmergencyEscape() {
        ThreatEscapeController controller = new ThreatEscapeController();
        UUID zombie = UUID.randomUUID();
        PerceptionFrame frame = frame(30L, List.of(entity(zombie, EntityKind.HOSTILE, 5.0D)));

        ThreatEscapeController.Decision decision = controller.update(frame, null).orElseThrow();

        assertEquals(-180.0F, decision.heading(), 1.0F);
        assertEquals(1, decision.threatCount());
    }

    @Test
    void playerLookingAtFriendDoesNotCreateAnAutonomousSocialGoal() {
        GoalSelector selector = new GoalSelector(41L);
        UUID playerId = UUID.randomUUID();
        EntityObservation lookingBack = new EntityObservation(
                playerId, "minecraft:player", "Alex", EntityKind.PLAYER,
                new WorldVector(0.0D, 0.0D, 5.0D),
                WorldVector.ZERO,
                5.0D, true, false, true, 20L
        );
        PerceptionFrame frame = frame(20L, List.of(lookingBack));
        NeuralPolicy.NeuralDecision neural = neural(frame);

        Goal goal = selector.select(
                frame,
                new MotivationState(0.0D, 1.0D, 0.2D, 0.0D, 0.5D),
                Set.of(playerId),
                null,
                new RelationshipSystem(),
                neural
        ).orElseThrow();

        assertFalse(goal.type() == GoalType.APPROACH_PLAYER);
        assertFalse(goal.type() == GoalType.SOCIALIZE);
    }

    @Test
    void autonomousBrainStartsExploringWhenNoHigherPriorityGoalExists() {
        FriendBrain brain = new FriendBrain(581L);
        boolean explored = false;

        for (long tick = 1L; tick <= 300L; tick++) {
            BrainOutput output = brain.tick(frame(tick, List.of()));
            if ("EXPLORE".equals(output.activeGoal())) {
                assertTrue(output.hasMovementTarget());
                assertTrue(output.inputFrame().forward() > 0.0F);
                explored = true;
                break;
            }
        }

        assertTrue(explored, "A quiet world must eventually produce an autonomous exploration goal");
    }

    @Test
    void plannedSprintSurvivesSteeringAroundVisibleObstacles() {
        Goal goal = new Goal(
                GoalType.APPROACH_PLAYER,
                null,
                new WorldVector(0.0D, 0.0D, 18.0D),
                42,
                200L,
                "follow with obstacle"
        );
        SelfState self = new SelfState(
                WorldVector.ZERO, 0.0F, 0.0F, 20.0F, 20.0F, true, false, "overworld"
        );
        BlockObservation front = new BlockObservation(
                new BlockPos(0, 64, 2).asLong(), "minecraft:stone", 2.0D, 1L
        );
        PlanExecution result = new PlanExecutor().execute(
                new Planner().createPlan(goal),
                new PerceptionFrame(1L, self, List.of(), List.of(front), EnvironmentState.EMPTY),
                Optional.empty()
        );

        assertTrue(result.command().hasMovementTarget());
        assertTrue(result.command().forward() > 0.6F);
        assertTrue(result.command().sprint());
    }

    @Test
    void neuralPolicyPreservesSprintDuringDiagonalMovement() {
        NeuralPolicy policy = new NeuralPolicy();
        NeuralPolicy.NeuralDecision decision = new NeuralPolicy.NeuralDecision(
                0.0F, 0.0F, 0.0F, 0.0F, 0.0F,
                0.0F, 0.0F, 0.0F, 0.0F
        );
        MotorCommand requested = new MotorCommand(
                0.9F, 0.35F, false, false, true,
                true, 0.0F, 0.0F, null, "diagonal sprint", true, 0.0F
        );
        MotorCommand result = policy.modulate(
                requested,
                decision,
                new SelfState(WorldVector.ZERO, 0.0F, 0.0F, 20.0F, 20.0F, true, false, "overworld")
        );

        assertTrue(result.sprint());
    }

    @Test
    void longApproachPlayerRouteCanRequestSprint() {
        Goal goal = new Goal(
                GoalType.APPROACH_PLAYER,
                null,
                new WorldVector(0.0D, 0.0D, 18.0D),
                42,
                200L,
                "follow test"
        );
        PlanExecution result = new PlanExecutor().execute(
                new Planner().createPlan(goal),
                frame(1L, List.of()),
                Optional.empty()
        );

        assertTrue(result.command().sprint());
    }

    @Test
    void recurrentObstacleSignalCannotReversePlannerSteering() {
        NeuralPolicy policy = new NeuralPolicy();
        NeuralPolicy.NeuralDecision obstacleDecision = new NeuralPolicy.NeuralDecision(
                0.2F, 0.2F, 0.2F, 0.2F, 0.5F,
                1.0F, 0.2F, 0.2F, -1.0F
        );
        MotorCommand planned = new MotorCommand(
                0.9F, 0.14F, false, false, false,
                true, 0.0F, 0.0F, null,
                "planned route", true, 0.0F
        );

        MotorCommand result = policy.modulate(
                planned,
                obstacleDecision,
                new SelfState(WorldVector.ZERO, 0.0F, 0.0F, 20.0F, 20.0F, true, false, "overworld")
        );

        assertTrue(result.strafe() > 0.0F);
        assertTrue(result.strafe() < 0.14F);
    }

    @Test
    void planExecutorProducesForwardInputWhenTargetIsStraightAhead() {
        Goal goal = new Goal(
                GoalType.EXPLORE, null, new WorldVector(0.0D, 0.0D, 12.0D),
                10, 200L, "test"
        );
        Plan plan = new Planner().createPlan(goal);
        PlanExecution result = new PlanExecutor().execute(
                plan,
                frame(1L, List.of()),
                java.util.Optional.empty()
        );

        assertEquals(0.9F, result.command().forward());
        assertTrue(result.command().hasLookTarget());
        assertTrue(result.command().hasMovementTarget());
    }

    @Test
    void brainDoesNotTrackVisiblePlayerEvenWhenLookedAt() {
        FriendBrain brain = new FriendBrain(93L);
        UUID playerId = UUID.randomUUID();

        for (long tick = 1L; tick <= 60L; tick++) {
            EntityObservation player = new EntityObservation(
                    playerId, "minecraft:player", "Alex", EntityKind.PLAYER,
                    new WorldVector(0.0D, 0.0D, 8.0D), WorldVector.ZERO,
                    8.0D, true, false, true, tick
            );
            brain.tick(frame(tick, List.of(player)));
        }

        assertFalse(brain.currentGoalName().filter(name ->
                name.equals("APPROACH_PLAYER") || name.equals("SOCIALIZE")
        ).isPresent());
    }

    @Test
    void brainDoesNotFollowAPlayerWhoIsNotPayingAttentionToIt() {
        FriendBrain brain = new FriendBrain(194L);
        UUID playerId = UUID.randomUUID();

        for (long tick = 1L; tick <= 80L; tick++) {
            EntityObservation player = new EntityObservation(
                    playerId, "minecraft:player", "Alex", EntityKind.PLAYER,
                    new WorldVector(0.0D, 0.0D, 8.0D), WorldVector.ZERO,
                    8.0D, true, false, false, tick
            );
            brain.tick(frame(tick, List.of(player)));
        }

        assertFalse(brain.currentGoalName().filter(name ->
                name.equals("APPROACH_PLAYER") || name.equals("SOCIALIZE")
        ).isPresent());
    }

    @Test
    void recurrentPolicyStateSurvivesNbtSave() {
        NeuralPolicy policy = new NeuralPolicy();
        UUID zombie = UUID.randomUUID();
        PerceptionFrame danger = frame(45L, List.of(entity(zombie, EntityKind.HOSTILE, 3.0D)));
        MotivationState motivation = new MotivationState(0.8D, 0.2D, 0.3D, 0.1D, 0.4D);

        policy.evaluate(danger, motivation, Optional.empty(), Set.of(zombie), new RelationshipSystem());
        CompoundTag saved = policy.saveState();
        NeuralPolicy restored = new NeuralPolicy();
        restored.loadState(saved);

        NeuralPolicy.NeuralDecision first = policy.evaluate(
                danger, motivation, Optional.empty(), Set.of(), new RelationshipSystem()
        );
        NeuralPolicy.NeuralDecision second = restored.evaluate(
                danger, motivation, Optional.empty(), Set.of(), new RelationshipSystem()
        );

        assertEquals(first.safetyDrive(), second.safetyDrive(), 0.0001F);
        assertEquals(first.movementDrive(), second.movementDrive(), 0.0001F);
    }

    @Test
    void brainMemoryRelationshipsAndGoalSurviveNbtSave() {
        FriendBrain brain = new FriendBrain(107L);
        UUID playerId = UUID.randomUUID();

        for (long tick = 1L; tick <= 60L; tick++) {
            brain.tick(frame(tick, List.of(new EntityObservation(
                    playerId,
                    "minecraft:player",
                    "Alex",
                    EntityKind.PLAYER,
                    new WorldVector(0.0D, 0.0D, 8.0D),
                    WorldVector.ZERO,
                    8.0D,
                    true,
                    false,
                    true,
                    tick
            ))));
        }

        CompoundTag saved = brain.saveState();
        FriendBrain restored = new FriendBrain(999L);
        restored.loadState(saved);

        assertFalse(restored.currentGoalName().filter(name ->
                name.equals("APPROACH_PLAYER") || name.equals("SOCIALIZE")
        ).isPresent());
        assertTrue(restored.hasRememberedEntity(playerId));
        assertEquals(1, restored.relationship(playerId).orElseThrow().encounters());
        assertTrue(restored.relationship(playerId).orElseThrow().familiarity() > 0.01D);
    }

    @Test
    void visibleBlockMemoryCanBeSavedAndRestored() {
        WorldMemory memory = new WorldMemory();
        memory.update(List.of(new BlockObservation(
                123456L,
                "minecraft:stone",
                4.5D,
                40L
        )), 40L);

        CompoundTag saved = memory.saveState();
        WorldMemory restored = new WorldMemory();
        restored.loadState(saved);

        assertEquals("minecraft:stone", restored.get(123456L).orElseThrow().blockId());
        assertEquals(1, restored.get(123456L).orElseThrow().observationCount());
    }

    @Test
    void directVisionOutranksPeripheralVision() {
        UUID directId = UUID.randomUUID();
        UUID peripheralId = UUID.randomUUID();
        EntityObservation direct = new EntityObservation(
                directId, "test:cow", "Cow", EntityKind.PASSIVE,
                new WorldVector(0.0D, 0.0D, 8.0D), WorldVector.ZERO,
                8.0D, true, false, false, 21L
        );
        EntityObservation peripheral = new EntityObservation(
                peripheralId, "test:cow", "Cow", EntityKind.PASSIVE,
                new WorldVector(0.0D, 0.0D, 8.0D), WorldVector.ZERO,
                8.0D, true, true, false, 21L
        );

        var focus = new AttentionSystem().select(
                frame(21L, List.of(peripheral, direct)),
                Set.of(directId, peripheralId)
        );

        assertEquals(directId, focus.orElseThrow().id());
    }

    @Test
    void survivalProgressionPrioritizesCraftingTableAndItsPlacement() {
        assertEquals(
                "minecraft:planks",
                WorldSkillMemory.progressionCraftTarget(
                        false, false, 0, 0, 0, false, false, false, false
                )
        );
        assertEquals(
                "minecraft:crafting_table",
                WorldSkillMemory.progressionCraftTarget(
                        false, false, 4, 0, 0, false, false, false, false
                )
        );
        assertEquals(
                "",
                WorldSkillMemory.progressionCraftTarget(
                        false, true, 4, 0, 0, false, false, false, false
                )
        );
    }

    @Test
    void survivalProgressionBuildsWoodenPickaxeBeforeStonePickaxe() {
        assertEquals(
                "minecraft:stick",
                WorldSkillMemory.progressionCraftTarget(
                        true, false, 2, 0, 0, false, false, false, false
                )
        );
        assertEquals(
                "minecraft:wooden_pickaxe",
                WorldSkillMemory.progressionCraftTarget(
                        true, false, 3, 2, 0, false, false, false, false
                )
        );
        assertEquals(
                "",
                WorldSkillMemory.progressionCraftTarget(
                        true, false, 3, 2, 2, true, false, false, false
                )
        );
        assertEquals(
                "minecraft:stone_pickaxe",
                WorldSkillMemory.progressionCraftTarget(
                        true, false, 3, 2, 3, true, false, false, false
                )
        );
    }

    @Test
    void survivalProgressionRequiresEightCobblestoneForFurnaceThenPlacement() {
        assertEquals(
                "",
                WorldSkillMemory.progressionCraftTarget(
                        true, false, 3, 2, 7, true, true, false, false
                )
        );
        assertEquals(
                "minecraft:furnace",
                WorldSkillMemory.progressionCraftTarget(
                        true, false, 3, 2, 8, true, true, false, false
                )
        );
        assertEquals(
                "",
                WorldSkillMemory.progressionCraftTarget(
                        true, false, 3, 2, 8, true, true, true, false
                )
        );
        assertNull(WorldSkillMemory.progressionCraftTarget(
                true, false, 3, 2, 8, true, true, false, true
        ));
    }

    @Test
    void cognitiveWorkspaceBroadcastsOnlyTheMostSalientContents() {
        CognitiveWorkspace workspace = new CognitiveWorkspace();
        workspace.beginTick(10L);
        for (int i = 0; i < 12; i++) {
            workspace.publish(
                    CognitiveWorkspace.ContentType.NOVELTY,
                    "entity-" + i,
                    null,
                    null,
                    i / 12.0D,
                    1.0D,
                    0.0D,
                    "test_observation"
            );
        }

        List<CognitiveWorkspace.Content> broadcast = workspace.competeAndBroadcast();

        assertEquals(CognitiveWorkspace.BROADCAST_CAPACITY, broadcast.size());
        assertEquals("entity-11", broadcast.get(0).key());
        assertTrue(workspace.activation(CognitiveWorkspace.ContentType.NOVELTY) > 0.0D);
    }

    @Test
    void neuromodulatorsRespondToRewardPredictionErrorAndNovelty() {
        NeuromodulatorSystem modulators = new NeuromodulatorSystem();
        NeuromodulatorSystem.NeuromodulatorState baseline = modulators.snapshot();

        NeuromodulatorSystem.NeuromodulatorState response = modulators.update(
                0.9D,
                0.95D,
                0.9D,
                0.1D
        );

        assertTrue(response.dopaminePredictionError() > baseline.dopaminePredictionError());
        assertTrue(response.acetylcholine() > baseline.acetylcholine());
        assertTrue(response.norepinephrine() > baseline.norepinephrine());
        assertTrue(response.updates() == 1L);
    }

    @Test
    void basalGangliaLearnsFromItsOwnActionAndObservedProgress() {
        BasalGangliaSystem learner = new BasalGangliaSystem();
        CognitiveWorkspace workspace = new CognitiveWorkspace();
        workspace.beginTick(1L);
        workspace.competeAndBroadcast();
        MotivationState motivation = new MotivationState(0.1D, 0.2D, 0.5D, 0.0D, 0.4D);
        NeuromodulatorSystem.NeuromodulatorState modulators = new NeuromodulatorSystem().snapshot();
        PerceptionFrame before = frame(1L, List.of());
        SelfModel.SelfSnapshot beforeSelf = selfSnapshot(WorldVector.ZERO, 0.0D, 0.0F, 0);
        Goal explore = new Goal(
                GoalType.EXPLORE,
                null,
                new WorldVector(10.0D, 0.0D, 0.0D),
                12,
                200L,
                "test exploration"
        );
        MotorCommand command = new MotorCommand(
                0.8F, 0.0F, false, false, false,
                false, 0.0F, 0.0F, null,
                "test exploration", true, 0.0F
        );

        learner.rememberDecision(
                before, beforeSelf, motivation, workspace, modulators, explore, command, false
        );
        SelfModel.SelfSnapshot afterSelf = selfSnapshot(
                new WorldVector(1.0D, 0.0D, 0.0D), 0.2D, 0.0F, 0
        );
        double predictionError = learner.observeOutcome(
                new PerceptionFrame(
                        2L,
                        new SelfState(
                                new WorldVector(1.0D, 0.0D, 0.0D),
                                0.0F,
                                0.0F,
                                20.0F,
                                20.0F,
                                true,
                                false,
                                "overworld"
                        ),
                        List.of(),
                        List.of(),
                        EnvironmentState.EMPTY
                ),
                afterSelf,
                0,
                false,
                motivation,
                workspace,
                modulators
        );

        assertEquals(1L, learner.transitions());
        assertTrue(predictionError > 0.0D);
        assertTrue(learner.lastReward() > 0.0D);

        BasalGangliaSystem restored = new BasalGangliaSystem();
        restored.loadState(learner.saveState());
        assertEquals(learner.transitions(), restored.transitions());
    }

    @Test
    void cerebellumTrainsOnSelfGeneratedMotorConsequences() {
        CerebellarForwardModel cerebellum = new CerebellarForwardModel();
        BasalGangliaSystem basalGanglia = new BasalGangliaSystem();
        PerceptionFrame frame = frame(1L, List.of());
        SelfModel.SelfSnapshot before = selfSnapshot(WorldVector.ZERO, 0.0D, 0.0F, 0);
        MotorCommand command = new MotorCommand(
                0.6F, 0.0F, false, false, false,
                false, 0.0F, 0.0F, null,
                "move forward", true, 0.0F
        );

        cerebellum.rememberDecision(
                basalGanglia.encodeState(frame, before, null, null, null),
                command,
                before,
                1L
        );
        double error = cerebellum.observeOutcome(
                selfSnapshot(new WorldVector(0.2D, 0.0D, 0.0D), 0.25D, 0.0F, 0),
                2L
        );

        assertEquals(1L, cerebellum.transitions());
        assertTrue(error > 0.0D);
        assertTrue(cerebellum.averagePredictionError() > 0.0D);
    }

    @Test
    void episodicMemoryGroupsContinuousActionsIntoOneEpisode() {
        EpisodicMemory memory = new EpisodicMemory();
        float[] state = new float[BasalGangliaSystem.STATE_SIZE];
        state[0] = 1.0F;
        SelfModel.SelfSnapshot before = selfSnapshot(WorldVector.ZERO, 0.0D, 0.0F, 0.0D);
        Goal explore = new Goal(
                GoalType.EXPLORE,
                null,
                new WorldVector(10.0D, 0.0D, 0.0D),
                12,
                200L,
                "continuous exploration"
        );

        memory.rememberDecision(state, 3, "EXPLORE", explore, before, 20L);
        memory.observeOutcome(
                selfSnapshot(new WorldVector(0.5D, 0.0D, 0.0D), 0.1D, 0.0F, 0.0D),
                21L, 0.1D, 0.2D, false
        );
        memory.rememberDecision(state, 3, "EXPLORE", explore,
                selfSnapshot(new WorldVector(0.5D, 0.0D, 0.0D), 0.1D, 0.0F, 0.0D), 22L);

        assertEquals(0L, memory.size());

        memory.observeOutcome(
                selfSnapshot(new WorldVector(1.0D, 0.0D, 0.0D), 0.2D, 0.0F, 0.0D),
                23L, 0.1D, 0.15D, false
        );
        memory.rememberDecision(
                state, 1, "GATHER", null,
                selfSnapshot(new WorldVector(1.0D, 0.0D, 0.0D), 0.2D, 0.0F, 0.0D), 24L
        );

        assertEquals(1L, memory.size());
        assertTrue(memory.recallSimilar(state, 1).get(0).episode().outcome().contains("updates=2"));
    }

    @Test
    void recipeGraphPlansBackwardThroughIntermediateRecipes() {
        Map<String, List<MinecraftKnowledgeBase.RecipeFact>> graph = new java.util.HashMap<>();
        graph.put("minecraft:oak_planks", List.of(new MinecraftKnowledgeBase.RecipeFact(
                "minecraft:planks_from_log",
                "minecraft:crafting",
                "minecraft:oak_planks",
                4,
                1,
                1,
                List.of(new MinecraftKnowledgeBase.IngredientFact(List.of("minecraft:oak_log")))
        )));
        graph.put("minecraft:stick", List.of(new MinecraftKnowledgeBase.RecipeFact(
                "minecraft:sticks_from_planks",
                "minecraft:crafting",
                "minecraft:stick",
                4,
                1,
                2,
                List.of(
                        new MinecraftKnowledgeBase.IngredientFact(List.of("minecraft:oak_planks")),
                        new MinecraftKnowledgeBase.IngredientFact(List.of("minecraft:oak_planks"))
                )
        )));
        graph.put("minecraft:wooden_pickaxe", List.of(new MinecraftKnowledgeBase.RecipeFact(
                "minecraft:wooden_pickaxe",
                "minecraft:crafting",
                "minecraft:wooden_pickaxe",
                1,
                3,
                3,
                List.of(
                        new MinecraftKnowledgeBase.IngredientFact(List.of("minecraft:oak_planks")),
                        new MinecraftKnowledgeBase.IngredientFact(List.of("minecraft:oak_planks")),
                        new MinecraftKnowledgeBase.IngredientFact(List.of("minecraft:oak_planks")),
                        new MinecraftKnowledgeBase.IngredientFact(List.of("minecraft:stick")),
                        new MinecraftKnowledgeBase.IngredientFact(List.of("minecraft:stick"))
                )
        )));

        MinecraftKnowledgeBase.DependencyPlan plan = MinecraftKnowledgeBase.planDependencies(
                graph,
                "minecraft:wooden_pickaxe",
                1,
                Map.of(),
                8
        );

        assertEquals(2, plan.rawRequirements().get("minecraft:oak_log"));
        assertEquals("minecraft:wooden_pickaxe",
                plan.recipeSteps().get(plan.recipeSteps().size() - 1).outputId());
        assertFalse(plan.resolvedFromKnownRecipes());
    }

    @Test
    void recipeGraphUsesAnAvailableAlternativeIngredient() {
        Map<String, List<MinecraftKnowledgeBase.RecipeFact>> graph = Map.of(
                "minecraft:oak_planks",
                List.of(new MinecraftKnowledgeBase.RecipeFact(
                        "minecraft:planks_from_any_log",
                        "minecraft:crafting",
                        "minecraft:oak_planks",
                        4,
                        1,
                        1,
                        List.of(new MinecraftKnowledgeBase.IngredientFact(List.of(
                                "minecraft:oak_log",
                                "minecraft:spruce_log"
                        )))
                ))
        );

        MinecraftKnowledgeBase.DependencyPlan plan = MinecraftKnowledgeBase.planDependencies(
                graph,
                "minecraft:oak_planks",
                4,
                Map.of("minecraft:spruce_log", 1),
                8
        );

        assertTrue(plan.rawRequirements().isEmpty());
        assertEquals("minecraft:spruce_log",
                plan.recipeSteps().get(0).ingredientCounts().keySet().iterator().next());
    }

    @Test
    void recipeGraphStopsCyclesAndExposesTheUnresolvedRawDependency() {
        Map<String, List<MinecraftKnowledgeBase.RecipeFact>> graph = Map.of(
                "test:a",
                List.of(new MinecraftKnowledgeBase.RecipeFact(
                        "test:a_from_b", "minecraft:crafting", "test:a", 1, 1, 1,
                        List.of(new MinecraftKnowledgeBase.IngredientFact(List.of("test:b")))
                )),
                "test:b",
                List.of(new MinecraftKnowledgeBase.RecipeFact(
                        "test:b_from_a", "minecraft:crafting", "test:b", 1, 1, 1,
                        List.of(new MinecraftKnowledgeBase.IngredientFact(List.of("test:a")))
                ))
        );

        MinecraftKnowledgeBase.DependencyPlan plan = MinecraftKnowledgeBase.planDependencies(
                graph, "test:a", 1, Map.of(), 8
        );

        assertFalse(plan.resolvedFromKnownRecipes());
        assertTrue(plan.rawRequirements().containsKey("test:a"));
        assertTrue(plan.recipeSteps().size() <= 2);
    }

    @Test
    void episodicMemoryRecallsSimilarSuccessfulAndFailedExperiences() {
        EpisodicMemory memory = new EpisodicMemory();
        float[] state = new float[BasalGangliaSystem.STATE_SIZE];
        state[0] = 1.0F;
        state[1] = 0.8F;
        state[18] = 0.2F;
        SelfModel.SelfSnapshot before = selfSnapshot(WorldVector.ZERO, 0.0D, 0.0F, 0.0D);
        Goal explore = new Goal(
                GoalType.EXPLORE,
                null,
                new WorldVector(10.0D, 0.0D, 0.0D),
                12,
                200L,
                "test exploration"
        );
        memory.rememberDecision(
                state,
                3,
                "EXPLORE",
                explore,
                before,
                10L
        );
        SelfModel.SelfSnapshot after = selfSnapshot(
                new WorldVector(2.0D, 0.0D, 0.0D), 0.15D, 0.0F, 0.1D
        );
        memory.observeOutcome(after, 11L, 0.7D, 0.4D, false);
        assertEquals(0L, memory.size());
        memory.rememberDecision(state, 5, "OBSERVE", null, after, 12L);

        List<EpisodicMemory.Recall> recalls = memory.recallSimilar(state, 3);
        assertEquals(1, recalls.size());
        assertTrue(recalls.get(0).episode().success());
        assertTrue(memory.actionRewardBias(state)[3] > 0.0D);

        CompoundTag saved = memory.saveState();
        EpisodicMemory restored = new EpisodicMemory();
        restored.loadState(saved);
        assertEquals(1L, restored.size());
        assertEquals(1, restored.recallSimilar(state, 3).size());
    }

    private static SelfModel.SelfSnapshot selfSnapshot(
            WorldVector position,
            double horizontalSpeed,
            float healthTrend,
            double inventoryProgress
    ) {
        return new SelfModel.SelfSnapshot(
                position,
                new WorldVector(horizontalSpeed, 0.0D, 0.0D),
                "overworld",
                20.0F,
                20,
                0.0F,
                0.0D,
                0.0D,
                0.0D,
                horizontalSpeed,
                0.5D,
                healthTrend,
                0.0F,
                true,
                true,
                false,
                false,
                false,
                1.0D,
                1.0D,
                inventoryProgress,
                1L,
                1L
        );
    }

    private static PerceptionFrame frame(long tick, List<EntityObservation> entities) {
        return new PerceptionFrame(
                tick,
                new SelfState(WorldVector.ZERO, 0.0F, 0.0F, 20.0F, 20.0F, true, false, "overworld"),
                entities,
                List.of(),
                EnvironmentState.EMPTY
        );
    }

    private static NeuralPolicy.NeuralDecision neural(PerceptionFrame frame) {
        return new NeuralPolicy().evaluate(
                frame,
                new MotivationState(0.1D, 0.2D, 0.5D, 0.0D, 0.4D),
                Optional.empty(),
                Set.of(),
                new RelationshipSystem()
        );
    }

    private static EntityObservation entity(UUID id, EntityKind kind, double distance) {
        return new EntityObservation(
                id, "test:entity", kind.name(), kind,
                new WorldVector(0.0D, 0.0D, distance), WorldVector.ZERO,
                distance, true, false, false, 20L
        );
    }
}
