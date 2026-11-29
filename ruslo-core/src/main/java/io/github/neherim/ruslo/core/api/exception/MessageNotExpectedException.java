package io.github.neherim.ruslo.core.api.exception;

import io.github.neherim.ruslo.core.api.MessageDelivery;
import io.github.neherim.ruslo.core.api.definition.ProcessState;
import io.github.neherim.ruslo.core.api.view.ProcessStatus;

import java.util.Set;
import java.util.UUID;

/**
 * The process does not accept the message now: the current state does not await this message or the process is
 * completed. {@link #getStatus()} tells these cases apart; the exception message states the reason.
 */
public class MessageNotExpectedException extends ProcessEngineException {
    private final UUID processId;
    private final String messageName;
    private final ProcessStatus status;
    private final ProcessState currentState;
    private final Set<String> expectedMessageNames;

    /**
     * Creates the exception from the rejection returned by a message delivery operation.
     */
    public MessageNotExpectedException(MessageDelivery.NotExpected rejection) {
        super("Message " + rejection.messageName() + " is not expected for " + rejection.status()
                + " process " + rejection.processId() + " in state " + rejection.currentState().name()
                + ": " + rejection.reason());
        this.processId = rejection.processId();
        this.messageName = rejection.messageName();
        this.status = rejection.status();
        this.currentState = rejection.currentState();
        this.expectedMessageNames = rejection.expectedMessageNames();
    }

    public UUID getProcessId() {
        return processId;
    }

    public String getMessageName() {
        return messageName;
    }

    public ProcessStatus getStatus() {
        return status;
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
