package dev.lohrel.plasticmemories.core.provider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.lohrel.plasticmemories.core.memory.TurnTime;
import java.util.Optional;
import org.junit.jupiter.api.Test;

final class MomentTest {
    private static final long MINUTE = 60_000;
    private static final long HOUR = 60 * MINUTE;
    private static final long DAY_12_0815 = 11 * 24_000L + 2_250;
    private static final long TICKS_PER_MINUTE = 1_200;

    private static Moment now(long ticks, long realMillis) {
        return new Moment(DAY_12_0815, ticks, "Clear", Optional.empty(), realMillis);
    }

    @Test
    void gameTimeIsADayAndAnHourWithStandardOrCustomWorldClock() {
        assertEquals("Day 1, 06:00", Moment.stamp(0));
        assertEquals("Day 12, 08:15", Moment.stamp(DAY_12_0815));
        assertEquals("Day 1, 00:30", Moment.stamp(18_500));

        // Custom game clock: 48,000 ticks/day starting at midnight (00:00), 25ms/tick.
        WorldClock custom = new WorldClock(48_000L, 25L, 0);
        assertEquals("Day 1, 00:00", Moment.stamp(0, custom));
        assertEquals("Day 1, 12:30", Moment.stamp(25_000L, custom));
        assertEquals("[Day 1, 12:30 midday · Clear]",
                new Moment(25_000L, 25_000L, "Clear", Optional.empty(), HOUR, custom).marker(Optional.empty()));
    }

    @Test
    void worldClockValidatesBounds() {
        assertThrows(IllegalArgumentException.class, () -> new WorldClock(0, 50, 6));
        assertThrows(IllegalArgumentException.class, () -> new WorldClock(24_000, 0, 6));
        assertThrows(IllegalArgumentException.class, () -> new WorldClock(24_000, 50, -1));
        assertThrows(IllegalArgumentException.class, () -> new WorldClock(24_000, 50, 24));
    }

    @Test
    void markerIncludesTimeWeatherAndAdapterFormattedDoing() {
        assertEquals("[Day 12, 08:15 morning · Rain · She is: following you]",
                new Moment(DAY_12_0815, 0, "Rain", Optional.of("following you"), HOUR).marker(Optional.empty()));
        assertEquals("[Day 12, 08:15 morning · Rain · She is: busy with someone else's request]",
                new Moment(DAY_12_0815, 0, "Rain", Optional.of(Moment.OTHERS_ACTIVITY), HOUR).marker(Optional.empty()));
        assertEquals("[Day 12, 08:15 morning · Rain]",
                new Moment(DAY_12_0815, 0, "Rain", Optional.empty(), HOUR).marker(Optional.empty()));
    }

    @Test
    void timeAwayIsSaidWhenTheWorldDidNotMoveWithRealTime() {
        long ticks = 1_000_000;
        Moment moment = now(ticks, 100 * HOUR);
        assertEquals("[Day 12, 08:15 morning · Clear · You were away for a while]",
                moment.marker(Optional.of(new TurnTime(DAY_12_0815, ticks - 100, 98 * HOUR))));
        assertEquals("[Day 12, 08:15 morning · Clear · You were away for many hours]",
                moment.marker(Optional.of(new TurnTime(DAY_12_0815, ticks - 100, 88 * HOUR))));
        assertEquals("[Day 12, 08:15 morning · Clear · You were away for days]",
                moment.marker(Optional.of(new TurnTime(DAY_12_0815, ticks - 100, 20 * HOUR))));
    }

    @Test
    void playingOnIsNotTimeAwayWhateverTheClockDoes() {
        long ticks = 1_000_000;
        long anHourOfPlay = 60 * TICKS_PER_MINUTE;
        assertEquals("[Day 12, 08:15 morning · Clear]",
                now(ticks, 100 * HOUR).marker(Optional.of(new TurnTime(DAY_12_0815, ticks - anHourOfPlay, 99 * HOUR))));
        assertEquals("[Day 12, 08:15 morning · Clear]",
                now(ticks, 100 * HOUR).marker(Optional.of(new TurnTime(40 * 24_000L, ticks - anHourOfPlay, 99 * HOUR))));
        assertEquals("[Day 12, 08:15 morning · Clear]",
                now(ticks, 100 * HOUR).marker(Optional.of(new TurnTime(DAY_12_0815, ticks - anHourOfPlay * 6 / 10, 99 * HOUR))));
        assertEquals("[Day 12, 08:15 morning · Clear]",
                now(ticks, 100 * HOUR).marker(Optional.of(new TurnTime(DAY_12_0815, ticks, 100 * HOUR - 29 * MINUTE))));
    }
}
