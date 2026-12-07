package io.github.neherim.ruslo.core.api;

import io.github.neherim.ruslo.core.api.definition.ProcessState;
import io.github.neherim.ruslo.core.api.exception.MessageNotExpectedException;

import java.util.Set;
import java.util.UUID;

/**
 * Result of queuing a message through {@link ProcessEngine#sendMessage}.
 */
public sealed interface MessageSendResult {

    /**
     * The message was queued for the current await. The dispatcher can handle it after commit.
     */
    record Queued() implements MessageSendResult {
        @Override
        public void orThrow() {}
    }

    /**
     * The current state does not await the message or the process is completed. Nothing was queued.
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
    ) implements MessageSendResult {
        public NotExpected {
            expectedMessageNames = Set.copyOf(expectedMessageNames);
        }

        @Override
        public void orThrow() {
            throw new MessageNotExpectedException(processId, messageName, currentState, expectedMessageNames, reason);
        }
    }

    /**
     * Requires the message to have been queued.
     *
     * @throws MessageNotExpectedException if the process rejected the message
     */
    void orThrow();
}
