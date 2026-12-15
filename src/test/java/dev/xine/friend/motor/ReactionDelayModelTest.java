package dev.xine.friend.motor;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

class ReactionDelayModelTest {
    @Test
    void allHumanTimingPriorsExistBeforeAnyTraining() {
        assertTiming(
                ReactionKind.VISUAL_ACQUISITION, 250.0F, 40.0F, 140.0F, 480.0F
        );
        assertTiming(
                ReactionKind.MOVEMENT_CORRECTION, 150.0F, 25.0F, 90.0F, 300.0F
        );
        assertTiming(
                ReactionKind.COMPLEX_DECISION, 520.0F, 110.0F, 280.0F, 1100.0F
        );
        assertTiming(
                ReactionKind.URGENT_ORIENTATION, 210.0F, 35.0F, 120.0F, 420.0F
        );
    }

    private static void assertTiming(
            ReactionKind kind,
            float mean,
            float deviation,
            float minimum,
            float maximum
    ) {
        org.junit.jupiter.api.Assertions.assertEquals(mean, kind.meanMillis());
        org.junit.jupiter.api.Assertions.assertEquals(deviation, kind.deviationMillis());
        org.junit.jupiter.api.Assertions.assertEquals(minimum, kind.minimumMillis());
        org.junit.jupiter.api.Assertions.assertEquals(maximum, kind.maximumMillis());
    }

    @Test
    void visualAcquisitionUsesHumanScaleDelay() {
        ReactionDelayModel model = new ReactionDelayModel(12345L);
        float total = 0.0F;

        for (int index = 0; index < 500; index++) {
            float sample = model.sampleDelayMillis(ReactionKind.VISUAL_ACQUISITION, 1.0F, 0.0F);
            assertTrue(sample >= ReactionKind.VISUAL_ACQUISITION.minimumMillis());
            assertTrue(sample <= ReactionKind.VISUAL_ACQUISITION.maximumMillis());
            total += sample;
        }

        float mean = total / 500.0F;
        assertTrue(mean > 235.0F && mean < 265.0F);
    }

    @Test
    void peripheralAttentionAndCognitiveLoadIncreaseExpectedDelay() {
        ReactionDelayModel focused = new ReactionDelayModel(9876L);
        ReactionDelayModel distracted = new ReactionDelayModel(9876L);

        float focusedSample = focused.sampleDelayMillis(
                ReactionKind.VISUAL_ACQUISITION, 1.0F, 0.0F
        );
        float distractedSample = distracted.sampleDelayMillis(
                ReactionKind.VISUAL_ACQUISITION, 0.0F, 1.0F
        );

        assertTrue(distractedSample > focusedSample);
    }
}
