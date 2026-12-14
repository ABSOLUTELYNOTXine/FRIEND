package dev.xine.friend.motor;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
    void forwardInputAcceleratesAndBrakesGradually() {
        PlayerMotor motor = new PlayerMotor();
        InputFrame forward = new InputFrame(
                1.0F, 0.0F, false, false, false,
                false, false, 0, 0.0F, 0.0F
        );

        PlayerMotor.Output accelerating = null;
        for (int tick = 0; tick < 10; tick++) {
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
