import {closest, Theme, Sidebar, Dialogs, Confirmations, Toasts, CopyButtons, ActionMenus, canRefresh} from './shell.js';
import {browserTimeZone, TimeFormatting} from './time.js';
import {ProcessList} from './processes.js';
import {ProcessDetails, TimerForms, VariableForms} from './process-details.js';

// htmx evaluates trigger filters and hx-vals in the global scope.
window.AdminUi = {canRefresh, browserTimeZone};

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

    function init(indicator) {
        if (indicator.dataset.refreshMode === 'details' && sourceFor(indicator)) {
            checkedAt = Date.now();
        }
        showAge(indicator);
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

    return {init, showAge, handleClick, beforeRequest, beforeSwap, afterRequest};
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
    const {xhr, requestConfig} = event.detail;
    // Admin action failures carry a safe status fragment and toast, including unexpected failures.
    if (requestConfig.verb !== 'get' && xhr.status === 500 && xhr.getResponseHeader('HX-Trigger')) {
        event.detail.shouldSwap = true;
    }
    RefreshStatus.beforeSwap(event);
    ProcessDetails.handleBeforeSwap(event);
}

function init() {
    Theme.init();
    Sidebar.init();
    if (document.getElementById('filters')) {
        ProcessList.initTimeZone();
        ProcessList.showSearchErrors();
    }
    TimeFormatting.apply(document);
    const indicator = document.getElementById('refresh-status');
    if (!indicator) return;

    RefreshStatus.init(indicator);
    const details = indicator.dataset.refreshMode === 'details';
    let ticks = 0;
    setInterval(() => {
        RefreshStatus.showAge(indicator);
        if (details && ++ticks % 10 === 0) TimeFormatting.tick();
    }, 1000);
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
if (document.getElementById('filters')) {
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
}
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
