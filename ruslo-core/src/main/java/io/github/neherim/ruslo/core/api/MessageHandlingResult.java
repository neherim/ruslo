package io.github.neherim.ruslo.core.api;

import io.github.neherim.ruslo.core.api.definition.ProcessState;
import io.github.neherim.ruslo.core.api.exception.MessageNotExpectedException;
import io.github.neherim.ruslo.core.api.exception.ProcessStatusException;
import io.github.neherim.ruslo.core.api.view.ProcessStatus;

import java.util.Set;
import java.util.UUID;

/**
 * Result of processing a message in the calling thread through {@link ProcessEngine#handleMessage}.
 */
public sealed interface MessageHandlingResult {

    /**
     * The engine processed the message in the calling thread and applied any state transition.
     */
    record Handled() implements MessageHandlingResult {
        @Override
        public void orThrow() {}
    }

    /**
     * The current state does not await the message or the process is completed. Nothing was handled.
     *
     * @param expectedMessageNames names of messages the current state awaits
     * @param reason why the process rejected the message
     */
    record NotExpected(
            UUID processId,
            String messageName,
            ProcessState currentState,
            Set<String> expectedMessageNames,
            String reason
    ) implements MessageHandlingResult {
        public NotExpected {
            expectedMessageNames = Set.copyOf(expectedMessageNames);
        }

        @Override
        public void orThrow() {
            throw new MessageNotExpectedException(processId, messageName, currentState, expectedMessageNames, reason);
        }
    }

    /**
     * The engine found the process in {@code FAILED}. The message was not processed.
     */
    record ProcessFailed(UUID processId) implements MessageHandlingResult {
        @Override
        public void orThrow() {
            throw new ProcessStatusException(processId, ProcessStatus.FAILED,
                    "a FAILED process cannot handle a message; resume it or use sendMessage if its await accepts it");
        }
    }

    /**
     * Requires the message to have been handled.
     *
     * @throws MessageNotExpectedException if the current state does not await the message or the process is completed
     * @throws ProcessStatusException if the process is {@code FAILED}
     */
    void orThrow();
}
