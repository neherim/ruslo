package io.github.neherim.ruslo.admin.json;

import tools.jackson.core.JacksonException;
import tools.jackson.core.StreamWriteFeature;
import tools.jackson.core.type.TypeReference;
import tools.jackson.core.util.DefaultIndenter;
import tools.jackson.core.util.DefaultPrettyPrinter;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.ObjectWriter;
import tools.jackson.databind.cfg.JsonNodeFeature;
import tools.jackson.databind.json.JsonMapper;

import java.util.LinkedHashMap;
import java.util.Map;

/** Handles admin UI JSON with exact numbers and preserved decimal scale, independently of the application mapper. */
public final class AdminJson {
    private static final JsonMapper MAPPER = JsonMapper.builder()
        .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
        .disable(JsonNodeFeature.STRIP_TRAILING_BIGDECIMAL_ZEROES)
        .enable(StreamWriteFeature.WRITE_BIGDECIMAL_AS_PLAIN)
        .build();
    private static final ObjectWriter PRETTY_WRITER = MAPPER.writer().with(new DefaultPrettyPrinter()
        .withArrayIndenter(DefaultIndenter.SYSTEM_LINEFEED_INSTANCE));

    private AdminJson() {}

    /**
     * Parses the start form's variables object. Missing or blank input means no variables.
     *
     * @throws IllegalArgumentException if non-blank input does not represent a JSON object
     */
    public static Map<String, Object> parseVariablesObject(String variables) {
        if (variables == null || variables.isBlank()) {
            return Map.of();
        }
        try {
            var parsed = MAPPER.readValue(variables, new TypeReference<LinkedHashMap<String, Object>>() {});
            if (parsed == null) {
                throw new IllegalArgumentException("Invalid variables JSON object");
            }
            return parsed;
        } catch (JacksonException ex) {
            throw new IllegalArgumentException("Invalid variables JSON object", ex);
        }
    }

    /**
     * Parses a message or variable value, including the JSON literal {@code null}.
     *
     * @throws IllegalArgumentException if the text cannot be parsed as a JSON value
     */
    public static Object parseJsonValue(String jsonValue) {
        try {
            return MAPPER.readValue(jsonValue, Object.class);
        } catch (JacksonException ex) {
            throw new IllegalArgumentException("Invalid JSON value", ex);
        }
    }

    /**
     * Serializes a value as compact JSON.
     *
     * @throws JacksonException if the value cannot be serialized
     */
    public static String writeValue(Object value) {
        return MAPPER.writeValueAsString(value);
    }

    /**
     * Formats a compact JSON object or array from the engine.
     *
     * @return indented JSON for an object or array, or {@code null} for a scalar
     */
    public static String formatStructuredValue(String json) {
        if (json.startsWith("{") || json.startsWith("[")) {
            return PRETTY_WRITER.writeValueAsString(MAPPER.readTree(json));
        }
        return null;
    }
}
