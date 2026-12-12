package io.github.neherim.ruslo.admin.json;

import tools.jackson.core.StreamWriteFeature;
import tools.jackson.core.util.DefaultIndenter;
import tools.jackson.core.util.DefaultPrettyPrinter;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.ObjectWriter;
import tools.jackson.databind.cfg.JsonNodeFeature;
import tools.jackson.databind.json.JsonMapper;

/** Formats JSON text from the engine for display without rounding numbers or stripping decimal scale. */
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
