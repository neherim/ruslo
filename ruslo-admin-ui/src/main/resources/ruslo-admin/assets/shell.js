export const closest = (event, selector) =>
    event.target instanceof Element ? event.target.closest(selector) : null;

export const Theme = (() => {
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

export const Sidebar = (() => {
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

export const Dialogs = (() => {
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
export const Confirmations = (() => {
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

export const Toasts = (() => {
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

export const CopyButtons = (() => {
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

export const ActionMenus = (() => {
    function handleClick(event) {
        if (closest(event, '.actions-menu')) return false;

        document.querySelectorAll('.actions-menu[open]').forEach(menu => {
            menu.open = false;
        });
        return false;
    }

    return {handleClick};
})();

// Polling (process card, dashboard) skips a tick while the user is busy with the page,
// so a redraw does not close a dialog, menu or full-screen diagram and does not drop a text selection.
export function canRefresh() {
    if (document.hidden || document.fullscreenElement) return false;
    if (document.querySelector('dialog[open], .actions-menu[open]')) return false;
    return !String(window.getSelection());
}

export const openDialog = Dialogs.openDialog;
