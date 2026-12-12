package io.github.neherim.ruslo.admin.controller;

import io.github.neherim.ruslo.admin.dto.HtmlDateTime;
import io.github.neherim.ruslo.admin.dto.ProcessSearchRequest;
import io.github.neherim.ruslo.admin.service.ProcessEngineAdminService;
import io.github.neherim.ruslo.admin.view.Breadcrumb;
import io.github.neherim.ruslo.admin.view.ProcessSearchFilters;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.time.DateTimeException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Renders the process search page and its htmx fragments. */
@Controller
@RequestMapping("${ruslo.admin-ui.base-path:/ruslo}")
public class ProcessListController {
    private final ProcessEngineAdminService adminService;

    public ProcessListController(ProcessEngineAdminService adminService) {
        this.adminService = adminService;
    }

    /**
     * Renders the search page or the results fragment. Invalid filters are returned in the response without
     * executing a search or pushing a history entry.
     */
    @GetMapping("/processes")
    public String processes(
            @ModelAttribute ProcessSearchRequest searchForm,
            BindingResult binding,
            HttpServletRequest request,
            HttpServletResponse response,
            Model model
    ) {
        response.addHeader(HttpHeaders.VARY, "HX-Request");
        response.addHeader(HttpHeaders.VARY, "HX-Target");
        response.addHeader(HttpHeaders.VARY, "HX-History-Restore-Request");
        boolean fragment = "true".equals(request.getHeader("HX-Request"))
                && "process-results".equals(request.getHeader("HX-Target"))
                && !"true".equals(request.getHeader("HX-History-Restore-Request"));

        var errors = new LinkedHashMap<String, String>();
        binding.getFieldErrors().forEach(error -> errors.put(error.getField(), switch (error.getField()) {
            case "processId" -> "Enter a valid UUID.";
            case "status" -> "Select a valid status.";
            case "limit" -> "Enter a valid page size.";
            case "offset" -> "Enter a valid page offset.";
            default -> "Enter a valid filter value.";
        }));
        validateSearchDates(request, errors);
        model.addAttribute("searchErrors", errors);
        var values = new LinkedHashMap<String, String>();
        request.getParameterMap().forEach((name, items) -> values.put(name, items[0]));
        model.addAttribute("filterValues", values);
        model.addAttribute("advancedSearchError",
                errors.keySet().stream().anyMatch(ProcessSearchFilters.DATE_LABELS::containsKey));

        if (errors.isEmpty()) {
            var page = adminService.searchProcesses(searchForm);
            var filters = new ProcessSearchFilters(searchForm);
            model.addAttribute("page", page);
            model.addAttribute("processes", page.items());
            model.addAttribute("appliedFilters", filters.applied());
            model.addAttribute("firstPage", filters.firstPage());
            model.addAttribute("clearFilters", filters.clear());
            model.addAttribute("returnTo", processesReturnTo(request));
        } else {
            response.setStatus(fragment ? 422 : 400);
            if (fragment) {
                response.setHeader("HX-Push-Url", "false");
            }
        }

        if (fragment) {
            return "ruslo-admin/processes/fragments :: processResults";
        }
        model.addAttribute("searchForm", searchForm);
        model.addAttribute("definitions", adminService.definitions());
        model.addAttribute("states", adminService.stateNames(request.getParameter("typeName")));
        model.addAttribute("breadcrumbs", List.of(Breadcrumb.current("Processes")));
        return "ruslo-admin/processes/page";
    }

    private static void validateSearchDates(HttpServletRequest request, Map<String, String> errors) {
        var zone = HtmlDateTime.zone(null);
        try {
            zone = HtmlDateTime.zone(request.getParameter("timeZone"));
        } catch (DateTimeException ex) {
            errors.put("timeZone", "Enter a valid time zone or reset the filters.");
        }
        for (var field : ProcessSearchFilters.DATE_LABELS.entrySet()) {
            var value = request.getParameter(field.getKey());
            if (value != null && !value.isBlank()) {
                try {
                    HtmlDateTime.parse(value, zone);
                } catch (DateTimeException ex) {
                    errors.put(field.getKey(), field.getValue() + ": enter a valid date and time.");
                }
            }
        }
    }

    /**
     * Renders the state filter options: states of {@code typeName}, or distinct state names of all registered
     * definitions if it is absent.
     */
    @GetMapping("/htmx/definitions/state-options")
    public String definitionStateOptions(@RequestParam(required = false) String typeName, Model model) {
        model.addAttribute("states", adminService.stateNames(typeName));
        return "ruslo-admin/processes/fragments :: stateFilterOptions";
    }

    private static String processesReturnTo(HttpServletRequest request) {
        var queryString = request.getQueryString();
        if (queryString == null || queryString.isBlank()) {
            return "processes";
        }
        return "processes" + "?" + queryString;
    }
}
