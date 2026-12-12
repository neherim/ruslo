package io.github.neherim.ruslo.admin.service;

import io.github.neherim.ruslo.admin.dto.DashboardResponse;
import io.github.neherim.ruslo.admin.dto.DefinitionResponse;
import io.github.neherim.ruslo.admin.dto.ProcessDetailsResponse.TimerResponse;
import io.github.neherim.ruslo.admin.dto.ProcessGraphResponse.Edge;
import io.github.neherim.ruslo.admin.dto.ProcessGraphResponse.Node;
import io.github.neherim.ruslo.admin.dto.ProcessSearchRequest;
import io.github.neherim.ruslo.admin.dto.ProcessSummaryResponse;
import io.github.neherim.ruslo.admin.dto.StateHistoryResponse;
import io.github.neherim.ruslo.core.api.ProcessEngine;
import io.github.neherim.ruslo.core.api.ProcessEngineAdmin;
import io.github.neherim.ruslo.core.api.ProcessEngineBuilder;
import io.github.neherim.ruslo.core.api.ProcessEngineEmulator;
import io.github.neherim.ruslo.core.api.WorkerSpec;
import io.github.neherim.ruslo.core.api.definition.ErrorResult;
import io.github.neherim.ruslo.core.api.definition.MessageType;
import io.github.neherim.ruslo.core.api.definition.ProcessDefinition;
import io.github.neherim.ruslo.core.api.definition.ProcessState;
import io.github.neherim.ruslo.core.api.definition.TimerType;
import io.github.neherim.ruslo.core.api.definition.WorkerId;
import io.github.neherim.ruslo.core.api.view.ProcessStatus;
import io.github.neherim.ruslo.core.management.DatabaseSchemaMigrator;
import io.github.neherim.ruslo.core.spi.PlainJdbcDatabase;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

class ProcessEngineAdminServiceGraphTest {
    private ProcessEngine engine;
    private JdbcDataSource dataSource;

    @AfterEach
    void closeEngine() {
        if (engine != null) engine.close();
    }

    @Test
    void graphShouldUseStateDescriptionsAndLabelTransitions() {
        ProcessDefinition definition = builder -> builder.type("GRAPH")
            .initialState(State.CHECK)
            .step(State.CHECK, context -> Outcome.OK, routes -> routes
                .on(Outcome.OK, State.WAIT)
                .on(Outcome.FAIL, State.DONE))
            .await(State.WAIT, await -> await
                .message(MessageType.of("approve", String.class), (context, message) -> {}, State.DONE)
                .every(Duration.ofSeconds(30), context -> Outcome.FAIL, routes -> routes
                    .on(Outcome.OK, State.DONE)
                    .on(Outcome.FAIL, State.WAIT))
                .after(Duration.ofMinutes(90), State.DONE)
                .at(TimerType.of("dueDate"), State.DONE))
            .terminal(State.DONE)
            .build();
        var service = new ProcessEngineAdminService(engine(definition), new ProcessEngineAdmin(engine));

        var graph = service.graph("GRAPH").orElseThrow();

        assertThat(graph.initialState()).isEqualTo("CHECK");
        assertThat(graph.nodes()).containsExactly(
                new Node("CHECK", "Check", "STEP", "DEFAULT"),
                new Node("DONE", "Done", "TERMINAL", null),
                new Node("WAIT", "WAIT", "AWAIT", "DEFAULT"));
        assertThat(graph.edges()).containsExactly(
                new Edge("CHECK", "WAIT", "STEP", "OK"),
                new Edge("CHECK", "DONE", "STEP", "FAIL"),
                new Edge("WAIT", "DONE", "MESSAGE", "approve"),
                new Edge("WAIT", "DONE", "EVERY", "every 30s / OK"),
                new Edge("WAIT", "WAIT", "EVERY", "every 30s / FAIL"),
                new Edge("WAIT", "DONE", "AFTER", "after 1h30m"),
                new Edge("WAIT", "DONE", "AT", "at dueDate"));
        assertThat(service.graph("UNKNOWN")).isEmpty();
        assertThat(service.statesFor("GRAPH", "CHECK"))
            .extracting(DefinitionResponse.StateResponse::name, DefinitionResponse.StateResponse::description)
            .containsExactly(tuple("CHECK", "Check"), tuple("DONE", "Done"), tuple("WAIT", null));
        assertThat(service.stateNames("GRAPH")).containsExactly("CHECK", "DONE", "WAIT");
        assertThat(service.stateNames("UNKNOWN")).isEmpty();
    }

