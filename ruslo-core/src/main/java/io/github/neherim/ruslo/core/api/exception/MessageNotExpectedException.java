package io.github.neherim.ruslo.core.api.exception;

import io.github.neherim.ruslo.core.api.definition.ProcessState;

import java.util.Set;
import java.util.UUID;

/**
 * The current state does not await the message or the process is completed. The exception message states the reason.
 */
public class MessageNotExpectedException extends ProcessEngineException {
    private final UUID processId;
    private final String messageName;
    private final ProcessState currentState;
    private final Set<String> expectedMessageNames;

    /**
     * Creates a diagnostic exception for a rejected message.
     *
     * @param expectedMessageNames names of messages the current state awaits
     * @param reason why the process rejected the message
     */
    public MessageNotExpectedException(
            UUID processId,
            String messageName,
            ProcessState currentState,
            Set<String> expectedMessageNames,
            String reason
    ) {
        super("Message " + messageName + " is not expected for process " + processId
                + " in state " + currentState.name() + ": " + reason);
        this.processId = processId;
        this.messageName = messageName;
        this.currentState = currentState;
        this.expectedMessageNames = Set.copyOf(expectedMessageNames);
    }

    public UUID getProcessId() {
        return processId;
    }

    public String getMessageName() {
        return messageName;
    }

    public ProcessState getCurrentState() {
        return currentState;
    }

    /**
     * Returns the messages the current state awaits.
     */
    public Set<String> getExpectedMessageNames() {
        return expectedMessageNames;
    }
}
