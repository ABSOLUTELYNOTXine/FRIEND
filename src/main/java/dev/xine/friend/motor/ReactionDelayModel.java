package dev.xine.friend.motor;

import java.util.Random;

public final class ReactionDelayModel {
    private final Random random;

    public ReactionDelayModel(long seed) {
        this.random = new Random(seed);
    }

    public float sampleDelayMillis(ReactionKind kind, float attention, float cognitiveLoad) {
        float normalizedAttention = clamp(attention, 0.0F, 1.0F);
        float normalizedLoad = clamp(cognitiveLoad, 0.0F, 1.0F);

        float attentionCost = (1.0F - normalizedAttention) * 110.0F;
        float workloadCost = normalizedLoad * 170.0F;
        float mean = kind.meanMillis() + attentionCost + workloadCost;
        float deviation = kind.deviationMillis() + normalizedLoad * 25.0F;

        double sampled = mean + this.random.nextGaussian() * deviation;
        float upperBound = kind.maximumMillis() + attentionCost + workloadCost;
        return clamp((float) sampled, kind.minimumMillis(), upperBound);
    }

    public long sampleDelayNanos(ReactionKind kind, float attention, float cognitiveLoad) {
        return (long) (sampleDelayMillis(kind, attention, cognitiveLoad) * 1_000_000.0F);
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }
}
