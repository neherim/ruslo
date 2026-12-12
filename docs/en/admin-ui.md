# Admin UI

A web UI for viewing processes and manual intervention. It is disabled by default; enable it with
`ruslo.admin-ui.enabled=true`. Installation, settings and protection with Spring Security are in the
[module README](https://github.com/neherim/ruslo/blob/main/ruslo-admin-ui/README.md).

## Pages

- The **Dashboard** (`/ruslo`) shows process counts and lets you start new processes.
- The **Process list** (`/ruslo/processes`) lets you find processes using filters.
- The **Process page** shows a process's current state, history, and diagram and provides manual actions.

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