    @Test
    void graphShouldUseLabelsOfIndividualRoutesAndKeepEventNames() {
        ProcessDefinition definition = builder -> builder.type("LABELED")
            .initialState(State.CHECK)
            .step(State.CHECK, context -> Outcome.OK, routes -> routes
                .on(Outcome.OK, State.WAIT, "Ready")
                .on(Outcome.FAIL, State.DONE))
            .await(State.WAIT, await -> await
                .message(MessageType.of("review", String.class), (context, message) -> Outcome.OK, routes -> routes
                    .on(Outcome.OK, State.DONE, "Approved")
                    .on(Outcome.FAIL, State.WAIT))
                .every(Duration.ofSeconds(30), context -> Outcome.OK, routes -> routes
                    .on(Outcome.OK, State.DONE, "Available")
                    .on(Outcome.FAIL, State.WAIT))
                .after(Duration.ofMinutes(5), context -> Outcome.OK, routes -> routes
                    .on(Outcome.OK, State.DONE, "Expired")
                    .on(Outcome.FAIL, State.WAIT))
                .at(TimerType.of("due"), context -> Outcome.OK, routes -> routes
                    .on(Outcome.OK, State.DONE, "Due")
                    .on(Outcome.FAIL, State.WAIT)))
            .terminal(State.DONE)
            .build();
        var service = new ProcessEngineAdminService(engine(definition), new ProcessEngineAdmin(engine));

        assertThat(service.graph("LABELED").orElseThrow().edges()).containsExactly(
                new Edge("CHECK", "WAIT", "STEP", "Ready"),
                new Edge("CHECK", "DONE", "STEP", "FAIL"),
                new Edge("WAIT", "DONE", "MESSAGE", "review / Approved"),
                new Edge("WAIT", "WAIT", "MESSAGE", "review / FAIL"),
                new Edge("WAIT", "DONE", "EVERY", "every 30s / Available"),
                new Edge("WAIT", "WAIT", "EVERY", "every 30s / FAIL"),
                new Edge("WAIT", "DONE", "AFTER", "after 5m / Expired"),
                new Edge("WAIT", "WAIT", "AFTER", "after 5m / FAIL"),
                new Edge("WAIT", "DONE", "AT", "at due / Due"),
                new Edge("WAIT", "WAIT", "AT", "at due / FAIL"));
        var processId = service.startProcess("LABELED", null, "{}");
        new ProcessEngineEmulator(engine).runOneStep(processId);
        assertThat(service.process(processId).orElseThrow().state()).isEqualTo("WAIT");
    }

    @Test
    void processDetailsShouldDescribeStateAndMarkTransitionsOutsideDiagramRoutes() {
        ProcessDefinition definition = builder -> builder.type("HISTORY")
            .initialState(State.CHECK)
            .step(State.CHECK, context -> Outcome.OK, routes -> routes
                .on(Outcome.OK, State.WAIT)
                .on(Outcome.FAIL, State.DONE))
            .await(State.WAIT, await -> await
                .message(MessageType.of("approve", String.class), (context, message) -> {}, State.DONE))
            .terminal(State.DONE)
            .build();
        var service = new ProcessEngineAdminService(engine(definition), new ProcessEngineAdmin(engine));
        var processId = service.startProcess("HISTORY", null, "{}");
        new ProcessEngineEmulator(engine).runOneStep(processId);

        var waiting = service.process(processId).orElseThrow();
        service.changeState(processId, "CHECK");
        var moved = service.process(processId).orElseThrow();

        assertThat(waiting.stateDescription()).isNull();
        assertThat(moved.stateDescription()).isEqualTo("Check");
        assertThat(moved.stateHistory())
            .extracting(StateHistoryResponse::state, StateHistoryResponse::outsideDiagram)
            .containsExactly(tuple("CHECK", false), tuple("WAIT", false), tuple("CHECK", true));
        assertThat(moved.revision()).isGreaterThan(waiting.revision());
    }

