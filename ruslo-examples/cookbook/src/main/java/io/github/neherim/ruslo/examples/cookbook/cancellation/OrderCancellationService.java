package io.github.neherim.ruslo.examples.cookbook.cancellation;

import io.github.neherim.ruslo.core.api.MessageHandlingResult;
import io.github.neherim.ruslo.core.api.ProcessEngine;
import io.github.neherim.ruslo.examples.cookbook.cancellation.OrderDeliveryDefinition.State;
import org.springframework.stereotype.Component;

/**
 * Accepts an order cancellation from the customer. In an application a REST controller calls it: {@code ACCEPTED}
 * maps to {@code 202}, {@code BUSY} to {@code 409} with an offer to retry, {@code TOO_LATE} to {@code 409} without
 * a retry, {@code MANUAL} to {@code 409} with a referral to support. The service maps
 * {@link MessageHandlingResult.NotExpected} and {@link MessageHandlingResult.ProcessFailed} to these responses.
 */
@Component
public class OrderCancellationService {
    private final ProcessEngine processEngine;

    public OrderCancellationService(ProcessEngine processEngine) {
        this.processEngine = processEngine;
    }

    /**
     * Cancels the order unless it has been handed to the courier. The cancellation is handled synchronously: on
     * {@code ACCEPTED} the process is already in {@code CANCELLING}; the dispatcher releases the reservation and
     * refunds the payment.
     *
     * @param orderId order id, also the process business key
     */
    public Result cancel(String orderId, String reason) {
        var process = processEngine.processes()
            .byType(OrderDeliveryDefinition.TYPE)
            .byBusinessKey(orderId)
            .single()
            .orElseThrow(() -> new IllegalArgumentException("Unknown order: " + orderId));
        return switch (processEngine.handleMessage(process.id(), OrderDeliveryDefinition.CANCEL, reason)) {
            case MessageHandlingResult.Handled ignored -> Result.ACCEPTED;
            case MessageHandlingResult.ProcessFailed ignored -> Result.MANUAL;
            case MessageHandlingResult.NotExpected rejection -> switch (rejection.currentState()) {
                case State.SHIPPED, State.CANCELLED -> Result.TOO_LATE;
                // Every await in this recipe accepts cancellation. An active process can still be at a step.
                default -> Result.BUSY;
            };
        };
    }

    /** Answer to a cancellation request. */
    public enum Result {
        /** The order is being cancelled. */
        ACCEPTED,
        /** The order is between stages; retry in a few seconds. */
        BUSY,
        /** The order has already been handed to the courier or cancelled. */
        TOO_LATE,
        /** The order is stuck after an error; support cancels it manually. */
        MANUAL
    }
}
