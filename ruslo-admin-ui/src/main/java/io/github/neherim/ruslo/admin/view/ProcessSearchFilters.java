package io.github.neherim.ruslo.admin.view;

import io.github.neherim.ruslo.admin.dto.HtmlDateTime;
import io.github.neherim.ruslo.admin.dto.ProcessSearchRequest;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Builds result links from the applied search, independently of any changes to the form. */
public final class ProcessSearchFilters {
    public static final Map<String, String> DATE_LABELS = Map.of(
            "nextRunAtFrom", "Next run from", "nextRunAtTo", "Next run to",
            "createdAtFrom", "Created from", "createdAtTo", "Created to");

    private final Map<String, String> values = new LinkedHashMap<>();
    private final Map<String, String> labels = new LinkedHashMap<>();
    private final int limit;
    private final String timeZone;

    public ProcessSearchFilters(ProcessSearchRequest request) {
        limit = request.pageLimit();
        timeZone = request.timeZone();
        add("processId", "Id", request.processId());
        add("typeName", "Type", request.typeName());
        add("stateName", "State", request.stateName());
        add("status", "Status", request.status());
        add("businessKey", "Business key", request.businessKey());
        add("correlationId", "Correlation id", request.correlationId());
        addDate("nextRunAtFrom", request.nextRunAtFrom());
        addDate("nextRunAtTo", request.nextRunAtTo());
        addDate("createdAtFrom", request.createdAtFrom());
        addDate("createdAtTo", request.createdAtTo());
        add("variablesLike", "Variables LIKE", request.variablesLike());
    }

    private void add(String name, String label, Object value) {
        if (value != null && !value.toString().isBlank()) {
            values.put(name, value.toString());
            labels.put(name, label);
        }
    }

    private void addDate(String name, String value) {
        if (value != null && !value.isBlank()) {
            var instant = HtmlDateTime.parse(value, HtmlDateTime.zone(timeZone));
            add(name, DATE_LABELS.get(name), instant);
        }
    }

    /** Returns labels and links for removing individual conditions. */
    public List<Filter> applied() {
        var filters = new ArrayList<Filter>();
        labels.forEach((name, label) -> {
            var remaining = new LinkedHashMap<>(values);
            remaining.remove(name);
            filters.add(new Filter(label, values.get(name), link(remaining)));
        });
        return filters;
    }

    /** Returns the first page with all current conditions. */
    public String firstPage() {
        return link(values);
    }

    /** Returns the first page without any conditions, keeping the page size. */
    public String clear() {
        return link(Map.of());
    }

    private String link(Map<String, String> conditions) {
        var builder = UriComponentsBuilder.fromPath("processes").queryParam("limit", limit);
        conditions.keySet().forEach(name -> builder.queryParam(name, "{" + name + "}"));
        var variables = new LinkedHashMap<>(conditions);
        if (timeZone != null && !timeZone.isBlank()) {
            builder.queryParam("timeZone", "{timeZone}");
            variables.put("timeZone", timeZone);
        }
        return builder.encode().buildAndExpand(variables).toUriString();
    }

    public record Filter(String label, String value, String removeHref) {
    }
}
