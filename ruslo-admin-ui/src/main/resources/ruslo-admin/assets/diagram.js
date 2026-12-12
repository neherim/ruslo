import {closest, openDialog} from './shell.js';
import {formatLocalDateTime} from './time.js';

const SCRIPT_URLS = [
    'assets/vendor/cytoscape/3.34.3/cytoscape.min.js',
    'assets/vendor/cytoscape-dagre/4.0.1/cytoscape-dagre.min.js'
];
const START_NODE = '__start';
const NODE_FONT_SIZE = 12;
const NODE_TEXT_MAX_WIDTH = 180;
const NODE_PADDING = 12;
const EDGE_FONT_SIZE = 10;
const MAX_FIT_ZOOM = 1.25;
const MIN_FOCUS_ZOOM = 1;
const LOOP_SWEEP_DEG = 50;
// How far the loop control points stand out of the right side of the node.
const LOOP_OUTSET = 40;
const TRIGGER_ICONS = {MESSAGE: '✉', EVERY: '⏱', AFTER: '⏱', AT: '⏱'};
const SYMBOL_FONT = '"Diagram Symbols"';
const KIND_NAMES = {STEP: 'Step', AWAIT: 'Await', TERMINAL: 'Terminal'};
const wheelBound = new WeakSet();
const graphs = new Map();
let loading = null;
let cy = null;
let renderSequence = 0;
// The instance data the current diagram was drawn with, to skip a rebuild when a card redraw did not change it.
let drawnInstance = null;
let hoveredHistoryRow = null;
let focusedHistoryRow = null;
let highlightedNode = null;

function status(message, error = false) {
    const target = document.getElementById('diagram-status');
    if (!target) return;
    target.textContent = message;
    target.classList.toggle('error', error);
}

function loadScript(src) {
    return new Promise((resolve, reject) => {
        const script = document.createElement('script');
        script.src = src;
        script.onload = () => resolve();
        script.onerror = () => reject(new Error(`Failed to load ${src}`));
        document.head.appendChild(script);
    });
}

function ensureLoaded() {
    if (window.cytoscape && window.cytoscapeDagre) return Promise.resolve();
    if (loading) return loading;

    // cytoscape-dagre registers itself in window.cytoscape, so the scripts load in order.
    loading = SCRIPT_URLS
        .reduce((chain, src) => chain.then(() => loadScript(src)), Promise.resolve())
        .catch(error => {
            loading = null;
            throw error;
        });
    return loading;
}

function cssVar(name, fallback) {
    const value = getComputedStyle(document.documentElement).getPropertyValue(name).trim();
    return value || fallback;
}

