package io.github.neherim.ruslo.core.runtime.process;

import io.github.neherim.ruslo.core.api.definition.IncomingMessage;
import io.github.neherim.ruslo.core.api.definition.MessageType;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectReader;
import tools.jackson.databind.exc.MismatchedInputException;
import tools.jackson.databind.exc.ValueInstantiationException;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import static io.github.neherim.ruslo.core.utils.JsonUtils.DEFAULT_OBJECT_MAPPER;

/**
 * Message queue of the current await; cleared on every state entry.
 */
public final class ProcessMessages {
    private static final ObjectReader JSON_READER = DEFAULT_OBJECT_MAPPER.readerFor(
            new TypeReference<List<PendingMessage>>() {
            });

    private final List<PendingMessage> entries;

    private ProcessMessages(List<PendingMessage> entries) {
        this.entries = entries;
    }

    /**
     * Creates an empty message queue.
     */
    public static ProcessMessages empty() {
        return new ProcessMessages(new ArrayList<>());
    }

    /**
     * Reads queued messages, preserving decimal precision and scale in payloads.
     */
    public static ProcessMessages fromString(String json) {
        if (json == null || json.isBlank()) throw new IllegalArgumentException("Messages JSON cannot be blank");
        List<PendingMessage> messages = JSON_READER.readValue(json);
        if (messages.stream().anyMatch(Objects::isNull)) throw new IllegalArgumentException("Null message entry");
        return new ProcessMessages(new ArrayList<>(messages));
    }

    public String serializeToString() {
        return DEFAULT_OBJECT_MAPPER.writeValueAsString(entries);
    }

    /** Queues the payload with its message type and reception time. */
    public <T> void append(MessageType<T> type, T payload, Instant receivedAt) {
        Objects.requireNonNull(type);
        Objects.requireNonNull(receivedAt);
        var tree = DEFAULT_OBJECT_MAPPER.valueToTree(payload);
        entries.add(new PendingMessage(type.name(), tree, receivedAt));
    }

    public Optional<PendingMessage> peekFirst() {
        // The row lock serializes appends; list order survives the JSON round trip even with equal receivedAt.
        return entries.isEmpty() ? Optional.empty() : Optional.of(entries.getFirst());
    }

    /**
     * Returns and removes the first queued message.
     */
    public PendingMessage takeFirst() {
        return entries.removeFirst();
    }

    public void clear() {
        entries.clear();
    }

    public boolean isEmpty() {
        return entries.isEmpty();
    }

    public Optional<Instant> firstReceivedAt() {
        return peekFirst().map(PendingMessage::receivedAt);
    }

    /** Converts the queued payload to the declared message class. */
    public static <T> IncomingMessage<T> convert(PendingMessage entry, MessageType<T> type) {
        if (!entry.type().equals(type.name())) throw new IllegalArgumentException("Message type mismatch");
        T payload = entry.payload() == null || entry.payload().isNull()
                ? null
                : DEFAULT_OBJECT_MAPPER.treeToValue(entry.payload(), type.clazz());
        return new IncomingMessage<>(type, payload, entry.receivedAt());
    }

    /** Converts a JSON-compatible payload to the declared message class. */
    public static <T> T normalizePayload(Object payload, Class<T> payloadClass) {
        if (payload == null) return null;
        var tree = DEFAULT_OBJECT_MAPPER.valueToTree(payload);
        try {
            return DEFAULT_OBJECT_MAPPER.treeToValue(tree, payloadClass);
        } catch (MismatchedInputException | ValueInstantiationException ex) {
            throw new IllegalArgumentException("The JSON payload does not match the message type", ex);
        }
    }

    /**
     * A stored message not yet handled by the current await.
     */
    public record PendingMessage(String type, JsonNode payload, Instant receivedAt) {
        public PendingMessage {
            Objects.requireNonNull(type);
            Objects.requireNonNull(receivedAt);
        }
    }
}
