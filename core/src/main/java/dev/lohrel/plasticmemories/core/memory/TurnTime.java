package dev.lohrel.plasticmemories.core.memory;

/**
 * When a conversation turn occurred: the world's day clock (which may be paused or set back), the
 * monotonically increasing game tick count (for detecting time away), and wall-clock epoch millis.
 *
 * @param dayTime    world day clock in ticks
 * @param ticks      monotonic world tick counter
 * @param realMillis wall-clock milliseconds since epoch
 */
public record TurnTime(long dayTime, long ticks, long realMillis) {
    public TurnTime {
        if (dayTime < 0 || ticks < 0 || realMillis < 0) {
            throw new IllegalArgumentException("A turn's time is never negative.");
        }
    }
}
