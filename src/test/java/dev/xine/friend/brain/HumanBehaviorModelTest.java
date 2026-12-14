package dev.xine.friend.brain;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class HumanBehaviorModelTest {
    @Test
    void convertsFourTickCameraSamplesIntoPerTickMotion() {
        assertEquals(
                2.25F,
                HumanBehaviorModel.perTickImitationDelta(1.0F, 90.0F, 18.0F, 0.5F),
                0.0001F
        );
        assertEquals(
                -1.25F,
                HumanBehaviorModel.perTickImitationDelta(-1.0F, 45.0F, 10.0F, 0.5F),
                0.0001F
        );
    }

    @Test
    void clampsCameraSampleBeforeApplyingInfluence() {
        assertEquals(
                4.5F,
                HumanBehaviorModel.perTickImitationDelta(2.0F, 90.0F, 18.0F, 1.0F),
                0.0001F
        );
    }
}
