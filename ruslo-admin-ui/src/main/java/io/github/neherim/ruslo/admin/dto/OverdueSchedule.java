package io.github.neherim.ruslo.admin.dto;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

/** Shares the inclusive overdue boundary between dashboard queries and process details. */
public final class OverdueSchedule {
    private static final Duration GRACE_PERIOD = Duration.ofMinutes(1);

    private OverdueSchedule() {
    }

    public static Instant dashboardBoundary(Instant now) {
        return now.truncatedTo(ChronoUnit.MILLIS).minus(GRACE_PERIOD);
    }

    public static Instant since(Instant nextRunAt) {
        // The browser compares millisecond instants. Round up to avoid flagging a process early.
        var instant = nextRunAt.plus(GRACE_PERIOD);
        var milliseconds = instant.truncatedTo(ChronoUnit.MILLIS);
        return instant.equals(milliseconds) ? instant : milliseconds.plusMillis(1);
    }
}
