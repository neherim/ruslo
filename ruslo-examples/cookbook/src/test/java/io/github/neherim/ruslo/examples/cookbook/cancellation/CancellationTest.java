package io.github.neherim.ruslo.examples.cookbook.cancellation;

import io.github.neherim.ruslo.core.api.ProcessEngine;
import io.github.neherim.ruslo.core.api.ProcessEngineEmulator;
import io.github.neherim.ruslo.core.api.definition.ProcessState;
import io.github.neherim.ruslo.examples.cookbook.CookbookApplication;
import io.github.neherim.ruslo.spring.test.ProcessEngineTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@ProcessEngineTest
@SpringBootTest(classes = CookbookApplication.class)
class CancellationTest {

    @Autowired
    private ProcessEngine processEngine;
    @Autowired
    private ProcessEngineEmulator emulator;
    @Autowired
    private OrderCancellationService cancellation;

    @Test
    void cancelsWhileWaitingForPayment() {
        var orderId = newOrderId();
        var processId = startOrder(orderId);
        emulator.runUntilStop(processId);

        assertEquals(OrderCancellationService.Result.ACCEPTED, cancellation.cancel(orderId, "Changed my mind"));
        // Handled synchronously: the process is already in CANCELLING, the dispatcher runs the cancel step
        assertEquals(OrderDeliveryDefinition.State.CANCELLING, stateOf(processId));
        var cancelled = emulator.runUntilStop(processId);

        assertEquals(OrderDeliveryDefinition.State.CANCELLED, cancelled.state());
        assertEquals(OrderCancellationService.Result.TOO_LATE, cancellation.cancel(orderId, "Repeated request"));
    }

    @Test
    void cancelsPackedOrder() {
        var orderId = newOrderId();
        var processId = startOrder(orderId);
        emulator.runUntilStop(processId);
        var packed = emulator.sendMessageAndRunUntilStop(
                processId, OrderDeliveryDefinition.PAYMENT_RECEIVED, "payment-1");
        assertEquals(OrderDeliveryDefinition.State.WAITING_FOR_COURIER, packed.state());

        assertEquals(OrderCancellationService.Result.ACCEPTED, cancellation.cancel(orderId, "Found it cheaper"));
        var cancelled = emulator.runUntilStop(processId);

        assertEquals(OrderDeliveryDefinition.State.CANCELLED, cancelled.state());
    }

    @Test
    void asksToRetryWhileStepIsRunning() {
        var orderId = newOrderId();
        var processId = startOrder(orderId);

        // The reservation step has not run yet: the process is not in an await, nothing can accept the cancellation
        assertEquals(OrderCancellationService.Result.BUSY, cancellation.cancel(orderId, "Changed my mind"));

        emulator.runUntilStop(processId);
        assertEquals(OrderCancellationService.Result.ACCEPTED, cancellation.cancel(orderId, "Changed my mind"));
    }

    @Test
    void refusesShippedOrder() {
        var orderId = newOrderId();
        var processId = startOrder(orderId);
        emulator.runUntilStop(processId);
        emulator.sendMessageAndRunUntilStop(processId, OrderDeliveryDefinition.PAYMENT_RECEIVED, "payment-1");
        var shipped = emulator.sendMessageAndRunUntilStop(
                processId, OrderDeliveryDefinition.HANDED_TO_COURIER, "courier-7");
        assertEquals(OrderDeliveryDefinition.State.SHIPPED, shipped.state());

        assertEquals(OrderCancellationService.Result.TOO_LATE, cancellation.cancel(orderId, "Changed my mind"));
    }

    @Test
    void refundsPaymentQueuedBeforeCancellation() {
        var orderId = newOrderId();
        var processId = startOrder(orderId);
        emulator.runUntilStop(processId);

        // The payment is accepted but not yet handled when the cancellation arrives
        processEngine.sendMessage(processId, OrderDeliveryDefinition.PAYMENT_RECEIVED, "payment-1");
        assertEquals(OrderCancellationService.Result.ACCEPTED, cancellation.cancel(orderId, "Changed my mind"));
        var cancelled = emulator.runUntilStop(processId);

        // The payment handler did not run: the cancel step refunds by order id, not by a process variable
        assertEquals(OrderDeliveryDefinition.State.CANCELLED, cancelled.state());
        assertTrue(cancelled.variables().find(OrderDeliveryDefinition.PAYMENT_ID).isEmpty());
    }

    private UUID startOrder(String orderId) {
        return processEngine.newProcess(OrderDeliveryDefinition.TYPE)
            .businessKey(orderId)
            .start();
    }

    private ProcessState stateOf(UUID processId) {
        return processEngine.processes().byId(processId).single().orElseThrow().state();
    }

    private static String newOrderId() {
        return "order-" + UUID.randomUUID();
    }
}
