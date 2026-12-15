package dev.xine.friend.motor;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PlayerMotorTest {
    @Test
    void lookingSidewaysDoesNotTurnTheBodyWhileMovingStraight() {
        PlayerMotor motor = new PlayerMotor();
        motor.setLookTarget(90.0F, 0.0F);
        PlayerMotor.Output output = null;
        InputFrame forward = new InputFrame(
                1.0F, 0.0F, false, false, false,
                false, false, 0, 0.0F, 0.0F
        );

        for (int tick = 0; tick < 20; tick++) {
            output = motor.tick(
                    output == null ? 0.0F : output.cameraYaw(),
                    output == null ? 0.0F : output.bodyYaw(),
                    0.0F,
                    forward,
                    1.0F / 20.0F
            );
        }

        assertTrue(output.cameraYaw() > 60.0F);
        assertEquals(0.0F, output.bodyYaw(), 0.1F);
    }

    @Test
    void movementHeadingTurnsTheBodyWithoutDraggingTheGaze() {
        PlayerMotor motor = new PlayerMotor();
        motor.setMovementTarget(90.0F);
        PlayerMotor.Output output = null;
        InputFrame forward = new InputFrame(
                0.8F, 0.0F, false, false, false,
                false, false, 0, 0.0F, 0.0F
        );

        for (int tick = 0; tick < 20; tick++) {
            motor.setMovementTarget(90.0F);
            output = motor.tick(
                    output == null ? 0.0F : output.cameraYaw(),
                    output == null ? 0.0F : output.bodyYaw(),
                    0.0F,
                    forward,
                    1.0F / 20.0F
            );
        }

        assertTrue(output.bodyYaw() > 45.0F);
        assertEquals(0.0F, output.cameraYaw(), 0.1F);
    }

    @Test
    void urgentMovementHeadingTurnsTheBodyFaster() {
        PlayerMotor normalMotor = new PlayerMotor();
        PlayerMotor urgentMotor = new PlayerMotor();
        PlayerMotor.Output normal = null;
        PlayerMotor.Output urgent = null;
        InputFrame forward = new InputFrame(
                1.0F, 0.0F, false, false, true,
                false, false, 0, 0.0F, 0.0F
        );

        for (int tick = 0; tick < 8; tick++) {
            normalMotor.setMovementTarget(180.0F);
            urgentMotor.setMovementTarget(180.0F, true);
            normal = normalMotor.tick(
                    normal == null ? 0.0F : normal.cameraYaw(),
                    normal == null ? 0.0F : normal.bodyYaw(),
                    0.0F,
                    forward,
                    1.0F / 20.0F
            );
            urgent = urgentMotor.tick(
                    urgent == null ? 0.0F : urgent.cameraYaw(),
                    urgent == null ? 0.0F : urgent.bodyYaw(),
                    0.0F,
                    forward,
                    1.0F / 20.0F
            );
        }

        assertTrue(Math.abs(urgent.bodyYaw()) > Math.abs(normal.bodyYaw()));
    }

    @Test
    void clearingLookTargetLevelsCameraWithoutTurningBody() {
        PlayerMotor motor = new PlayerMotor();
        motor.setLookTarget(0.0F, 65.0F);
        PlayerMotor.Output output = motor.tick(0.0F, 0.0F, 0.0F, InputFrame.IDLE, 0.05F);
        assertTrue(output.pitch() > 0.0F);

        for (int tick = 0; tick < 12; tick++) {
            motor.clearLookTarget(output.cameraYaw());
            output = motor.tick(
                    output.cameraYaw(), output.bodyYaw(), output.pitch(),
                    InputFrame.IDLE, 0.05F
            );
        }

        assertEquals(0.0F, output.pitch(), 0.1F);
        assertEquals(0.0F, output.bodyYaw(), 0.1F);
    }

    @Test
    void interactionFacingTurnsBodyWithoutRequestingTranslation() {
        PlayerMotor motor = new PlayerMotor();
        motor.setLookTarget(90.0F, 0.0F);
        motor.setBodyYawTarget(90.0F);
        PlayerMotor.Output output = null;
        for (int tick = 0; tick < 20; tick++) {
            motor.setBodyYawTarget(90.0F);
            output = motor.tick(
                    output == null ? 0.0F : output.cameraYaw(),
                    output == null ? 0.0F : output.bodyYaw(),
                    0.0F,
                    InputFrame.IDLE,
                    1.0F / 20.0F
            );
        }
        assertTrue(output.cameraYaw() > 60.0F);
        assertTrue(output.bodyYaw() > 45.0F);
        assertEquals(0.0F, output.forwardInput(), 0.001F);
        assertEquals(0.0F, output.strafeInput(), 0.001F);
    }

    @Test
    void sprintInputRequiresForwardMovementAndValidState() {
        assertTrue(PlayerMotor.isSprintInputAllowed(
                true, 0.8F, false, false, true
        ));
        assertFalse(PlayerMotor.isSprintInputAllowed(
                true, 0.04F, false, false, true
        ));
        assertFalse(PlayerMotor.isSprintInputAllowed(
                true, 0.8F, true, false, true
        ));
        assertFalse(PlayerMotor.isSprintInputAllowed(
                true, 0.8F, false, true, true
        ));
        assertFalse(PlayerMotor.isSprintInputAllowed(
                true, 0.8F, false, false, false
        ));
    }

    @Test
    void forwardInputAcceleratesAndBrakesGradually() {
        PlayerMotor motor = new PlayerMotor();
        InputFrame forward = new InputFrame(
                1.0F, 0.0F, false, false, false,
                false, false, 0, 0.0F, 0.0F
        );

        PlayerMotor.Output accelerating = null;
        for (int tick = 0; tick < 2; tick++) {
            accelerating = motor.tick(
                    0.0F, 0.0F, 0.0F, forward, 0.05F
            );
        }
        assertTrue(accelerating.forwardInput() > 0.0F);
        assertTrue(accelerating.forwardInput() < 1.0F);

        PlayerMotor.Output braking = motor.tick(
                0.0F, 0.0F, 0.0F, InputFrame.IDLE, 0.05F
        );
        assertTrue(braking.forwardInput() > 0.0F);
        assertTrue(braking.forwardInput() < accelerating.forwardInput());
    }
}