function buildStyle() {
    const c = {
        font: cssVar('--font-sans', 'sans-serif'),
        surface: cssVar('--surface', '#ffffff'),
        surface2: cssVar('--surface-2', '#fafaf8'),
        ink: cssVar('--ink', '#1a1a17'),
        muted: cssVar('--ink-muted', '#6b6b66'),
        border: cssVar('--border-strong', '#d4d4cf'),
        accent: cssVar('--accent', '#3b3a8c'),
        accentSoft: cssVar('--accent-soft', '#eeeefa'),
        ok: cssVar('--ok', '#0f7c4a'),
        okSoft: cssVar('--ok-soft', '#def4e5'),
        danger: cssVar('--danger', '#a8201a'),
        dangerSoft: cssVar('--danger-soft', '#fadcd9')
    };
    return [
        {
            selector: 'node',
            style: {
                'shape': 'round-rectangle',
                'label': 'data(label)',
                'width': 'data(width)',
                'height': 'data(height)',
                'background-color': c.surface2,
                'border-width': 1.5,
                'border-color': c.border,
                'color': c.ink,
                'font-family': c.font,
                'font-size': NODE_FONT_SIZE,
                'text-valign': 'center',
                'text-halign': 'center',
                'text-wrap': 'wrap',
                'text-overflow-wrap': 'anywhere',
                'text-max-width': `${NODE_TEXT_MAX_WIDTH}px`
            }
        },
        {selector: 'node.await', style: {'border-style': 'dashed'}},
        {selector: 'node.terminal', style: {'border-style': 'double', 'border-width': 4}},
        {
            selector: `#${START_NODE}`,
            style: {
                'shape': 'ellipse',
                'label': '',
                'width': 14,
                'height': 14,
                'border-width': 0,
                'background-color': c.ink
            }
        },
        {
            selector: 'edge',
            style: {
                'curve-style': 'bezier',
                'width': 1.5,
                'line-color': c.muted,
                'target-arrow-color': c.muted,
                'target-arrow-shape': 'triangle',
                'arrow-scale': 0.9,
                'control-point-step-size': 50
            }
        },
        {
            // A self-transition is drawn as a loop on the right side. Cytoscape puts the loop control points
            // at 1.4 × step size from the node centre, so the step size follows the node width:
            // a wide node would otherwise cover the loop.
            selector: 'edge:loop',
            style: {
                'loop-direction': '90deg',
                'loop-sweep': `-${LOOP_SWEEP_DEG}deg`,
                'control-point-step-size': edge => (edge.source().data('width') / 2 + LOOP_OUTSET)
                    / (1.4 * Math.cos(LOOP_SWEEP_DEG / 2 * Math.PI / 180))
            }
        },
        {
            selector: 'edge[label]',
            style: {
                'label': 'data(label)',
                'color': c.muted,
                'font-family': `${SYMBOL_FONT}, ${c.font}`,
                'font-size': EDGE_FONT_SIZE,
                'text-background-color': c.surface,
                'text-background-opacity': 1,
                'text-background-padding': '2px'
            }
        },
        {
            // Non-loop edges follow the route computed by dagre around the nodes.
            selector: 'edge:simple',
            style: {
                'curve-style': 'unbundled-bezier',
                'control-point-weights': edge => edge.scratch('controlPointWeights') || [0.5],
                'control-point-distances': edge => edge.scratch('controlPointDistances') || [0],
                'edge-distances': 'intersection'
            }
        },
        {
            selector: 'edge[label]:loop',
            style: {'text-margin-x': edge => textWidth(edge.data('label'), EDGE_FONT_SIZE) / 2 + 10}
        },
        {selector: 'edge.outside-diagram', style: {'line-style': 'dashed'}},
        {selector: 'node.visited', style: {'background-color': c.okSoft, 'border-color': c.ok}},
        {selector: 'edge.visited', style: {'width': 2.5, 'line-color': c.ok, 'target-arrow-color': c.ok}},
        {
            selector: 'node.current',
            style: {'background-color': c.accentSoft, 'border-color': c.accent, 'border-width': 3}
        },
        {selector: 'node.current.completed', style: {'background-color': c.okSoft, 'border-color': c.ok}},
        {selector: 'node.current.failed', style: {'background-color': c.dangerSoft, 'border-color': c.danger}},
        {selector: 'node.history-highlight', style: {
            'underlay-color': c.accent, 'underlay-opacity': 0.3, 'underlay-padding': 6,
            'underlay-shape': 'round-rectangle'
        }}
    ];
}

// Cytoscape no longer sizes nodes by label, so the size is measured from the text.
function textWidth(text, fontSize) {
    const context = document.createElement('canvas').getContext('2d');
    context.font = `${fontSize}px ${cssVar('--font-sans', 'sans-serif')}`;
    return context.measureText(text).width;
}

function nodeSize(label) {
    let width = 0;
    let lines = 0;
    label.split('\n').forEach(line => {
        const lineWidth = textWidth(line, NODE_FONT_SIZE);
        width = Math.max(width, lineWidth);
        lines += Math.max(1, Math.ceil(lineWidth / NODE_TEXT_MAX_WIDTH));
    });
    return {
        width: Math.min(width, NODE_TEXT_MAX_WIDTH) + NODE_PADDING * 2,
        height: lines * NODE_FONT_SIZE * 1.4 + NODE_PADDING * 2
    };
}

