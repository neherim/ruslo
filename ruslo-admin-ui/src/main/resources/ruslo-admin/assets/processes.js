import {closest} from './shell.js';
import {browserTimeZone, TimeFormatting} from './time.js';

export const ProcessList = (() => {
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
