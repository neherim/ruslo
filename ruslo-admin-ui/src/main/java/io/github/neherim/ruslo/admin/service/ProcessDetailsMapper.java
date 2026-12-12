package io.github.neherim.ruslo.admin.service;

import io.github.neherim.ruslo.admin.dto.ProcessDetailsResponse;
import io.github.neherim.ruslo.admin.dto.StateHistoryResponse;
import io.github.neherim.ruslo.admin.json.AdminJson;
import io.github.neherim.ruslo.core.api.view.ProcessInstanceDetails;
import io.github.neherim.ruslo.core.api.view.ProcessSpecInfo;
import io.github.neherim.ruslo.core.api.view.ProcessStatus;

import java.time.Duration;
import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Prepares the details view from a process snapshot and its available definition. */
final class ProcessDetailsMapper {
    private ProcessDetailsMapper() {
    }

    static ProcessDetailsResponse toResponse(ProcessInstanceDetails process, Optional<ProcessSpecInfo> definition) {
        var stateInfo = definition
            .flatMap(def -> def.states()
                .stream()
                .filter(state -> state.state().name().equals(process.state().name()))
                .findFirst())
            .orElse(null);
        return new ProcessDetailsResponse(
                process.id(),
                process.type().name(),
                process.state().name(),
                stateInfo == null ? null : stateDescription(stateInfo),
                process.status(),
                process.nextRunAt().orElse(null),
                process.businessKey().orElse(null),
                process.correlationId(),
                process.attempt(),
                process.lastError().orElse(null),
                stateHistory(process, definition.orElse(null)),
                processVariables(process),
                stateInfo == null ? "UNKNOWN" : stateInfo.kind().name(),
                stateInfo == null ? List.of() : stateInfo.acceptedMessageTypes().stream().sorted().toList(),
                stateInfo == null ? null : timers(stateInfo),
                processTimers(process, definition.orElse(null), stateInfo),
                process.revision());
    }

    private static Map<String, ProcessDetailsResponse.VariableResponse> processVariables(ProcessInstanceDetails process) {
        var variables = new LinkedHashMap<String, ProcessDetailsResponse.VariableResponse>();
        process.variables().asJsonMap().forEach((name, json) -> variables.put(name,
                new ProcessDetailsResponse.VariableResponse(json, AdminJson.formatStructuredValue(json))));
        return Collections.unmodifiableMap(variables);
    }

    /** Lists the set timers and the timers declared by the definition, sorted by name. */
    private static List<ProcessDetailsResponse.TimerResponse> processTimers(
            ProcessInstanceDetails process,
            ProcessSpecInfo definition,
            ProcessSpecInfo.StateInfo stateInfo
    ) {
        var declared = definition == null
                ? Set.<String>of()
                : definition.states()
                    .stream()
                    .flatMap(state -> state.atTimer().stream())
                    .collect(Collectors.toSet());
        var awaited = process.status() == ProcessStatus.ACTIVE && stateInfo != null
                ? stateInfo.atTimer().orElse(null)
                : null;
        var names = new TreeSet<String>(declared);
        names.addAll(process.timers().keySet());
        return names.stream()
            .map(name -> new ProcessDetailsResponse.TimerResponse(name, process.timers().get(name),
                    name.equals(awaited), declared.contains(name)))
            .toList();
    }

    /**
     * Marks state pairs outside the diagram. State-entry history does not identify what caused a transition.
     */
    private static List<StateHistoryResponse> stateHistory(ProcessInstanceDetails process, ProcessSpecInfo definition) {
        record StatePair(String source, String target) {
        }
        var routes = new HashSet<StatePair>();
        if (definition != null) {
            definition.states().forEach(state -> state.transitions().forEach(transition ->
                    routes.add(new StatePair(state.state().name(), transition.target().name()))));
        }
        var history = process.stateHistory();
        var result = new ArrayList<StateHistoryResponse>(history.size());
        for (int i = 0; i < history.size(); i++) {
            var state = history.get(i).state().name();
            var outsideDiagram = definition != null && i > 0
                    && !routes.contains(new StatePair(history.get(i - 1).state().name(), state));
            result.add(new StateHistoryResponse(state, history.get(i).changedAt(), outsideDiagram));
        }
        return result;
    }

    /** Returns the timers of the state as on the graph edges, e.g. {@code every 10m · after 1h · at dueDate}. */
    private static String timers(ProcessSpecInfo.StateInfo state) {
        var timers = Stream.of(state.everyInterval().map(interval -> "every " + shortDuration(interval)),
                state.afterDelay().map(delay -> "after " + shortDuration(delay)),
                state.atTimer().map(timer -> "at " + timer))
            .flatMap(Optional::stream)
            .toList();
        return timers.isEmpty() ? null : String.join(" · ", timers);
    }

    static String stateDescription(ProcessSpecInfo.StateInfo state) {
        return state.description().equals(state.state().name()) ? null : state.description();
    }

    static String shortDuration(Duration duration) {
        return duration.toString().substring(2).toLowerCase(Locale.ROOT);
    }
}
