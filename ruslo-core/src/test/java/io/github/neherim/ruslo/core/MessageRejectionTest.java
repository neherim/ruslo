package io.github.neherim.ruslo.core;

import io.github.neherim.ruslo.core.api.MessageHandlingResult;
import io.github.neherim.ruslo.core.api.MessageSendResult;
import io.github.neherim.ruslo.core.api.definition.ProcessState;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MessageRejectionTest {

    @Test
    void takesSnapshotOfExpectedMessageNames() {
        var names = new HashSet<>(Set.of("signal"));
        var id = UUID.randomUUID();
        var state = ProcessState.of("WAIT");
        var sendRejection = new MessageSendResult.NotExpected(id, "other", state, names, "the state awaits only [signal]");
        var handlingRejection = new MessageHandlingResult.NotExpected(id, "other", state, names,
                "the state awaits only [signal]");

        names.add("other");

        assertEquals(Set.of("signal"), sendRejection.expectedMessageNames());
        assertEquals(Set.of("signal"), handlingRejection.expectedMessageNames());
    }
}
