package io.github.neherim.ruslo.admin.controller;

import io.github.neherim.ruslo.admin.dto.HtmlDateTime;
import io.github.neherim.ruslo.admin.service.ProcessEngineAdminService;
import io.github.neherim.ruslo.core.api.exception.MessageNotExpectedException;
import io.github.neherim.ruslo.core.api.exception.ProcessNotFoundException;
import io.github.neherim.ruslo.core.api.exception.ProcessStatusException;
import io.github.neherim.ruslo.core.api.exception.UnsupportedProcessStateException;
import io.github.neherim.ruslo.core.api.exception.UnsupportedProcessTypeException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.ModelAndView;

import java.time.DateTimeException;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

/** Handles and audits process mutations. */
@Controller
@RequestMapping("${ruslo.admin-ui.base-path:/ruslo}")
public class ProcessActionsController {
    private static final Logger log = LoggerFactory.getLogger(ProcessActionsController.class);
    private final ProcessEngineAdminService adminService;

    public ProcessActionsController(ProcessEngineAdminService adminService) {
        this.adminService = adminService;
    }

    /**
     * Starts a process from the start form.
     *
     * @param variables JSON object of process variables
     */
    @PostMapping("/htmx/processes")
    public ModelAndView startProcess(
            @RequestParam String type,
            @RequestParam(required = false) String businessKey,
            @RequestParam(required = false, defaultValue = "{}") String variables,
            HttpServletRequest request,
            HttpServletResponse response
    ) {
        return statusLine(request, response, "start process of type " + type, () -> {
            var processId = adminService.startProcess(type, businessKey, variables);
            return ActionResult.success(HtmxResponseSupport.PROCESS_LIST_CHANGED, "Started " + processId);
        });
    }

    /**
     * Moves the process to {@code state}.
     */
    @PostMapping("/htmx/processes/{processId}/state")
    public ModelAndView changeState(
            @PathVariable UUID processId,
            @RequestParam String state,
            HttpServletRequest request,
            HttpServletResponse response
    ) {
        return statusLine(request, response, "move process " + processId + " to state " + state, () -> {
            adminService.changeState(processId, state);
            return ActionResult.success(HtmxResponseSupport.PROCESS_DETAILS_CHANGED, "State changed");
        });
    }

    /**
     * Schedules the current step of the process for another run.
     */
    @PostMapping("/htmx/processes/{processId}/retry-current-step")
    public ModelAndView retryCurrentStep(
            @PathVariable UUID processId,
            HttpServletRequest request,
            HttpServletResponse response
    ) {
        return statusLine(request, response, "retry current step of process " + processId, () -> {
            adminService.retryCurrentStep(processId);
            return ActionResult.success(HtmxResponseSupport.PROCESS_DETAILS_CHANGED, "Retry scheduled");
        });
    }

    /**
     * Sends a message to the process.
     *
     * @param jsonValue message value as JSON
     */
    @PostMapping("/htmx/processes/{processId}/messages")
    public ModelAndView sendMessage(
            @PathVariable UUID processId,
            @RequestParam String name,
            @RequestParam String jsonValue,
            HttpServletRequest request,
            HttpServletResponse response
    ) {
        return statusLine(request, response, "send message " + name + " to process " + processId, () -> {
            adminService.sendMessage(processId, name, jsonValue);
            return ActionResult.success(HtmxResponseSupport.PROCESS_DETAILS_CHANGED, "Message sent");
        });
    }

    /**
     * Sets a process variable.
     *
     * @param jsonValue variable value as JSON
     */
    @PostMapping("/htmx/processes/{processId}/variables")
    public ModelAndView setVariable(
            @PathVariable UUID processId,
            @RequestParam String name,
            @RequestParam String jsonValue,
            HttpServletRequest request,
            HttpServletResponse response
    ) {
        return statusLine(request, response, "set variable " + name + " of process " + processId, () -> {
            adminService.setVariable(processId, name, jsonValue);
            return ActionResult.success(HtmxResponseSupport.PROCESS_DETAILS_CHANGED, "Variable saved");
        });
    }

