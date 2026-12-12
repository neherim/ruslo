const AdminUi = (() => {
    const closest = (event, selector) =>
        event.target instanceof Element ? event.target.closest(selector) : null;

    const Theme = (() => {
        const STORAGE_KEY = 'admin-theme';

        function apply(theme) {
            const value = theme === 'dark' ? 'dark' : 'light';
            document.documentElement.setAttribute('data-theme', value);
        }

        function init() {
            try {
                apply(localStorage.getItem(STORAGE_KEY) || 'light');
            } catch (_) {
                apply('light');
            }
        }

        function toggle() {
            const next = document.documentElement.getAttribute('data-theme') === 'dark' ? 'light' : 'dark';
            apply(next);
            try {
                localStorage.setItem(STORAGE_KEY, next);
            } catch (_) {
                // Ignore storage restrictions.
            }
        }

        function handleClick(event) {
            if (!closest(event, '[data-theme-toggle]')) return false;
            toggle();
            return true;
        }

        return {init, handleClick};
    })();

    const Sidebar = (() => {
        const STORAGE_KEY = 'admin-sidebar';

        function isCollapsed() {
            return document.documentElement.getAttribute('data-sidebar') === 'collapsed';
        }

        function syncToggle() {
            const collapsed = isCollapsed();
            const label = collapsed ? 'Expand sidebar' : 'Collapse sidebar';
            document.querySelectorAll('[data-sidebar-toggle]').forEach(button => {
                button.setAttribute('aria-expanded', String(!collapsed));
                button.setAttribute('aria-label', label);
                button.title = label;
                const text = button.querySelector('.nav-label');
                if (text) text.textContent = collapsed ? 'Expand' : 'Collapse';
            });
        }

        function toggle() {
            const collapsed = !isCollapsed();
            if (collapsed) {
                document.documentElement.setAttribute('data-sidebar', 'collapsed');
            } else {
                document.documentElement.removeAttribute('data-sidebar');
            }
            syncToggle();
            try {
                localStorage.setItem(STORAGE_KEY, collapsed ? 'collapsed' : 'expanded');
            } catch (_) {
                // Ignore storage restrictions.
            }
        }

        function handleClick(event) {
            if (!closest(event, '[data-sidebar-toggle]')) return false;
            toggle();
            return true;
        }

        return {init: syncToggle, handleClick};
    })();

    const Dialogs = (() => {
        function openDialog(id) {
            const dialog = document.getElementById(id);
            if (!dialog || typeof dialog.showModal !== 'function') return;
            if (!dialog.open) dialog.showModal();
        }

        function closeClosestDialog(source) {
            const dialog = source.closest('dialog');
            if (dialog) dialog.close();
        }

        function handleModalClick(event) {
            const modalOpen = closest(event, '[data-modal-open]');
            if (modalOpen) {
                openDialog(modalOpen.dataset.modalOpen);
                const dropdown = modalOpen.closest('details');
                if (dropdown) dropdown.open = false;
                return true;
            }

            const modalClose = closest(event, '[data-modal-close]');
            if (modalClose) {
                closeClosestDialog(modalClose);
                return true;
            }

            return false;
        }

        return {
            openDialog,
            closeClosestDialog,
            handleModalClick
        };
    })();

    // hx-confirm asks through the styled #confirm-dialog instead of the browser confirm().
    const Confirmations = (() => {
        let pending = null;

        function handleConfirm(event) {
            const dialog = document.getElementById('confirm-dialog');
            if (!event.detail.question || !dialog) return;

            event.preventDefault();
            pending = event.detail;
            document.getElementById('confirm-dialog-question').textContent = event.detail.question;
            Dialogs.openDialog('confirm-dialog');
        }

        function handleClick(event) {
            const accept = closest(event, '[data-confirm-accept]');
            if (!accept) return false;

            const request = pending;
            pending = null;
            Dialogs.closeClosestDialog(accept);
            if (request) request.issueRequest(true);
            return true;
        }

        return {handleConfirm, handleClick};
    })();

    const Toasts = (() => {
        function push(detail) {
            const stack = document.getElementById('toasts');
            if (!stack) return;

            const kind = (detail && detail.kind) || 'info';
            const text = (detail && detail.text) || '';
            const el = document.createElement('div');
            el.className = `toast toast-${kind}`;
            el.textContent = text;
            stack.appendChild(el);

            const remove = () => el.remove();
            el.addEventListener('click', remove);
            setTimeout(() => {
                el.classList.add('toast-leave');
                el.addEventListener('animationend', remove, {once: true});
            }, 3500);
        }

        return {push};
    })();

    const CopyButtons = (() => {
        // navigator.clipboard exists only in a secure context; an admin served over plain HTTP falls back to execCommand.
        function writeText(text) {
            if (navigator.clipboard && window.isSecureContext) return navigator.clipboard.writeText(text);

            const area = document.createElement('textarea');
            area.value = text;
            area.setAttribute('readonly', '');
            area.style.position = 'fixed';
            area.style.opacity = '0';
            document.body.appendChild(area);
            area.select();
            const copied = document.execCommand('copy');
            area.remove();
            return copied ? Promise.resolve() : Promise.reject(new Error('copy failed'));
        }

        function handleClick(event) {
            const button = closest(event, '[data-copy]');
            if (!button) return false;

            writeText(button.dataset.copy).then(
                () => Toasts.push({kind: 'success', text: 'Copied to clipboard'}),
                () => Toasts.push({kind: 'error', text: 'Could not copy to clipboard'}));
            return true;
        }

        return {handleClick};
    })();

    const ActionMenus = (() => {
        function handleClick(event) {
            if (closest(event, '.actions-menu')) return false;

            document.querySelectorAll('.actions-menu[open]').forEach(menu => {
                menu.open = false;
            });
            return false;
        }

        return {handleClick};
    })();

    // An empty value keeps the server default zone.
    function browserTimeZone() {
        try {
            return Intl.DateTimeFormat().resolvedOptions().timeZone || '';
        } catch (_) {
            return '';
        }
    }

    const ProcessList = (() => {
        // The whole row opens the process; links, buttons and text selection keep their own behavior.
        function handleRowClick(event) {
            const row = closest(event, '.process-row');
            if (!row || closest(event, 'a, button, input, select, textarea')) return false;
            if (String(window.getSelection())) return false;

            const link = row.querySelector('a.process-id');
            if (!link) return false;
            if (event.ctrlKey || event.metaKey) {
                window.open(link.href, '_blank');
            } else {
                window.location.href = link.href;
            }
            return true;
        }

        function handleTypeFilterChange(event) {
            const typeSelect = closest(event, '#type-filter');
            if (!typeSelect) return;

            const stateSelect = document.getElementById('state-filter');
            if (stateSelect) stateSelect.value = '';
        }

        function handleFilterChange(event) {
            const changedFilter = closest(event, '#filters input, #filters select, #filters textarea');
            if (!changedFilter || changedFilter.id === 'limit-input' || changedFilter.id === 'offset-input') return;
            if (changedFilter.dataset.searchInstant && event.type === 'input') {
                delete changedFilter.dataset.searchInstant;
            }
        }

        // datetime-local filters carry no zone, so the server reads them in the browser time zone.
        function initTimeZone() {
            const input = document.getElementById('time-zone-input');
            if (!input) return;
            if (!input.value || input.getAttribute('aria-invalid') === 'true'
                    || document.getElementById('search-error-timeZone')) {
                input.value = browserTimeZone();
            }
            const formatter = new Intl.DateTimeFormat('sv-SE', {
                timeZone: input.value || undefined,
                year: 'numeric', month: '2-digit', day: '2-digit',
                hour: '2-digit', minute: '2-digit', second: '2-digit', fractionalSecondDigits: 3
            });
            document.querySelectorAll('#filters [data-search-instant]').forEach(field => {
                if (field.dataset.localValue !== undefined) return;
                const date = new Date(field.dataset.searchInstant);
                field.value = formatter.format(date).replace(' ', 'T').replace(',', '.');
                field.dataset.localValue = field.value;
            });
        }

        function configureSearch(event) {
            const {target, elt, parameters} = event.detail;
            if (target?.id !== 'process-results') return;
            parameters.offset = elt.dataset.pageOffset || '0';
            if (elt.hasAttribute('data-page-size')) parameters.limit = elt.value;
            document.querySelectorAll('#filters [data-search-instant]').forEach(field => {
                if (field.value === field.dataset.localValue) {
                    parameters[field.name] = field.dataset.searchInstant;
                }
            });
        }

        function showSearchErrors() {
            const form = document.getElementById('filters');
            if (!form) return;
            form.querySelectorAll('[aria-invalid]').forEach(field => {
                field.removeAttribute('aria-invalid');
                field.removeAttribute('aria-describedby');
            });
            const errors = document.querySelectorAll('#process-results [data-search-error]');
            let firstField;
            errors.forEach(error => {
                const field = form.elements.namedItem(error.dataset.searchError);
                if (!field || field.type === 'hidden') return;
                field.setAttribute('aria-invalid', 'true');
                field.setAttribute('aria-describedby', error.id);
                const advanced = field.closest('details');
                if (advanced) advanced.open = true;
                firstField ||= field;
            });
            if (errors.length) (firstField || errors[0].parentElement).focus();
        }

        function showSearchFailure(event) {
            if (event.detail.target?.id !== 'process-results') return;
            const notice = document.querySelector('#process-results .search-failure');
            if (notice) notice.hidden = false;
        }

        function handleSearchResponse(event) {
            if (event.detail.target?.id !== 'process-results') return;
            showSearchErrors();
            const results = document.getElementById('process-results');
            const limit = document.getElementById('limit-input');
            const selectedSize = results?.querySelector('[data-current-limit]');
            if (limit && selectedSize) limit.value = selectedSize.dataset.currentLimit;
            TimeFormatting.apply(results);
        }

        return {
            initTimeZone,
            configureSearch,
            showSearchErrors,
            showSearchFailure,
            handleSearchResponse,
            handleRowClick,
            handleTypeFilterChange,
            handleFilterChange
        };
    })();

    const TimeFormatting = (() => {
        const localDateTimeFormat = typeof Intl !== 'undefined' && Intl.DateTimeFormat
            ? new Intl.DateTimeFormat(undefined, {
                year: 'numeric',
                month: '2-digit',
                day: '2-digit',
                hour: '2-digit',
                minute: '2-digit',
                second: '2-digit'
            })
            : null;

        function formatLocalDateTime(date) {
            return localDateTimeFormat ? localDateTimeFormat.format(date) : date.toISOString();
        }

        function applyLocalDateTimes(root) {
            const scope = root || document;
            scope.querySelectorAll('time.local-date-time').forEach(el => {
                const iso = el.getAttribute('datetime');
                if (!iso) return;
                const date = new Date(iso);
                if (Number.isNaN(date.getTime())) return;
                const text = formatLocalDateTime(date);
                el.textContent = text;
                el.title = text;
            });
        }

        function formatDuration(ms) {
            if (!Number.isFinite(ms) || ms < 0) return '—';
            const sec = Math.floor(ms / 1000);
            if (sec < 60) return `${sec}s`;
            const min = Math.floor(sec / 60);
            if (min < 60) return `${min}m ${sec % 60}s`;
            const h = Math.floor(min / 60);
            if (h < 24) return `${h}h ${min % 60}m`;
            const d = Math.floor(h / 24);
            return `${d}d ${h % 24}h`;
        }

        function applyDurations(root) {
            const scope = root || document;
            scope.querySelectorAll('[data-from]').forEach(el => {
                const from = el.dataset.from;
                const to = el.dataset.to;
                if (!from) return;
                const fromTime = new Date(from).getTime();
                const toTime = to ? new Date(to).getTime() : Date.now();
                if (!Number.isFinite(fromTime)) return;
                el.textContent = formatDuration(toTime - fromTime);
            });
        }

        function relativeText(ms, hasOverdueBoundary, overdue) {
            if (Math.abs(ms) < 5000) return 'now';
            if (ms > 0) return `in ${formatDuration(ms)}`;
            if (hasOverdueBoundary) return overdue ? `overdue by ${formatDuration(-ms)}` : 'due now';
            return `${formatDuration(-ms)} ago`;
        }

        function applyRelativeTimes(root) {
            const scope = root || document;
            scope.querySelectorAll('time.relative-time').forEach(el => {
                const date = new Date(el.getAttribute('datetime'));
                if (Number.isNaN(date.getTime())) return;
                const now = Date.now();
                const overdueSince = Date.parse(el.dataset.overdueSince);
                const overdue = now >= overdueSince;
                el.textContent = relativeText(date.getTime() - now, Number.isFinite(overdueSince), overdue);
                el.title = formatLocalDateTime(date);
                el.classList.toggle('overdue', overdue);
            });
        }

        function apply(root) {
            applyLocalDateTimes(root);
            applyRelativeTimes(root);
            applyDurations(root);
        }

        // Relative times and running durations age while the page stays open.
        function startTicking() {
            setInterval(() => {
                applyRelativeTimes(document);
                applyDurations(document);
            }, 10000);
        }

        return {apply, formatLocalDateTime, formatDuration, startTicking};
    })();

    const VariableForms = (() => {
        function configureModal(title, submitText, name, value) {
            const dialog = document.getElementById('add-variable-modal');
            if (!dialog) return false;

            const titleEl = document.getElementById('variable-modal-title');
            const submitButton = document.getElementById('variable-submit-button');
            const statusLine = document.getElementById('add-variable-status');
            const nameInput = dialog.querySelector('input[name="name"]');
            const valueInput = dialog.querySelector('textarea[name="jsonValue"]');

            if (titleEl) titleEl.textContent = title;
            if (submitButton) submitButton.textContent = submitText;
            if (statusLine) {
                statusLine.textContent = '';
                statusLine.classList.remove('error');
            }
            if (nameInput) nameInput.value = name;
            if (valueInput) valueInput.value = value;

            Dialogs.openDialog('add-variable-modal');
            if (nameInput && !name) {
                nameInput.focus();
            } else if (valueInput) {
                valueInput.focus();
            }
            return true;
        }

        function handleClick(event) {
            if (closest(event, '[data-variable-add]')) {
                return configureModal('Add variable', 'Add', '', '{}');
            }

            const editButton = closest(event, '[data-variable-edit]');
            if (!editButton) return false;

            const row = editButton.closest('.variable-row');
            if (!row) return false;
            return configureModal(
                'Edit variable',
                'Save',
                row.dataset.variableName || '',
                row.dataset.variableValue);
        }

        return {handleClick};
    })();

    const TimerForms = (() => {
        // datetime-local takes local time without a zone; the form sends the browser zone with it.
        function toLocalInput(iso) {
            const date = iso ? new Date(iso) : new Date();
            if (Number.isNaN(date.getTime())) return '';
            const pad = value => String(value).padStart(2, '0');
            return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}`
                + `T${pad(date.getHours())}:${pad(date.getMinutes())}:${pad(date.getSeconds())}`;
        }

        function handleClick(event) {
            const setButton = closest(event, '[data-timer-set]');
            if (!setButton) return false;

            const row = setButton.closest('.timer-row');
            const dialog = document.getElementById('set-timer-modal');
            if (!row || !dialog) return false;

            const statusLine = document.getElementById('set-timer-status');
            if (statusLine) {
                statusLine.textContent = '';
                statusLine.classList.remove('error');
            }
            dialog.querySelector('input[name="name"]').value = row.dataset.timerName || '';
            const momentInput = dialog.querySelector('input[name="moment"]');
            momentInput.value = toLocalInput(row.dataset.timerMoment);
            Dialogs.openDialog('set-timer-modal');
            momentInput.focus();
            return true;
        }

        return {handleClick};
    })();

    // Polling (process card, dashboard) skips a tick while the user is busy with the page,
    // so a redraw does not close a dialog, menu or full-screen diagram and does not drop a text selection.
    function canRefresh() {
        if (document.hidden || document.fullscreenElement) return false;
        if (document.querySelector('dialog[open], .actions-menu[open]')) return false;
        return !String(window.getSelection());
    }

    const ProcessDetails = (() => {
        let saved = null;

        function isDetailsSwap(event) {
            return event.detail.target && event.detail.target.id === 'process-details-content';
        }

        // A redraw keeps the selected tab and the expanded variables.
        function handleBeforeSwap(event) {
            if (!isDetailsSwap(event)) return;
            const tab = document.querySelector('input[name="data-tab"]:checked');
            saved = {
                tab: tab ? tab.id : null,
                openError: document.querySelector('[data-failure-details][open] pre')?.textContent,
                openVariables: Array.from(document.querySelectorAll('.variable-row'))
                    .filter(row => row.querySelector('details.variable-value[open]'))
                    .map(row => row.dataset.variableName)
            };
        }

        function handleAfterSwap(event) {
            if (!isDetailsSwap(event) || !saved) return;
            event.detail.target.classList.add('refreshed');
            const tab = saved.tab && document.getElementById(saved.tab);
            if (tab) tab.checked = true;
            const error = document.querySelector('[data-failure-details]');
            if (error && error.querySelector('pre').textContent === saved.openError) error.open = true;
            document.querySelectorAll('.variable-row').forEach(row => {
                const details = row.querySelector('details.variable-value');
                if (details && saved.openVariables.includes(row.dataset.variableName)) details.open = true;
            });
            saved = null;
        }

        return {handleBeforeSwap, handleAfterSwap};
    })();

    const Dashboard = (() => {
        function filterDefinitions() {
            const filter = document.getElementById('definition-filter');
            const empty = document.querySelector('[data-definition-empty]');
            if (!filter || !empty) return;
            const query = filter.value.trim().toLocaleLowerCase();
            const rows = [...document.querySelectorAll('[data-definition-row]')];
            for (const row of rows) {
                const name = row.querySelector('[data-definition-name]').textContent.toLocaleLowerCase();
                row.hidden = !name.includes(query);
            }
            empty.hidden = rows.length === 0 || rows.some(row => !row.hidden);
        }

        function handleClick(event) {
            const type = closest(event, '[data-start-type]')?.dataset.startType;
            const form = document.getElementById('start-form');
            if (!type || !form) return false;

            form.reset();
            const status = document.getElementById('start-status');
            status.textContent = '';
            form.elements.namedItem('type').value = type;
            Dialogs.openDialog('start-process-drawer');
            return true;
        }

        return {filterDefinitions, handleClick};
    })();

    const RefreshStatus = (() => {
        const requests = new WeakMap();
        let checkedAt;

        function sourceFor(indicator) {
            return indicator.dataset.refreshMode === 'dashboard'
                ? document.getElementById('dashboard')
                : document.querySelector('#process-details-content .details-poll');
        }

        function showAge(indicator) {
            const age = indicator.querySelector('[data-refresh-age]');
            if (checkedAt === undefined) {
                age.textContent = '';
                return;
            }
            const elapsed = Math.max(0, Date.now() - checkedAt);
            age.textContent = `Checked ${TimeFormatting.formatDuration(elapsed)} ago`;
            age.title = new Date(checkedAt).toLocaleString();
        }

        function init() {
            const indicator = document.getElementById('refresh-status');
            if (!indicator) return;
            if (indicator.dataset.refreshMode === 'details' && sourceFor(indicator)) {
                checkedAt = Date.now();
            }
            showAge(indicator);
            setInterval(() => showAge(indicator), 1000);
        }

        function handleClick(event) {
            if (!closest(event, '[data-refresh-retry]')) return false;
            const indicator = document.getElementById('refresh-status');
            const source = sourceFor(indicator);
            if (source && canRefresh()) window.htmx.trigger(source, 'admin:retry');
            return true;
        }

        function beforeRequest(event) {
            const indicator = document.getElementById('refresh-status');
            if (!indicator) return;
            const {elt, target, requestConfig, xhr} = event.detail;
            if (requestConfig.verb !== 'get') return;
            const dashboard = indicator.dataset.refreshMode === 'dashboard';
            const expected = dashboard ? elt.id === 'dashboard' && target.id === 'dashboard'
                : target.id === 'process-details-content'
                    && (elt.matches('.details-poll') || elt === target);
            if (expected) requests.set(xhr, {indicator, dashboard, valid: false});
        }

        function beforeSwap(event) {
            const {xhr} = event.detail;
            const request = requests.get(xhr);
            if (!request || xhr.status !== 200) return;
            const template = document.createElement('template');
            template.innerHTML = event.detail.serverResponse;
            request.valid = Boolean(template.content.querySelector(
                request.dashboard ? '.dashboard-hero' : '.process-shell'));
            if (!request.valid) event.detail.shouldSwap = false;
        }

        function afterRequest(event) {
            const {xhr} = event.detail;
            const request = requests.get(xhr);
            if (!request) return;
            requests.delete(xhr);
            const {indicator, dashboard, valid} = request;
            const message = indicator.querySelector('[data-refresh-message]');
            const retry = indicator.querySelector('[data-refresh-retry]');
            const successful = (xhr.status === 200 && valid) || xhr.status === 204;
            const source = sourceFor(indicator);
            if (successful) checkedAt = Date.now();
            const unavailable = !dashboard && xhr.status === 404;
            const text = successful ? (source ? 'Live' : 'Polling stopped')
                : (unavailable ? 'Process is no longer available' : 'Refresh failed');
            if (message.textContent !== text) message.textContent = text;
            indicator.dataset.error = String(!successful);
            retry.hidden = successful || !source;
            showAge(indicator);
        }

        return {init, handleClick, beforeRequest, beforeSwap, afterRequest};
    })();

    const clickHandlers = [
        ActionMenus.handleClick,
        Theme.handleClick,
        Sidebar.handleClick,
        CopyButtons.handleClick,
        Confirmations.handleClick,
        VariableForms.handleClick,
        TimerForms.handleClick,
        Dashboard.handleClick,
        RefreshStatus.handleClick,
        Dialogs.handleModalClick,
        ProcessList.handleRowClick
    ];

    function handleBodyClick(event) {
        clickHandlers.some(handler => handler(event));
    }

    function handleHtmxAfterRequest(event) {
        RefreshStatus.afterRequest(event);
        const el = event.detail && event.detail.elt;
        if (!el) return;

        const detail = event.detail;
        const success = detail.successful !== false
            && detail.xhr && detail.xhr.status >= 200 && detail.xhr.status < 300;
        if (!success) return;

        const modal = el.closest('dialog.small-modal');
        if (modal && el.tagName === 'FORM') {
            modal.close();
        }
    }

    function handleHtmxAfterSwap(event) {
        ProcessDetails.handleAfterSwap(event);
        ProcessList.handleSearchResponse(event);
        if (event.detail.target?.id === 'dashboard') Dashboard.filterDefinitions();
        TimeFormatting.apply(event.target);
    }

    function handleHtmxBeforeSwap(event) {
        const {xhr} = event.detail;
        // Admin action failures carry a safe status fragment and toast, including unexpected failures.
        if (xhr.status === 500 && xhr.getResponseHeader('HX-Trigger')) {
            event.detail.shouldSwap = true;
        }
        RefreshStatus.beforeSwap(event);
        ProcessDetails.handleBeforeSwap(event);
    }

    function init() {
        Theme.init();
        Sidebar.init();
        RefreshStatus.init();
        ProcessList.initTimeZone();
        ProcessList.showSearchErrors();
        TimeFormatting.apply(document);
        TimeFormatting.startTicking();
    }

    // A failed admin action answers 422 with an error status line: swap it into the target, keep the dialog open.
    if (window.htmx) {
        window.htmx.config.responseHandling = [
            {code: '204', swap: false},
            {code: '[23]..', swap: true},
            {code: '422', swap: true},
            {code: '[45]..', swap: false, error: true}
        ];
    }

    document.body.addEventListener('click', handleBodyClick);
    document.body.addEventListener('toast', event => Toasts.push(event.detail));
    document.body.addEventListener('change', ProcessList.handleTypeFilterChange, true);
    document.body.addEventListener('change', ProcessList.handleFilterChange, true);
    document.body.addEventListener('input', ProcessList.handleFilterChange, true);
    document.body.addEventListener('htmx:configRequest', ProcessList.configureSearch);
    document.body.addEventListener('htmx:sendError', ProcessList.showSearchFailure);
    document.body.addEventListener('htmx:timeout', ProcessList.showSearchFailure);
    document.body.addEventListener('htmx:responseError', ProcessList.showSearchFailure);
    document.body.addEventListener('htmx:historyRestore', () => {
        ProcessList.initTimeZone();
        TimeFormatting.apply(document);
    });
    document.body.addEventListener('htmx:confirm', Confirmations.handleConfirm);
    document.getElementById('definition-filter')?.addEventListener('input', Dashboard.filterDefinitions);
    document.body.addEventListener('htmx:beforeRequest', RefreshStatus.beforeRequest);
    document.body.addEventListener('htmx:beforeSwap', handleHtmxBeforeSwap);
    document.body.addEventListener('htmx:afterSwap', handleHtmxAfterSwap);
    document.body.addEventListener('htmx:afterRequest', handleHtmxAfterRequest);

    if (document.readyState === 'loading') {
        document.addEventListener('DOMContentLoaded', init);
    } else {
        init();
    }

    return {
        closest,
        openDialog: Dialogs.openDialog,
        formatLocalDateTime: TimeFormatting.formatLocalDateTime,
        canRefresh,
        browserTimeZone
    };
})();

// htmx trigger filters resolve names through window, where a top-level const is not visible.
window.AdminUi = AdminUi;
