package io.github.neherim.ruslo.admin.controller;

import io.github.neherim.ruslo.admin.dto.ProcessDetailsResponse;
import io.github.neherim.ruslo.admin.service.ProcessEngineAdminService;
import io.github.neherim.ruslo.admin.view.Breadcrumb;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.ModelAndView;

import java.util.List;
import java.util.UUID;

/** Renders the process details page and its refresh fragment. */
@Controller
@RequestMapping("${ruslo.admin-ui.base-path:/ruslo}")
public class ProcessDetailsController {
    private final ProcessEngineAdminService adminService;

    public ProcessDetailsController(ProcessEngineAdminService adminService) {
        this.adminService = adminService;
    }

    /**
     * Renders the process page.
     *
     * @param returnTo relative address of the process list to return to
     */
    @GetMapping("/processes/{processId}")
    public String processDetails(
            @PathVariable UUID processId,
            @RequestParam(required = false) String returnTo,
            Model model
    ) {
        var process = findProcess(processId);
        model.addAttribute("processId", processId);
        model.addAttribute("process", process);
        model.addAttribute("states", adminService.statesFor(process.type(), process.state()));
        model.addAttribute("breadcrumbs", List.of(
                Breadcrumb.link("Processes", processesBreadcrumbHref(returnTo)),
                Breadcrumb.current("Process " + processId.toString().substring(24))));
        return "ruslo-admin/process-details/page";
    }

    /**
     * Renders the process page content, for a refresh after an action and for polling. Polling passes the
     * version of the displayed content: if the process has not changed, the response is {@code 204} with no body
     * and htmx keeps the content.
     *
     * @param since version of the content already displayed in the browser
     */
    @GetMapping("/htmx/processes/{processId}/details")
    public ModelAndView processDetails(
            @PathVariable UUID processId,
            @RequestParam(required = false) String since,
            HttpServletResponse response
    ) {
        if (since != null && adminService.processRevision(processId).map(String::valueOf).filter(since::equals).isPresent()) {
            response.setStatus(HttpStatus.NO_CONTENT.value());
            return null;
        }
        var process = findProcess(processId);
        var view = new ModelAndView("ruslo-admin/process-details/fragments :: processDetailsContent");
        view.addObject("process", process);
        view.addObject("states", adminService.statesFor(process.type(), process.state()));
        return view;
    }

    private ProcessDetailsResponse findProcess(UUID processId) {
        return adminService.process(processId)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Process not found: " + processId));
    }

    private static String processesBreadcrumbHref(String returnTo) {
        if (isValidProcessesReturnTo(returnTo)) {
            return "./" + returnTo;
        }
        return "./processes";
    }

    private static boolean isValidProcessesReturnTo(String returnTo) {
        if (returnTo == null || returnTo.isBlank()) {
            return false;
        }
        var queryStart = returnTo.indexOf('?');
        var path = queryStart < 0 ? returnTo : returnTo.substring(0, queryStart);
        return "processes".equals(path);
    }
}