// Read the same state entries and route annotations the details history displays.
function readInstance(canvas) {
    const section = canvas.closest('.diagram-section');
    const data = section ? section.dataset : {};
    const rows = canvas.closest('#process-details-content')?.querySelectorAll('[data-history-state]') ?? [];
    return {
        history: Array.from(rows, row => ({
            state: row.dataset.historyState,
            enteredAt: row.querySelector('time').dateTime,
            outsideDiagram: row.dataset.outsideDiagram === 'true'
        })),
        current: data.current || '',
        status: (data.status || '').toLowerCase()
    };
}

function nodeTooltip(node, entries) {
    const lines = [node.id];
    const kind = KIND_NAMES[node.kind] || node.kind;
    lines.push(node.worker && node.kind !== 'TERMINAL' ? `${kind} · worker ${node.worker}` : kind);
    if (entries.length > 0) {
        const last = new Date(entries[entries.length - 1]);
        const lastText = Number.isNaN(last.getTime()) ? '' : `, last ${formatLocalDateTime(last)}`;
        lines.push(`Entered ${entries.length} ${entries.length === 1 ? 'time' : 'times'}${lastText}`);
    }
    return lines.join('\n');
}

function edgeLabel(edge) {
    if (!edge.label) return null;
    const icon = TRIGGER_ICONS[edge.trigger];
    return icon ? `${icon} ${edge.label}` : edge.label;
}

function pairKey(source, target) {
    return JSON.stringify([source, target]);
}

function buildElements(graph, instance) {
    const known = new Set(graph.nodes.map(node => node.id));
    const visited = new Set(instance.history.map(entry => entry.state));
    const visitedPairs = new Set();
    const outsideRoutes = new Map();
    for (let i = 1; i < instance.history.length; i++) {
        const source = instance.history[i - 1].state;
        const {state: target, outsideDiagram} = instance.history[i];
        if (!known.has(source) || !known.has(target)) continue;
        const key = pairKey(source, target);
        visitedPairs.add(key);
        if (outsideDiagram) outsideRoutes.set(key, {source, target});
    }

    const entries = new Map();
    instance.history.forEach(({state, enteredAt}) => {
        if (!entries.has(state)) entries.set(state, []);
        entries.get(state).push(enteredAt);
    });

    const elements = [{group: 'nodes', data: {id: START_NODE}}];
    graph.nodes.forEach(node => {
        const classes = [node.kind.toLowerCase()];
        if (visited.has(node.id)) classes.push('visited');
        if (node.id === instance.current) classes.push('current', instance.status);
        const nodeEntries = entries.get(node.id) || [];
        let label = node.label || node.id;
        if (nodeEntries.length > 1) label += `\n×${nodeEntries.length}`;
        elements.push({
            group: 'nodes',
            data: {id: node.id, label, tooltip: nodeTooltip(node, nodeEntries), ...nodeSize(label)},
            classes: classes.join(' ')
        });
    });

    elements.push({
        group: 'edges',
        data: {id: 'start-edge', source: START_NODE, target: graph.initialState},
        classes: instance.history.length > 0 ? 'visited' : ''
    });
    graph.edges.forEach((edge, index) => {
        const key = pairKey(edge.source, edge.target);
        const data = {id: `edge-${index}`, source: edge.source, target: edge.target};
        const label = edgeLabel(edge);
        if (label) data.label = label;
        const classes = [edge.trigger.toLowerCase()];
        if (visitedPairs.has(key)) classes.push('visited');
        elements.push({group: 'edges', data, classes: classes.join(' ')});
    });
    Array.from(outsideRoutes.values()).forEach(({source, target}, index) => {
        elements.push({
            group: 'edges',
            data: {id: `outside-route-${index}`, source, target},
            classes: 'outside-diagram visited'
        });
    });
    return elements;
}

async function fetchGraph(type) {
    const response = await fetch(`api/definitions/${encodeURIComponent(type)}/graph`, {
        headers: {'Accept': 'application/json'}
    });
    if (!response.ok) throw new Error(`${response.status} ${response.statusText}`);
    return response.json();
}

function graphFor(type) {
    if (!graphs.has(type)) {
        graphs.set(type, fetchGraph(type).catch(error => {
            graphs.delete(type);
            throw error;
        }));
    }
    return graphs.get(type);
}

