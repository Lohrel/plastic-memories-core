package dev.lohrel.plasticmemories.core.provider;

import dev.lohrel.plasticmemories.core.memory.TurnTime;
import java.util.Objects;
import java.util.Optional;

/**
 * Compact timestamped context for the player's new message: in-world day/time, weather, adapter-
 * formatted current activity, and coarse elapsed time away when real time outpaced world ticks.
 *
 * @param dayTime    world day clock in ticks
 * @param ticks      monotonic world tick counter
 * @param weather    short weather description supplied by the adapter (e.g. "Clear", "Rain")
 * @param doing      adapter-formatted description of the companion's current task, or empty; use
 *                   {@link #OTHERS_ACTIVITY} when busy for another player so private tasks never leak
 * @param realMillis wall-clock milliseconds since epoch
 * @param clock      game-agnostic world clock configuration
 */
public record Moment(
        long dayTime,
        long ticks,
        String weather,
        Optional<String> doing,
        long realMillis,
        WorldClock clock) {

    /** Generic activity label shown when the companion is busy for a different player. */
    public static final String OTHERS_ACTIVITY = "busy with someone else's request";
    private static final long MINUTE = 60_000L;

    public Moment {
        Objects.requireNonNull(weather, "weather");
        Objects.requireNonNull(doing, "doing");
        Objects.requireNonNull(clock, "clock");
        if (dayTime < 0 || ticks < 0 || realMillis < 0) {
            throw new IllegalArgumentException("Moment timestamps must not be negative.");
        }
        if (weather.isBlank()) {
            throw new IllegalArgumentException("weather must not be blank.");
        }
        doing = doing.map(String::strip).filter(text -> !text.isEmpty());
    }

    /** Convenience constructor using {@link WorldClock#STANDARD_24K}. */
    public Moment(long dayTime, long ticks, String weather, Optional<String> doing, long realMillis) {
        this(dayTime, ticks, weather, doing, realMillis, WorldClock.STANDARD_24K);
    }

    /** Formats a day-time tick value using {@link WorldClock#STANDARD_24K}. */
    public static String stamp(long gameTime) {
        return WorldClock.STANDARD_24K.stamp(gameTime);
    }

    /** Formats a day-time tick value using the supplied {@link WorldClock}. */
    public static String stamp(long gameTime, WorldClock clock) {
        return Objects.requireNonNull(clock, "clock").stamp(gameTime);
    }

    /**
     * Formats the bracketed moment header, appending a coarse "away" note when real time passed
     * significantly faster than world ticks since {@code last}.
     */
    public String marker(Optional<TurnTime> last) {
        Objects.requireNonNull(last, "last");
        StringBuilder marker = new StringBuilder("[")
                .append(clock.stamp(dayTime))
                .append(' ')
                .append(clock.partOfDay(dayTime))
                .append(" · ")
                .append(weather.strip());
        doing.ifPresent(task -> marker.append(" · She is: ").append(task));
        last.flatMap(this::away).ifPresent(away -> marker.append(" · You were away ").append(away));
        return marker.append(']').toString();
    }

    private Optional<String> away(TurnTime last) {
        long gap = realMillis - last.realMillis();
        long played = Math.max(0L, ticks - last.ticks()) * clock.millisPerTick();
        long idle = gap - played;
        if (gap < 30L * MINUTE || played * 2L >= gap) {
            return Optional.empty();
        }
        return Optional.of(
                idle < 6L * 60L * MINUTE
                        ? "for a while"
                        : idle < 48L * 60L * MINUTE ? "for many hours" : "for days");
    }
}
