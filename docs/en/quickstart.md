# Quickstart

This tutorial builds an order process: create the order → wait for payment → deliver → complete.
The full runnable code is in the [quickstart module](https://github.com/neherim/ruslo/tree/main/ruslo-examples/quickstart).
All Java snippets below are taken from its sources; imports are omitted.
You need Java 21, Spring Boot 4 and a JDBC DataSource.

## 1. Add dependencies

In a Spring Boot application, add the starter and the JDBC driver of your database. The local example uses H2:

```xml
<dependency>
    <groupId>io.github.neherim</groupId>
    <artifactId>ruslo-spring-boot-starter</artifactId>
    <version>0.1.0</version>
</dependency>
<dependency>
    <groupId>com.h2database</groupId>
    <artifactId>h2</artifactId>
    <scope>runtime</scope>
</dependency>
```

Set `spring.datasource.url`, `username` and `password`. On startup the starter creates the engine tables and starts
the dispatcher.

## 2. Declare the states

```java
public enum OrderState implements ProcessState {
    CREATED,
    WAITING_FOR_PAYMENT,
    DELIVERING,
    CANCELLED,
    COMPLETED
}
```

The enum implements `ProcessState`; state names are stored in the database.

## 3. Implement steps and message handlers

A step performs an action, and its next state is declared in the definition:

```java
@Component
public class CreateOrderStep implements LinearAction {
    private static final Logger log = LoggerFactory.getLogger(CreateOrderStep.class);

    /** Creates the order; the process then waits for payment. */
    @Override
    public void execute(ProcessContext context) {
        var customerId = context.getVariable(Constants.CUSTOMER_ID);
        log.info("Creating order for customer {}", customerId);
    }
}
```

The delivery step:

```java
@Component
public class DeliverOrderStep implements LinearAction {
    private static final Logger log = LoggerFactory.getLogger(DeliverOrderStep.class);

    /** Delivers the order; the process then completes. */
    @Override
    public void execute(ProcessContext context) {
        log.info("Delivering order for process {}", context.processId());
    }
}
```

Declare the message payload:

```java
public record PaymentConfirmed(String transactionId) {
}
```

Declare typed keys of the messages and variables to access them:

```java
public class Constants {
    public static final VariableType<String> CUSTOMER_ID = VariableType.of("customerId", String.class);
    public static final VariableType<String> CANCELLATION_REASON = VariableType.of("cancellationReason", String.class);
    public static final MessageType<PaymentConfirmed> PAYMENT_CONFIRMED = MessageType.of("paymentConfirmed", PaymentConfirmed.class);
    public static final MessageType<String> ORDER_CANCELLED = MessageType.of("orderCancelled", String.class);
}
```

Message handlers also perform an action; the transition target is declared in the definition:

```java
/** Event handlers of the waiting-for-payment state. */
@Component
public class WaitingForPaymentHandlers {
    /**
     * Accepts the payment confirmation. Nothing else to do: the definition declares the transition to delivery,
     * so the handler may be empty.
     */
    public void onPaymentConfirmed(ProcessContext context, IncomingMessage<PaymentConfirmed> message) {
    }

    /** Stores the cancellation reason. */
    public void onCancelled(ProcessContext context, IncomingMessage<String> message) {
        context.setVariable(Constants.CANCELLATION_REASON, message.payload());
    }
}
```

## 4. Build the process description in a definition

```java
import static io.github.neherim.ruslo.examples.quickstart.Constants.ORDER_CANCELLED;
import static io.github.neherim.ruslo.examples.quickstart.Constants.PAYMENT_CONFIRMED;
import static io.github.neherim.ruslo.examples.quickstart.OrderState.*;

@Component
public class OrderProcessDefinition extends SpringProcessDefinition {
    public static final ProcessType TYPE = ProcessType.of("ORDER");

    /** Describes the states of a basic order process. */
    @Override
    public ProcessSpec define(ProcessSpecBuilder builder) {
        return builder
            .type(TYPE)
            // Set the initial state of the process
            .initialState(CREATED)
            // Set the handler of the CREATED state and the next state after the handler
            .step(CREATED, bean(CreateOrderStep.class), WAITING_FOR_PAYMENT)
            // Declare reactions to the PAYMENT_CONFIRMED and ORDER_CANCELLED messages in WAITING_FOR_PAYMENT
            .await(WAITING_FOR_PAYMENT, await -> await
                .message(PAYMENT_CONFIRMED, bean(WaitingForPaymentHandlers.class)::onPaymentConfirmed, DELIVERING)
                .message(ORDER_CANCELLED, bean(WaitingForPaymentHandlers.class)::onCancelled, CANCELLED))
            .step(DELIVERING, bean(DeliverOrderStep.class), COMPLETED)
            // Declare the terminal states: entering one completes the process
            .terminal(COMPLETED)
            .terminal(CANCELLED)
            .build();
    }
}
```

`SpringProcessDefinition.bean(...)` takes the handlers from the Spring context ([spring.md](spring.md)). Handlers
are shared by all processes: keep them stateless and keep order data in `ProcessContext`.

## 5. Start a process and send a message

The example service creates a process through `ProcessStartBuilder` and stores the customer id in a variable:

```java
@Service
@RequiredArgsConstructor
public class OrderService {
    private final ProcessEngine processEngine;

    /**
     * Creates an order and starts its process.
     *
     * @return the process id
     */
    public UUID createOrder(String customerId) {
        return processEngine.newProcess(OrderProcessDefinition.TYPE)
                .businessKey(customerId)
                .variable(Constants.CUSTOMER_ID, customerId)
                .start();
    }

    /**
     * Confirms the order payment.
     *
     * @param orderId the order process id
     * @return the queue result; {@code MessageSendResult.NotExpected} if the process is not waiting for payment
     */
    public MessageSendResult confirmPayment(UUID orderId, String transactionId) {
        return processEngine.sendMessage(orderId, Constants.PAYMENT_CONFIRMED, new PaymentConfirmed(transactionId));
    }

    /**
     * Cancels the order.
     *
     * @param orderId the order process id
     * @return the queue result; {@code MessageSendResult.NotExpected} if the process does not accept cancellation
     */
    public MessageSendResult cancelOrder(UUID orderId, String reason) {
        return processEngine.sendMessage(orderId, Constants.ORDER_CANCELLED, reason);
    }
}
```

`createOrder` returns the `processId` right after the process is saved; steps run asynchronously.
Once the process is in `WAITING_FOR_PAYMENT`, call `confirmPayment(processId, "txn-42")` or `cancelOrder`.
A message the process is not waiting for now is rejected with a returned `MessageSendResult.NotExpected`, see
[sending a message](awaits.md#sending-a-message).

The current state is available through `processEngine.processes().byId(processId).singleDetails()`.

## 6. Test the process with the emulator

Add test dependencies:

```xml
<dependency>
    <groupId>io.github.neherim</groupId>
    <artifactId>ruslo-spring-boot-starter-test</artifactId>
    <version>0.1.0</version>
    <scope>test</scope>
</dependency>
<dependency>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-starter-test</artifactId>
    <scope>test</scope>
</dependency>
```

`@ProcessEngineTest` disables the dispatcher and provides an emulator that runs processes in the calling thread:

```java
import static org.junit.jupiter.api.Assertions.assertEquals;

@ProcessEngineTest
@SpringBootTest(classes = Main.class)
class QuickstartOrderTest {

    @Autowired
    private OrderService orderService;
    @Autowired
    private ProcessEngine processEngine;
    @Autowired
    private ProcessEngineEmulator emulator;

    @Test
    void completesOrderAfterPaymentMessage() {
        var processId = orderService.createOrder("customer-1");

        // Run the process until it stops in the await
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
```

From the repository root, run:

```bash
./mvnw test -pl ruslo-examples/quickstart -am
```

Next: [processes](processes.md), [steps](steps.md), [awaits](awaits.md),
[error handling](error-handling.md), [Spring Boot](spring.md), [testing](testing.md).