function destroy() {
    highlightedNode = null;
    if (!cy) return;
    try {
        cy.destroy();
    } catch (_) {
        // Ignore stale instance cleanup failures.
    }
    cy = null;
    drawnInstance = null;
}

// A small diagram is not stretched over the canvas: its text stays close to the page text size.
function fit() {
    if (!cy) return;
    cy.resize();
    cy.fit(undefined, 30);
    if (cy.zoom() > MAX_FIT_ZOOM) {
        cy.zoom(MAX_FIT_ZOOM);
        cy.center();
    }
}

function currentNode() {
    const current = cy?.container().closest('.diagram-section')?.dataset.current;
    return current && cy.getElementById(current);
}

function updateFocusControl() {
    const control = document.querySelector('[data-diagram-control="focus-current"]');
    if (!control) return;
    control.disabled = !currentNode()?.isNode?.();
    control.title = control.disabled ? 'Current state is not available on the diagram' : 'Focus current state';
}

function focusCurrent() {
    const node = currentNode();
    if (!node?.isNode?.()) return;
    cy.resize();
    cy.zoom(Math.max(cy.zoom(), Math.min(MIN_FOCUS_ZOOM, cy.maxZoom())));
    cy.center(node);
}

function updateHistoryHighlight() {
    highlightedNode?.removeClass('history-highlight');
    const row = hoveredHistoryRow || focusedHistoryRow;
    highlightedNode = row?.isConnected && cy ? cy.getElementById(row.dataset.historyState) : null;
    highlightedNode?.addClass('history-highlight');
}

function clearHistoryHighlight() {
    hoveredHistoryRow = null;
    focusedHistoryRow = null;
    updateHistoryHighlight();
}

function handleHistoryPointer(event) {
    const row = closest(event, '[data-history-state]');
    if (!row || row.contains(event.relatedTarget)) return;
    hoveredHistoryRow = event.type === 'pointerover' ? row : null;
    updateHistoryHighlight();
}

function handleHistoryFocus(event) {
    const row = closest(event, '[data-history-state]');
    if (!row || row.contains(event.relatedTarget)) return;
    focusedHistoryRow = event.type === 'focusin' ? row : null;
    updateHistoryHighlight();
}

function stepZoom(factor, renderedPosition) {
    if (!cy) return;
    const container = cy.container();
    cy.zoom({
        level: cy.zoom() * factor,
        renderedPosition: renderedPosition || {x: container.clientWidth / 2, y: container.clientHeight / 2}
    });
}

// Plain wheel scrolls the page; Ctrl/Cmd + wheel (and trackpad pinch) zooms the diagram.
function bindWheelZoom(canvas) {
    if (wheelBound.has(canvas)) return;
    wheelBound.add(canvas);
    canvas.addEventListener('wheel', event => {
        if (!cy || !(event.ctrlKey || event.metaKey)) return;
        event.preventDefault();
        const rect = canvas.getBoundingClientRect();
        stepZoom(Math.pow(1.002, -event.deltaY), {x: event.clientX - rect.left, y: event.clientY - rect.top});
    }, {passive: false});
}

function toggleFullscreen(control) {
    const shell = control.closest('.diagram-canvas-shell');
    if (!shell || !shell.requestFullscreen) return;
    if (document.fullscreenElement) {
        document.exitFullscreen();
    } else {
        shell.requestFullscreen().catch(() => status('Full screen is not available', true));
    }
}

function handleFullscreenChange() {
    requestAnimationFrame(fit);
}


