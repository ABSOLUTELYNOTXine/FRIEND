package dev.xine.friend.motor;

public enum ReactionKind {
    VISUAL_ACQUISITION(250.0F, 40.0F, 140.0F, 480.0F),
    MOVEMENT_CORRECTION(150.0F, 25.0F, 90.0F, 300.0F),
    COMPLEX_DECISION(520.0F, 110.0F, 280.0F, 1100.0F),
    URGENT_ORIENTATION(210.0F, 35.0F, 120.0F, 420.0F);

    private final float meanMillis;
    private final float deviationMillis;
    private final float minimumMillis;
    private final float maximumMillis;

    ReactionKind(float meanMillis, float deviationMillis, float minimumMillis, float maximumMillis) {
        this.meanMillis = meanMillis;
        this.deviationMillis = deviationMillis;
        this.minimumMillis = minimumMillis;
        this.maximumMillis = maximumMillis;
    }

    public float meanMillis() {
        return meanMillis;
    }

    public float deviationMillis() {
        return deviationMillis;
    }

    public float minimumMillis() {
        return minimumMillis;
    }

    public float maximumMillis() {
        return maximumMillis;
    }
}
