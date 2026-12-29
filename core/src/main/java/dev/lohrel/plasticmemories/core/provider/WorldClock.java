package dev.lohrel.plasticmemories.core.provider;

/**
 * Game-agnostic world clock configuration mapping monotonic ticks onto in-world days and hours.
 *
 * @param ticksPerDay  number of world ticks in one full 24-hour day ({@code 24..86_400_000})
 * @param millisPerTick real-world milliseconds per nominal world tick ({@code 1..60_000})
 * @param dayStartHour hour of day (0..23) corresponding to tick 0 of each day
 */
public record WorldClock(long ticksPerDay, long millisPerTick, int dayStartHour) {
    /** Standard 24,000-tick day at 20 TPS (50 ms/tick) starting at 06:00. */
    public static final WorldClock STANDARD_24K = new WorldClock(24_000L, 50L, 6);

    private static final long MIN_TICKS_PER_DAY = 24L;
    private static final long MAX_TICKS_PER_DAY = 86_400_000L;
    private static final long MAX_MILLIS_PER_TICK = 60_000L;

    public WorldClock {
        if (ticksPerDay < MIN_TICKS_PER_DAY || ticksPerDay > MAX_TICKS_PER_DAY) {
            throw new IllegalArgumentException(
                    "ticksPerDay must be between " + MIN_TICKS_PER_DAY + " and " + MAX_TICKS_PER_DAY + ".");
        }
        if (millisPerTick <= 0 || millisPerTick > MAX_MILLIS_PER_TICK) {
            throw new IllegalArgumentException("millisPerTick must be between 1 and " + MAX_MILLIS_PER_TICK + ".");
        }
        if (dayStartHour < 0 || dayStartHour >= 24) {
            throw new IllegalArgumentException("dayStartHour must be in 0..23.");
        }
    }

    /** Formats a world day-time tick value as {@code "Day D, HH:MM"}. */
    public String stamp(long gameTime) {
        if (gameTime < 0) {
            throw new IllegalArgumentException("gameTime must not be negative.");
        }
        long day = gameTime / ticksPerDay + 1;
        long ofDay = gameTime % ticksPerDay;
        long totalMinutes = (ofDay * 1_440L) / ticksPerDay;
        long hour = (totalMinutes / 60L + dayStartHour) % 24L;
        long minute = totalMinutes % 60L;
        return String.format("Day %d, %02d:%02d", day, hour, minute);
    }

    /** Returns the hour of day (0..23) for {@code gameTime}. */
    public int hourOfDay(long gameTime) {
        if (gameTime < 0) {
            throw new IllegalArgumentException("gameTime must not be negative.");
        }
        long ofDay = gameTime % ticksPerDay;
        long totalHours = (ofDay * 24L) / ticksPerDay;
        return (int) ((totalHours + dayStartHour) % 24L);
    }

    /** Human-readable part of day: dawn, morning, midday, afternoon, evening, or night. */
    public String partOfDay(long gameTime) {
        int hour = hourOfDay(gameTime);
        if (hour < 5 || hour >= 21) {
            return "night";
        }
        if (hour < 7) {
            return "dawn";
        }
        if (hour < 12) {
            return "morning";
        }
        if (hour < 14) {
            return "midday";
        }
        return hour < 18 ? "afternoon" : "evening";
    }
}
