package io.github.neherim.ruslo.admin.dto;

import java.time.Instant;

/**
 * Process state history entry.
 *
 * @param outsideDiagram whether the pair of states has no route in the definition diagram
 */
public record StateHistoryResponse(String state, Instant changedAt, boolean outsideDiagram) {
}
