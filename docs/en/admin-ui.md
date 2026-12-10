# Admin UI

A web UI for viewing processes and manual intervention. It is disabled by default; enable it with
`ruslo.admin-ui.enabled=true`. Installation, settings and protection with Spring Security are in the
[module README](https://github.com/neherim/ruslo/blob/main/ruslo-admin-ui/README.md).

## Pages

- **Dashboard** (`/ruslo`): the number of `FAILED`, overdue and active processes, overall and per type, and the
  engine nodes with a running dispatcher. A process is overdue if it is active and its next run passed more than a
  minute ago: no node is picking it up. A counter opens the matching process list. A process type is shown with
  the description set by `ProcessSpecBuilder.description(...)`.
- **Process list** (`/ruslo/processes`): search with filters and starting a new process.
- **Process page**: status, state, variables, process timers, last error, state history and a diagram of the
  definition with the path taken. The page refreshes while the process is running.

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
