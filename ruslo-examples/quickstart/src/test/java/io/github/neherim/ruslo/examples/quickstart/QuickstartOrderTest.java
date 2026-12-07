package io.github.neherim.ruslo.examples.quickstart;

import io.github.neherim.ruslo.core.api.ProcessEngineEmulator;
import io.github.neherim.ruslo.spring.test.ProcessEngineTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import static org.junit.jupiter.api.Assertions.assertEquals;

@ProcessEngineTest
@SpringBootTest(classes = Main.class)
class QuickstartOrderTest {

    @Autowired
    private OrderService orderService;
    @Autowired
    private ProcessEngineEmulator emulator;

    @Test
    void completesOrderAfterPaymentMessage() {
        var processId = orderService.createOrder("customer-1");

        var waiting = emulator.runUntilStop(processId);
        assertEquals(OrderState.WAITING_FOR_PAYMENT, waiting.state());

        orderService.confirmPayment(processId, "txn-42").orThrow();

        var completed = emulator.runUntilStop(processId);
        assertEquals(OrderState.COMPLETED, completed.state());
    }

    @Test
    void cancelsOrderAfterCancelMessage() {
        var processId = orderService.createOrder("customer-2");

        emulator.runUntilStop(processId);
        orderService.cancelOrder(processId, "customer request").orThrow();

        var cancelled = emulator.runUntilStop(processId);
        assertEquals(OrderState.CANCELLED, cancelled.state());
        assertEquals("customer request",
                cancelled.variables().find(Constants.CANCELLATION_REASON).orElseThrow());
    }
}
