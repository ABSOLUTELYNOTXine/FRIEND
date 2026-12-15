package dev.xine.friend.brain;

import net.minecraft.core.BlockPos;
import dev.xine.friend.motor.AngularMotionController;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ThreatEscapeControllerTest {
    @Test
    void escapeHeadingPointsAwayFromNearbyHostile() {
        ThreatEscapeController controller = new ThreatEscapeController();
        EntityObservation hostile = new EntityObservation(
                UUID.randomUUID(), "minecraft:zombie", "Zombie", EntityKind.HOSTILE,
                new WorldVector(0.0D, 0.0D, 5.0D), WorldVector.ZERO,
                5.0D, false, false, false, 10L
        );

        ThreatEscapeController.Decision decision = controller.update(
                frame(10L, List.of(hostile), List.of()), null
        ).orElseThrow();

        assertEquals(-180.0F, decision.heading(), 1.0F);
        assertEquals(1, decision.threatCount());
    }

    @Test
    void escapeCommandFacesTheSelectedEscapeDirection() {
        ThreatEscapeController controller = new ThreatEscapeController();
        EntityObservation hostile = new EntityObservation(
                UUID.randomUUID(), "minecraft:zombie", "Zombie", EntityKind.HOSTILE,
                new WorldVector(0.0D, 0.0D, 5.0D), WorldVector.ZERO,
                5.0D, false, false, false, 10L
        );
        PerceptionFrame frame = frame(10L, List.of(hostile), List.of());
        ThreatEscapeController.Decision decision = controller.update(frame, null).orElseThrow();

        MotorCommand command = controller.toCommand(frame, decision);

        assertTrue(command.hasLookTarget());
        assertEquals(decision.heading(), command.lookYaw(), 0.001F);
        assertEquals(0.0F, command.lookPitch(), 0.001F);
    }

    @Test
    void escapePersistsBrieflyAfterThreatLeavesPerception() {
        ThreatEscapeController controller = new ThreatEscapeController();
        EntityObservation hostile = new EntityObservation(
                UUID.randomUUID(), "minecraft:zombie", "Zombie", EntityKind.HOSTILE,
                new WorldVector(0.0D, 0.0D, 6.0D), WorldVector.ZERO,
                6.0D, true, false, false, 20L
        );

        assertTrue(controller.update(frame(20L, List.of(hostile), List.of()), null).isPresent());
        assertTrue(controller.update(frame(21L, List.of(), List.of()), null).isPresent());
        assertTrue(controller.update(frame(69L, List.of(), List.of()), null).isPresent());
        assertTrue(controller.update(frame(71L, List.of(), List.of()), null).isEmpty());
    }

    @Test
    void damageByKnownAttackerStartsEscapeWithoutVisibleHostile() {
        ThreatEscapeController controller = new ThreatEscapeController();
        controller.recordDamage(new WorldVector(0.0D, 0.0D, 5.0D), 30L);

        ThreatEscapeController.Decision decision = controller.update(
                frame(31L, List.of(), List.of()), null
        ).orElseThrow();

        assertEquals(-180.0F, decision.heading(), 1.0F);
        assertEquals(0, decision.threatCount());
    }

    @Test
    void observedBlockCanDeflectEscapeHeadingAroundObstacle() {
        ThreatEscapeController controller = new ThreatEscapeController();
        EntityObservation hostile = new EntityObservation(
                UUID.randomUUID(), "minecraft:zombie", "Zombie", EntityKind.HOSTILE,
                new WorldVector(0.0D, 0.0D, 5.0D), WorldVector.ZERO,
                5.0D, true, false, false, 40L
        );
        BlockObservation wall = new BlockObservation(
                new BlockPos(0, 64, -2).asLong(), "minecraft:stone", 2.0D, 40L
        );

        float heading = controller.update(
                frame(40L, List.of(hostile), List.of(wall)), null
        ).orElseThrow().heading();

        assertTrue(Math.abs(AngularMotionController.wrapDegrees(heading - 180.0F)) > 10.0F);
    }

    private static PerceptionFrame frame(
            long tick,
            List<EntityObservation> entities,
            List<BlockObservation> blocks
    ) {
        return new PerceptionFrame(
                tick,
                new SelfState(
                        new WorldVector(0.0D, 64.0D, 0.0D),
                        0.0F, 0.0F, 20.0F, 20.0F, true, false, "overworld"
                ),
                entities,
                blocks,
                EnvironmentState.EMPTY
        );
    }
}
