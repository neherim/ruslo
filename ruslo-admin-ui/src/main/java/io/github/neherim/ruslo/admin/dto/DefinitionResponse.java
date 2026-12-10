package io.github.neherim.ruslo.admin.dto;

/** Process definition metadata. */
public record DefinitionResponse(String type, String description) {
    /**
     * Public state properties; {@code description} is {@code null} if the state has no description other
     * than its name.
     */
    public record StateResponse(String name, String description) {
    }
}
