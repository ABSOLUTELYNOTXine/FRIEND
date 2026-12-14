package dev.xine.friend.motor;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AngularMotionControllerTest {
    @Test
    void turnsAcrossTheWrapBoundaryByTheShortRoute() {
        AngularMotionController controller = new AngularMotionController(true);
        controller.reset(179.0F);

        float previous = controller.getPosition();
        for (int index = 0; index < 100; index++) {
            float current = controller.step(-179.0F, 0.05F, 180.0F, 720.0F);
            float travelled = Math.abs(AngularMotionController.wrapDegrees(current - previous));
            assertTrue(travelled < 20.0F);
            previous = current;
        }

        assertTrue(Math.abs(AngularMotionController.wrapDegrees(
                controller.getPosition() - (-179.0F))) < 0.1F);
    }

    @Test
    void doesNotExceedConfiguredAngularSpeed() {
        AngularMotionController controller = new AngularMotionController(true);
        controller.reset(0.0F);

        float maximumSpeed = 90.0F;
        for (int index = 0; index < 100; index++) {
            controller.step(160.0F, 0.05F, maximumSpeed, 360.0F);
            assertTrue(Math.abs(controller.getVelocity()) <= maximumSpeed + 0.001F);
        }
    }

    @Test
    void settlesAtTheRequestedTarget() {
        AngularMotionController controller = new AngularMotionController(true);
        controller.reset(-40.0F);

        for (int index = 0; index < 300; index++) {
            controller.step(75.0F, 0.05F, 240.0F, 900.0F);
        }

        assertEquals(75.0F, controller.getPosition(), 0.1F);
        assertEquals(0.0F, controller.getVelocity(), 0.1F);
    }
}