// A given viewport (zoom and pan) is restored instead of fitting the diagram to the canvas.
async function render(viewport) {
    const canvas = document.getElementById('diagram-canvas');
    // The dashboard dialog canvas gets its type only when the dialog opens.
    if (!canvas || !canvas.dataset.diagramType || canvas.offsetParent === null) return;
    const type = canvas.dataset.diagramType;
    const sequence = ++renderSequence;
    const isCurrent = () => sequence === renderSequence && canvas.isConnected
        && canvas.dataset.diagramType === type && canvas.offsetParent !== null;

    try {
        await ensureLoaded();
    } catch (_) {
        if (isCurrent()) status('Could not load diagram library', true);
        return;
    }
    // The canvas does not redraw when a font arrives later, so the symbol font is loaded up front.
    await document.fonts.load(`${EDGE_FONT_SIZE}px ${SYMBOL_FONT}`, '✉').catch(() => {});

    try {
        const graph = await graphFor(type);
        if (!isCurrent()) return;
        const instance = readInstance(canvas);
        destroy();
        cy = window.cytoscape({
            container: canvas,
            elements: buildElements(graph, instance),
            style: buildStyle(),
            minZoom: 0.2,
            maxZoom: 3,
            userZoomingEnabled: false,
            autoungrabify: true,
            boxSelectionEnabled: false
        });
        cy.layout({
            name: 'dagre',
            rankDir: 'TB',
            nodeSep: 50,
            rankSep: 28,
            edgeSep: 24,
            fit: false,
            // A labelled edge spans two ranks so its label gets an empty rank in the middle.
            minLen: edge => edge.data('label') ? 2 : 1,
            useDagreEdgeControlPoints: true
        }).run();
        if (viewport) {
            cy.viewport(viewport);
        } else {
            fit();
        }
        drawnInstance = JSON.stringify(instance);
        bindWheelZoom(canvas);
        cy.on('mouseover', 'node', event => {
            if (event.target.id() !== START_NODE) canvas.title = event.target.data('tooltip');
        });
        cy.on('mouseout', 'node', () => {
            canvas.title = '';
        });
        status('');
        updateFocusControl();
        updateHistoryHighlight();
    } catch (_) {
        if (isCurrent()) {
            status('No process diagram available', true);
            updateFocusControl();
        }
    }
}

function handleControlClick(event) {
    const control = closest(event, '[data-diagram-control]');
    if (!control) return false;

    const action = control.dataset.diagramControl;
    if (action === 'zoom-in') {
        stepZoom(1.2);
    } else if (action === 'zoom-out') {
        stepZoom(1 / 1.2);
    } else if (action === 'fit') {
        fit();
    } else if (action === 'focus-current') {
        focusCurrent();
    } else if (action === 'fullscreen') {
        toggleFullscreen(control);
    }
    return true;
}

function handleDialogClick(event) {
    const trigger = closest(event, '[data-diagram-open]');
    if (!trigger) return false;

    const type = trigger.dataset.diagramType;
    const canvas = document.getElementById('diagram-canvas');
    const titleEl = document.getElementById('diagram-dialog-title');
    if (canvas) canvas.dataset.diagramType = type;
    if (titleEl) titleEl.textContent = `Diagram — ${type}`;
    // The diagram of the previously opened type is not shown while the new one loads.
    destroy();
    status('Loading');
    openDialog('diagram-dialog');
    requestAnimationFrame(() => render());
    return true;
}

// The canvas survives a process card redraw (hx-preserve). The diagram is rebuilt only when the instance
// changed, keeps the zoom and position the user chose, and stays on screen until the new one is ready.
function handleAfterSwap(event) {
    const canvas = event.target.querySelector && event.target.querySelector('#diagram-canvas');
    if (!canvas) return;
    clearHistoryHighlight();
    updateFocusControl();
    if (cy && drawnInstance === JSON.stringify(readInstance(canvas))) return;
    render(cy ? {zoom: cy.zoom(), pan: cy.pan()} : null);
}

function watchTheme() {
    new MutationObserver(() => {
        if (cy) cy.style(buildStyle());
    }).observe(document.documentElement, {attributes: true, attributeFilter: ['data-theme']});
}

// Diagram interactions belong only to pages with a diagram canvas.
document.body.addEventListener('click', event => {
    if (!handleControlClick(event)) handleDialogClick(event);
});
document.body.addEventListener('htmx:afterSwap', handleAfterSwap);
document.body.addEventListener('pointerover', handleHistoryPointer);
document.body.addEventListener('pointerout', handleHistoryPointer);
document.body.addEventListener('focusin', handleHistoryFocus);
document.body.addEventListener('focusout', handleHistoryFocus);
document.body.addEventListener('change', event => {
    if (event.target.name === 'data-tab') clearHistoryHighlight();
});
document.addEventListener('fullscreenchange', handleFullscreenChange);
watchTheme();
render();
