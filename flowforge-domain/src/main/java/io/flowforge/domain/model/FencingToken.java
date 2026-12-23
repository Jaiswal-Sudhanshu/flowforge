package io.flowforge.domain.model;

/**
 * Strictly monotonically increasing token guarding exclusive job execution.
 * See docs/adr/0002-fencing-tokens-and-heartbeat-leases.md.
 */
public record FencingToken(long value) implements Comparable<FencingToken> {
    public FencingToken {
        if (value < 0L) {
            throw new IllegalArgumentException("Fencing token cannot be negative: " + value);
        }
    }

    public static FencingToken initial() {
        return new FencingToken(0L);
    }

    public FencingToken next() {
        return new FencingToken(Math.incrementExact(value));
    }

    public boolean isStaleComparedTo(FencingToken current) {
        return this.value < current.value;
    }

    @Override
    public int compareTo(FencingToken other) {
        return Long.compare(this.value, other.value);
    }
}
