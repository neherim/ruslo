package io.github.neherim.ruslo.core.api.definition;

import io.github.neherim.ruslo.core.utils.ExponentialBackoffProcessErrorHandler;

import java.time.Duration;

/**
 * Decides what happens after a step or event handler throws.
 */
@FunctionalInterface
public interface ProcessErrorHandler {

    /**
     * Returns the decision for the failed step or event. If this method throws or returns {@code null},
     * the engine retries the step or event after 60 seconds.
     */
    ErrorResult handle(ProcessContext context, Throwable cause);

    /**
     * Returns a handler that never retries: always {@link ErrorResult#giveUp()}.
     */
    static ProcessErrorHandler noRetry() {
        return (context, cause) -> ErrorResult.giveUp();
    }

    /**
     * Returns a handler that retries up to {@code maxRetries} times with a fixed delay,
     * then returns {@link ErrorResult#giveUp()}.
     *
     * @throws IllegalArgumentException if {@code maxRetries} or {@code delay} is negative
     * @throws NullPointerException if {@code delay} is {@code null}
     * @throws ArithmeticException if rounding {@code delay} up to microsecond precision overflows
     */
    static ProcessErrorHandler fixed(int maxRetries, Duration delay) {
        if (maxRetries < 0) {
            throw new IllegalArgumentException("Max retries cannot be negative");
        }
        var retry = ErrorResult.retryAfter(delay);
        return (context, cause) -> {
            if (context.attempt() < maxRetries) {
                return retry;
            }
            return ErrorResult.giveUp();
        };
    }

    /**
     * Returns a handler that retries up to {@code maxRetries} times with a delay that starts at
     * {@code initialDelay} and doubles after each failure up to {@code maxDelay}, then returns
     * {@link ErrorResult#giveUp()}.
     */
    static ProcessErrorHandler exponential(int maxRetries, Duration initialDelay, Duration maxDelay) {
        return new ExponentialBackoffProcessErrorHandler(maxRetries, initialDelay, maxDelay);
    }
}
