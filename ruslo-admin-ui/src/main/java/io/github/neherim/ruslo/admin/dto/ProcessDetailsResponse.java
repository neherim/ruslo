package io.github.neherim.ruslo.admin.dto;

import io.github.neherim.ruslo.core.api.view.ProcessStatus;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Process page data, without the internal signal queue.
 *
 * @param stateDescription description of the current state if it differs from the state name
 * @param timers           labels of the timers of the current await
 * @param processTimers    process timers: those set and those an {@code at} of the definition declares, by name
 */
public record ProcessDetailsResponse(
        UUID id,
        String type,
        String state,
        String stateDescription,
        ProcessStatus status,
        Instant nextRunAt,
        String businessKey,
        String correlationId,
        int attempt,
        String lastError,
        List<StateHistoryResponse> stateHistory,
        Map<String, VariableResponse> variables,
        String stateKind,
        List<String> acceptedMessageTypes,
        String timers,
        List<TimerResponse> processTimers,
        long revision
) {
    /** Returns when an active scheduled process becomes overdue, or {@code null} if it cannot be overdue. */
    public Instant overdueSince() {
        return status == ProcessStatus.ACTIVE && nextRunAt != null ? OverdueSchedule.since(nextRunAt) : null;
    }

    /** Returns the first nonblank line of the recorded failure, if any. */
    public String errorPreview() {
        return lastError == null ? null : lastError.lines().map(String::strip)
            .filter(line -> !line.isEmpty()).findFirst().orElse(null);
    }

    /** Returns whether expanding the failure reveals more of its original text. */
    public boolean hasExtendedError() {
        var preview = errorPreview();
        return preview != null && !lastError.strip().equals(preview);
    }

    public int variablesCount() {
        return variables.size();
    }

    public int timersCount() {
        return processTimers.size();
    }

    public int historyCount() {
        return stateHistory.size();
    }

    /** Returns whether to show the message form: only for an await, including one stopped in {@code FAILED}. */
    public boolean acceptsMessages() {
        return "AWAIT".equals(stateKind) && !acceptedMessageTypes.isEmpty();
    }

    /**
     * Process variable row.
     *
     * @param json          original JSON from the engine, used for the summary, copying and editing
     * @param formattedJson indented JSON for an object or array, or {@code null} for a scalar
     */
    public record VariableResponse(String json, String formattedJson) {
    }

    /**
     * Process timer row.
     *
     * @param moment   empty if the timer is not set
     * @param awaited  the process is {@code ACTIVE} and an {@code at} of its current await waits for the timer
     * @param declared an {@code at} of some state of the current definition waits for the timer; only such a timer
     *                 can be set
     */
    public record TimerResponse(String name, Instant moment, boolean awaited, boolean declared) {
    }
}