    @Test
    void automaticGiveUpShouldBeRecordedAsOutsideDiagramRoutes() {
        ProcessDefinition definition = builder -> builder.type("GIVE_UP")
            .onError((context, error) -> ErrorResult.giveUp())
            .onGiveUp(State.DONE)
            .initialState(State.CHECK)
            .step(State.CHECK, context -> {
                throw new IllegalStateException("Step failed");
            }, State.WAIT)
            .terminal(State.WAIT)
            .terminal(State.DONE)
            .build();
        var service = new ProcessEngineAdminService(engine(definition), new ProcessEngineAdmin(engine));
        var id = service.startProcess("GIVE_UP", null, "{}");

        new ProcessEngineEmulator(engine).runOneStep(id);

        assertThat(service.process(id).orElseThrow().stateHistory())
            .extracting(StateHistoryResponse::state, StateHistoryResponse::outsideDiagram)
            .containsExactly(tuple("CHECK", false), tuple("DONE", true));
    }

    @Test
    void processTimersShouldListSetAndDeclaredTimersAndAdminActionsShouldChangeThem() {
        var due = TimerType.of("due");
        ProcessDefinition definition = builder -> builder.type("TIMED")
            .initialState(State.WAIT)
            .await(State.WAIT, await -> await
                .message(MessageType.of("approve", String.class), (context, message) -> {}, State.DONE)
                .at(due, State.DONE))
            .terminal(State.DONE)
            .build();
        var service = new ProcessEngineAdminService(engine(definition), new ProcessEngineAdmin(engine));
        var processId = service.startProcess("TIMED", null, "{}");

        assertThat(service.process(processId).orElseThrow().processTimers())
            .containsExactly(new TimerResponse("due", null, true, true));
        var zone = ZoneId.of("Asia/Tokyo");
        service.setTimer(processId, "due", "2100-05-01T12:30:00", zone);
        var moment = LocalDateTime.parse("2100-05-01T12:30:00").atZone(zone).toInstant();
        assertThat(service.process(processId).orElseThrow().processTimers())
            .containsExactly(new TimerResponse("due", moment, true, true));
        assertThatThrownBy(() -> service.setTimer(processId, "other", "2100-05-01T12:30:00", zone))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessage("Timer other is not used by any at of process TIMED");
        assertThat(service.cancelTimer(processId, "due")).isTrue();
        assertThat(service.cancelTimer(processId, "due")).isFalse();

        service.setTimer(processId, "due", "2100-05-01T12:30:00Z", zone);
        service.changeState(processId, "DONE");
        assertThat(service.process(processId).orElseThrow().processTimers())
            .containsExactly(new TimerResponse("due", Instant.parse("2100-05-01T12:30:00Z"), false, true));
    }

