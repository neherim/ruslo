package io.github.neherim.ruslo.core.api;

import io.github.neherim.ruslo.core.api.definition.ProcessState;
import io.github.neherim.ruslo.core.api.definition.ProcessType;
import io.github.neherim.ruslo.core.api.definition.TimerType;
import io.github.neherim.ruslo.core.api.definition.VariableType;
import io.github.neherim.ruslo.core.api.exception.MessageNotExpectedException;
import io.github.neherim.ruslo.core.api.exception.ProcessNotFoundException;
import io.github.neherim.ruslo.core.api.exception.ProcessStatusException;
import io.github.neherim.ruslo.core.api.exception.UnsupportedProcessStateException;
import io.github.neherim.ruslo.core.api.view.ApplicationInstanceInfo;
import io.github.neherim.ruslo.core.api.view.ProcessSpecInfo;
import io.github.neherim.ruslo.core.api.view.ProcessTypeCounts;
import io.github.neherim.ruslo.core.definition.ProcessDefinitionRegistry;
import io.github.neherim.ruslo.core.dispatcher.lease.ApplicationInstanceLifecycle;
import io.github.neherim.ruslo.core.runtime.ProcessRuntimeService;
import io.github.neherim.ruslo.core.runtime.worker.WorkerRegistry;
import io.github.neherim.ruslo.core.search.ProcessSearchService;
import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Operator and diagnostic operations. Unlike {@link ProcessEngine}, they throw on unexpected process state.
 * <p>
 * Operations that take a process id throw {@link ProcessNotFoundException} if no such process exists.
 */
public final class ProcessEngineAdmin {
    private final WorkerRegistry workerRegistry;
    private final ProcessDefinitionRegistry processDefinitionRegistry;
    private final ProcessRuntimeService processRuntimeService;
    private final ApplicationInstanceLifecycle applicationInstanceLifecycle;
    private final ProcessSearchService processSearchService;

    public ProcessEngineAdmin(ProcessEngine processEngine) {
        Objects.requireNonNull(processEngine, "ProcessEngine must not be null");
        this.workerRegistry = processEngine.workerRegistry();
        this.processDefinitionRegistry = processEngine.processDefinitionRegistry();
        this.processRuntimeService = processEngine.processRuntimeService();
        this.applicationInstanceLifecycle = processEngine.applicationInstanceLifecycle();
        this.processSearchService = processEngine.processSearchService();
    }

    /**
     * Returns the registered workers, the {@code DEFAULT} worker included.
     */
    public Set<WorkerSpec> listWorkerSpecifications() {
        return workerRegistry.getAllWorkerSpecs();
    }

    /**
     * Returns the registered process definitions, in no particular order.
     */
    public List<ProcessSpecInfo> listProcessSpecifications() {
        return processDefinitionRegistry.getProcessDefinitions();
    }

    /**
     * Returns metadata for the requested process type, or empty if it is not registered.
     */
    public Optional<ProcessSpecInfo> findProcessSpecification(ProcessType type) {
        return processDefinitionRegistry.findProcessDefinition(Objects.requireNonNull(type, "Process type must not be null"));
    }

    /**
     * Returns the persisted process revision without loading details or history, or empty if the process is absent.
     * Lease changes do not affect the revision.
     */
    public Optional<Long> findProcessRevision(UUID processId) {
        return processSearchService.findRevision(Objects.requireNonNull(processId, "Process id must not be null"));
    }

    /**
     * Returns the number of {@code ACTIVE} and {@code FAILED} processes.
     */
    public long countIncompleteProcesses() {
        return processRuntimeService.countIncompleteProcesses();
    }

    /**
     * Counts incomplete processes per type, ordered by type name; types without incomplete processes are omitted.
     *
     * @param overdueAt an {@code ACTIVE} process with {@code nextRunAt} at or before this moment counts as overdue
     */
    public List<ProcessTypeCounts> countIncompleteProcessesByType(Instant overdueAt) {
        Objects.requireNonNull(overdueAt, "Overdue moment must not be null");
        return processSearchService.countIncompleteByType(overdueAt);
    }

    /**
     * Returns the registered instances with a running dispatcher, their claimed process count and registration
     * expiry. An empty list means no dispatcher is running.
     */
    public List<ApplicationInstanceInfo> listApplicationInstances() {
        return applicationInstanceLifecycle.instances();
    }

    /**
     * Starts a process with JSON-compatible variables and returns its id. As in {@link ProcessStartBuilder#start},
     * the process is stored in the caller's transaction or a new one and becomes visible to the dispatcher after commit.
     * With an initialized database, this operation also works before the engine starts.
     *
     * @param businessKey an optional application key for search
     * @param variables initial variables by name, including explicit JSON null values
     */
    public UUID startProcessWithJsonVariables(
            ProcessType type,
            @Nullable String businessKey,
            Map<String, Object> variables
    ) {
        return processRuntimeService.startProcess(type, businessKey, null, variables, Map.of());
    }

    /**
     * Moves the process to {@code state} as a regular transition: the process becomes {@code ACTIVE} (also from
     * {@code FAILED}), the error is cleared, and the dispatcher continues. A move to another state clears the message
     * queue; entering a terminal state completes the process.
     *
     * @throws ProcessStatusException           if the process is completed
     * @throws UnsupportedProcessStateException if the process definition does not declare {@code state}
     */
    public void moveProcessToState(UUID processId, ProcessState state) {
        processRuntimeService.moveToState(processId, state);
    }

    /**
     * Queues a message given as a JSON-compatible payload for the current await, also of a {@code FAILED} process.
     *
     * @throws MessageNotExpectedException if the current state does not await this message
     * @throws IllegalArgumentException   if the JSON payload does not match the message type
     */
    public void sendMessage(UUID processId, String messageTypeName, Object jsonCompatiblePayload) {
        processRuntimeService.sendAdminMessage(processId, messageTypeName, jsonCompatiblePayload);
    }

    /**
     * Sets a process variable, as {@link io.github.neherim.ruslo.core.api.definition.ProcessContext#setVariable}
     * does in a handler. The status is not checked: a variable of a completed process can be changed too.
     */
    public <T> void setProcessVariable(UUID processId, VariableType<T> type, T value) {
        processRuntimeService.setVariable(processId, type, value);
    }

    /**
     * Removes a process variable. The status is not checked, as in {@link #setProcessVariable}.
     *
     * @return {@code true} if the variable was set
     */
    public boolean removeProcessVariable(UUID processId, String name) {
        return processRuntimeService.removeVariable(processId, name);
    }

    /**
     * Sets a process timer, as {@link io.github.neherim.ruslo.core.api.definition.ProcessContext#setTimer} does in a
     * handler. A past or current moment fires the {@code at} of the current await at once.
     * <p>
     * The status is not checked. A timer of a completed process never fires. A {@code FAILED} process, or one
     * waiting for a retry, is not woken earlier: the timer counts after resume or once the retry pause ends.
     *
     * @throws IllegalArgumentException if no {@code at} of the process uses the timer
     */
    public void setProcessTimer(UUID processId, TimerType timer, Instant moment) {
        processRuntimeService.setTimer(processId, timer, moment);
    }

    /**
     * Cancels a process timer. Unlike {@link #setProcessTimer}, the timer need not be declared by the current
     * definition, so a timer left by a previous version of the definition can be cancelled by name.
     *
     * @return {@code true} if the timer was set
     */
    public boolean cancelProcessTimer(UUID processId, TimerType timer) {
        return processRuntimeService.cancelTimer(processId, timer);
    }

}
