package io.flowforge.domain.model;

/**
 * Priority tiers mapped to dedicated Kafka dispatch topics and base scheduling weights.
 * See docs/adr/0003-priority-scheduling-and-aging.md.
 */
public enum PriorityTier {
    CRITICAL(100, "flowforge.jobs.critical", 8),
    HIGH(75, "flowforge.jobs.high", 4),
    NORMAL(50, "flowforge.jobs.normal", 2),
    LOW(25, "flowforge.jobs.low", 1);

    private final int baseWeight;
    private final String kafkaTopic;
    private final int dispatchQuotaWeight;

    PriorityTier(int baseWeight, String kafkaTopic, int dispatchQuotaWeight) {
        this.baseWeight = baseWeight;
        this.kafkaTopic = kafkaTopic;
        this.dispatchQuotaWeight = dispatchQuotaWeight;
    }

    public int baseWeight() {
        return baseWeight;
    }

    public String kafkaTopic() {
        return kafkaTopic;
    }

    public int dispatchQuotaWeight() {
        return dispatchQuotaWeight;
    }
}
