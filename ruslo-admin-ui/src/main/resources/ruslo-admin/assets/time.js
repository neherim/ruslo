// An empty value keeps the server default zone.
export function browserTimeZone() {
    try {
        return Intl.DateTimeFormat().resolvedOptions().timeZone || '';
    } catch (_) {
        return '';
    }
}

export const TimeFormatting = (() => {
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

    function tick() {
        applyRelativeTimes(document);
        applyDurations(document);
    }

    return {apply, formatLocalDateTime, formatDuration, tick};
})();

export const formatLocalDateTime = TimeFormatting.formatLocalDateTime;
