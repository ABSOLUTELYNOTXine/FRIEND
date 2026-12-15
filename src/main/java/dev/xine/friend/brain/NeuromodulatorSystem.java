package dev.xine.friend.brain;

import net.minecraft.nbt.CompoundTag;

public final class NeuromodulatorSystem {
    private double dopaminePredictionError;
    private double dopamineTone;
    private double norepinephrine;
    private double acetylcholine;
    private double serotonin;
    private double uncertainty;
    private double surprise;
    private long updates;

    public NeuromodulatorState update(
            double rewardPredictionError,
            double novelty,
            double sensorySurprise,
            double threat
    ) {
        double rpe = clamp(rewardPredictionError, -1.0D, 1.0D);
        double noveltySignal = clamp(novelty, 0.0D, 1.0D);
        double surpriseSignal = clamp(sensorySurprise, 0.0D, 1.0D);
        double threatSignal = clamp(threat, 0.0D, 1.0D);

        this.dopaminePredictionError = this.dopaminePredictionError * 0.76D + rpe * 0.24D;
        this.dopamineTone = clamp(
                this.dopamineTone * 0.985D + Math.max(-0.08D, Math.min(0.08D, rpe * 0.035D)),
                0.0D,
                1.0D
        );
        this.surprise = this.surprise * 0.78D + surpriseSignal * 0.22D;
        this.uncertainty = clamp(
                this.uncertainty * 0.90D + (1.0D - noveltySignal) * surpriseSignal * 0.10D
        );
        this.norepinephrine = clamp(
                this.norepinephrine * 0.82D
                        + Math.max(surpriseSignal * 0.48D, threatSignal * 0.92D) * 0.18D
        );
        this.acetylcholine = clamp(
                this.acetylcholine * 0.84D
                        + Math.max(noveltySignal, this.uncertainty) * 0.16D
        );
        double patienceSignal = clamp(0.58D + this.dopamineTone * 0.16D
                - this.norepinephrine * 0.24D - threatSignal * 0.20D);
        this.serotonin = clamp(this.serotonin * 0.94D + patienceSignal * 0.06D);
        this.updates++;

        return this.snapshot();
    }

    public NeuromodulatorState snapshot() {
        return new NeuromodulatorState(
                this.dopaminePredictionError,
                this.dopamineTone,
                this.norepinephrine,
                this.acetylcholine,
                this.serotonin,
                this.uncertainty,
                this.surprise,
                this.updates
        );
    }

    public CompoundTag saveState() {
        CompoundTag tag = new CompoundTag();
        tag.putInt("Version", 1);
        tag.putDouble("DopaminePredictionError", this.dopaminePredictionError);
        tag.putDouble("DopamineTone", this.dopamineTone);
        tag.putDouble("Norepinephrine", this.norepinephrine);
        tag.putDouble("Acetylcholine", this.acetylcholine);
        tag.putDouble("Serotonin", this.serotonin);
        tag.putDouble("Uncertainty", this.uncertainty);
        tag.putDouble("Surprise", this.surprise);
        tag.putLong("Updates", this.updates);
        return tag;
    }

    public void loadState(CompoundTag tag) {
        if (tag == null || tag.getInt("Version") != 1) return;
        this.dopaminePredictionError = clamp(tag.getDouble("DopaminePredictionError"), -1.0D, 1.0D);
        this.dopamineTone = clamp(tag.getDouble("DopamineTone"));
        this.norepinephrine = clamp(tag.getDouble("Norepinephrine"));
        this.acetylcholine = clamp(tag.getDouble("Acetylcholine"));
        this.serotonin = clamp(tag.getDouble("Serotonin"));
        this.uncertainty = clamp(tag.getDouble("Uncertainty"));
        this.surprise = clamp(tag.getDouble("Surprise"));
        this.updates = Math.max(0L, tag.getLong("Updates"));
    }

    public String diagnosticsJson() {
        return "{\"dopaminePredictionError\":" + this.dopaminePredictionError
                + ",\"dopamineTone\":" + this.dopamineTone
                + ",\"norepinephrine\":" + this.norepinephrine
                + ",\"acetylcholine\":" + this.acetylcholine
                + ",\"serotonin\":" + this.serotonin
                + ",\"uncertainty\":" + this.uncertainty
                + ",\"surprise\":" + this.surprise
                + ",\"updates\":" + this.updates + "}";
    }

    private static double clamp(double value) {
        return clamp(value, 0.0D, 1.0D);
    }

    private static double clamp(double value, double minimum, double maximum) {
        if (!Double.isFinite(value)) return 0.0D;
        return Math.max(minimum, Math.min(maximum, value));
    }

    public record NeuromodulatorState(
            double dopaminePredictionError,
            double dopamineTone,
            double norepinephrine,
            double acetylcholine,
            double serotonin,
            double uncertainty,
            double surprise,
            long updates
    ) {
    }
}