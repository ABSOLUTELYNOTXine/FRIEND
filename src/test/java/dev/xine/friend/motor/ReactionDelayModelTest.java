package dev.xine.friend.motor;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

class ReactionDelayModelTest {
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
