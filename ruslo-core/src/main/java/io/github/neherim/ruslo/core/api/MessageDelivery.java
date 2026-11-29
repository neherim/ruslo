package io.github.neherim.ruslo.core.api;

import io.github.neherim.ruslo.core.api.definition.ProcessState;
import io.github.neherim.ruslo.core.api.exception.MessageNotExpectedException;
import io.github.neherim.ruslo.core.api.exception.ProcessStatusException;
import io.github.neherim.ruslo.core.api.view.ProcessStatus;

import java.util.Set;
import java.util.UUID;

/**
 * Result of delivering a message to a process.
 * Use {@link #orThrow()} to turn a rejection into an exception where the caller needs one.
 */
public sealed interface MessageDelivery {

    /**
     * The message is stored for the current await.
     */
    record Delivered() implements MessageDelivery {}

    /**
     * The process does not accept the message now: the current state does not await this message or the process
     * is completed. Nothing is stored.
     *
     * @param expectedMessageNames messages the current state awaits
     * @param reason why the message is rejected
     */
    record NotExpected(
            UUID processId,
            String messageName,
            ProcessStatus status,
            ProcessState currentState,
            Set<String> expectedMessageNames,
            String reason
    ) implements MessageDelivery {
        public Set<String> expectedMessageNames() {
            return Set.copyOf(expectedMessageNames);
        }
    }

    /**
     * The process is {@code FAILED}: it does not run, so the message cannot be handled in the calling thread.
     * Nothing is stored. Resume the process or queue the message with
     * {@link ProcessEngine#sendMessage}, which a {@code FAILED} process accepts.
     * Returned by {@link ProcessEngine#sendMessageSync} only.
     */
    record Failed(UUID processId) implements MessageDelivery {}

    /**
     * Returns {@code this} if the message is delivered, throws a {@link MessageNotExpectedException} or a
     * {@link ProcessStatusException} for a rejection.
     */
    default Delivered orThrow() {
        return switch (this) {
            case Delivered d -> d;
            case NotExpected n -> throw new MessageNotExpectedException(n);
            case Failed f -> throw new ProcessStatusException(f.processId(), ProcessStatus.FAILED,
                    "a FAILED process cannot handle a message synchronously; resume it or queue the message "
                            + "with sendMessage");
        };
    }
}