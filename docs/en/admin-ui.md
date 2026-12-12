# Admin UI

A web UI for viewing processes and manual intervention. It is disabled by default; enable it with
`ruslo.admin-ui.enabled=true`. Installation, settings and protection with Spring Security are in the
[module README](https://github.com/neherim/ruslo/blob/main/ruslo-admin-ui/README.md).

## Pages

- **Dashboard** (`/ruslo`): the number of `FAILED`, overdue and active processes, overall and per type, and the
  engine nodes with a running dispatcher. A process is overdue if it is active and its next run was scheduled
  at least one minute ago. An Overdue counter opens the matching list using the same cutoff as the count.
  Start a process from its definition row. Filter definitions by type or description. Overall counters stay visible.
- **Process list** (`/ruslo/processes`): search and review the applied filters above the results. Remove a filter
  individually or clear them all. The list identifies invalid input, and reports when a failed request leaves
  previous results on screen.
- **Process page**: status, state, variables, process timers, last error, state history and a diagram of the
  definition with the path taken. The Dashboard and process page show when they last checked for updates.
  After a failed refresh, the previous data stays visible and you can retry the check.

The process page shows the current state and next run near the title. For a failed process, expand
**Show error details** when the failure includes more than the summary.

## Actions

The Actions menu of the process page shows all manual actions available for the process:

| Action | Operation |
|---|---|
| Retry current step | `resumeFailedProcess`, for a process in `FAILED` |
| Change state | `moveProcessToState` |
| Send message | `sendMessage`, with a JSON payload checked against the payload class |
| Add, edit, remove variable | `setProcessVariable`, `removeProcessVariable` |
| Set, cancel timer | `setProcessTimer`, `cancelProcessTimer`; the moment is in the browser time zone |

Every action is written to the application log with the user name.

## Process diagram

The diagram is built from the definition: states are labeled with `ProcessState.description()` (the state name by default), edges with the
outcome, the message name or the timer. The legend is in the [module README](https://github.com/neherim/ruslo/blob/main/ruslo-admin-ui/README.md#process-diagram).

Hover over or focus a state in History to highlight it on the diagram. **Focus current state** centers the graph on the current node.

The history tab marks transitions outside the diagram routes. The graph shows them with a dashed edge when both
states are present. These transitions can come from an administrative move or an automatic `onGiveUp`.

Branching transitions can have a label declared with `routes.on(outcome, target, "Label")`, in steps and in await
events. The diagram uses this label instead of the outcome name; message names and timers remain visible.
Without a label, the outcome name is shown.

```java
.step(VALIDATING, validateStep, routes -> routes
    .on(Validation.VALID, RESERVING, "Validation passed")
    .on(Validation.REJECTED, CANCELLED, "Validation failed"))
```
