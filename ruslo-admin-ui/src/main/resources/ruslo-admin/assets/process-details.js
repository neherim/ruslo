import {closest, Dialogs} from './shell.js';
import {TimeFormatting} from './time.js';

export const VariableForms = (() => {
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

export const TimerForms = (() => {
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

export const ProcessDetails = (() => {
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