    @Test
    void dashboardShouldCountExactlyTheProcessesMatchedByItsCutoff() throws Exception {
        ProcessDefinition definition = builder -> builder.type("COUNTED")
            .initialState(State.CHECK)
            .step(State.CHECK, context -> Outcome.OK, routes -> routes
                .on(Outcome.OK, State.DONE)
                .on(Outcome.FAIL, State.DONE))
            .terminal(State.DONE)
            .build();
        var now = Instant.parse("2026-05-01T12:02:55Z");
        var zone = ZoneId.of("Europe/Moscow");
        var service = new ProcessEngineAdminService(engine(definition), new ProcessEngineAdmin(engine),
                Clock.fixed(now, ZoneOffset.UTC));
        var before = scheduledProcess(service, "ACTIVE", "2026-05-01T12:01:30Z");
        var justBefore = scheduledProcess(service, "ACTIVE", "2026-05-01T12:01:54.999Z");
        var boundary = scheduledProcess(service, "ACTIVE", "2026-05-01T12:01:55Z");
        var justAfter = scheduledProcess(service, "ACTIVE", "2026-05-01T12:01:55.001Z");
        var unscheduled = scheduledProcess(service, "ACTIVE", null);
        var failed = scheduledProcess(service, "FAILED", "2026-05-01T12:00:00Z");
        var completed = scheduledProcess(service, "COMPLETED", "2026-05-01T12:00:00Z");

        var dashboard = service.dashboard(zone);

        assertThat(dashboard.activeCount()).isEqualTo(5);
        assertThat(dashboard.failedCount()).isEqualTo(1);
        assertThat(dashboard.overdueCount()).isEqualTo(3);
        assertThat(dashboard.countsFor("COUNTED")).isEqualTo(new DashboardResponse.TypeCounts(5, 1, 3));
        assertThat(dashboard.countsFor("UNKNOWN")).isEqualTo(new DashboardResponse.TypeCounts(0, 0, 0));
        assertThat(dashboard.instances()).isEmpty();
        assertThat(dashboard.timeZone()).isEqualTo("Europe/Moscow");
        assertThat(dashboard.overdueAt()).isEqualTo("2026-05-01T12:01:55Z");
        for (var timeZone : new String[] {"UTC", "Europe/Moscow"}) {
            var results = service.searchProcesses(new ProcessSearchRequest(null, "COUNTED", null,
                    ProcessStatus.ACTIVE, null, null, null, dashboard.overdueAt(), null, null, null, 50, 0, timeZone));
            assertThat(results.items()).extracting(ProcessSummaryResponse::id)
                .containsExactlyInAnyOrder(before, justBefore, boundary);
        }
        assertThat(service.process(boundary).orElseThrow().overdueSince()).isEqualTo(now);
        assertThat(service.process(justAfter).orElseThrow().overdueSince()).isEqualTo(now.plusMillis(1));
        for (var id : new UUID[] {unscheduled, failed, completed}) {
            assertThat(service.process(id).orElseThrow().overdueSince()).isNull();
        }
    }

    private UUID scheduledProcess(ProcessEngineAdminService service, String status, String nextRun) throws Exception {
        var id = service.startProcess("COUNTED", null, "{}");
        try (var connection = dataSource.getConnection();
             var statement = connection.prepareStatement("update xs_process_instance set status = ?, next_run_at = ? where id = ?")) {
            statement.setString(1, status);
            statement.setObject(2, nextRun == null ? null : Instant.parse(nextRun).atOffset(ZoneOffset.UTC));
            statement.setObject(3, id);
            statement.executeUpdate();
        }
        return id;
    }

    private ProcessEngine engine(ProcessDefinition definition) {
        dataSource = new JdbcDataSource();
        dataSource.setURL("jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1");
        dataSource.setUser("sa");
        dataSource.setPassword("");
        DatabaseSchemaMigrator.update(dataSource);
        engine = new ProcessEngineBuilder(new PlainJdbcDatabase(dataSource))
            .withDispatcherEnabled(false)
            .withDatabaseMigrationEnabled(false)
            .registerWorker(WorkerSpec.builder(WorkerId.DEFAULT).transactional().build())
            .addProcessDefinition(definition)
            .build()
            .start();
        return engine;
    }

    private enum Outcome {
        OK,
        FAIL
    }

    private enum State implements ProcessState {
        CHECK("Check"),
        WAIT(null),
        DONE("Done");

        private final String description;

        State(String description) {
            this.description = description;
        }

        @Override
        public String description() {
            return description == null ? name() : description;
        }
    }
}