    /**
     * Removes a process variable; a missing variable is reported as info, not as an error.
     */
    @DeleteMapping("/htmx/processes/{processId}/variables")
    public ModelAndView removeVariable(
            @PathVariable UUID processId,
            @RequestParam String name,
            HttpServletRequest request,
            HttpServletResponse response
    ) {
        return statusLine(request, response, "remove variable " + name + " of process " + processId, () -> {
            var removed = adminService.removeVariable(processId, name);
            return removed ? ActionResult.success(HtmxResponseSupport.PROCESS_DETAILS_CHANGED, "Variable removed")
                    : ActionResult.info("Variable was not found");
        });
    }

    /**
     * Sets a process timer.
     *
     * @param moment   {@code datetime-local} value
     * @param timeZone browser time zone of {@code moment}; the server zone if absent
     */
    @PostMapping("/htmx/processes/{processId}/timers")
    public ModelAndView setTimer(
            @PathVariable UUID processId,
            @RequestParam String name,
            @RequestParam String moment,
            @RequestParam(required = false) String timeZone,
            HttpServletRequest request,
            HttpServletResponse response
    ) {
        return statusLine(request, response, "set timer " + name + " of process " + processId + " to "
                + moment + " " + timeZone, () -> {
                    adminService.setTimer(processId, name, moment, HtmlDateTime.zone(timeZone));
                    return ActionResult.success(HtmxResponseSupport.PROCESS_DETAILS_CHANGED, "Timer set");
                });
    }

    /**
     * Cancels a process timer; a timer that is not set is reported as info, not as an error.
     */
    @DeleteMapping("/htmx/processes/{processId}/timers")
    public ModelAndView cancelTimer(
            @PathVariable UUID processId,
            @RequestParam String name,
            HttpServletRequest request,
            HttpServletResponse response
    ) {
        return statusLine(request, response, "cancel timer " + name + " of process " + processId, () -> {
            var cancelled = adminService.cancelTimer(processId, name);
            return cancelled ? ActionResult.success(HtmxResponseSupport.PROCESS_DETAILS_CHANGED, "Timer cancelled")
                    : ActionResult.info("Timer was not set");
        });
    }


    /**
     * Runs a mutation, audits the caller, and returns a status fragment with a toast and optional refresh event.
     */
    private static ModelAndView statusLine(
            HttpServletRequest request,
            HttpServletResponse response,
            String description,
            Supplier<ActionResult> action
    ) {
        var principal = request.getUserPrincipal();
        var user = principal == null ? "anonymous" : principal.getName();
        ActionResult result;
        try {
            result = action.get();
            log.info("Admin UI action by {}: {}", user, description);
        } catch (IllegalArgumentException | DateTimeException | MessageNotExpectedException | ProcessNotFoundException
                 | ProcessStatusException | UnsupportedProcessStateException | UnsupportedProcessTypeException ex) {
            log.warn("Admin UI action by {} failed: {}", user, description, ex);
            result = ActionResult.error(HttpStatus.UNPROCESSABLE_CONTENT, HtmxResponseSupport.errorMessage(ex));
        } catch (RuntimeException ex) {
            log.warn("Admin UI action by {} failed: {}", user, description, ex);
            result = ActionResult.error(HttpStatus.INTERNAL_SERVER_ERROR, "The action failed. Check the application log.");
        }
        response.addHeader("HX-Trigger",
                HtmxResponseSupport.buildEventAndToastTrigger(result.event(), result.kind(), result.message()));
        return new ModelAndView("ruslo-admin/shared/fragments :: statusLine",
                Map.of("status", result.message(), "error", result.status().isError()), result.status());
    }

    private record ActionResult(HttpStatus status, String event, String kind, String message) {
        private static ActionResult success(String event, String message) {
            return new ActionResult(HttpStatus.OK, event, "success", message);
        }

        private static ActionResult info(String message) {
            return new ActionResult(HttpStatus.OK, null, "info", message);
        }

        private static ActionResult error(HttpStatus status, String message) {
            return new ActionResult(status, null, "error", message);
        }
    }
}
