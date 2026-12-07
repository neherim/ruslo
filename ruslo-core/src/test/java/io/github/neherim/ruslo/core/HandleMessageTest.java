package io.github.neherim.ruslo.core;

import io.github.neherim.ruslo.core.api.MessageHandlingResult;
import io.github.neherim.ruslo.core.api.ProcessEngine;
import io.github.neherim.ruslo.core.api.definition.*;
import io.github.neherim.ruslo.core.api.exception.MessageNotExpectedException;
import io.github.neherim.ruslo.core.api.view.ProcessInstanceDetails;
import io.github.neherim.ruslo.core.api.view.ProcessStatus;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

/** Synchronous message handling in the caller's thread and transaction. */
class HandleMessageTest extends BaseTest {
    private static final MessageType<String> SIGNAL = MessageType.of("SIGNAL", String.class);
    private static final MessageType<String> NOTE = MessageType.of("NOTE", String.class);
    private static final MessageType<String> SKIP = MessageType.of("SKIP", String.class);
    private static final VariableType<String> SIGNAL_PAYLOAD = VariableType.of("signal", String.class);
    private static final ProcessType TYPE = ProcessType.of("HANDLE_MESSAGE");
    private final List<String> log = new ArrayList<>();
    private final AtomicBoolean fail = new AtomicBoolean();
    private ProcessEngine engine;

    @BeforeEach
    void setUp() {
        ProcessDefinition definition = builder -> builder.type(TYPE.name())
            .onError(ProcessErrorHandler.fixed(3, Duration.ofHours(1)))
            .initialState(State.WAIT)
            .await(State.WAIT, await -> await
                .message(SIGNAL, (context, message) -> {
                    log.add(message.payload());
                    context.setVariable(SIGNAL_PAYLOAD, message.payload());
                    if (fail.get()) throw new IllegalStateException("boom");
                }, State.NEXT)
                .message(NOTE, (context, message) -> log.add("note:" + message.payload()), State.WAIT)
                .message(SKIP, State.NEXT))
            .step(State.NEXT, context -> log.add("next"), State.DONE)
            .terminal(State.DONE)
            .build();
        engine = newProcessEngineWith(definition);
    }

    @AfterEach
    void tearDown() {
        engine.close();
    }

    @Test
    void handlesMessageImmediatelyAndLeavesNextStepsToDispatcher() {
        var id = engine.newProcess(TYPE).start();

        assertInstanceOf(MessageHandlingResult.Handled.class, engine.handleMessage(id, SIGNAL, "m"));

        var process = find(id);
        assertEquals(State.NEXT, process.state());
        assertEquals(Optional.of("m"), process.variables().find(SIGNAL_PAYLOAD));
        assertEquals(List.of("m"), log);
    }

    @Test
    void transitionsImmediatelyOnMessageWithoutHandler() {
        var id = engine.newProcess(TYPE).start();

        engine.handleMessage(id, SKIP, "ignored");

        assertEquals(State.NEXT, find(id).state());
        assertTrue(log.isEmpty());
        assertEquals("[]", messages(id));
    }

    @Test
    void selfTargetKeepsQueuedMessages() {
        var id = engine.newProcess(TYPE).start();
        engine.sendMessage(id, NOTE, "queued");

        engine.handleMessage(id, NOTE, "sync");

        assertEquals("WAIT", find(id).state().name());
        assertEquals(List.of("note:sync"), log);
        emulator(engine).runOneStep(id);
        assertEquals(List.of("note:sync", "note:queued"), log);
    }

    @Test
    void handlesMessageOutOfQueueOrder() {
        var id = engine.newProcess(TYPE).start();
        engine.sendMessage(id, NOTE, "queued");

        engine.handleMessage(id, SIGNAL, "m");

        assertEquals(State.NEXT, find(id).state());
        assertEquals(List.of("m"), log);
    }

    @Test
    void rejectsUnexpectedMessageAndCompletedProcess() {
        var id = engine.newProcess(TYPE).start();
        engine.handleMessage(id, SIGNAL, "m");

        var unexpected = assertInstanceOf(MessageHandlingResult.NotExpected.class,
                engine.handleMessage(id, SIGNAL, "again"));
        assertEquals(State.NEXT, unexpected.currentState());
        assertEquals("the state awaits no messages", unexpected.reason());
        emulator(engine).runUntilStop(id);
        var completed = assertInstanceOf(MessageHandlingResult.NotExpected.class,
                engine.handleMessage(id, SIGNAL, "late"));
        assertEquals(new MessageHandlingResult.NotExpected(id, SIGNAL.name(), State.DONE, Set.of(),
                "the process is completed"), completed);
        var diagnostic = assertThrows(MessageNotExpectedException.class, completed::orThrow);
        assertEquals(State.DONE, diagnostic.getCurrentState());
        assertTrue(diagnostic.getMessage().endsWith("the process is completed"));
        assertEquals(List.of("m", "next"), log);
    }

    @Test
    void handlerErrorIsRethrownAndNothingIsSaved() {
        var id = engine.newProcess(TYPE).start();
        fail.set(true);

        var error = assertThrows(IllegalStateException.class, () -> engine.handleMessage(id, SIGNAL, "m"));

        assertEquals("boom", error.getMessage());
        var process = find(id);
        assertEquals("WAIT", process.state().name());
        assertEquals(ProcessStatus.ACTIVE, process.status());
        assertEquals(0, process.attempt());
        assertEquals("[]", messages(id));
    }

    @Test
    void selfTargetKeepsRetryBackoffOfQueuedMessage() {
        var id = engine.newProcess(TYPE).start();
        fail.set(true);
        engine.sendMessage(id, SIGNAL, "queued");
        emulator(engine).runOneStep(id);
        var failed = find(id);
        var nextRunAt = nextRunAt(id);
        assertEquals(1, failed.attempt());
        fail.set(false);

        engine.handleMessage(id, NOTE, "sync");

        var process = find(id);
        assertEquals("WAIT", process.state().name());
        assertEquals(1, process.attempt());
        assertEquals(failed.lastError(), process.lastError());
        assertEquals(nextRunAt, nextRunAt(id));
    }

    @Test
    void joinsCallerTransaction() {
        var id = engine.newProcess(TYPE).start();

        assertThrows(IllegalArgumentException.class, () -> database.doInTransaction(() -> {
            engine.handleMessage(id, SIGNAL, "m");
            assertEquals(State.NEXT, find(id).state());
            throw new IllegalArgumentException("caller rollback");
        }));

        assertEquals("WAIT", find(id).state().name());
        assertEquals("[]", messages(id));
    }

    private ProcessInstanceDetails find(UUID id) {
        return engine.processes().byId(id).singleDetails().orElseThrow();
    }

    private String nextRunAt(UUID id) {
        return database.queryForObject("select next_run_at from xs_process_instance where id = ?",
                rs -> rs.getString(1), id)
            .orElseThrow();
    }

    private String messages(UUID id) {
        return database.queryForObject("select messages from xs_process_instance where id = ?",
                rs -> rs.getString(1), id)
            .orElseThrow();
    }

    private enum State implements ProcessState {
        WAIT,
        NEXT,
        DONE
    }
}
