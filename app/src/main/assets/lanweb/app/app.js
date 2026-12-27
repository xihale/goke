'use strict';

/* ==========================================================================
   Goke (工课) LAN Web Desktop Workbench — Vanilla ES6+, Strict CSP
   Strict CSP compliant: DOM node construction only, CSS classes only, zero CDN
   ========================================================================== */

(() => {
  // Namespace retrieved from inline <svg> probe so zero external URL literals exist
  const SVG_NS = document.getElementById('svg-ns-probe').namespaceURI;

  const STORAGE = {
    token: 'goke_lan_token',
    theme: 'goke_lan_theme',
    shortcutsEnabled: 'goke_lan_shortcuts',
    wage: 'goke_ws_wage',
    onePeriodOneHour: 'goke_ws_1p1h',
    taskViewMode: 'goke_lan_task_view_mode',
  };

  function readLocalStorage(key, fallback = null) {
    try {
      const value = localStorage.getItem(key);
      return value === null ? fallback : value;
    } catch {
      return fallback;
    }
  }

  function writeLocalStorage(key, value) {
    try {
      localStorage.setItem(key, value);
    } catch {
      // Restricted browser storage mode: keep working with in-memory state
    }
  }

  const DAY_NAMES = ['', '周一', '周二', '周三', '周四', '周五', '周六', '周日'];
  const COLOR_NAMES = ['天青', '薄荷', '鸢尾', '麦穗', '蜜桃', '鼠尾草', '蔷薇', '雾蓝'];
  const REMIND_PRESETS = [5, 10, 15, 30, 60];
  const DEFAULT_FETCH_TIMEOUT_MS = 8000;
  const HEALTHY_POLL_MS = 25000;
  const IDLE_SYNC_BACKOFF_MS = [HEALTHY_POLL_MS, 45000, 75000, 120000];
  const MCP_POLL_MS = 15000;
  const IDLE_MCP_BACKOFF_MS = [MCP_POLL_MS, 30000, 60000, 120000];
  const OFFLINE_BACKOFF_MS = [5000, 10000, 20000, 40000, 60000];

  const PRIORITY_META = {
    1: { short: '低', label: '低优先级' },
    2: { short: '中', label: '中优先级' },
    3: { short: '高', label: '高优先级' },
  };

  const GDUT_PERIODS = [
    { index: 1, start: '08:30', end: '09:15' },
    { index: 2, start: '09:20', end: '10:05' },
    { index: 3, start: '10:25', end: '11:10' },
    { index: 4, start: '11:15', end: '12:00' },
    { index: 5, start: '13:50', end: '14:35' },
    { index: 6, start: '14:40', end: '15:25' },
    { index: 7, start: '15:30', end: '16:15' },
    { index: 8, start: '16:30', end: '17:15' },
    { index: 9, start: '17:20', end: '18:05' },
    { index: 10, start: '18:30', end: '19:15' },
    { index: 11, start: '19:20', end: '20:05' },
    { index: 12, start: '20:10', end: '20:55' },
  ];

  // Crisp 24x24 SVG icon paths (local only)
  const ICON_PATHS = {
    today: 'M19 4h-1V2h-2v2H8V2H6v2H5a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h14a2 2 0 0 0 2-2V6a2 2 0 0 0-2-2Zm0 16H5V10h14v10Zm0-12H5V6h14v2Zm-7 4h5v5h-5v-5Z',
    timetable: 'M3 5a2 2 0 0 1 2-2h14a2 2 0 0 1 2 2v14a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V5Zm2 4v10h4V9H5Zm6 0v10h2V9h-2Zm4 0v10h4V9h-4Zm4-4H5v2h14V5Z',
    tasks: 'M4 6h2v2H4V6Zm4 0h12v2H8V6ZM4 11h2v2H4v-2Zm4 0h12v2H8v-2ZM4 16h2v2H4v-2Zm4 0h12v2H8v-2Z',
    workstudy: 'M20 6h-4V4a2 2 0 0 0-2-2h-4a2 2 0 0 0-2 2v2H4a2 2 0 0 0-2 2v11a2 2 0 0 0 2 2h16a2 2 0 0 0 2-2V8a2 2 0 0 0-2-2Zm-10-2h4v2h-4V4Zm10 15H4V8h16v11Z',
    mcp: 'M12 2a3 3 0 0 1 2.83 4H17a3 3 0 1 1 0 2h-2.17a3 3 0 0 1-1.83 1.83V14a3 3 0 1 1-2 0V9.83A3 3 0 0 1 9.17 8H7a3 3 0 1 1 0-2h2.17A3 3 0 0 1 12 2Z',
    theme: 'M12 3a9 9 0 1 0 9 9c0-.46-.04-.92-.1-1.36a5.39 5.39 0 0 1-4.4 2.26 5.4 5.4 0 0 1-5.4-5.4c0-1.81.89-3.42 2.26-4.4-.44-.06-.9-.1-1.36-.1Z',
    logout: 'M17 7l-1.41 1.41L18.17 11H8v2h10.17l-2.58 2.58L17 17l5-5-5-5ZM4 5h8V3H4a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h8v-2H4V5Z',
    left: 'M15.41 7.41 14 6l-6 6 6 6 1.41-1.41L10.83 12l4.58-4.59Z',
    right: 'M10 6 8.59 7.41 13.17 12l-4.58 4.59L10 18l6-6-6-6Z',
    chevronDown: 'M7.41 8.59 12 13.17l4.59-4.58L18 10l-6 6-6-6 1.41-1.41Z',
    search: 'M15.5 14h-.79l-.28-.27A6.47 6.47 0 0 0 16 9.5 6.5 6.5 0 1 0 9.5 16c1.61 0 3.09-.59 4.23-1.57l.27.28v.79l5 4.99L20.49 19l-4.99-5Zm-6 0A4.5 4.5 0 1 1 14 9.5 4.5 4.5 0 0 1 9.5 14Z',
    bell: 'M12 22a2 2 0 0 0 2-2h-4a2 2 0 0 0 2 2Zm6-6v-5c0-3.07-1.64-5.64-4.5-6.32V4a1.5 1.5 0 0 0-3 0v.68C7.63 5.36 6 7.92 6 11v5l-2 2v1h16v-1l-2-2Z',
    parcel: 'M20 8h-3V4H3a2 2 0 0 0-2 2v11h2a3 3 0 0 0 6 0h6a3 3 0 0 0 6 0h2v-5l-3-4ZM6 18.5A1.5 1.5 0 1 1 7.5 17 1.5 1.5 0 0 1 6 18.5Zm13.5-9 1.96 2.5H17V9.5h2.5Zm-1.5 9a1.5 1.5 0 1 1 1.5-1.5 1.5 1.5 0 0 1-1.5 1.5Z',
    check: 'M9 16.17 4.83 12l-1.42 1.41L9 19 21 7l-1.41-1.41L9 16.17Z',
    close: 'M18.3 5.71 12 12l6.3 6.29-1.41 1.42L10.59 13.4 4.29 19.71 2.88 18.3 9.17 12 2.88 5.71 4.29 4.29l6.3 6.3 6.29-6.3 1.42 1.42Z',
    copy: 'M16 1H4a2 2 0 0 0-2 2v14h2V3h12V1Zm3 4H8a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h11a2 2 0 0 0 2-2V7a2 2 0 0 0-2-2Zm0 16H8V7h11v14Z',
    sync: 'M12 4V1L8 5l4 4V6a6 6 0 1 1-6 6H4a8 8 0 1 0 8-8Z',
    plus: 'M19 13h-6v6h-2v-6H5v-2h6V5h2v6h6v2Z',
    trash: 'M6 19a2 2 0 0 0 2 2h8a2 2 0 0 0 2-2V7H6v12ZM19 4h-3.5l-1-1h-5l-1 1H5v2h14V4Z',
    attach: 'M16.5 6v11.5a4 4 0 0 1-8 0V5a2.5 2.5 0 0 1 5 0v10.5a1 1 0 0 1-2 0V6H10v9.5a2.5 2.5 0 0 0 5 0V5a4 4 0 0 0-8 0v12.5a5.5 5.5 0 0 0 11 0V6h-1.5Z',
    exam: 'M19 3H5a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h14a2 2 0 0 0 2-2V5a2 2 0 0 0-2-2Zm-7 14H7v-2h5v2Zm5-4H7v-2h10v2Zm0-4H7V7h10v2Z',
    help: 'M12 2a10 10 0 1 0 0 20 10 10 0 0 0 0-20Zm0 18a8 8 0 1 1 0-16 8 8 0 0 1 0 16Zm-1-5h2v2h-2v-2Zm1-9a3 3 0 0 0-3 3h2a1 1 0 1 1 2 0c0 1-1.5 1.25-1.5 3h2c0-1.1 1.5-1.5 1.5-3a3 3 0 0 0-3-3Z',
    alert: 'M12 2a10 10 0 1 0 0 20 10 10 0 0 0 0-20Zm1 15h-2v-2h2v2Zm0-4h-2V7h2v6Z',
    flag: 'M14.4 6 14 4H5v17h2v-7h5.6l.4 2h7V6h-5.6Z',
    calendar: 'M19 4h-1V2h-2v2H8V2H6v2H5a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h14a2 2 0 0 0 2-2V6a2 2 0 0 0-2-2Zm0 16H5V10h14v10Zm0-12H5V6h14v2Z',
    repeat: 'M7 7h10v3l4-4-4-4v3H5v6h2V7Zm10 10H7v-3l-4 4 4 4v-3h12v-6h-2v4Z',
    enter: 'M19 7v4H5.83l3.58-3.59L8 6l-6 6 6 6 1.41-1.41L5.83 13H21V7h-2Z',
    drop: 'M12 2a10 10 0 1 0 0 20 10 10 0 0 0 0-20ZM4 12a8 8 0 0 1 12.9-6.32L5.68 16.9A7.96 7.96 0 0 1 4 12Zm8 8a7.96 7.96 0 0 1-4.9-1.68L18.32 7.1A8 8 0 0 1 12 20Z',
    list: 'M3 13h2v-2H3v2Zm0 4h2v-2H3v2Zm0-8h2V7H3v2Zm4 4h14v-2H7v2Zm0 4h14v-2H7v2ZM7 7v2h14V7H7Z',
    play: 'M8 5v14l11-7L8 5Z',
    pause: 'M6 19h4V5H6v14Zm8-14v14h4V5h-4Z',
    stop: 'M6 6h12v12H6V6Z',
    timer: 'M15 1H9v2h6V1Zm-4 13h2V8h-2v6Zm8.03-6.61 1.42-1.42a9.9 9.9 0 0 0-1.41-1.41l-1.42 1.42A8.96 8.96 0 0 0 12 4a9 9 0 1 0 9 9c0-2.12-.74-4.07-1.97-5.61ZM12 20a7 7 0 1 1 0-14 7 7 0 0 1 0 14Z',
    chart: 'M5 9.2h3V19H5V9.2ZM10.6 5h2.8v14h-2.8V5Zm5.6 8H19v6h-2.8v-6Z',
  };

  const SHORTCUT_ITEMS = [
    ['打开全局搜索命令面板', '⌘K / Ctrl+K', 'nav'],
    ['切换视图（今日 / 课表 / 任务 / 勤工 / MCP）', '1 – 5', 'nav'],
    ['新建课程 / 待办 / 排班', 'N', 'char'],
    ['新建日程（课表 / 今日 / 任务）', 'E', 'char'],
    ['搜索任务与快递', '/', 'char'],
    ['切换上一周 / 下一周，或上一月 / 下一月', '[ / ]', 'char'],
    ['多选任务 / 连选范围', 'Ctrl/Shift + 点击 / ↑↓', 'nav'],
    ['打开 / 关闭快捷键帮助', '?', 'help'],
    ['关闭浮层、取消多选或关闭检查器', 'Esc', 'escape'],
  ];

  const VIEW_SHORTCUT_MAP = {
    1: 'today',
    2: 'timetable',
    3: 'tasks',
    4: 'workstudy',
    5: 'mcp',
  };

  const VIEW_LABELS = {
    today: '今日',
    timetable: '周课表',
    tasks: '任务与快递',
    workstudy: '勤工助学',
    mcp: '连接与 MCP',
  };

  function readSavedHourlyWage() {
    const raw = readLocalStorage(STORAGE.wage);
    if (raw === null || raw.trim() === '') return null;
    const parsed = Number(raw);
    return Number.isFinite(parsed) && parsed >= 0 ? parsed : null;
  }

  function readSavedOnePeriodOneHour() {
    const raw = readLocalStorage(STORAGE.onePeriodOneHour);
    if (raw === 'true') return true;
    if (raw === 'false') return false;
    return null;
  }

  const savedHourlyWage = readSavedHourlyWage();
  const savedOnePeriodOneHour = readSavedOnePeriodOneHour();

  /* ==================== Application State ==================== */
  const state = {
    token: sessionStorage.getItem(STORAGE.token) || '',
    user: null,
    cursor: 0,
    lastSyncAt: null,
    syncStatus: 'idle', // idle | syncing | reconnecting | offline | error
    connectionState: 'online', // online | reconnecting | offline | expired
    connectionError: '',
    consecutivePollFailures: 0,
    idleSyncPollStep: 0,
    idleMcpPollStep: 0,
    pullInFlight: false,
    pollingActive: false,
    gateHostStatus: 'connecting', // connecting | connected | offline
    theme: readLocalStorage(STORAGE.theme, 'system') || 'system',
    shortcutsEnabled: readLocalStorage(STORAGE.shortcutsEnabled) !== 'false',

    // Data maps keyed by record id
    semesters: new Map(),
    courses: new Map(),
    courseExceptions: new Map(),
    events: new Map(),
    tasks: new Map(),
    taskLists: new Map(),
    focusSessions: new Map(),
    parcelHighlights: {},
    parcelHighlightsRev: '',
    serverWorkStudy: null,
    workStudyRev: '',
    subscribedEvents: [],
    subscribedEventsRev: '',
    wsWageTouched: savedHourlyWage !== null,
    wsOnePeriodOneHourTouched: savedOnePeriodOneHour !== null,

    // UI State
    view: 'timetable', // today | timetable | tasks | workstudy | mcp
    selectedSemesterId: null,
    currentWeek: 1,
    reauthPreserveWeek: false,
    timetableFilter: 'all', // all | NORMAL | EXAM | SHIFT
    taskFilter: 'all', // all | today | parcel | exam | dropped | done
    taskListFilter: '', // '' | taskList.id
    taskSearch: '',
    taskViewMode: readLocalStorage(STORAGE.taskViewMode, 'list') === 'matrix' ? 'matrix' : 'list', // list | matrix
    matrixAddingQuadrant: null, // null | 'Q1' | 'Q2' | 'Q3' | 'Q4'
    matrixOpenMoveMenuTaskId: null,
    workStudyMonth: currentYearMonth(),
    hourlyWage: savedHourlyWage !== null ? savedHourlyWage : 25,
    onePeriodOneHour: savedOnePeriodOneHour !== null ? savedOnePeriodOneHour : false,

    // Inspector & Overlay state
    inspector: null, // null | { kind: 'course'|'task'|'event', id: string|null, draft: object, baseline: string, remoteBaseline: string|null, pendingAction: object|null, remoteNotice: string|null, subtaskDraftText: string, confirmDelete?: boolean }
    weekPopoverOpen: false,
    createMenuOpen: false,
    shortcutHelpOpen: false,
    commandPalette: null, // null | { query: string, category: 'all'|'courses'|'todos'|'events'|'exams', activeIndex: number }
    cancelledModal: null, // null | { mode: 'week' } | { mode: 'ghost', courseId: string, week: number }
    slotPickerModal: null, // null | { dayOfWeek: number, startPeriod: number, endPeriod: number, entries: Array }
    timetableMaxLanes: 3,
    batchPreview: null, // null | { rawText: string, items: array, options: object, offline: boolean, submitting: boolean }
    focusModal: null, // null | { tab: 'timer'|'stats', taskId: string|null, switchPromptTaskId: string|null }
    focusTimer: null, // null | { taskId, courseId, mode, phase, workMinutes, breakMinutes, startedAtMs, pausedAtMs, accumulatedPausedMs, completedBanner }
    focusConfig: { mode: 'POMODORO', workMinutes: 25, breakMinutes: 5 },
    focusTickTimer: null,

    // NLP Quick-Add, Overdue Triage & Multi-Select state
    quickAdd: {
      text: '',
      ignoredTokens: [],
      parsed: null,
      offline: false,
      reqSeq: 0,
      debounceTimer: null,
    },
    overdueTriageExpanded: false,
    selectedTaskIds: new Set(),
    lastSelectedTaskId: null,
    bulkPopover: null, // null | 'reschedule' | 'list' | 'priority' | 'delete'
    visibleTaskIds: [],

    // IME & deferred background render state
    isComposing: false,
    pendingTopbarRefresh: false,
    pendingMainStageRefresh: false,

    // In-memory desktop undo stack (session-only)
    undoStack: [],
    undoInFlight: false,
    confirmDialog: null,

    // MCP Hub state
    mcpStatus: null,
    mcpLoading: false,
    mcpError: '',

    // Lockout timer
    lockoutUntil: 0,
    lockoutTimer: null,
    pollTimer: null,
    mcpPollTimer: null,
  };

  /* ==================== DOM Helpers (Safe DOM API) ==================== */
  function el(tag, attrs, ...children) {
    const node = document.createElement(tag);
    if (attrs) {
      for (const [k, v] of Object.entries(attrs)) {
        if (v === null || v === undefined || v === false) continue;
        if (k === 'className') node.className = v;
        else if (k === 'text') node.textContent = String(v);
        else if (k === 'dataset') {
          for (const [dk, dv] of Object.entries(v)) {
            if (dv !== null && dv !== undefined) node.dataset[dk] = String(dv);
          }
        } else if (k.startsWith('on') && typeof v === 'function') {
          node.addEventListener(k.slice(2).toLowerCase(), v);
        } else if (k in node && (k === 'value' || k === 'checked' || k === 'disabled' || k === 'selected' || k === 'type' || k === 'placeholder')) {
          node[k] = v;
        } else {
          node.setAttribute(k, v === true ? '' : String(v));
        }
      }
    }
    for (const child of children) {
      if (child === null || child === undefined || child === false) continue;
      if (Array.isArray(child)) {
        for (const c of child) {
          if (c !== null && c !== undefined && c !== false) {
            node.appendChild(typeof c === 'string' ? document.createTextNode(c) : c);
          }
        }
      } else {
        node.appendChild(typeof child === 'string' ? document.createTextNode(child) : child);
      }
    }
    return node;
  }

  function renderLabeledField(id, labelText, control, errorEl = null) {
    control.id = id;
    return el(
      'div',
      { className: 'field' },
      el('label', { className: 'label-md text-muted', for: id, text: labelText }),
      control,
      errorEl,
    );
  }

  function renderToggleButton(attrs, pressed, ...children) {
    const isPressed = Boolean(pressed);
    const baseClass = attrs && attrs.className ? `${attrs.className} ` : '';
    const merged = Object.assign({}, attrs, {
      type: (attrs && attrs.type) || 'button',
      className: `${baseClass}${isPressed ? 'is-active' : ''}`.trim(),
      'aria-pressed': String(isPressed),
    });
    if (attrs && attrs.focusKey != null) {
      merged.dataset = Object.assign({}, attrs.dataset, { focusKey: String(attrs.focusKey) });
      delete merged.focusKey;
    }
    return el('button', merged, ...children);
  }

  function renderSegmentedControl({
    ariaLabel,
    options,
    activeValue,
    onSelect,
    layout = 'pill',
    surface = 'high',
    optionDataset,
    focusKeyPrefix,
    optionFocusKey,
  }) {
    const groupClasses = ['seg-group', `seg-group--${layout}`];
    if (surface === 'surface') groupClasses.push('seg-group--surface');
    return el(
      'div',
      { className: groupClasses.join(' '), role: 'group', 'aria-label': ariaLabel },
      options.map((opt) => {
        const value = Array.isArray(opt) ? opt[0] : opt.value;
        const label = Array.isArray(opt) ? opt[1] : opt.label;
        const dataset = Array.isArray(opt)
          ? (typeof optionDataset === 'function' ? optionDataset(value) : undefined)
          : opt.dataset || (typeof optionDataset === 'function' ? optionDataset(value) : undefined);
        const focusKey = !Array.isArray(opt) && opt.focusKey != null
          ? opt.focusKey
          : typeof optionFocusKey === 'function'
            ? optionFocusKey(value, opt)
            : focusKeyPrefix
              ? `${focusKeyPrefix}-${value}`
              : undefined;
        const btnAttrs = {
          className: 'seg-option',
          text: label,
          onClick: () => onSelect(value),
        };
        if (dataset) btnAttrs.dataset = dataset;
        if (focusKey != null) btnAttrs.focusKey = focusKey;
        return renderToggleButton(btnAttrs, activeValue === value);
      }),
    );
  }

  function renderPriorityIndicator(priority) {
    const meta = PRIORITY_META[priority];
    if (!meta) return null;
    return el(
      'span',
      { className: 'badge badge--compact', dataset: { priority } },
      el('span', { className: 'priority-dot', dataset: { priority }, 'aria-hidden': 'true' }),
      el('span', { className: 'priority-label', 'aria-hidden': 'true', text: meta.short }),
      el('span', { className: 'sr-only', text: meta.label }),
    );
  }

  function icon(name, sizeClass = 'ic-18', srLabel = '') {
    const svg = document.createElementNS(SVG_NS, 'svg');
    svg.setAttribute('viewBox', '0 0 24 24');
    svg.setAttribute('aria-hidden', 'true');
    svg.setAttribute('class', `ic ${sizeClass}`);
    const path = document.createElementNS(SVG_NS, 'path');
    path.setAttribute('d', ICON_PATHS[name] || ICON_PATHS.tasks);
    svg.appendChild(path);
    const label = typeof srLabel === 'string' ? srLabel.trim() : '';
    if (label) {
      return el('span', { className: 'ic-wrap' }, svg, el('span', { className: 'sr-only', text: label }));
    }
    return svg;
  }

  function renderIconButton({
    iconName,
    sizeClass = 'ic-16',
    ariaLabel,
    title,
    className = 'icon-btn',
    onClick,
    dataset,
    attrs,
  }) {
    const label = typeof ariaLabel === 'string' ? ariaLabel.trim() : '';
    if (!label) {
      throw new Error('renderIconButton requires a non-empty ariaLabel');
    }
    const merged = Object.assign({}, attrs, {
      type: 'button',
      className,
      'aria-label': label,
      onClick,
    });
    if (title) merged.title = title;
    if (dataset) merged.dataset = dataset;
    return el('button', merged, icon(iconName, sizeClass));
  }

  function formatSubtaskToggleLabel(title) {
    const text = typeof title === 'string' ? title.trim() : '';
    return text ? `切换子任务完成：${text}` : '切换子任务完成';
  }

  function formatTimetableBlockAriaLabel({
    visibleParts = [],
    dayLabel = '',
    periodLabel = '',
    extraLabels = [],
  } = {}) {
    const normalize = (value) => (typeof value === 'string' ? value.trim() : '');
    const visiblePrefix = (Array.isArray(visibleParts) ? visibleParts : [])
      .map(normalize)
      .filter(Boolean)
      .join(' ');
    const contextParts = [
      dayLabel,
      periodLabel,
      ...(Array.isArray(extraLabels) ? extraLabels : []),
    ]
      .map(normalize)
      .filter(Boolean);
    return [visiblePrefix, ...contextParts].filter(Boolean).join(' · ');
  }

  function renderSubtaskToggleButton({ title, done, onClick, dataset }) {
    const isDone = Boolean(done);
    const attrs = {
      type: 'button',
      className: `mint-check${isDone ? ' is-checked' : ''}`,
      'aria-pressed': String(isDone),
      'aria-label': formatSubtaskToggleLabel(title),
      onClick,
    };
    if (dataset) attrs.dataset = dataset;
    return el(
      'button',
      attrs,
      isDone ? icon('check', 'ic-14') : null,
    );
  }

  function svgEl(tag, attrs, ...children) {
    const node = document.createElementNS(SVG_NS, tag);
    if (attrs) {
      for (const [k, v] of Object.entries(attrs)) {
        if (v === null || v === undefined || v === false) continue;
        if (k === 'text') node.textContent = String(v);
        else node.setAttribute(k, String(v));
      }
    }
    for (const child of children) {
      if (child === null || child === undefined || child === false) continue;
      if (Array.isArray(child)) {
        for (const c of child) {
          if (c) node.appendChild(c);
        }
      } else {
        node.appendChild(child);
      }
    }
    return node;
  }

  /* ==================== WeekTrackMath & Continuous Track Controls ==================== */
  const WeekTrackMath = {
    weeksToSegments(weeks) {
      const sorted = Array.from(weeks).sort((a, b) => a - b);
      if (sorted.length === 0) return [];
      const result = [];
      let start = sorted[0];
      let end = start;
      for (let i = 1; i < sorted.length; i += 1) {
        const cur = sorted[i];
        if (cur === end + 1) {
          end = cur;
        } else {
          result.push([start, end]);
          start = cur;
          end = cur;
        }
      }
      result.push([start, end]);
      return result;
    },

    formatWeekSet(weeks) {
      const segs = WeekTrackMath.weeksToSegments(weeks);
      if (segs.length === 0) return '';
      return segs
        .map(([s, e]) => {
          if (s === e) return String(s);
          if (e === s + 1) return `${s},${e}`;
          return `${s}-${e}`;
        })
        .join(',');
    },

    toggleWeekPoint(weeks, week) {
      const next = new Set(weeks);
      if (next.has(week)) next.delete(week);
      else next.add(week);
      return next;
    },

    applyDragRange(baseWeeks, startWeek, endWeek, adding) {
      const next = new Set(baseWeeks);
      const lo = Math.min(startWeek, endWeek);
      const hi = Math.max(startWeek, endWeek);
      for (let w = lo; w <= hi; w += 1) {
        if (adding) next.add(w);
        else next.delete(w);
      }
      return next;
    },

    adjustSegmentEndpoint(weeks, segment, draggingStart, targetWeek) {
      const [segStart, segEnd] = segment;
      const next = new Set(weeks);
      for (let w = segStart; w <= segEnd; w += 1) next.delete(w);
      const newStart = draggingStart ? Math.min(targetWeek, segEnd) : segStart;
      const newEnd = draggingStart ? segEnd : Math.max(targetWeek, segStart);
      for (let w = newStart; w <= newEnd; w += 1) next.add(w);
      return next;
    },

    weekToXFloat(week, trackStartX, trackEndX, minWeek, maxWeek) {
      if (minWeek >= maxWeek) return (trackStartX + trackEndX) * 0.5;
      const fraction = (week - minWeek) / (maxWeek - minWeek);
      return trackStartX + fraction * (trackEndX - trackStartX);
    },

    xToWeekFloat(x, trackStartX, trackEndX, minWeek, maxWeek) {
      if (minWeek >= maxWeek || trackEndX <= trackStartX) return minWeek;
      const fraction = Math.min(Math.max((x - trackStartX) / (trackEndX - trackStartX), 0), 1);
      return minWeek + fraction * (maxWeek - minWeek);
    },

    applyMagneticDetent(rawWeek, minWeek, maxWeek, strength = 0.28) {
      if (minWeek >= maxWeek) return minWeek;
      const clamped = Math.min(Math.max(rawWeek, minWeek), maxWeek);
      const nearest = Math.min(Math.max(Math.round(clamped), minWeek), maxWeek);
      const delta = clamped - nearest;
      return nearest + delta - strength * (Math.sin(2 * Math.PI * delta) / (2 * Math.PI));
    },

    rubberBandOffset(x, minX, maxX, maxOvershoot) {
      if (maxOvershoot <= 0) return 0;
      const lo = Math.min(minX, maxX);
      const hi = Math.max(minX, maxX);
      if (x < lo) {
        const over = lo - x;
        return -maxOvershoot * (1 - Math.exp(-over / (maxOvershoot * 3)));
      }
      if (x > hi) {
        const over = x - hi;
        return maxOvershoot * (1 - Math.exp(-over / (maxOvershoot * 3)));
      }
      return 0;
    },

    weekToX(week, trackStartX, trackEndX, minWeek, maxWeek) {
      return WeekTrackMath.weekToXFloat(week, trackStartX, trackEndX, minWeek, maxWeek);
    },

    xToWeek(x, trackStartX, trackEndX, minWeek, maxWeek) {
      if (minWeek >= maxWeek || trackEndX <= trackStartX) return minWeek;
      const fraction = Math.min(Math.max((x - trackStartX) / (trackEndX - trackStartX), 0), 1);
      return minWeek + Math.round(fraction * (maxWeek - minWeek));
    },

    hitTestEndpoint(x, segments, trackStartX, trackEndX, minWeek, maxWeek, hitRadius) {
      let best = null;
      let bestDist = hitRadius;
      for (const seg of segments) {
        const [segStart, segEnd] = seg;
        if (segStart >= segEnd) continue;
        if (segStart >= minWeek && segStart <= maxWeek) {
          const sx = WeekTrackMath.weekToX(segStart, trackStartX, trackEndX, minWeek, maxWeek);
          const d = Math.abs(x - sx);
          if (d <= bestDist) {
            bestDist = d;
            best = { segment: seg, isStart: true };
          }
        }
        if (segEnd >= minWeek && segEnd <= maxWeek) {
          const ex = WeekTrackMath.weekToX(segEnd, trackStartX, trackEndX, minWeek, maxWeek);
          const d = Math.abs(x - ex);
          if (d <= bestDist) {
            bestDist = d;
            best = { segment: seg, isStart: false };
          }
        }
      }
      return best;
    },
  };

  function setsEqual(setA, arrOrSetB) {
    const setB = arrOrSetB instanceof Set ? arrOrSetB : new Set(arrOrSetB);
    if (setA.size !== setB.size) return false;
    for (const v of setA) {
      if (!setB.has(v)) return false;
    }
    return true;
  }

  /**
   * Borderless horizontal preset strip (DESIGN.md InlineTabStrip).
   */
  function renderInlinePresetStrip({ ariaLabel, options, activePredicate, onSelect }) {
    const buttons = [];
    const strip = el(
      'div',
      { className: 'inline-tab-strip', role: 'group', 'aria-label': ariaLabel },
      options.map((opt) => {
        const isActive = Boolean(activePredicate(opt));
        const btn = el('button', {
          type: 'button',
          className: `inline-tab-item${isActive ? ' is-active' : ''}${opt.destructive ? ' is-destructive' : ''}`,
          'aria-pressed': String(isActive),
          text: opt.label,
          onClick: () => onSelect(opt),
        });
        buttons.push({ opt, btn });
        return btn;
      }),
    );

    return {
      el: strip,
      sync() {
        for (const { opt, btn } of buttons) {
          const isActive = Boolean(activePredicate(opt));
          btn.classList.toggle('is-active', isActive);
          btn.setAttribute('aria-pressed', String(isActive));
        }
      },
    };
  }

  /**
   * Borderless checkable option rows modeled on Android FlatOptionRow (WeekTrack.kt:L1383-L1471).
   */
  function renderFlatOptionGroup({ ariaLabel, options, isSelected, onToggle, focusKeyPrefix, optionFocusKey }) {
    return el(
      'div',
      { className: 'flat-option-group tabular', role: 'group', 'aria-label': ariaLabel },
      options.map((opt) => {
        const selected = Boolean(isSelected(opt.value));
        const focusKey = opt.focusKey != null
          ? opt.focusKey
          : typeof optionFocusKey === 'function'
            ? optionFocusKey(opt.value, opt)
            : focusKeyPrefix
              ? `${focusKeyPrefix}-${opt.value}`
              : undefined;
        const btnAttrs = {
          type: 'button',
          role: 'checkbox',
          'aria-checked': String(selected),
          className: `flat-option-row${selected ? ' is-selected' : ''}`,
          onClick: () => onToggle(opt.value),
        };
        if (focusKey != null) btnAttrs.dataset = { focusKey: String(focusKey) };
        return el(
          'button',
          btnAttrs,
          el('span', { className: 'flat-option-label', text: opt.label }),
          el('span', { className: 'flat-option-check', 'aria-hidden': 'true' }, selected ? icon('check', 'ic-16') : null),
        );
      }),
    );
  }

  /**
   * CSP-compliant SVG single-week horizontal scrubber (zero inline styles).
   * Supports pointer drag with magnetic detents & edge rubber-banding, click, and keyboard arrows.
   */
  function renderWeekScrubber({
    selectedWeek,
    currentWeek,
    totalWeeks,
    onSelect,
    onJumpToCurrent,
    onClose,
  }) {
    const safeTotal = Math.max(1, Number(totalWeeks) || 1);
    const clampedCurrent = Math.min(Math.max(Number(currentWeek) || 1, 1), safeTotal);
    let activeWeek = Math.min(Math.max(Number(selectedWeek) || 1, 1), safeTotal);
    let visualWeek = activeWeek;
    let edgeOvershoot = 0;
    let isDragging = false;
    let showBubble = false;

    const VB_W = 264;
    const VB_H = 62;
    const TRACK_START = 14;
    const TRACK_END = VB_W - 14;
    const CY = 42;
    const MAX_OVERSHOOT = 8;

    const titleEl = el('span', { className: 'week-scrubber-title tabular', text: `第 ${activeWeek} 周` });
    const badgeEl = el('span', {
      className: `week-scrubber-current-tag${activeWeek === clampedCurrent ? '' : ' hidden'}`,
      text: '本周',
    });
    const jumpBtn = el('button', {
      type: 'button',
      className: `week-scrubber-jump${activeWeek === clampedCurrent ? ' hidden' : ''}`,
      text: '回本周',
      onClick: (e) => {
        e.stopPropagation();
        onJumpToCurrent();
      },
    });

    const headerEl = el(
      'div',
      { className: 'week-scrubber-head' },
      el('div', { className: 'week-scrubber-title-wrap' }, titleEl, badgeEl),
      jumpBtn,
    );

    const svg = svgEl('svg', {
      class: 'week-scrubber-svg',
      viewBox: `0 0 ${VB_W} ${VB_H}`,
      'aria-hidden': 'true',
    });

    const baseLine = svgEl('line', {
      class: 'wt-base-track',
      x1: TRACK_START,
      y1: CY,
      x2: TRACK_END,
      y2: CY,
    });
    const progressLine = svgEl('line', {
      class: 'wt-progress-track',
      x1: TRACK_START,
      y1: CY,
      x2: TRACK_START,
      y2: CY,
    });
    const ticksGroup = svgEl('g', { class: 'wt-ticks' });
    const tickCircles = [];
    for (let w = 1; w <= safeTotal; w += 1) {
      const tx = WeekTrackMath.weekToX(w, TRACK_START, TRACK_END, 1, safeTotal);
      const dot = svgEl('circle', { class: 'wt-tick', cx: tx.toFixed(2), cy: CY, r: '2' });
      tickCircles.push({ w, dot });
      ticksGroup.appendChild(dot);
    }

    const currentDot = svgEl('circle', {
      class: 'wt-current-dot',
      cx: WeekTrackMath.weekToX(clampedCurrent, TRACK_START, TRACK_END, 1, safeTotal).toFixed(2),
      cy: CY,
      r: '4',
    });
    const thumbHalo = svgEl('circle', { class: 'wt-thumb-halo', cx: TRACK_START, cy: CY, r: '12' });
    const thumbOuter = svgEl('circle', { class: 'wt-thumb-outer', cx: TRACK_START, cy: CY, r: '8' });
    const thumbInner = svgEl('circle', { class: 'wt-thumb-inner', cx: TRACK_START, cy: CY, r: '3' });

    const bubbleRect = svgEl('rect', { class: 'wt-bubble-bg', x: '-26', y: '-11', width: '52', height: '20', rx: '10' });
    const bubbleText = svgEl('text', { class: 'wt-bubble-text', x: '0', y: '3', 'text-anchor': 'middle', text: '' });
    const bubbleGroup = svgEl('g', { class: 'wt-bubble is-hidden', transform: `translate(${TRACK_START}, 14)` }, bubbleRect, bubbleText);

    svg.appendChild(baseLine);
    svg.appendChild(progressLine);
    svg.appendChild(ticksGroup);
    svg.appendChild(currentDot);
    svg.appendChild(thumbHalo);
    svg.appendChild(thumbOuter);
    svg.appendChild(thumbInner);
    svg.appendChild(bubbleGroup);

    const sliderEl = el(
      'div',
      {
        className: 'week-scrubber-track',
        role: 'slider',
        tabindex: '0',
        'aria-label': '切换周次',
        'aria-valuemin': '1',
        'aria-valuemax': String(safeTotal),
        'aria-valuenow': String(activeWeek),
        'aria-valuetext': activeWeek === clampedCurrent ? `第 ${activeWeek} 周（本周）` : `第 ${activeWeek} 周`,
      },
      svg,
    );

    function syncVisuals() {
      const thumbX =
        WeekTrackMath.weekToXFloat(visualWeek, TRACK_START, TRACK_END, 1, safeTotal) + edgeOvershoot;
      const clampedProgressX = Math.min(Math.max(thumbX, TRACK_START), TRACK_END);
      progressLine.setAttribute('x2', clampedProgressX.toFixed(2));

      for (const { w, dot } of tickCircles) {
        const proximity = Math.max(0, Math.min(1, 1 - Math.abs(w - visualWeek) / 1.5));
        dot.setAttribute('r', (2 * (1 + 0.35 * proximity)).toFixed(2));
        dot.classList.toggle('is-near', proximity > 0.25);
      }

      currentDot.classList.toggle('is-hidden', clampedCurrent === activeWeek);
      thumbHalo.setAttribute('cx', thumbX.toFixed(2));
      thumbHalo.setAttribute('r', isDragging ? '18' : '12');
      thumbHalo.classList.toggle('is-dragging', isDragging);
      thumbOuter.setAttribute('cx', thumbX.toFixed(2));
      thumbOuter.setAttribute('r', isDragging ? '10.5' : '8');
      thumbInner.setAttribute('cx', thumbX.toFixed(2));

      const bubbleX = Math.min(Math.max(thumbX, 28), VB_W - 28);
      bubbleGroup.setAttribute('transform', `translate(${bubbleX.toFixed(2)}, 13)`);
      bubbleText.textContent = `第 ${activeWeek} 周`;
      bubbleGroup.classList.toggle('is-hidden', !showBubble);

      titleEl.textContent = `第 ${activeWeek} 周`;
      badgeEl.classList.toggle('hidden', activeWeek !== clampedCurrent);
      jumpBtn.classList.toggle('hidden', activeWeek === clampedCurrent);
      sliderEl.setAttribute('aria-valuenow', String(activeWeek));
      sliderEl.setAttribute(
        'aria-valuetext',
        activeWeek === clampedCurrent ? `第 ${activeWeek} 周（本周）` : `第 ${activeWeek} 周`,
      );
    }

    function clientXToSvgX(clientX) {
      const rect = svg.getBoundingClientRect();
      if (!rect.width) return TRACK_START;
      return ((clientX - rect.left) / rect.width) * VB_W;
    }

    let pointerId = null;
    let pointerDownClientX = 0;
    let moved = false;

    sliderEl.addEventListener('pointerdown', (e) => {
      if (e.button !== 0) return;
      e.preventDefault();
      e.stopPropagation();
      sliderEl.focus();
      pointerId = e.pointerId;
      pointerDownClientX = e.clientX;
      moved = false;
      isDragging = true;
      showBubble = true;
      if (sliderEl.setPointerCapture) {
        try { sliderEl.setPointerCapture(e.pointerId); } catch (_) {}
      }
      const sx = clientXToSvgX(e.clientX);
      const rawW = WeekTrackMath.xToWeekFloat(sx, TRACK_START, TRACK_END, 1, safeTotal);
      visualWeek = WeekTrackMath.applyMagneticDetent(rawW, 1, safeTotal, 0.28);
      edgeOvershoot = WeekTrackMath.rubberBandOffset(sx, TRACK_START, TRACK_END, MAX_OVERSHOOT);
      const nextWeek = Math.min(Math.max(Math.round(rawW), 1), safeTotal);
      if (nextWeek !== activeWeek) {
        activeWeek = nextWeek;
        onSelect(activeWeek, { commit: false });
      }
      syncVisuals();
    });

    sliderEl.addEventListener('pointermove', (e) => {
      if (pointerId === null || e.pointerId !== pointerId) return;
      if (Math.abs(e.clientX - pointerDownClientX) > 3) moved = true;
      const sx = clientXToSvgX(e.clientX);
      const rawW = WeekTrackMath.xToWeekFloat(sx, TRACK_START, TRACK_END, 1, safeTotal);
      visualWeek = WeekTrackMath.applyMagneticDetent(rawW, 1, safeTotal, 0.28);
      edgeOvershoot = WeekTrackMath.rubberBandOffset(sx, TRACK_START, TRACK_END, MAX_OVERSHOOT);
      const nextWeek = Math.min(Math.max(Math.round(rawW), 1), safeTotal);
      if (nextWeek !== activeWeek) {
        activeWeek = nextWeek;
        onSelect(activeWeek, { commit: false });
      }
      syncVisuals();
    });

    function finishPointer(e) {
      if (pointerId === null || e.pointerId !== pointerId) return;
      if (sliderEl.releasePointerCapture) {
        try { sliderEl.releasePointerCapture(e.pointerId); } catch (_) {}
      }
      pointerId = null;
      isDragging = false;
      showBubble = false;
      visualWeek = activeWeek;
      edgeOvershoot = 0;
      syncVisuals();
      onSelect(activeWeek, { commit: true, wasDrag: moved });
    }

    sliderEl.addEventListener('pointerup', finishPointer);
    sliderEl.addEventListener('pointercancel', finishPointer);
    sliderEl.addEventListener('click', (e) => e.stopPropagation());

    sliderEl.addEventListener('keydown', (e) => {
      let next = activeWeek;
      if (e.key === 'ArrowLeft' || e.key === 'ArrowDown') next = Math.max(1, activeWeek - 1);
      else if (e.key === 'ArrowRight' || e.key === 'ArrowUp') next = Math.min(safeTotal, activeWeek + 1);
      else if (e.key === 'PageDown') next = Math.max(1, activeWeek - 4);
      else if (e.key === 'PageUp') next = Math.min(safeTotal, activeWeek + 4);
      else if (e.key === 'Home') next = 1;
      else if (e.key === 'End') next = safeTotal;
      else if (e.key === 'Enter' || e.key === 'Escape') {
        e.preventDefault();
        e.stopPropagation();
        if (onClose) onClose();
        return;
      } else {
        return;
      }
      e.preventDefault();
      e.stopPropagation();
      if (next !== activeWeek) {
        activeWeek = next;
        visualWeek = next;
        edgeOvershoot = 0;
        syncVisuals();
        onSelect(activeWeek, { commit: false });
      }
    });

    const boundsEl = el(
      'div',
      { className: 'week-track-bounds tabular' },
      el('span', { text: '1' }),
      el('span', { text: String(safeTotal) }),
    );

    syncVisuals();

    return {
      el: el('div', { className: 'week-scrubber' }, headerEl, sliderEl, boundsEl),
      focusEl: sliderEl,
    };
  }

  let weekRangeTrackSeq = 0;

  /**
   * CSP-compliant SVG multi-segment WeekRangeTrack (zero inline styles).
   * Supports tap-to-toggle, drag-to-paint/erase, endpoint resizing, and keyboard navigation.
   */
  function renderWeekRangeTrack({
    weekSet,
    totalWeeks,
    currentWeek,
    isInvalid,
    errorId,
    labelledBy,
    onChange,
  }) {
    const trackUid = `week-range-track-${++weekRangeTrackSeq}`;
    const safeTotal = Math.max(1, Number(totalWeeks) || 1);
    const clampedCurrent = currentWeek ? Math.min(Math.max(Number(currentWeek), 1), safeTotal) : null;

    const VB_W = 312;
    const VB_H = 64;
    const TRACK_START = 14;
    const TRACK_END = VB_W - 14;
    const CY = 44;
    const HIT_RADIUS = 18;

    let isDragging = false;
    let dragBaseWeeks = new Set(weekSet);
    let dragStartWeek = 1;
    let dragAdding = true;
    let dragEndpoint = null;
    let activeHoveredWeek = clampedCurrent || 1;
    let activeDragWeekFloat = activeHoveredWeek;
    let cursorWeek = clampedCurrent || 1;
    let isFocused = false;

    const svg = svgEl('svg', {
      class: 'week-range-svg',
      viewBox: `0 0 ${VB_W} ${VB_H}`,
      'aria-hidden': 'true',
    });

    const baseLine = svgEl('line', {
      class: 'wt-base-track',
      x1: TRACK_START,
      y1: CY,
      x2: TRACK_END,
      y2: CY,
    });
    const ticksGroup = svgEl('g', { class: 'wt-ticks' });
    for (let w = 1; w <= safeTotal; w += 1) {
      const tx = WeekTrackMath.weekToX(w, TRACK_START, TRACK_END, 1, safeTotal);
      ticksGroup.appendChild(svgEl('circle', { class: 'wt-tick', cx: tx.toFixed(2), cy: CY, r: '2' }));
    }
    const currentRing = svgEl('circle', {
      class: 'wt-current-ring is-hidden',
      cx: TRACK_START,
      cy: CY,
      r: '5',
    });
    const segmentsGroup = svgEl('g', { class: 'wt-segments' });
    const cursorRing = svgEl('circle', {
      class: 'wt-kbd-cursor is-hidden',
      cx: TRACK_START,
      cy: CY,
      r: '10',
    });
    const dragHalo = svgEl('circle', {
      class: 'wt-drag-halo is-hidden',
      cx: TRACK_START,
      cy: CY,
      r: '13',
    });
    const bubbleRect = svgEl('rect', { class: 'wt-bubble-bg', x: '-26', y: '-11', width: '52', height: '20', rx: '10' });
    const bubbleText = svgEl('text', { class: 'wt-bubble-text', x: '0', y: '3', 'text-anchor': 'middle', text: '' });
    const bubbleGroup = svgEl('g', { class: 'wt-bubble is-hidden', transform: `translate(${TRACK_START}, 14)` }, bubbleRect, bubbleText);

    svg.appendChild(baseLine);
    svg.appendChild(ticksGroup);
    svg.appendChild(currentRing);
    svg.appendChild(segmentsGroup);
    svg.appendChild(cursorRing);
    svg.appendChild(dragHalo);
    svg.appendChild(bubbleGroup);

    const optionEls = [];
    for (let w = 1; w <= safeTotal; w += 1) {
      const isCurrent = clampedCurrent !== null && w === clampedCurrent;
      const label = isCurrent ? `第 ${w} 周（本周）` : `第 ${w} 周`;
      optionEls.push(
        el('div', {
          id: `${trackUid}-opt-${w}`,
          className: 'sr-only',
          role: 'option',
          'aria-selected': weekSet.has(w) ? 'true' : 'false',
          text: label,
        }),
      );
    }

    const trackBox = el(
      'div',
      {
        className: `week-range-track${isInvalid ? ' is-invalid' : ''}`,
        role: 'listbox',
        tabindex: '0',
        'aria-multiselectable': 'true',
        'aria-orientation': 'horizontal',
        'aria-labelledby': labelledBy || null,
        'aria-label': labelledBy ? null : '上课周次时间轴（左右方向键移动，空格切换，Shift 加方向键连选）',
        'aria-activedescendant': optionEls[cursorWeek - 1] ? optionEls[cursorWeek - 1].id : null,
        'aria-invalid': isInvalid ? 'true' : null,
        'aria-describedby': isInvalid && errorId ? errorId : null,
      },
      svg,
      optionEls,
    );

    const boundsEl = el(
      'div',
      { className: 'week-track-bounds tabular' },
      el('span', { text: '1' }),
      el('span', { text: String(safeTotal) }),
    );
    const summaryEl = el('div', { className: 'week-range-summary tabular' });
    const statusEl = el('div', {
      className: 'sr-only',
      role: 'status',
      'aria-live': 'polite',
      'aria-atomic': 'true',
    });

    function formatWeekSummary() {
      if (weekSet.size === 0) return '未选择周次';
      const formatted = WeekTrackMath.formatWeekSet(weekSet);
      return `第 ${formatted} 周 · 共 ${weekSet.size} 周`;
    }

    function announceStatus(message) {
      statusEl.textContent = message;
    }

    function renderSegments() {
      const segs = WeekTrackMath.weeksToSegments(weekSet);
      segmentsGroup.textContent = '';

      if (clampedCurrent !== null && !weekSet.has(clampedCurrent)) {
        const cx = WeekTrackMath.weekToX(clampedCurrent, TRACK_START, TRACK_END, 1, safeTotal);
        currentRing.setAttribute('cx', cx.toFixed(2));
        currentRing.classList.remove('is-hidden');
      } else {
        currentRing.classList.add('is-hidden');
      }

      for (const [lo, hi] of segs) {
        const x1 = WeekTrackMath.weekToX(Math.min(Math.max(lo, 1), safeTotal), TRACK_START, TRACK_END, 1, safeTotal);
        const x2 = WeekTrackMath.weekToX(Math.min(Math.max(hi, 1), safeTotal), TRACK_START, TRACK_END, 1, safeTotal);
        if (lo === hi) {
          segmentsGroup.appendChild(svgEl('circle', { class: 'wt-seg-point', cx: x1.toFixed(2), cy: CY, r: '5.5' }));
          segmentsGroup.appendChild(svgEl('circle', { class: 'wt-thumb-inner', cx: x1.toFixed(2), cy: CY, r: '2.2' }));
        } else {
          segmentsGroup.appendChild(
            svgEl('line', { class: 'wt-seg-line', x1: x1.toFixed(2), y1: CY, x2: x2.toFixed(2), y2: CY }),
          );
          const handles = [
            { hx: x1, isStart: true, week: lo },
            { hx: x2, isStart: false, week: hi },
          ];
          for (const h of handles) {
            const grabbed =
              isDragging &&
              dragEndpoint !== null &&
              dragEndpoint.isStart === h.isStart &&
              h.week === activeHoveredWeek;
            if (grabbed) {
              segmentsGroup.appendChild(
                svgEl('circle', { class: 'wt-thumb-halo is-dragging', cx: h.hx.toFixed(2), cy: CY, r: '13' }),
              );
            }
            segmentsGroup.appendChild(
              svgEl('circle', {
                class: 'wt-seg-handle',
                cx: h.hx.toFixed(2),
                cy: CY,
                r: grabbed ? '8' : '6.5',
              }),
            );
            segmentsGroup.appendChild(svgEl('circle', { class: 'wt-thumb-inner', cx: h.hx.toFixed(2), cy: CY, r: '2.4' }));
          }
        }
      }

      if (isFocused && !isDragging) {
        const kx = WeekTrackMath.weekToX(cursorWeek, TRACK_START, TRACK_END, 1, safeTotal);
        cursorRing.setAttribute('cx', kx.toFixed(2));
        cursorRing.classList.remove('is-hidden');
      } else {
        cursorRing.classList.add('is-hidden');
      }

      if (isDragging) {
        const dx = WeekTrackMath.weekToXFloat(activeDragWeekFloat, TRACK_START, TRACK_END, 1, safeTotal);
        const bx = Math.min(Math.max(dx, 28), VB_W - 28);
        bubbleGroup.setAttribute('transform', `translate(${bx.toFixed(2)}, 13)`);
        bubbleText.textContent = `第 ${activeHoveredWeek} 周`;
        bubbleGroup.classList.remove('is-hidden');
        bubbleGroup.classList.toggle('is-erasing', !dragAdding && dragEndpoint === null);

        if (dragEndpoint === null) {
          dragHalo.setAttribute('cx', dx.toFixed(2));
          dragHalo.classList.remove('is-hidden');
          dragHalo.classList.toggle('is-erasing', !dragAdding);
        } else {
          dragHalo.classList.add('is-hidden');
        }
      } else {
        bubbleGroup.classList.add('is-hidden');
        dragHalo.classList.add('is-hidden');
      }

      for (let w = 1; w <= safeTotal; w += 1) {
        optionEls[w - 1].setAttribute('aria-selected', weekSet.has(w) ? 'true' : 'false');
      }
      const activeOption = optionEls[cursorWeek - 1];
      if (activeOption) {
        trackBox.setAttribute('aria-activedescendant', activeOption.id);
      }

      const summaryText = formatWeekSummary();
      summaryEl.textContent = summaryText;
      summaryEl.classList.toggle('is-empty', weekSet.size === 0);
    }

    function clientXToSvgX(clientX) {
      const rect = svg.getBoundingClientRect();
      if (!rect.width) return TRACK_START;
      return ((clientX - rect.left) / rect.width) * VB_W;
    }

    function commitWeekSet(nextSet, { announce = false } = {}) {
      weekSet.clear();
      for (const w of nextSet) weekSet.add(w);
      onChange();
      renderSegments();
      if (announce) announceStatus(formatWeekSummary());
    }

    let pointerId = null;
    let downClientX = 0;
    let downSvgX = 0;
    let moved = false;

    trackBox.addEventListener('pointerdown', (e) => {
      if (e.button !== 0) return;
      e.preventDefault();
      trackBox.focus();
      pointerId = e.pointerId;
      downClientX = e.clientX;
      downSvgX = clientXToSvgX(e.clientX);
      moved = false;
      if (trackBox.setPointerCapture) {
        try { trackBox.setPointerCapture(e.pointerId); } catch (_) {}
      }
    });

    trackBox.addEventListener('pointermove', (e) => {
      if (pointerId === null || e.pointerId !== pointerId) return;
      const sx = clientXToSvgX(e.clientX);
      if (!moved && Math.abs(e.clientX - downClientX) >= 5) {
        moved = true;
        isDragging = true;
        dragBaseWeeks = new Set(weekSet);
        const segs = WeekTrackMath.weeksToSegments(dragBaseWeeks);
        dragStartWeek = WeekTrackMath.xToWeek(downSvgX, TRACK_START, TRACK_END, 1, safeTotal);
        dragEndpoint = WeekTrackMath.hitTestEndpoint(
          downSvgX,
          segs,
          TRACK_START,
          TRACK_END,
          1,
          safeTotal,
          HIT_RADIUS,
        );
        if (dragEndpoint !== null) {
          dragAdding = true;
        } else {
          const containing = segs.find(([s, en]) => dragStartWeek >= s && dragStartWeek <= en);
          dragAdding = !containing || containing[0] === containing[1];
        }
        activeHoveredWeek = dragStartWeek;
      }
      if (!isDragging) return;
      const rawW = WeekTrackMath.xToWeekFloat(sx, TRACK_START, TRACK_END, 1, safeTotal);
      activeDragWeekFloat = WeekTrackMath.applyMagneticDetent(rawW, 1, safeTotal, 0.35);
      const curW = Math.min(Math.max(Math.round(rawW), 1), safeTotal);
      activeHoveredWeek = curW;
      cursorWeek = curW;
      const next =
        dragEndpoint !== null
          ? WeekTrackMath.adjustSegmentEndpoint(dragBaseWeeks, dragEndpoint.segment, dragEndpoint.isStart, curW)
          : WeekTrackMath.applyDragRange(dragBaseWeeks, dragStartWeek, curW, dragAdding);
      commitWeekSet(next);
    });

    function finishPointer(e) {
      if (pointerId === null || e.pointerId !== pointerId) return;
      if (trackBox.releasePointerCapture) {
        try { trackBox.releasePointerCapture(e.pointerId); } catch (_) {}
      }
      const wasDrag = moved;
      pointerId = null;
      isDragging = false;
      dragEndpoint = null;
      moved = false;
      if (!wasDrag) {
        const sx = clientXToSvgX(e.clientX);
        const w = WeekTrackMath.xToWeek(sx, TRACK_START, TRACK_END, 1, safeTotal);
        cursorWeek = w;
        commitWeekSet(WeekTrackMath.toggleWeekPoint(weekSet, w), { announce: true });
      } else {
        renderSegments();
        announceStatus(formatWeekSummary());
      }
    }

    trackBox.addEventListener('pointerup', finishPointer);
    trackBox.addEventListener('pointercancel', finishPointer);
    trackBox.addEventListener('focus', () => {
      isFocused = true;
      renderSegments();
    });
    trackBox.addEventListener('blur', () => {
      isFocused = false;
      renderSegments();
    });

    trackBox.addEventListener('keydown', (e) => {
      if (e.key === 'ArrowLeft' || e.key === 'ArrowRight' || e.key === 'Home' || e.key === 'End') {
        e.preventDefault();
        const prev = cursorWeek;
        if (e.key === 'ArrowLeft') cursorWeek = Math.max(1, cursorWeek - 1);
        else if (e.key === 'ArrowRight') cursorWeek = Math.min(safeTotal, cursorWeek + 1);
        else if (e.key === 'Home') cursorWeek = 1;
        else if (e.key === 'End') cursorWeek = safeTotal;
        if (e.shiftKey) {
          const adding = weekSet.has(prev) || !weekSet.has(cursorWeek);
          commitWeekSet(WeekTrackMath.applyDragRange(weekSet, prev, cursorWeek, adding), { announce: true });
        } else {
          renderSegments();
        }
      } else if (e.key === ' ' || e.key === 'Enter') {
        e.preventDefault();
        commitWeekSet(WeekTrackMath.toggleWeekPoint(weekSet, cursorWeek), { announce: true });
      }
    });

    renderSegments();

    return {
      el: el('div', { className: 'week-range-wrap' }, trackBox, boundsEl, summaryEl, statusEl),
      focusEl: trackBox,
      sync: ({ announce = false } = {}) => {
        renderSegments();
        if (announce) announceStatus(formatWeekSummary());
      },
    };
  }

  function toast(message, isErrorOrOpts = false) {
    const opts =
      typeof isErrorOrOpts === 'object' && isErrorOrOpts !== null
        ? isErrorOrOpts
        : { isError: Boolean(isErrorOrOpts) };
    const isError = Boolean(opts.isError);
    const hasAction = Boolean(opts.actionLabel && typeof opts.onAction === 'function');
    const duration = typeof opts.duration === 'number' ? opts.duration : hasAction ? 8000 : 3200;

    const root = document.getElementById('toast-root');
    let timer = null;
    let dismissed = false;
    const item = el('div', { className: `toast${isError ? ' is-error' : ''}${hasAction ? ' has-action' : ''}` });
    const dismiss = () => {
      if (dismissed) return;
      dismissed = true;
      if (timer) {
        clearTimeout(timer);
        timer = null;
      }
      item.remove();
    };

    item.appendChild(el('span', { className: 'toast-msg', text: message }));
    if (hasAction) {
      item.appendChild(
        el('button', {
          type: 'button',
          className: 'toast-action',
          text: opts.actionLabel,
          onClick: () => {
            dismiss();
            opts.onAction();
          },
        }),
      );
    }

    root.appendChild(item);
    timer = setTimeout(dismiss, duration);
    return { dismiss };
  }

  async function copyText(text, successMsg = '已复制到剪贴板') {
    if (!text) return;
    try {
      if (navigator.clipboard && navigator.clipboard.writeText) {
        await navigator.clipboard.writeText(text);
      } else {
        const ta = el('textarea', { className: 'sr-only', value: text });
        document.body.appendChild(ta);
        ta.select();
        document.execCommand('copy');
        ta.remove();
      }
      toast(successMsg);
    } catch {
      toast('复制失败，请手动选中复制', true);
    }
  }

  function uuid() {
    if (window.crypto && typeof window.crypto.randomUUID === 'function') {
      return window.crypto.randomUUID();
    }
    return 'xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx'.replace(/[xy]/g, (ch) => {
      const r = (Math.random() * 16) | 0;
      const v = ch === 'x' ? r : (r & 0x3) | 0x8;
      return v.toString(16);
    });
  }

  /* ==================== Date / Time Helpers ==================== */
  function pad2(n) {
    return String(n).padStart(2, '0');
  }

  function formatDate(d) {
    return `${d.getFullYear()}-${pad2(d.getMonth() + 1)}-${pad2(d.getDate())}`;
  }

  function parseLocalDate(str) {
    if (!str) return null;
    const m = /^(\d{4})-(\d{2})-(\d{2})/.exec(String(str));
    if (!m) return null;
    return new Date(Number(m[1]), Number(m[2]) - 1, Number(m[3]));
  }

  function parseLocalDateTime(str) {
    if (!str) return null;
    const clean = String(str).trim().replace(' ', 'T');
    const m = /^(\d{4})-(\d{2})-(\d{2})(?:T(\d{2}):(\d{2})(?::(\d{2}))?)?/.exec(clean);
    if (!m) return null;
    return new Date(
      Number(m[1]),
      Number(m[2]) - 1,
      Number(m[3]),
      m[4] ? Number(m[4]) : 0,
      m[5] ? Number(m[5]) : 0,
      m[6] ? Number(m[6]) : 0,
    );
  }

  function formatLocalDateTime(d) {
    return `${formatDate(d)}T${pad2(d.getHours())}:${pad2(d.getMinutes())}`;
  }

  function parseMinutes(hhmm) {
    if (!hhmm) return null;
    const m = /^(\d{1,2}):(\d{2})/.exec(String(hhmm));
    if (!m) return null;
    return Number(m[1]) * 60 + Number(m[2]);
  }

  function addDays(date, days) {
    const copy = new Date(date.getFullYear(), date.getMonth(), date.getDate());
    copy.setDate(copy.getDate() + days);
    return copy;
  }

  function diffDays(a, b) {
    const utcA = Date.UTC(a.getFullYear(), a.getMonth(), a.getDate());
    const utcB = Date.UTC(b.getFullYear(), b.getMonth(), b.getDate());
    return Math.floor((utcA - utcB) / 86400000);
  }

  function isoDayOfWeek(d) {
    const w = d.getDay();
    return w === 0 ? 7 : w;
  }

  function currentYearMonth() {
    const now = new Date();
    return `${now.getFullYear()}-${pad2(now.getMonth() + 1)}`;
  }

  function shiftYearMonth(ym, delta) {
    const [y, m] = ym.split('-').map(Number);
    const d = new Date(y, m - 1 + delta, 1);
    return `${d.getFullYear()}-${pad2(d.getMonth() + 1)}`;
  }

  function formatRelativeDue(task) {
    if (!task.due) return '';
    const d = parseLocalDateTime(task.due);
    if (!d) return '';
    const today = new Date();
    const diff = diffDays(d, today);
    const timePart = task.dueHasTime ? ` ${pad2(d.getHours())}:${pad2(d.getMinutes())}` : '';
    if (diff === 0) return `今天${timePart}`;
    if (diff === 1) return `明天${timePart}`;
    if (diff === -1) return `昨天${timePart}`;
    if (diff > 1 && diff <= 7) return `${diff}天后${timePart}`;
    return `${d.getMonth() + 1}/${d.getDate()}${timePart}`;
  }

  /* ==================== Domain Logic ==================== */
  function getDefaultCurrentSemester() {
    const all = Array.from(state.semesters.values());
    if (all.length === 0) return null;
    return all.find((s) => s.isCurrent) || all[0];
  }

  function getActiveSemester() {
    const all = Array.from(state.semesters.values());
    if (all.length === 0) return null;
    if (state.selectedSemesterId && state.semesters.has(state.selectedSemesterId)) {
      return state.semesters.get(state.selectedSemesterId);
    }
    const cur = getDefaultCurrentSemester();
    state.selectedSemesterId = cur.id;
    return cur;
  }

  function getCourseSemester(courseOrDraft) {
    if (courseOrDraft && courseOrDraft.semesterId && state.semesters.has(courseOrDraft.semesterId)) {
      return state.semesters.get(courseOrDraft.semesterId);
    }
    return getActiveSemester();
  }

  function getSemesterPeriods(sem) {
    if (sem && Array.isArray(sem.periods) && sem.periods.length > 0) {
      return sem.periods.slice().sort((a, b) => a.index - b.index);
    }
    return GDUT_PERIODS;
  }

  function computeCurrentWeek(sem) {
    if (!sem || !sem.week1Monday) return 1;
    const w1 = parseLocalDate(sem.week1Monday);
    if (!w1) return 1;
    const days = diffDays(new Date(), w1);
    const wk = Math.floor(days / 7) + 1;
    const maxW = sem.totalWeeks || 20;
    return Math.min(Math.max(wk, 1), maxW);
  }

  function dateForWeekDay(sem, week, dayOfWeek) {
    const base = sem && sem.week1Monday ? parseLocalDate(sem.week1Monday) : getThisMonday();
    return addDays(base, (week - 1) * 7 + (dayOfWeek - 1));
  }

  function getThisMonday() {
    const now = new Date();
    return addDays(now, -(isoDayOfWeek(now) - 1));
  }

  function formatRoomCompact(room) {
    if (!room) return '';
    const parts = room.split(/[,，、;；/\s]+/).filter(Boolean);
    if (parts.length > 2) {
      return `${parts[0]} 等 ${parts.length} 处`;
    }
    return room;
  }

  function isShiftCourse(course) {
    return course.kind === 'SHIFT' || (course.name && course.name.includes('排班'));
  }

  function expandWeekCourses(sem, week) {
    if (!sem) return [];
    const results = [];
    const exceptionsByCourse = new Map();
    for (const ex of state.courseExceptions.values()) {
      if (!exceptionsByCourse.has(ex.courseId)) exceptionsByCourse.set(ex.courseId, []);
      exceptionsByCourse.get(ex.courseId).push(ex);
    }

    for (const c of state.courses.values()) {
      if (c.semesterId && c.semesterId !== sem.id) continue;
      const exList = exceptionsByCourse.get(c.id) || [];
      const weeks = Array.isArray(c.weeks) ? c.weeks : [];

      // Check normal occurrence in this week
      if (weeks.includes(week)) {
        const ex = exList.find((e) => e.week === week);
        if (!ex) {
          results.push({
            course: c,
            dayOfWeek: c.dayOfWeek,
            startPeriod: c.startPeriod,
            endPeriod: c.endPeriod,
            room: c.room || '',
            originalWeek: week,
            rescheduled: false,
          });
        } else if (ex.type === 'RESCHEDULE' && (ex.newWeek == null || ex.newWeek === week)) {
          results.push({
            course: c,
            dayOfWeek: ex.newDayOfWeek || c.dayOfWeek,
            startPeriod: ex.newStartPeriod || c.startPeriod,
            endPeriod: ex.newEndPeriod || c.endPeriod,
            room: ex.newRoom || c.room || '',
            originalWeek: week,
            rescheduled: true,
          });
        }
      }

      // Check rescheduled-in occurrences from other weeks
      for (const ex of exList) {
        if (ex.type === 'RESCHEDULE' && ex.newWeek === week && ex.week !== week && weeks.includes(ex.week)) {
          results.push({
            course: c,
            dayOfWeek: ex.newDayOfWeek || c.dayOfWeek,
            startPeriod: ex.newStartPeriod || c.startPeriod,
            endPeriod: ex.newEndPeriod || c.endPeriod,
            room: ex.newRoom || c.room || '',
            originalWeek: ex.week,
            rescheduled: true,
          });
        }
      }
    }
    return results;
  }

  function expandCancelledWeekCourses(sem, week) {
    if (!sem) return [];
    const cancelByCourse = new Map();
    for (const ex of state.courseExceptions.values()) {
      if (ex.week === week && ex.type === 'CANCEL') {
        cancelByCourse.set(ex.courseId, ex);
      }
    }
    if (cancelByCourse.size === 0) return [];
    const results = [];
    for (const c of state.courses.values()) {
      if (c.semesterId && c.semesterId !== sem.id) continue;
      const weeks = Array.isArray(c.weeks) ? c.weeks : [];
      if (!weeks.includes(week)) continue;
      const ex = cancelByCourse.get(c.id);
      if (!ex) continue;
      results.push({
        course: c,
        exception: ex,
        dayOfWeek: c.dayOfWeek,
        startPeriod: c.startPeriod,
        endPeriod: c.endPeriod,
        room: c.room || '',
        week,
      });
    }
    return results.sort((a, b) => {
      const dayDiff = (a.dayOfWeek || 0) - (b.dayOfWeek || 0);
      if (dayDiff !== 0) return dayDiff;
      const startDiff = (a.startPeriod || 1) - (b.startPeriod || 1);
      if (startDiff !== 0) return startDiff;
      const endDiff = (a.endPeriod || a.startPeriod || 1) - (b.endPeriod || b.startPeriod || 1);
      if (endDiff !== 0) return endDiff;
      return String((a.course && a.course.name) || '').localeCompare(String((b.course && b.course.name) || ''));
    });
  }

  function matchesTimetableFilter(course) {
    if (state.timetableFilter === 'all') return true;
    if (state.timetableFilter === 'SHIFT') return isShiftCourse(course);
    if (state.timetableFilter === 'EXAM') return course.kind === 'EXAM';
    return course.kind === 'NORMAL' && !isShiftCourse(course);
  }

  async function restoreCourseException(ex, options = {}) {
    if (!ex) return false;
    const snap = cloneRecord(ex);
    const wire = buildWireRecord('courseException', 'CourseException', snap, Date.now());
    const ok = await pushWireRecords(
      [wire],
      null,
      { preserveInspector: Boolean(options.preserveInspector) },
    );
    if (ok) {
      pushUndoableEntry({
        message: `已恢复第 ${snap.week} 周原排课`,
        undoMessage: `已撤销第 ${snap.week} 周恢复`,
        items: [
          {
            typeTag: 'courseException',
            kindName: 'CourseException',
            record: Object.assign({}, snap, { updatedAt: wire.updatedAt, deletedAt: null }),
            tombstone: false,
          },
        ],
      });
    }
    return ok;
  }

  function courseTimeRange(occ, periods) {
    const c = occ.course;
    if (c.startTime && c.endTime) {
      return { start: c.startTime.slice(0, 5), end: c.endTime.slice(0, 5), custom: true };
    }
    const pStart = periods.find((p) => p.index === occ.startPeriod) || GDUT_PERIODS[Math.max(0, (occ.startPeriod || 1) - 1)];
    const pEnd = periods.find((p) => p.index === occ.endPeriod) || GDUT_PERIODS[Math.max(0, (occ.endPeriod || occ.startPeriod || 1) - 1)];
    return {
      start: pStart ? pStart.start.slice(0, 5) : '08:30',
      end: pEnd ? pEnd.end.slice(0, 5) : '09:15',
      custom: false,
    };
  }

  /* ==================== Synced Events Expansion & Overlap Clustering ==================== */
  function startOfLocalDay(d) {
    return new Date(d.getFullYear(), d.getMonth(), d.getDate());
  }

  function daysInMonth(year, monthIndex0) {
    return new Date(year, monthIndex0 + 1, 0).getDate();
  }

  function expandEventRecurrenceDates(rule, anchorDate, fromDate, toDate) {
    if (!rule || !rule.freq) return [anchorDate];
    const MAX_ITER = 6000;
    const interval = Math.max(1, Number(rule.interval) || 1);
    const anchor = startOfLocalDay(anchorDate);
    const from = startOfLocalDay(fromDate);
    const to = startOfLocalDay(toDate);
    const until = rule.until ? parseLocalDate(rule.until) : null;
    const limit = until && until < to ? until : to;
    if (limit < from || limit < anchor) return [];

    const exSet = new Set(Array.isArray(rule.exDates) ? rule.exDates.map(String) : []);
    const maxCount = rule.count != null ? Number(rule.count) : null;
    const canFastForward = maxCount === null && from > anchor;
    const result = [];
    let produced = 0;

    const accept = (d) => {
      if (d < anchor) return true;
      if (until && d > until) return false;
      if (maxCount !== null && produced >= maxCount) return false;
      produced += 1;
      const ds = formatDate(d);
      if (!exSet.has(ds) && d >= from && d <= to) {
        result.push(d);
      }
      return d <= limit;
    };

    let iter = 0;
    const freq = String(rule.freq).toUpperCase();
    if (freq === 'DAILY') {
      let k = canFastForward ? Math.max(0, Math.floor(diffDays(from, anchor) / interval)) : 0;
      while (iter++ < MAX_ITER) {
        const d = addDays(anchor, k * interval);
        if (!accept(d)) break;
        k += 1;
      }
    } else if (freq === 'WEEKLY') {
      const days =
        Array.isArray(rule.byDays) && rule.byDays.length > 0
          ? Array.from(new Set(rule.byDays.map(Number))).filter((n) => n >= 1 && n <= 7).sort((a, b) => a - b)
          : [isoDayOfWeek(anchor)];
      const firstWeekMon = addDays(anchor, -(isoDayOfWeek(anchor) - 1));
      const fromWeekMon = addDays(from, -(isoDayOfWeek(from) - 1));
      let k = canFastForward ? Math.max(0, Math.floor(diffDays(fromWeekMon, firstWeekMon) / (7 * interval))) : 0;
      outerWeekly: while (iter++ < MAX_ITER) {
        const ws = addDays(firstWeekMon, k * interval * 7);
        for (const dow of days) {
          const d = addDays(ws, dow - 1);
          if (d < anchor) continue;
          if (!accept(d)) break outerWeekly;
        }
        k += 1;
      }
    } else if (freq === 'MONTHLY') {
      const days =
        Array.isArray(rule.byDays) && rule.byDays.length > 0
          ? Array.from(new Set(rule.byDays.map(Number))).filter((n) => n >= 1 && n <= 31).sort((a, b) => a - b)
          : [anchor.getDate()];
      const monthDiff = (from.getFullYear() - anchor.getFullYear()) * 12 + (from.getMonth() - anchor.getMonth());
      let k = canFastForward ? Math.max(0, Math.floor(monthDiff / interval)) : 0;
      outerMonthly: while (iter++ < MAX_ITER) {
        const m = new Date(anchor.getFullYear(), anchor.getMonth() + k * interval, 1);
        if (m > limit) break;
        const maxDay = daysInMonth(m.getFullYear(), m.getMonth());
        for (const dayNum of days) {
          if (dayNum > maxDay) continue;
          if (!accept(new Date(m.getFullYear(), m.getMonth(), dayNum))) break outerMonthly;
        }
        k += 1;
      }
    } else if (freq === 'YEARLY') {
      const months =
        Array.isArray(rule.byMonths) && rule.byMonths.length > 0
          ? Array.from(new Set(rule.byMonths.map(Number))).filter((n) => n >= 1 && n <= 12).sort((a, b) => a - b)
          : [anchor.getMonth() + 1];
      const days =
        Array.isArray(rule.byDays) && rule.byDays.length > 0
          ? Array.from(new Set(rule.byDays.map(Number))).filter((n) => n >= 1 && n <= 31).sort((a, b) => a - b)
          : [anchor.getDate()];
      let k = canFastForward ? Math.max(0, Math.floor((from.getFullYear() - anchor.getFullYear()) / interval)) : 0;
      outerYearly: while (iter++ < MAX_ITER) {
        const yr = anchor.getFullYear() + k * interval;
        const yStart = new Date(yr, 0, 1);
        if (yStart > limit) break;
        for (const mo of months) {
          const md = new Date(yr, mo - 1, 1);
          if (md > limit) break;
          const maxDay = daysInMonth(yr, mo - 1);
          for (const dayNum of days) {
            if (dayNum > maxDay) continue;
            if (!accept(new Date(yr, mo - 1, dayNum))) break outerYearly;
          }
        }
        k += 1;
      }
    } else {
      return [anchor];
    }
    return result;
  }

  function expandEventsForRange(fromDate, toDate) {
    const from = startOfLocalDay(fromDate);
    const to = startOfLocalDay(toDate);
    const fromStr = formatDate(from);
    const toStr = formatDate(to);
    const results = [];

    for (const ev of state.events.values()) {
      if (!ev || ev.deletedAt != null) continue;
      const baseStart = parseLocalDateTime(ev.start);
      if (!baseStart) continue;
      const parsedEnd = parseLocalDateTime(ev.end);
      const baseEnd = parsedEnd && parsedEnd >= baseStart ? parsedEnd : baseStart;
      const durationMs = Math.max(0, baseEnd.getTime() - baseStart.getTime());

      let starts;
      if (ev.recurrence && ev.recurrence.freq) {
        const backDays = Math.floor(durationMs / 86400000) + 1;
        const dates = expandEventRecurrenceDates(ev.recurrence, baseStart, addDays(from, -backDays), to);
        starts = dates.map(
          (d) =>
            new Date(
              d.getFullYear(),
              d.getMonth(),
              d.getDate(),
              baseStart.getHours(),
              baseStart.getMinutes(),
              baseStart.getSeconds(),
            ),
        );
      } else {
        starts = [baseStart];
      }

      for (const s of starts) {
        const e = new Date(s.getTime() + durationMs);
        const sDateStr = formatDate(s);
        const eDateStr = formatDate(e);
        if (eDateStr < fromStr || sDateStr > toStr) continue;
        // Non-allDay event ending at 00:00 does not occupy the next day
        if (
          !ev.allDay &&
          eDateStr === fromStr &&
          e.getHours() === 0 &&
          e.getMinutes() === 0 &&
          e.getSeconds() === 0 &&
          sDateStr !== fromStr
        ) {
          continue;
        }
        results.push({ event: ev, start: s, end: e });
      }
    }

    results.sort((a, b) => a.start.getTime() - b.start.getTime() || String(a.event.title || '').localeCompare(String(b.event.title || '')));
    return results;
  }

  function isEventAllDayOrLong(ev, occStart, occEnd) {
    if (ev && ev.allDay) return true;
    const durationMin = Math.round(Math.max(0, occEnd.getTime() - occStart.getTime()) / 60000);
    if (durationMin > 180) return true;
    const sStr = formatDate(occStart);
    const eStr = formatDate(occEnd);
    if (sStr !== eStr) {
      const endsAtNextMidnight =
        diffDays(occEnd, occStart) === 1 && occEnd.getHours() === 0 && occEnd.getMinutes() === 0 && occEnd.getSeconds() === 0;
      if (!endsAtNextMidnight) return true;
    }
    return false;
  }

  function matchesEventTimetableFilter(ev) {
    if (state.timetableFilter === 'all') return true;
    const kind = (ev && ev.kind) || 'NORMAL';
    if (state.timetableFilter === 'NORMAL') return kind === 'NORMAL' || kind === 'COUNTDOWN';
    return kind === state.timetableFilter;
  }

  function mapTimedEventToPeriods(startMin, endMin, periods) {
    const list = (periods && periods.length > 0 ? periods : GDUT_PERIODS).slice(0, 12);
    if (list.length === 0) return null;
    const parsed = list.map((p, idx) => ({
      index: p.index || idx + 1,
      startMin: parseMinutes(p.start) ?? 0,
      endMin: parseMinutes(p.end) ?? 0,
    }));
    const firstStart = parsed[0].startMin;
    const lastEnd = parsed[parsed.length - 1].endMin;
    const effectiveEnd = Math.max(startMin + 1, endMin);
    if (effectiveEnd <= firstStart || startMin >= lastEnd) {
      return null;
    }
    const overlapping = parsed.filter((p) => p.endMin > startMin && p.startMin < effectiveEnd);
    if (overlapping.length === 0) {
      return null;
    }
    const startPeriod = Math.min(Math.max(overlapping[0].index, 1), 12);
    const endPeriod = Math.min(Math.max(overlapping[overlapping.length - 1].index, startPeriod), 12);
    return { startPeriod, endPeriod };
  }

  function computeTimetableMaxLanes() {
    const w = typeof window !== 'undefined' ? window.innerWidth : 1280;
    if (w >= 1100) return 3;
    if (w >= 820) return 2;
    return 1;
  }

  function layoutTimetableEntries(entries, maxLanes) {
    const MAX_STACK_BACK_LAYERS = 2;
    const slots = entries.map(() => ({
      lane: 0,
      lanes: 1,
      stacked: false,
      hidden: false,
      overlap: 1,
      clusterEntries: null,
    }));
    const peeks = [];

    for (let day = 1; day <= 7; day += 1) {
      const dayItems = [];
      for (let i = 0; i < entries.length; i += 1) {
        if (entries[i].dayOfWeek === day) dayItems.push({ i, entry: entries[i] });
      }
      dayItems.sort(
        (a, b) =>
          a.entry.startPeriod - b.entry.startPeriod ||
          a.entry.endPeriod - b.entry.endPeriod ||
          a.entry.sortStartMin - b.entry.sortStartMin ||
          String(a.entry.title || '').localeCompare(String(b.entry.title || '')),
      );

      let cluster = [];
      let clusterEnd = 0;

      const flush = () => {
        if (cluster.length > 1) {
          // Mirror Android TimetableScreen.kt: courses first, earlier start, longer end
          const ordered = cluster.slice().sort((a, b) => {
            const ea = entries[a];
            const eb = entries[b];
            if (ea.isCourse !== eb.isCourse) return ea.isCourse ? -1 : 1;
            if (ea.startPeriod !== eb.startPeriod) return ea.startPeriod - eb.startPeriod;
            if (ea.endPeriod !== eb.endPeriod) return eb.endPeriod - ea.endPeriod;
            if (ea.sortStartMin !== eb.sortStartMin) return ea.sortStartMin - eb.sortStartMin;
            return String(ea.title || '').localeCompare(String(eb.title || ''));
          });

          if (ordered.length <= maxLanes) {
            ordered.forEach((idx, lane) => {
              slots[idx] = {
                lane,
                lanes: ordered.length,
                stacked: false,
                hidden: false,
                overlap: ordered.length,
                clusterEntries: null,
              };
            });
          } else {
            const clusterEntries = ordered
              .map((idx) => entries[idx])
              .sort((a, b) => a.sortStartMin - b.sortStartMin || a.startPeriod - b.startPeriod || String(a.title || '').localeCompare(String(b.title || '')));
            ordered.forEach((idx, pos) => {
              slots[idx] = {
                lane: 0,
                lanes: 1,
                stacked: true,
                hidden: pos > 0,
                overlap: ordered.length,
                clusterEntries: pos === 0 ? clusterEntries : null,
              };
            });

            const backOrdered = ordered
              .slice(1)
              .sort((a, b) => entries[a].startPeriod - entries[b].startPeriod || entries[a].endPeriod - entries[b].endPeriod);
            const layerEnds = Array(MAX_STACK_BACK_LAYERS).fill(0);
            for (const itemIdx of backOrdered) {
              const b = entries[itemIdx];
              const layer = layerEnds.findIndex((endP) => endP < b.startPeriod);
              const assignedLayer = layer >= 0 ? layer : Math.min(peeks.length, MAX_STACK_BACK_LAYERS - 1);
              if (layer >= 0 || peeks.filter((p) => p.frontIdx === ordered[0]).length < MAX_STACK_BACK_LAYERS) {
                if (layer >= 0) layerEnds[layer] = Math.max(layerEnds[layer], b.endPeriod);
                peeks.push({
                  frontIdx: ordered[0],
                  dayOfWeek: b.dayOfWeek,
                  startPeriod: b.startPeriod,
                  endPeriod: b.endPeriod,
                  span: b.span,
                  colorIdx: b.colorIdx,
                  depth: assignedLayer + 1,
                });
              }
            }
          }
        }
        cluster = [];
      };

      for (const { i, entry } of dayItems) {
        if (cluster.length > 0 && entry.startPeriod > clusterEnd) {
          flush();
        }
        clusterEnd = cluster.length === 0 ? entry.endPeriod : Math.max(clusterEnd, entry.endPeriod);
        cluster.push(i);
      }
      if (cluster.length > 0) flush();
    }

    return { slots, peeks };
  }

  function formatEventCountdown(ev) {
    const startDt = parseLocalDateTime(ev.start);
    if (!startDt) return '';
    const today = new Date();
    const diff = diffDays(startDt, today);
    const timePart = ev.allDay ? '' : ` ${pad2(startDt.getHours())}:${pad2(startDt.getMinutes())}`;
    if (diff === 0) return `今天${timePart}`;
    if (diff === 1) return `明天${timePart}`;
    if (diff > 1) return `还有 ${diff} 天`;
    if (diff === -1) return '昨天';
    return '已结束';
  }

  function isParcelTask(task) {
    return task.source === 'PARCEL' || Boolean(task.extra && (task.extra.code || task.extra.pickupCode));
  }

  function isExamTask(task) {
    return Boolean(
      (task.extra && (task.extra.kind === 'EXAM' || task.extra.kind === 'COUNTDOWN')) ||
        (task.id && (task.id.startsWith('jxfw-exam/') || task.id.startsWith('jxfw-course-exam/'))),
    );
  }

  const MATRIX_DEFAULT_URGENCY_WINDOW_DAYS = 2;
  const MATRIX_QUADRANTS = [
    { id: 'Q1', title: '重要且紧急', cls: 'is-q1' },
    { id: 'Q2', title: '重要不紧急', cls: 'is-q2' },
    { id: 'Q3', title: '紧急不重要', cls: 'is-q3' },
    { id: 'Q4', title: '不重要不紧急', cls: 'is-q4' },
  ];

  function isExactExamTask(task) {
    return Boolean(
      (task.extra && task.extra.kind === 'EXAM') ||
        (task.id && (task.id.startsWith('jxfw-exam/') || task.id.startsWith('jxfw-course-exam/'))),
    );
  }

  function isMatrixImportant(task) {
    return Boolean(
      isExactExamTask(task) ||
        task.important ||
        (task.extra && task.extra.important === 'true') ||
        (Number(task.priority) || 0) >= 2,
    );
  }

  function isMatrixUrgent(task, now = new Date(), urgencyWindowDays = MATRIX_DEFAULT_URGENCY_WINDOW_DAYS) {
    const windowDays = Math.max(1, Number(urgencyWindowDays) || MATRIX_DEFAULT_URGENCY_WINDOW_DAYS);
    const today = new Date(now.getFullYear(), now.getMonth(), now.getDate());
    const cutoffStr = formatDate(addDays(today, windowDays - 1));
    if (task.due) {
      const dueDt = parseLocalDateTime(task.due);
      if (dueDt) {
        const hasTime = Boolean(task.dueHasTime || task.dueBeforeNextClass);
        if (hasTime && dueDt.getTime() < now.getTime()) return true;
        return formatDate(dueDt) <= cutoffStr;
      }
    }
    const startRaw = task.startDate || task.blockStart;
    if (startRaw) {
      const startDt = parseLocalDateTime(startRaw);
      if (startDt) return formatDate(startDt) <= cutoffStr;
    }
    return false;
  }

  function quadrantOf(task, now = new Date(), urgencyWindowDays = MATRIX_DEFAULT_URGENCY_WINDOW_DAYS) {
    const urgent = isMatrixUrgent(task, now, urgencyWindowDays);
    const important = isMatrixImportant(task);
    if (urgent && important) return 'Q1';
    if (!urgent && important) return 'Q2';
    if (urgent) return 'Q3';
    return 'Q4';
  }

  function groupTasksByQuadrant(tasks, now = new Date(), urgencyWindowDays = MATRIX_DEFAULT_URGENCY_WINDOW_DAYS) {
    const buckets = { Q1: [], Q2: [], Q3: [], Q4: [] };
    for (const t of tasks) {
      if (!t || t.deletedAt != null || t.parentId || t.done || t.dropped) continue;
      buckets[quadrantOf(t, now, urgencyWindowDays)].push(t);
    }
    for (const key of ['Q1', 'Q2', 'Q3', 'Q4']) {
      buckets[key].sort((a, b) => {
        const da = a.due ? parseLocalDateTime(a.due) : null;
        const db = b.due ? parseLocalDateTime(b.due) : null;
        if ((da == null) !== (db == null)) return da == null ? 1 : -1;
        if (da && db && da.getTime() !== db.getTime()) return da.getTime() - db.getTime();
        const pa = Number(a.priority) || 0;
        const pb = Number(b.priority) || 0;
        if (pa !== pb) return pb - pa;
        return (Number(a.sortOrder) || 0) - (Number(b.sortOrder) || 0);
      });
    }
    return buckets;
  }

  function buildMovedToQuadrantTask(task, targetQuadrant, now = new Date(), urgencyWindowDays = MATRIX_DEFAULT_URGENCY_WINDOW_DAYS) {
    const wantImportant = targetQuadrant === 'Q1' || targetQuadrant === 'Q2';
    const wantUrgent = targetQuadrant === 'Q1' || targetQuadrant === 'Q3';
    const alreadyUrgent = isMatrixUrgent(task, now, urgencyWindowDays);
    const windowDays = Math.max(1, Number(urgencyWindowDays) || MATRIX_DEFAULT_URGENCY_WINDOW_DAYS);
    const today = new Date(now.getFullYear(), now.getMonth(), now.getDate());
    const curPriority = Number(task.priority) || 0;

    let nextPriority = curPriority;
    if (wantImportant) {
      if (curPriority < 2) nextPriority = targetQuadrant === 'Q1' ? 3 : 2;
    } else if (curPriority >= 2) {
      nextPriority = targetQuadrant === 'Q3' ? 1 : 0;
    }

    const nextExtra = Object.assign({}, task.extra || {});
    if (!wantImportant && Object.prototype.hasOwnProperty.call(nextExtra, 'important')) {
      delete nextExtra.important;
    }

    const updated = Object.assign({}, task, {
      priority: nextPriority,
      important: wantImportant,
      extra: nextExtra,
    });

    if (wantUrgent && !alreadyUrgent) {
      const origDt = task.dueHasTime && task.due ? parseLocalDateTime(task.due) : null;
      let resolvedTime = '23:59';
      let nextHasTime = false;
      if (origDt) {
        const candidate = new Date(today.getFullYear(), today.getMonth(), today.getDate(), origDt.getHours(), origDt.getMinutes());
        if (candidate.getTime() >= now.getTime()) {
          resolvedTime = `${pad2(origDt.getHours())}:${pad2(origDt.getMinutes())}`;
          nextHasTime = true;
        }
      }
      updated.due = `${formatDate(today)}T${resolvedTime}`;
      updated.dueHasTime = nextHasTime;
      updated.startDate = null;
      updated.blockStart = null;
      updated.dueBeforeNextClass = false;
    } else if (!wantUrgent && alreadyUrgent) {
      if (targetQuadrant === 'Q2') {
        const targetDate = addDays(today, Math.max(7, windowDays));
        const origDt = task.dueHasTime && task.due ? parseLocalDateTime(task.due) : null;
        const resolvedTime = origDt ? `${pad2(origDt.getHours())}:${pad2(origDt.getMinutes())}` : '23:59';
        updated.due = `${formatDate(targetDate)}T${resolvedTime}`;
        updated.dueHasTime = Boolean(task.dueHasTime && origDt);
        updated.startDate = null;
        updated.blockStart = null;
        updated.dueBeforeNextClass = false;
      } else {
        updated.due = null;
        updated.dueHasTime = false;
        updated.startDate = null;
        updated.blockStart = null;
        updated.dueBeforeNextClass = false;
      }
    }

    return updated;
  }

  async function moveTaskToQuadrant(task, targetQuadrant) {
    if (!task || !targetQuadrant) return false;
    const prevSnap = cloneRecord(task);
    const updated = buildMovedToQuadrantTask(task, targetQuadrant, new Date());
    const meta = MATRIX_QUADRANTS.find((q) => q.id === targetQuadrant);
    const qLabel = meta ? meta.title : targetQuadrant;
    const wire = buildWireRecord('task', 'Task', updated);
    const ok = await pushWireRecords([wire], null, {
      preserveInspector: true,
      preserveTopbar: true,
    });
    if (ok) {
      state.matrixOpenMoveMenuTaskId = null;
      pushUndoableEntry({
        message: `已移至${qLabel}`,
        undoMessage: '已撤销象限移动',
        items: [
          {
            typeTag: 'task',
            kindName: 'Task',
            record: Object.assign({}, prevSnap, { updatedAt: wire.updatedAt, deletedAt: null }),
            tombstone: false,
          },
        ],
      });
    }
    return ok;
  }

  async function quickAddInQuadrant(targetQuadrant, rawTitle) {
    const title = String(rawTitle || '').trim();
    if (!title) return false;
    const now = new Date();
    const todayStr = formatDate(now);
    const isUrgent = targetQuadrant === 'Q1' || targetQuadrant === 'Q3';
    const isImportant = targetQuadrant === 'Q1' || targetQuadrant === 'Q2';
    const priorityMap = { Q1: 3, Q2: 2, Q3: 1, Q4: 0 };
    const activeListId = state.taskListFilter && state.taskLists.has(state.taskListFilter) ? state.taskListFilter : null;
    const extra = state.taskFilter === 'exam' ? { kind: 'EXAM' } : {};
    const record = {
      id: uuid(),
      title,
      note: '',
      listId: activeListId,
      tags: [],
      priority: priorityMap[targetQuadrant] ?? 0,
      important: isImportant,
      startDate: null,
      due: isUrgent ? `${todayStr}T23:59` : null,
      dueHasTime: false,
      estimateMinutes: null,
      done: false,
      doneAt: null,
      dropped: false,
      parentId: null,
      repeat: null,
      remindMinutes: null,
      remindMinutesList: [],
      remindPersistent: false,
      courseId: null,
      dueBeforeNextClass: false,
      blockStart: null,
      blockMinutes: null,
      sortOrder: 0,
      source: 'MANUAL',
      extra,
      attachments: [],
    };
    const meta = MATRIX_QUADRANTS.find((q) => q.id === targetQuadrant);
    const qLabel = meta ? meta.title : targetQuadrant;
    const wire = buildWireRecord('task', 'Task', record);
    const ok = await pushWireRecords([wire], `已添加到${qLabel}「${title}」`, {
      preserveInspector: true,
      preserveTopbar: true,
    });
    if (ok) {
      state.matrixAddingQuadrant = null;
      refreshMainStagePreservingQuickAdd();
    }
    return ok;
  }

  function getParcelMeta(task) {
    const ex = task.extra || {};
    return {
      code: ex.code || ex.pickupCode || '',
      place: ex.place || ex.pickupPlace || task.title || '',
      company: ex.company || '',
      windowStart: ex.windowStart || '',
      windowEnd: ex.windowEnd || '',
    };
  }

  // Port of ParcelPlaceHighlight key location highlighter (safe DOM spans)
  const PARCEL_KEY_RE =
    /(?:(?:[东西南北中A-Za-z0-9一二三四五六七八九十]{1,2}区)|(?:[左右东西南北前后正侧][侧边面门口])|(?:[A-Za-z0-9一二三四五六七八九十两]{1,3}(?:号楼|栋|座|单元|号门|楼|层|排|列|组|号)))*(?:(?:丰巢|蜂巢)(?:智能)?(?:快递)?柜?|(?:智能|自助|自提|快递|近邻宝|速递易|格格|中邮)柜|[A-Za-z0-9一二三四五六七八九十两]{1,3}号?柜|(?:菜鸟|妈妈|兔喜|快宝|近邻宝|熊猫|小兵|蓝店|多多|京东|顺丰|韵达|中通|圆通|申通|极兔)?(?:驿站|代收点|快递点|取件点|自提点|快递超市|服务站|服务点|摊位|档口|货架|柜台)|[0-9一二三四五六七八九十两]{1,3}号店)(?:(?:[左右东西南北][侧边]|前面?|后面?|旁边?|门口|对面)|(?:[0-9A-Za-z一二三四五六七八九十两]{1,4}号?(?:货架|格口|号柜|柜|排|层|区|架)))*/g;

  function renderHighlightedPlace(text, taskId = null) {
    const container = el('span', { className: 'parcel-place' });
    if (!text) return container;
    const serverKey = taskId && state.parcelHighlights ? state.parcelHighlights[taskId] : '';
    if (serverKey && text.includes(serverKey)) {
      const idx = text.indexOf(serverKey);
      if (idx > 0) container.appendChild(document.createTextNode(text.slice(0, idx)));
      container.appendChild(el('span', { className: 'parcel-place-key', text: serverKey }));
      if (idx + serverKey.length < text.length) {
        container.appendChild(document.createTextNode(text.slice(idx + serverKey.length)));
      }
      return container;
    }
    PARCEL_KEY_RE.lastIndex = 0;
    let last = 0;
    let match;
    while ((match = PARCEL_KEY_RE.exec(text)) !== null) {
      if (match[0].length === 0) {
        PARCEL_KEY_RE.lastIndex += 1;
        continue;
      }
      if (match.index > last) {
        container.appendChild(document.createTextNode(text.slice(last, match.index)));
      }
      container.appendChild(el('span', { className: 'parcel-place-key', text: match[0] }));
      last = match.index + match[0].length;
    }
    if (last < text.length) {
      container.appendChild(document.createTextNode(text.slice(last)));
    }
    return container;
  }

  function resolveWorkStudyShiftContext(ym, sem) {
    const totalWeeks = Math.max(1, (sem && Number(sem.totalWeeks)) || 20);
    const targetMonth = String(ym || state.workStudyMonth || currentYearMonth());
    const m = /^(\d{4})-(\d{2})$/.exec(targetMonth);
    if (!m) {
      return {
        week: Math.min(Math.max(Number(state.currentWeek) || 1, 1), totalWeeks),
        dayOfWeek: isoDayOfWeek(new Date()),
        outOfRange: false,
        month: currentYearMonth(),
      };
    }

    const semStart = (sem && sem.week1Monday ? parseLocalDate(sem.week1Monday) : null) || getThisMonday();
    const semEnd = addDays(semStart, totalWeeks * 7 - 1);
    const toWeekDay = (d) => {
      const offset = diffDays(d, semStart);
      return {
        week: Math.floor(offset / 7) + 1,
        dayOfWeek: (offset % 7) + 1,
      };
    };

    const year = Number(m[1]);
    const month = Number(m[2]);
    const monthStart = new Date(year, month - 1, 1);
    const monthEnd = new Date(year, month, 0);

    if (targetMonth === currentYearMonth()) {
      const today = new Date();
      const todayOffset = diffDays(today, semStart);
      if (todayOffset >= 0 && todayOffset < totalWeeks * 7) {
        return Object.assign(toWeekDay(today), { outOfRange: false, month: targetMonth });
      }
    }

    if (diffDays(monthEnd, semStart) >= 0 && diffDays(monthStart, semEnd) <= 0) {
      const firstValid = diffDays(monthStart, semStart) >= 0 ? monthStart : semStart;
      return Object.assign(toWeekDay(firstValid), { outOfRange: false, month: targetMonth });
    }

    if (diffDays(monthEnd, semStart) < 0) {
      return { week: 1, dayOfWeek: 1, outOfRange: true, month: targetMonth };
    }
    return { week: totalWeeks, dayOfWeek: 7, outOfRange: true, month: targetMonth };
  }

  function openWorkStudyShiftInspector() {
    const sem = getActiveSemester();
    const ctx = resolveWorkStudyShiftContext(state.workStudyMonth, sem);
    let contextNotice = null;
    if (ctx.outOfRange) {
      const [y, m] = String(ctx.month || state.workStudyMonth || '').split('-').map(Number);
      const monthLabel = y && m ? `${y} 年 ${m} 月` : ctx.month;
      contextNotice = `所选月份（${monthLabel}）超出当前学期周次范围，已默认定位到第 ${ctx.week} 周`;
    }
    openCourseInspector(
      null,
      ctx.week,
      'SHIFT',
      { dayOfWeek: ctx.dayOfWeek },
      contextNotice ? { contextNotice } : {},
    );
  }

  function summarizeWorkStudyMonth(ym) {
    const sem = getActiveSemester();
    const defaultSem = getDefaultCurrentSemester();
    const isDefaultCurrentSemester = Boolean(sem && defaultSem && sem.id === defaultSem.id);
    const sws = state.serverWorkStudy;
    if (
      sws &&
      isDefaultCurrentSemester &&
      sws.month === ym &&
      Math.abs((sws.hourlyWage ?? state.hourlyWage) - state.hourlyWage) < 1e-4 &&
      Boolean(sws.onePeriodOneHour) === Boolean(state.onePeriodOneHour) &&
      Array.isArray(sws.shifts) &&
      sws.shifts.every((s) => s && state.courses.has(s.courseId))
    ) {
      const shifts = sws.shifts
        .map((s) => {
          const course = state.courses.get(s.courseId);
          const dt = parseLocalDate(s.date) || new Date();
          return {
            course,
            week: s.week,
            date: dt,
            dateStr: s.date,
            start: String(s.startTime || '').slice(0, 5),
            end: String(s.endTime || '').slice(0, 5),
            room: course.room || '',
            hours: Number(s.hours) || 0,
            worked: Boolean(s.worked),
          };
        })
        .sort((a, b) => (a.dateStr === b.dateStr ? a.start.localeCompare(b.start) : a.dateStr.localeCompare(b.dateStr)));
      return {
        shifts,
        workedHours: Number(sws.workedHours) || 0,
        totalHours: Number(sws.totalHours) || 0,
        estimatedWage: Number(sws.estimatedWage) || 0,
      };
    }

    if (!sem) {
      return { shifts: [], workedHours: 0, totalHours: 0, estimatedWage: 0 };
    }
    const [year, month] = ym.split('-').map(Number);
    const periods = getSemesterPeriods(sem);
    const totalWeeks = sem.totalWeeks || 20;
    const now = new Date();
    const shifts = [];

    for (let wk = 1; wk <= totalWeeks; wk += 1) {
      const occs = expandWeekCourses(sem, wk);
      for (const occ of occs) {
        if (!isShiftCourse(occ.course)) continue;
        const date = dateForWeekDay(sem, wk, occ.dayOfWeek);
        if (date.getFullYear() !== year || date.getMonth() + 1 !== month) continue;
        const range = courseTimeRange(occ, periods);
        let hours = 0;
        if (state.onePeriodOneHour && !range.custom) {
          hours = Math.max(1, (occ.endPeriod || occ.startPeriod) - (occ.startPeriod || 1) + 1);
        } else {
          const sMin = parseMinutes(range.start) || 0;
          const eMin = parseMinutes(range.end) || 0;
          hours = Math.max(0, (eMin - sMin) / 60);
        }
        const [eh, em] = range.end.split(':').map(Number);
        const endDt = new Date(date.getFullYear(), date.getMonth(), date.getDate(), eh || 0, em || 0);
        shifts.push({
          course: occ.course,
          week: wk,
          date,
          dateStr: formatDate(date),
          start: range.start,
          end: range.end,
          room: occ.room,
          hours,
          worked: endDt.getTime() <= now.getTime(),
        });
      }
    }

    shifts.sort((a, b) => (a.dateStr === b.dateStr ? a.start.localeCompare(b.start) : a.dateStr.localeCompare(b.dateStr)));
    const workedHours = shifts.filter((s) => s.worked).reduce((acc, s) => acc + s.hours, 0);
    const totalHours = shifts.reduce((acc, s) => acc + s.hours, 0);
    const estimatedWage = totalHours * state.hourlyWage;
    return { shifts, workedHours, totalHours, estimatedWage };
  }

  /* ==================== Theme ==================== */
  function applyTheme(choice) {
    state.theme = choice;
    writeLocalStorage(STORAGE.theme, choice);
    const root = document.documentElement;
    if (choice === 'light' || choice === 'dark') {
      root.setAttribute('data-theme', choice);
    } else {
      root.removeAttribute('data-theme');
    }
    const labelMap = { light: '浅色主题', dark: '深色主题', system: '跟随系统' };
    const themeLabel = labelMap[choice] || '跟随系统';
    const sidebarLabel = document.getElementById('sidebar-theme-label');
    if (sidebarLabel) sidebarLabel.textContent = themeLabel;
    const topbarThemeBtn = document.getElementById('topbar-theme-btn');
    if (topbarThemeBtn) {
      const ariaLabel = `切换主题（当前：${themeLabel}）`;
      topbarThemeBtn.setAttribute('aria-label', ariaLabel);
      topbarThemeBtn.setAttribute('title', ariaLabel);
    }
    document.querySelectorAll('[data-theme-choice]').forEach((btn) => {
      const isActive = btn.dataset.themeChoice === choice;
      btn.classList.toggle('is-active', isActive);
      btn.setAttribute('aria-pressed', String(isActive));
    });
  }

  function cycleTheme() {
    const order = ['system', 'light', 'dark'];
    const next = order[(order.indexOf(state.theme) + 1) % order.length];
    applyTheme(next);
  }

  function setShortcutsEnabled(enabled) {
    state.shortcutsEnabled = Boolean(enabled);
    writeLocalStorage(STORAGE.shortcutsEnabled, String(state.shortcutsEnabled));
    document.querySelectorAll('[data-shortcuts-toggle]').forEach((btn) => {
      btn.setAttribute('aria-checked', String(state.shortcutsEnabled));
    });
    document.querySelectorAll('[data-shortcut-kind]').forEach((row) => {
      if (row.dataset.shortcutKind === 'escape') return;
      row.classList.toggle('is-disabled', !state.shortcutsEnabled);
    });
  }

  /* ==================== API & Sync ==================== */
  function createNetworkError(code, message) {
    const err = new Error(message);
    err.code = code;
    err.isNetworkError = true;
    return err;
  }

  async function apiFetch(path, options = {}) {
    const {
      noAuth = false,
      timeoutMs = DEFAULT_FETCH_TIMEOUT_MS,
      signal: externalSignal,
      ...fetchOptions
    } = options;
    const headers = Object.assign({ Accept: 'application/json' }, fetchOptions.headers || {});
    if (fetchOptions.body && !headers['Content-Type']) {
      headers['Content-Type'] = 'application/json; charset=utf-8';
    }
    if (state.token && !noAuth) {
      headers.Authorization = `Bearer ${state.token}`;
    }

    const controller = new AbortController();
    let timedOut = false;
    const timer =
      timeoutMs > 0
        ? setTimeout(() => {
            timedOut = true;
            controller.abort();
          }, timeoutMs)
        : null;

    const onExternalAbort = () => controller.abort();
    if (externalSignal) {
      if (externalSignal.aborted) controller.abort();
      else externalSignal.addEventListener('abort', onExternalAbort, { once: true });
    }

    let res;
    try {
      res = await fetch(path, Object.assign({}, fetchOptions, { headers, signal: controller.signal }));
    } catch (err) {
      if (timedOut || (err && err.name === 'AbortError')) {
        throw createNetworkError('timeout', '连接手机超时，请检查手机是否亮屏并保持在线');
      }
      throw createNetworkError('network', '无法连接到手机端服务，请确认在同一局域网且服务已开启');
    } finally {
      if (timer) clearTimeout(timer);
      if (externalSignal) externalSignal.removeEventListener('abort', onExternalAbort);
    }

    if (res.status === 401 && !noAuth) {
      handleUnauthorized();
      const err = new Error('会话已过期，请重新输入连接码');
      err.code = 'unauthorized';
      err.status = 401;
      throw err;
    }
    return res;
  }

  function handleUnauthorized() {
    state.token = '';
    state.user = null;
    state.undoStack = [];
    state.reauthPreserveWeek = true;
    state.connectionState = 'expired';
    state.connectionError = '';
    state.consecutivePollFailures = 0;
    sessionStorage.removeItem(STORAGE.token);
    stopPolling();
    renderConnectionBanner();
    setGateHostStatus('connected');
    showGate('会话已过期或已断开，请重新输入 6 位连接码', { preserveWorkbench: true });
  }

  function setSyncIndicator(status, label) {
    state.syncStatus = status;
    const dot = document.getElementById('sync-dot');
    const txt = document.getElementById('sync-text');
    if (!dot || !txt) return;
    const dotClass =
      status === 'syncing' || status === 'reconnecting'
        ? 'status-dot-busy'
        : status === 'error' || status === 'offline'
          ? 'status-dot-err'
          : 'status-dot-ok';
    dot.className = 'status-dot ' + dotClass;
    txt.textContent = label;
  }

  function renderConnectionBanner() {
    const banner = document.getElementById('connection-banner');
    const dot = document.getElementById('connection-banner-dot');
    const txt = document.getElementById('connection-banner-text');
    const retryBtn = document.getElementById('connection-retry-btn');
    if (!banner || !dot || !txt || !retryBtn) return;

    const show = Boolean(state.token) && (state.connectionState === 'reconnecting' || state.connectionState === 'offline');
    banner.classList.toggle('hidden', !show);
    banner.classList.toggle('is-offline', state.connectionState === 'offline');
    banner.classList.toggle('is-reconnecting', state.connectionState === 'reconnecting');
    if (!show) return;

    const isOffline = state.connectionState === 'offline';
    dot.className = 'status-dot ' + (isOffline ? 'status-dot-err' : 'status-dot-busy');
    if (state.pullInFlight) {
      txt.textContent = '正在尝试重新连接手机…';
    } else if (isOffline) {
      txt.textContent = state.connectionError || '手机端暂时无法访问，请确认手机亮屏且在同一局域网';
    } else {
      txt.textContent = state.connectionError
        ? `${state.connectionError}，正在自动重连…`
        : '与手机连接中断，正在自动重连…';
    }
    retryBtn.disabled = state.pullInFlight;
    retryBtn.textContent = state.pullInFlight ? '重连中…' : '立即重试';
  }

  function setConnectionState(nextState, errorMessage = '') {
    state.connectionState = nextState;
    state.connectionError = nextState === 'online' ? '' : (errorMessage || state.connectionError);
    if (nextState === 'online') {
      state.consecutivePollFailures = 0;
      if (!state.pullInFlight) setSyncIndicator('idle', '已同步');
    } else if (nextState === 'reconnecting') {
      if (!state.pullInFlight) setSyncIndicator('reconnecting', '重连中');
    } else if (nextState === 'offline') {
      if (!state.pullInFlight) setSyncIndicator('offline', '已离线');
    }
    renderConnectionBanner();
  }

  function applyWireRecord(w) {
    if (!w || !w.id || !w.data) return null;
    const kind = (w.data._t || w.kind || '').toLowerCase();
    const map =
      kind === 'semester' ? state.semesters :
      kind === 'course' ? state.courses :
      kind === 'courseexception' ? state.courseExceptions :
      kind === 'event' ? state.events :
      kind === 'task' ? state.tasks :
      kind === 'tasklist' ? state.taskLists :
      kind === 'focussession' ? state.focusSessions :
      null;
    if (!map) return null;

    const deleted = w.deletedAt != null || w.data.deletedAt != null;
    if (deleted) {
      map.delete(w.id);
    } else {
      map.set(w.id, Object.assign({}, w.data, { id: w.id, updatedAt: w.updatedAt, deletedAt: null }));
    }
    return { kind, id: w.id, deleted };
  }

  function buildWireRecord(typeTag, kindName, record, deletedAt = null) {
    const now = Math.max(Date.now(), (record.updatedAt || 0) + 1);
    const data = Object.assign({}, record, {
      _t: typeTag,
      id: record.id,
      updatedAt: now,
      deletedAt,
    });
    return {
      id: record.id,
      kind: kindName,
      data,
      updatedAt: now,
      deletedAt,
      seq: 0,
    };
  }

  function isEditableElement(node) {
    if (!node || node.nodeType !== 1) return false;
    const tag = node.tagName;
    return tag === 'INPUT' || tag === 'TEXTAREA' || tag === 'SELECT' || Boolean(node.isContentEditable);
  }

  function hasParcelHighlightsDiff(current, incoming) {
    if (!incoming || typeof incoming !== 'object') return false;
    const cur = current && typeof current === 'object' ? current : {};
    const incKeys = Object.keys(incoming);
    if (Object.keys(cur).length !== incKeys.length) return true;
    for (const k of incKeys) {
      if (cur[k] !== incoming[k]) return true;
    }
    return false;
  }

  function hasWorkStudyDiff(current, incoming) {
    if (!incoming || typeof incoming !== 'object') return false;
    return JSON.stringify(current || null) !== JSON.stringify(incoming);
  }

  function applyBackgroundSyncRender(syncSummary) {
    const { changedKinds, changedRecords, parcelHighlightsChanged, workStudyChanged, subscribedEventsChanged } = syncSummary;
    const topbarEl = document.querySelector('.topbar');
    const mainStageEl = document.getElementById('main-stage');
    const activeEl = document.activeElement;

    // 1. Topbar: only rebuild when semesters or task lists changed on affected views and no editable control is active
    const needsTopbar =
      (changedKinds.has('semester') && (state.view === 'timetable' || state.view === 'today')) ||
      (changedKinds.has('tasklist') && state.view === 'tasks');
    if (needsTopbar) {
      const topbarFocused = topbarEl && topbarEl.contains(activeEl) && isEditableElement(activeEl);
      if (topbarFocused || state.isComposing) {
        state.pendingTopbarRefresh = true;
      } else {
        state.pendingTopbarRefresh = false;
        renderTopbar();
      }
    }

    // 2. Main stage: update only affected views, preserving focused inputs & IME composition
    const needsMainStage =
      changedRecords.size > 0 ||
      (parcelHighlightsChanged && (state.view === 'tasks' || state.view === 'today')) ||
      (workStudyChanged && (state.view === 'workstudy' || state.view === 'tasks')) ||
      (subscribedEventsChanged && state.view === 'today');

    if (needsMainStage) {
      const quickAddEl = document.getElementById('quick-add-input');
      if (quickAddEl && (state.view === 'tasks' || state.view === 'today')) {
        refreshMainStagePreservingQuickAdd();
      } else {
        const mainFocused = mainStageEl && mainStageEl.contains(activeEl) && isEditableElement(activeEl);
        if (mainFocused || state.isComposing) {
          state.pendingMainStageRefresh = true;
        } else {
          state.pendingMainStageRefresh = false;
          renderMainStage();
        }
      }
    }

    // 3. Inspector: never tear down #inspector-body/#inspector-footer; reconcile remote updates in place
    if (state.inspector) {
      reconcileInspectorWithChanges(changedRecords);
    }
  }

  async function pullSync(fullReset = false, opts = {}) {
    const passive = Boolean(opts && opts.passive);
    if (!passive) {
      resetIdlePollBackoff();
    }
    if (!state.token || state.pullInFlight) return false;
    state.pullInFlight = true;
    const wasDisconnected = state.connectionState !== 'online';
    setSyncIndicator('syncing', wasDisconnected ? '重连中…' : '同步中…');
    renderConnectionBanner();
    const prevSemesterId = state.selectedSemesterId;
    const preserveWeekOnReset = Boolean(fullReset && state.reauthPreserveWeek);
    if (fullReset) state.reauthPreserveWeek = false;
    try {
      if (fullReset) {
        state.cursor = 0;
        state.semesters.clear();
        state.courses.clear();
        state.courseExceptions.clear();
        state.events.clear();
        state.tasks.clear();
        state.taskLists.clear();
        state.focusSessions.clear();
        state.parcelHighlights = {};
        state.parcelHighlightsRev = '';
        state.serverWorkStudy = null;
        state.workStudyRev = '';
        state.subscribedEvents = [];
        state.subscribedEventsRev = '';
      }
      let hasDataChanged = false;
      const changedKinds = new Set();
      const changedRecords = new Map();
      let parcelHighlightsChanged = false;
      let workStudyChanged = false;
      let subscribedEventsChanged = false;

      let more = true;
      let guard = 0;
      while (more && guard < 40) {
        guard += 1;
        const params = new URLSearchParams({
          since: String(state.cursor),
          limit: '500',
        });
        if (passive) params.set('passive', '1');
        if (state.cursor > 0) {
          if (state.parcelHighlightsRev) params.set('parcelHighlightsRev', state.parcelHighlightsRev);
          if (state.workStudyRev) params.set('workStudyRev', state.workStudyRev);
          if (state.subscribedEventsRev) params.set('subscribedEventsRev', state.subscribedEventsRev);
        }
        const res = await apiFetch(`/api/v1/sync/pull?${params.toString()}`);
        if (!res.ok) throw new Error(`同步失败 (${res.status})`);
        const payload = await res.json();
        const records = payload.records || [];
        if (records.length > 0) {
          hasDataChanged = true;
        }
        for (const rec of records) {
          const applied = applyWireRecord(rec);
          if (applied) {
            changedKinds.add(applied.kind);
            changedRecords.set(`${applied.kind}:${applied.id}`, applied);
          }
        }
        if (typeof payload.cursor === 'number') {
          state.cursor = payload.cursor;
        }
        if (typeof payload.parcelHighlightsRev === 'string') {
          state.parcelHighlightsRev = payload.parcelHighlightsRev;
        }
        if (typeof payload.workStudyRev === 'string') {
          state.workStudyRev = payload.workStudyRev;
        }
        if (typeof payload.subscribedEventsRev === 'string') {
          state.subscribedEventsRev = payload.subscribedEventsRev;
        }
        if (payload.parcelHighlights && typeof payload.parcelHighlights === 'object') {
          if (hasParcelHighlightsDiff(state.parcelHighlights, payload.parcelHighlights)) {
            state.parcelHighlights = Object.assign({}, payload.parcelHighlights);
            parcelHighlightsChanged = true;
            hasDataChanged = true;
          }
        }
        if (payload.workStudy && typeof payload.workStudy === 'object') {
          if (hasWorkStudyDiff(state.serverWorkStudy, payload.workStudy)) {
            state.serverWorkStudy = payload.workStudy;
            workStudyChanged = true;
            hasDataChanged = true;
          }
          if (!state.wsWageTouched && typeof payload.workStudy.hourlyWage === 'number' && payload.workStudy.hourlyWage > 0) {
            state.hourlyWage = payload.workStudy.hourlyWage;
          }
          if (!state.wsOnePeriodOneHourTouched && typeof payload.workStudy.onePeriodOneHour === 'boolean') {
            state.onePeriodOneHour = payload.workStudy.onePeriodOneHour;
          }
        }
        if (Array.isArray(payload.subscribedEvents)) {
          const prevJson = JSON.stringify(state.subscribedEvents || []);
          const nextJson = JSON.stringify(payload.subscribedEvents);
          if (prevJson !== nextJson) {
            state.subscribedEvents = payload.subscribedEvents;
            subscribedEventsChanged = true;
            hasDataChanged = true;
          }
        }
        more = Boolean(payload.more);
      }
      state.pullInFlight = false;
      state.lastSyncAt = new Date();
      const sem = getActiveSemester();
      if (fullReset && sem) {
        const maxW = sem.totalWeeks || 20;
        if (preserveWeekOnReset && prevSemesterId && sem.id === prevSemesterId) {
          state.currentWeek = Math.min(Math.max(Number(state.currentWeek) || 1, 1), maxW);
        } else {
          state.currentWeek = computeCurrentWeek(sem);
        }
      }
      setConnectionState('online');
      setSyncIndicator('idle', '已同步');
      if (wasDisconnected && state.view === 'mcp') {
        scheduleNextMcpPoll();
      }

      if (!fullReset && !hasDataChanged) {
        return true;
      }

      if (fullReset) {
        renderTopbar();
        renderMainStage();
        if (state.inspector) {
          reconcileInspectorAfterFullSync();
        }
      } else {
        applyBackgroundSyncRender({
          changedKinds,
          changedRecords,
          parcelHighlightsChanged,
          workStudyChanged,
          subscribedEventsChanged,
        });
      }
      return true;
    } catch (err) {
      state.pullInFlight = false;
      if ((err && err.code === 'unauthorized') || !state.token) {
        return false;
      }
      state.consecutivePollFailures += 1;
      const msg = (err && err.message) || '无法连接到手机端服务，请确认在同一局域网且服务已开启';
      const nextConn = !navigator.onLine || state.consecutivePollFailures >= 2 ? 'offline' : 'reconnecting';
      setConnectionState(nextConn, msg);
      return false;
    } finally {
      if (state.pollingActive && state.token) {
        scheduleNextSyncPoll();
      }
    }
  }

  async function pushWireRecords(wireRecords, successToast = '已同步到手机', options = {}) {
    if (!state.token || wireRecords.length === 0) return false;
    setSyncIndicator('syncing', '正在推送…');
    try {
      const res = await apiFetch('/api/v1/sync/push', {
        method: 'POST',
        body: JSON.stringify({ records: wireRecords }),
      });
      if (!res.ok) {
        const errBody = await res.json().catch(() => ({}));
        throw new Error(errBody.message || `推送失败 (${res.status})`);
      }
      const data = await res.json();
      if (typeof data.cursor === 'number') {
        state.cursor = Math.max(state.cursor, data.cursor);
      }
      const rejected = data.rejected || [];
      if (rejected.length > 0) {
        for (const r of rejected) applyWireRecord(r);
        toast(options.conflictToast || '存在更新冲突，已从手机端刷新最新数据', true);
        if (typeof options.onConflict === 'function') {
          options.onConflict(rejected);
        }
        await pullSync(false);
        return false;
      }
      const committedRecords = Array.isArray(data.records) ? data.records : [];
      const committedById = new Map();
      for (const rec of committedRecords) {
        if (rec && rec.id) committedById.set(rec.id, rec);
      }
      let touchedSemester = false;
      let touchedWorkStudy = false;
      for (const w of wireRecords) {
        const committed = committedById.get(w.id);
        if (committed) {
          if (typeof committed.updatedAt === 'number') {
            w.updatedAt = committed.updatedAt;
          }
          if (Object.prototype.hasOwnProperty.call(committed, 'deletedAt')) {
            w.deletedAt = committed.deletedAt;
          }
          if (committed.data && typeof committed.data === 'object') {
            w.data = committed.data;
          }
          if (typeof committed.seq === 'number') {
            w.seq = committed.seq;
          }
        }
        const applied = applyWireRecord(committed || w);
        if (applied) {
          if (applied.kind === 'semester') touchedSemester = true;
          if (applied.kind === 'course' || applied.kind === 'courseexception' || applied.kind === 'semester') {
            touchedWorkStudy = true;
          }
        }
      }
      if (touchedWorkStudy) {
        state.serverWorkStudy = null;
        state.workStudyRev = '';
      }
      state.lastSyncAt = new Date();
      setConnectionState('online');
      setSyncIndicator('idle', '已同步');
      if (successToast) toast(successToast);

      if (!options.preserveTopbar && touchedSemester) {
        renderTopbar();
      }
      if ((state.view === 'tasks' || state.view === 'today') && document.getElementById('quick-add-input')) {
        refreshMainStagePreservingQuickAdd();
      } else {
        renderMainStage();
      }
      if (state.cancelledModal) {
        renderCancelledModal();
      }
      if (state.inspector && !options.preserveInspector) {
        renderInspector();
      }
      return true;
    } catch (err) {
      if ((err && err.code === 'unauthorized') || !state.token) {
        return false;
      }
      if (err && err.isNetworkError) {
        state.consecutivePollFailures = Math.max(1, state.consecutivePollFailures + 1);
        const nextConn = !navigator.onLine || state.consecutivePollFailures >= 2 ? 'offline' : 'reconnecting';
        setConnectionState(nextConn, err.message);
        if (state.pollingActive) scheduleNextSyncPoll();
      } else {
        setSyncIndicator('error', '推送失败');
      }
      toast((err && err.message) || '推送失败，请稍后重试', true);
      return false;
    }
  }

  function cloneRecord(rec) {
    return JSON.parse(JSON.stringify(rec));
  }

  function collectDescendantTasks(parentId) {
    const collected = [];
    const seen = new Set([parentId]);
    let frontier = [parentId];
    while (frontier.length > 0) {
      const next = [];
      for (const t of state.tasks.values()) {
        if (t.parentId && frontier.includes(t.parentId) && !seen.has(t.id)) {
          seen.add(t.id);
          collected.push(t);
          next.push(t.id);
        }
      }
      frontier = next;
    }
    return collected;
  }

  function pushUndoableEntry({ message, undoMessage, items }) {
    const entry = {
      id: uuid(),
      undoMessage: undoMessage || '已撤销更改',
      items,
      toastHandle: null,
    };
    state.undoStack.push(entry);
    if (state.undoStack.length > 20) {
      state.undoStack.shift();
    }
    entry.toastHandle = toast(message, {
      actionLabel: '撤销',
      duration: 8000,
      onAction: () => {
        performUndo(entry.id);
      },
    });
    return entry;
  }

  async function performUndo(entryId = null) {
    if (!state.token || state.undoInFlight || state.undoStack.length === 0) return;
    let idx = state.undoStack.length - 1;
    if (entryId) {
      idx = state.undoStack.findIndex((item) => item.id === entryId);
      if (idx === -1) return;
    }
    const entry = state.undoStack[idx];
    const removeEntry = () => {
      const currentIdx = state.undoStack.findIndex((item) => item.id === entry.id);
      if (currentIdx !== -1) {
        state.undoStack.splice(currentIdx, 1);
      }
      if (entry.toastHandle) {
        entry.toastHandle.dismiss();
        entry.toastHandle = null;
      }
    };

    state.undoInFlight = true;
    let conflicted = false;
    try {
      const now = Date.now();
      const wireRecords = entry.items.map((item) =>
        buildWireRecord(item.typeTag, item.kindName, item.record, item.tombstone ? now : null),
      );
      if (wireRecords.length === 0) {
        removeEntry();
        return;
      }
      let allOk = true;
      for (let offset = 0; offset < wireRecords.length; offset += MAX_PUSH_BATCH) {
        const chunk = wireRecords.slice(offset, offset + MAX_PUSH_BATCH);
        const isLast = offset + MAX_PUSH_BATCH >= wireRecords.length;
        const ok = await pushWireRecords(chunk, isLast ? entry.undoMessage : null, {
          conflictToast: '手机端已有较新修改，无法撤销，已刷新最新数据',
          onConflict: () => {
            conflicted = true;
          },
        });
        if (!ok) {
          allOk = false;
          if (!conflicted && offset > 0) {
            entry.items = entry.items.slice(offset);
          }
          break;
        }
      }
      if (allOk || conflicted) {
        removeEntry();
      }
    } finally {
      state.undoInFlight = false;
    }
  }

  async function fetchMcpStatus(silent = false, opts = {}) {
    if (!state.token) return;
    const passive = opts && typeof opts.passive === 'boolean' ? opts.passive : silent;
    if (!passive) {
      resetIdlePollBackoff();
    }
    if (!silent) {
      state.mcpLoading = true;
      state.mcpError = '';
      if (state.view === 'mcp') renderMainStage();
    }
    try {
      const path = passive ? '/api/v1/mcp/status?passive=1' : '/api/v1/mcp/status';
      const res = await apiFetch(path);
      if (res.status === 404) {
        state.mcpStatus = null;
        state.mcpError = '当前手机端未开放 MCP 状态接口';
      } else if (!res.ok) {
        const body = await res.json().catch(() => ({}));
        state.mcpError = body.message || `获取 MCP 状态失败 (${res.status})`;
      } else {
        state.mcpStatus = await res.json();
        state.mcpError = '';
      }
    } catch (err) {
      if (err && err.code === 'unauthorized') return;
      state.mcpError = (err && err.message) || '无法获取 MCP 状态';
    } finally {
      state.mcpLoading = false;
      if (state.view === 'mcp') renderMainStage();
      if (state.pollingActive && state.token && state.view === 'mcp') {
        scheduleNextMcpPoll();
      }
    }
  }

  function currentSyncDelayMs() {
    if (state.connectionState === 'online' && state.consecutivePollFailures === 0) {
      const idx = Math.min(Math.max(0, state.idleSyncPollStep), IDLE_SYNC_BACKOFF_MS.length - 1);
      return IDLE_SYNC_BACKOFF_MS[idx];
    }
    const idx = Math.min(Math.max(0, state.consecutivePollFailures - 1), OFFLINE_BACKOFF_MS.length - 1);
    return OFFLINE_BACKOFF_MS[idx];
  }

  function currentMcpDelayMs() {
    const idx = Math.min(Math.max(0, state.idleMcpPollStep), IDLE_MCP_BACKOFF_MS.length - 1);
    return IDLE_MCP_BACKOFF_MS[idx];
  }

  function resetIdlePollBackoff(opts = {}) {
    const hadBackoff = state.idleSyncPollStep > 0 || state.idleMcpPollStep > 0;
    state.idleSyncPollStep = 0;
    state.idleMcpPollStep = 0;
    if (opts.reschedule && hadBackoff && state.pollingActive && state.token && document.visibilityState === 'visible') {
      if (state.pollTimer && !state.pullInFlight) {
        scheduleNextSyncPoll();
      }
      if (state.mcpPollTimer && state.view === 'mcp') {
        scheduleNextMcpPoll();
      }
    }
  }

  function clearPollTimers() {
    if (state.pollTimer) clearTimeout(state.pollTimer);
    if (state.mcpPollTimer) clearTimeout(state.mcpPollTimer);
    state.pollTimer = null;
    state.mcpPollTimer = null;
  }

  function scheduleNextSyncPoll(delayOverrideMs) {
    if (state.pollTimer) {
      clearTimeout(state.pollTimer);
      state.pollTimer = null;
    }
    if (!state.pollingActive || !state.token) return;
    if (document.visibilityState !== 'visible') return;
    const delay = typeof delayOverrideMs === 'number' ? delayOverrideMs : currentSyncDelayMs();
    state.pollTimer = setTimeout(() => {
      state.pollTimer = null;
      if (!state.pollingActive || !state.token || document.visibilityState !== 'visible') return;
      if (!state.pullInFlight) {
        state.idleSyncPollStep = Math.min(state.idleSyncPollStep + 1, IDLE_SYNC_BACKOFF_MS.length - 1);
        pullSync(false, { passive: true });
      } else {
        scheduleNextSyncPoll();
      }
    }, delay);
  }

  function scheduleNextMcpPoll() {
    if (state.mcpPollTimer) {
      clearTimeout(state.mcpPollTimer);
      state.mcpPollTimer = null;
    }
    if (!state.pollingActive || !state.token) return;
    if (document.visibilityState !== 'visible' || state.view !== 'mcp') return;
    if (state.connectionState !== 'online') return;
    const delay = currentMcpDelayMs();
    state.mcpPollTimer = setTimeout(() => {
      state.mcpPollTimer = null;
      if (!state.pollingActive || !state.token || document.visibilityState !== 'visible' || state.view !== 'mcp') return;
      state.idleMcpPollStep = Math.min(state.idleMcpPollStep + 1, IDLE_MCP_BACKOFF_MS.length - 1);
      fetchMcpStatus(true, { passive: true });
    }, delay);
  }

  function startPolling() {
    stopPolling();
    state.pollingActive = true;
    resetIdlePollBackoff();
    scheduleNextSyncPoll();
    scheduleNextMcpPoll();
  }

  function stopPolling() {
    state.pollingActive = false;
    resetIdlePollBackoff();
    clearPollTimers();
  }

  /* ==================== Gate & Auth UI ==================== */
  function setGateHostStatus(status) {
    state.gateHostStatus = status;
    const pill = document.getElementById('gate-host-pill');
    const dot = document.getElementById('gate-host-dot');
    const statusEl = document.getElementById('gate-host-status');
    const retryBtn = document.getElementById('gate-retry-btn');
    if (!pill || !dot || !statusEl || !retryBtn) return;

    pill.dataset.status = status;
    if (status === 'connected') {
      dot.className = 'status-dot status-dot-ok';
      statusEl.textContent = '局域网直连';
      retryBtn.classList.add('hidden');
    } else if (status === 'offline') {
      dot.className = 'status-dot status-dot-err';
      statusEl.textContent = '手机服务不可达';
      retryBtn.classList.remove('hidden');
    } else {
      dot.className = 'status-dot status-dot-busy';
      statusEl.textContent = '正在连接手机…';
      retryBtn.classList.add('hidden');
    }
  }

  async function probeGateHost() {
    setGateHostStatus('connecting');
    try {
      const res = await apiFetch('/api/v1/mode', { noAuth: true });
      if (res.ok) {
        setGateHostStatus('connected');
        return true;
      }
      setGateHostStatus('offline');
      return false;
    } catch {
      setGateHostStatus('offline');
      return false;
    }
  }

  function setPinInvalid(invalid) {
    document.querySelectorAll('.pin-input').forEach((input) => {
      if (invalid) input.setAttribute('aria-invalid', 'true');
      else input.removeAttribute('aria-invalid');
    });
  }
  function showGate(errorMsg = '', options = {}) {
    const preserveWorkbench = Boolean(options && options.preserveWorkbench);
    const shell = document.getElementById('app-shell');
    const gate = document.getElementById('gate-view');
    shell.classList.add('hidden');
    shell.hidden = true;
    document.getElementById('drawer-scrim').classList.add('hidden');
    gate.classList.remove('hidden');
    gate.hidden = false;
    state.weekPopoverOpen = false;
    weekPopoverFocus.clearTrigger();
    closeCreateMenu({ restoreFocus: false });
    closeShortcutHelp({ restoreFocus: false });
    closeCancelledModal({ restoreFocus: false });
    if (preserveWorkbench) {
      if (state.inspector && state.inspector.pendingAction) {
        state.inspector.pendingAction = null;
        renderInspectorBanners();
      }
      inspectorFocus.syncModalState();
    } else {
      closeInspector(false, true);
    }
    const errEl = document.getElementById('gate-error');
    if (errorMsg) {
      errEl.textContent = errorMsg;
      errEl.classList.remove('hidden');
      setPinInvalid(true);
    } else {
      errEl.textContent = '';
      errEl.classList.add('hidden');
      setPinInvalid(false);
    }
    const firstPin = document.getElementById('pin-0');
    if (firstPin) firstPin.focus();
  }

  function showWorkbench() {
    const gate = document.getElementById('gate-view');
    const shell = document.getElementById('app-shell');
    gate.classList.add('hidden');
    gate.hidden = true;
    shell.classList.remove('hidden');
    shell.hidden = false;
    renderAll();
    startPolling();
  }

  function startLockout(seconds) {
    const sec = Math.max(1, Number(seconds) || 30);
    state.lockoutUntil = Date.now() + sec * 1000;
    const btn = document.getElementById('unlock-btn');
    const label = document.getElementById('unlock-btn-label');
    const errEl = document.getElementById('gate-error');
    if (state.lockoutTimer) clearInterval(state.lockoutTimer);

    const tick = () => {
      const rem = Math.ceil((state.lockoutUntil - Date.now()) / 1000);
      if (rem <= 0) {
        clearInterval(state.lockoutTimer);
        state.lockoutTimer = null;
        btn.disabled = false;
        label.textContent = '连接并解锁';
        errEl.classList.add('hidden');
        setPinInvalid(false);
      } else {
        btn.disabled = true;
        label.textContent = `已锁定 (${rem}s)`;
        errEl.textContent = `尝试次数过多，请 ${rem} 秒后再试`;
        errEl.classList.remove('hidden');
        setPinInvalid(true);
      }
    };
    tick();
    state.lockoutTimer = setInterval(tick, 500);
  }

  function initPinGate() {
    const hostEl = document.getElementById('gate-host-text');
    if (hostEl) hostEl.textContent = window.location.host || 'localhost';

    const inputs = Array.from(document.querySelectorAll('.pin-input'));
    const form = document.getElementById('pin-form');
    const errEl = document.getElementById('gate-error');
    const btn = document.getElementById('unlock-btn');
    const label = document.getElementById('unlock-btn-label');

    inputs.forEach((input, idx) => {
      input.addEventListener('input', () => {
        const digits = input.value.replace(/\D/g, '');
        input.value = digits.slice(-1);
        errEl.classList.add('hidden');
        setPinInvalid(false);
        if (input.value && idx < inputs.length - 1) {
          inputs[idx + 1].focus();
        } else if (input.value && idx === inputs.length - 1) {
          const allFilled = inputs.every((i) => i.value.trim().length === 1);
          if (allFilled && Date.now() >= state.lockoutUntil && !btn.disabled) {
            form.requestSubmit();
          }
        }
      });

      input.addEventListener('keydown', (e) => {
        if (e.key === 'Backspace' && !input.value && idx > 0) {
          e.preventDefault();
          inputs[idx - 1].value = '';
          inputs[idx - 1].focus();
          errEl.classList.add('hidden');
          setPinInvalid(false);
        } else if (e.key === 'ArrowLeft' && idx > 0) {
          inputs[idx - 1].focus();
        } else if (e.key === 'ArrowRight' && idx < inputs.length - 1) {
          inputs[idx + 1].focus();
        }
      });

      input.addEventListener('paste', (e) => {
        e.preventDefault();
        const pasted = (e.clipboardData || window.clipboardData).getData('text').replace(/\D/g, '').slice(0, 6);
        errEl.classList.add('hidden');
        setPinInvalid(false);
        pasted.split('').forEach((ch, i) => {
          if (inputs[i]) inputs[i].value = ch;
        });
        const focusIdx = Math.min(pasted.length, inputs.length - 1);
        inputs[focusIdx].focus();
        if (pasted.length === 6) {
          form.requestSubmit();
        }
      });
    });

    form.addEventListener('submit', async (e) => {
      e.preventDefault();
      if (Date.now() < state.lockoutUntil) return;
      const pin = inputs.map((i) => i.value.trim()).join('');
      if (pin.length < 6) {
        errEl.textContent = '请输入完整的 6 位数字连接码';
        errEl.classList.remove('hidden');
        setPinInvalid(true);
        const empty = inputs.find((i) => !i.value);
        if (empty) empty.focus();
        return;
      }

      btn.disabled = true;
      label.textContent = '正在验证连接…';
      errEl.classList.add('hidden');
      setPinInvalid(false);
      try {
        const res = await apiFetch('/api/v1/login', {
          method: 'POST',
          noAuth: true,
          body: JSON.stringify({
            username: 'lan',
            password: pin,
            deviceName: 'Goke Desktop Web',
          }),
        });
        if (res.status === 429) {
          setGateHostStatus('connected');
          const retry = res.headers.get('Retry-After') || '30';
          startLockout(parseInt(retry, 10));
          return;
        }
        setGateHostStatus('connected');
        const data = await res.json().catch(() => ({}));
        if (!res.ok) {
          errEl.textContent = data.message || '连接码不正确';
          errEl.classList.remove('hidden');
          setPinInvalid(true);
          inputs.forEach((i) => { i.value = ''; });
          inputs[0].focus();
          return;
        }
        state.token = data.token || '';
        state.user = data.user || { username: '本机 (局域网)', mode: 'lan' };
        sessionStorage.setItem(STORAGE.token, state.token);
        setPinInvalid(false);
        inputs.forEach((i) => { i.value = ''; });
        setConnectionState('online');
        showWorkbench();
        await pullSync(true);
      } catch (err) {
        setGateHostStatus('offline');
        errEl.textContent = (err && err.message) || '无法连接到手机端服务，请确认局域网服务已开启';
        errEl.classList.remove('hidden');
        setPinInvalid(true);
      } finally {
        if (Date.now() >= state.lockoutUntil) {
          btn.disabled = false;
          label.textContent = '连接并解锁';
        }
      }
    });
  }

  async function doLogout() {
    try {
      await apiFetch('/api/v1/logout', { method: 'POST' });
    } catch {
      // ignore network error on logout
    }
    state.token = '';
    state.user = null;
    state.undoStack = [];
    state.reauthPreserveWeek = false;
    state.selectedSemesterId = null;
    state.connectionState = 'online';
    state.connectionError = '';
    state.consecutivePollFailures = 0;
    sessionStorage.removeItem(STORAGE.token);
    stopPolling();
    closeInspector(false, true);
    renderConnectionBanner();
    showGate();
    toast('已断开局域网会话');
  }

  /* ==================== Navigation & Topbar ==================== */
  function isInspectorCompatible(kind, view) {
    if (kind === 'course') {
      return view === 'timetable' || view === 'today' || view === 'workstudy';
    }
    if (kind === 'event') {
      return view === 'timetable' || view === 'today' || view === 'tasks';
    }
    if (kind === 'task') {
      return view === 'tasks' || view === 'today';
    }
    return false;
  }

  function closeWeekPopover(rerender = true, { restoreFocus = false } = {}) {
    if (!state.weekPopoverOpen) return;
    state.weekPopoverOpen = false;
    if (rerender) renderTopbar();
    weekPopoverFocus.syncState();
    if (restoreFocus) weekPopoverFocus.restoreFocus();
    else weekPopoverFocus.clearTrigger();
  }

  function closeCreateMenu({ restoreFocus = false } = {}) {
    const wasOpen = Boolean(state.createMenuOpen);
    state.createMenuOpen = false;
    const menu = document.getElementById('primary-create-menu');
    const toggleBtn = document.getElementById('primary-create-menu-btn');
    if (menu) {
      menu.classList.add('hidden');
      menu.replaceChildren();
    }
    if (toggleBtn) {
      toggleBtn.classList.remove('is-open');
      toggleBtn.setAttribute('aria-expanded', 'false');
    }
    createMenuFocus.syncState();
    if (wasOpen && restoreFocus) createMenuFocus.restoreFocus();
    else createMenuFocus.clearTrigger();
  }

  function renderCreateMenu() {
    const menu = document.getElementById('primary-create-menu');
    const toggleBtn = document.getElementById('primary-create-menu-btn');
    if (!menu || !toggleBtn) return;
    if (!state.createMenuOpen || !isInspectorCompatible('event', state.view)) {
      closeCreateMenu({ restoreFocus: false });
      return;
    }
    menu.replaceChildren(
      el(
        'button',
        {
          id: 'create-menu-event-btn',
          type: 'button',
          role: 'menuitem',
          className: 'create-menu-item',
          dataset: { createAction: 'event', overlayInitial: 'true' },
          onClick: () => {
            closeCreateMenu({ restoreFocus: true });
            openEventInspector(null);
          },
        },
        el('span', { className: 'create-menu-item-icon', 'aria-hidden': 'true' }, icon('calendar', 'ic-18')),
        el(
          'span',
          { className: 'create-menu-item-body' },
          el('span', { className: 'label-lg', text: '新建日程' }),
          el('span', { className: 'label-md text-muted', text: '普通日程 / 考试 / 倒计时 / 排班' }),
        ),
        el('span', { className: 'kbd', 'aria-hidden': 'true', text: 'E' }),
      ),
    );
    menu.classList.remove('hidden');
    toggleBtn.classList.add('is-open');
    toggleBtn.setAttribute('aria-expanded', 'true');
    createMenuFocus.syncState();
  }

  function openCreateMenu() {
    if (!isInspectorCompatible('event', state.view)) return;
    closeWeekPopover(false, { restoreFocus: false });
    createMenuFocus.captureTrigger();
    state.createMenuOpen = true;
    renderCreateMenu();
  }

  function toggleCreateMenu() {
    if (state.createMenuOpen) closeCreateMenu({ restoreFocus: true });
    else openCreateMenu();
  }

  function openShortcutHelp() {
    closeWeekPopover(false, { restoreFocus: false });
    closeCreateMenu({ restoreFocus: false });
    closeCancelledModal({ restoreFocus: false });
    shortcutHelpFocus.captureTrigger();
    state.shortcutHelpOpen = true;
    renderShortcutHelp();
  }

  function closeShortcutHelp({ restoreFocus = true } = {}) {
    const wasOpen = state.shortcutHelpOpen;
    state.shortcutHelpOpen = false;
    const modal = document.getElementById('shortcut-help-modal');
    if (modal) {
      modal.classList.add('hidden');
      modal.replaceChildren();
    }
    shortcutHelpFocus.syncState();
    if (wasOpen && restoreFocus) shortcutHelpFocus.restoreFocus();
    else shortcutHelpFocus.clearTrigger();
  }

  function toggleShortcutHelp() {
    if (state.shortcutHelpOpen) closeShortcutHelp({ restoreFocus: true });
    else openShortcutHelp();
  }

  function renderShortcutHelp() {
    const modal = document.getElementById('shortcut-help-modal');
    if (!modal) return;
    if (!state.shortcutHelpOpen) {
      modal.classList.add('hidden');
      modal.replaceChildren();
      shortcutHelpFocus.syncState();
      return;
    }
    modal.replaceChildren(
      el(
        'section',
        { className: 'shortcut-modal surface-card' },
        el(
          'div',
          { className: 'section-head' },
          el(
            'div',
            null,
            el('h2', { id: 'shortcut-help-title', className: 'title-md', text: '键盘快捷键' }),
            el('span', { className: 'label-md text-muted', text: '在非输入状态下随时可用' }),
          ),
          el(
            'button',
            {
              type: 'button',
              className: 'icon-btn',
              'aria-label': '关闭快捷键帮助',
              dataset: { overlayInitial: 'true' },
              onClick: () => closeShortcutHelp({ restoreFocus: true }),
            },
            icon('close', 'ic-18'),
          ),
        ),
        el(
          'div',
          { className: 'kv-list' },
          SHORTCUT_ITEMS.map(([desc, keyText]) =>
            el(
              'div',
              { className: 'kv-row' },
              el('span', { className: 'label-md text-muted', text: desc }),
              el('span', { className: 'kbd', text: keyText }),
            ),
          ),
        ),
      ),
    );
    modal.classList.remove('hidden');
    shortcutHelpFocus.syncState();
  }

  /* ==================== Global Cross-Entity Search & Command Palette ==================== */
  const COMMAND_PALETTE_CATEGORIES = [
    ['all', '全部'],
    ['courses', '课程'],
    ['todos', '待办'],
    ['events', '日程'],
    ['exams', '考试'],
  ];

  const COMMAND_PALETTE_SECTION_LABELS = {
    courses: '课程',
    exams: '考试',
    events: '日程',
    todos: '待办',
  };

  function parseGlobalSearchQuery(rawInput) {
    const words = [];
    const lists = [];
    const tags = [];
    let priority = null;
    const trimmed = String(rawInput || '').trim();
    if (!trimmed) return { words, lists, tags, priority, isEmpty: true };
    const tokens = trimmed.split(/\s+/);
    for (const raw of tokens) {
      if (!raw) continue;
      if (raw.startsWith('#') && raw.length > 1) {
        lists.push(raw.slice(1).toLowerCase());
      } else if (raw.startsWith('@') && raw.length > 1) {
        tags.push(raw.slice(1).toLowerCase());
      } else if (raw.startsWith('!') || raw.startsWith('！')) {
        const val = raw.slice(1).toLowerCase();
        if (val === '高' || val === 'high' || val === '3') priority = 3;
        else if (val === '中' || val === 'mid' || val === '2') priority = 2;
        else if (val === '低' || val === 'low' || val === '1') priority = 1;
      } else {
        words.push(raw.toLowerCase());
      }
    }
    const isEmpty = words.length === 0 && lists.length === 0 && tags.length === 0 && priority === null;
    return { words, lists, tags, priority, isEmpty };
  }

  function isTaskExamRecord(task) {
    if (!task) return false;
    const extra = task.extra || {};
    const id = String(task.id || '');
    return extra.kind === 'EXAM' || id.startsWith('jxfw-exam/') || id.startsWith('jxfw-course-exam/');
  }

  function scoreCourseHit(course, words, fullWordsQuery) {
    if (!words.length) return null;
    const name = String(course.name || '').toLowerCase();
    const teacher = String(course.teacher || '').toLowerCase();
    const room = String(course.room || '').toLowerCase();
    const note = String(course.note || '').toLowerCase();
    let score = fullWordsQuery && name === fullWordsQuery ? 100 : 0;
    for (const w of words) {
      if (name === w) score += 100;
      else if (name.startsWith(w)) score += 60;
      else if (name.includes(w)) score += 40;
      else if (teacher.includes(w) || room.includes(w)) score += 20;
      else if (note.includes(w)) score += 10;
      else return null;
    }
    return score;
  }

  function scoreEventHit(ev, words, fullWordsQuery) {
    if (!words.length) return null;
    const title = String(ev.title || '').toLowerCase();
    const location = String(ev.location || '').toLowerCase();
    const category = String(ev.category || '').toLowerCase();
    const note = String(ev.note || '').toLowerCase();
    let score = fullWordsQuery && title === fullWordsQuery ? 100 : 0;
    for (const w of words) {
      if (title === w) score += 100;
      else if (title.startsWith(w)) score += 60;
      else if (title.includes(w)) score += 40;
      else if (location.includes(w) || category.includes(w)) score += 20;
      else if (note.includes(w)) score += 10;
      else return null;
    }
    return score;
  }

  function scoreTaskHit(task, subs, listName, linkedCourseName, parsed, fullWordsQuery) {
    const lowerList = listName ? String(listName).toLowerCase() : '';
    if (parsed.lists.length > 0 && parsed.lists.some((l) => !lowerList || !lowerList.includes(l))) {
      return null;
    }
    const lowerTags = Array.isArray(task.tags) ? task.tags.map((t) => String(t || '').toLowerCase()) : [];
    if (parsed.tags.length > 0 && parsed.tags.some((t) => !lowerTags.some((tag) => tag.includes(t)))) {
      return null;
    }
    if (parsed.priority !== null && Number(task.priority || 0) !== parsed.priority) {
      return null;
    }
    const title = String(task.title || '').toLowerCase();
    const note = String(task.note || '').toLowerCase();
    const courseLower = linkedCourseName ? String(linkedCourseName).toLowerCase() : '';
    const extra = task.extra || {};
    const parcelFields = [
      extra.code,
      extra.pickupCode,
      extra.place,
      extra.pickupPlace,
      extra.company,
      extra.location,
    ]
      .filter(Boolean)
      .map((s) => String(s).toLowerCase());
    const subTitles = subs.map((s) => String(s.title || '').toLowerCase());

    let score = task.done ? 0 : 5;
    if (parsed.lists.length > 0) score += 20;
    if (parsed.tags.length > 0) score += 20;
    if (parsed.priority !== null) score += 20;
    if (fullWordsQuery && title === fullWordsQuery) score += 100;

    for (const w of parsed.words) {
      if (title === w) score += 100;
      else if (title.startsWith(w)) score += 60;
      else if (title.includes(w)) score += 40;
      else if (
        (courseLower && courseLower.includes(w)) ||
        (lowerList && lowerList.includes(w)) ||
        lowerTags.some((tag) => tag.includes(w)) ||
        parcelFields.some((pf) => pf.includes(w))
      ) {
        score += 20;
      } else if (subTitles.some((st) => st.includes(w))) {
        score += 15;
      } else if (note.includes(w)) {
        score += 10;
      } else {
        return null;
      }
    }
    return score;
  }

  function runGlobalSearch(rawQuery, category = 'all') {
    const parsed = parseGlobalSearchQuery(rawQuery);
    if (parsed.isEmpty) {
      return { courses: [], exams: [], events: [], todos: [], flat: [] };
    }
    const hasStructuredTaskFilters =
      parsed.lists.length > 0 || parsed.tags.length > 0 || parsed.priority !== null;
    const fullWordsQuery = parsed.words.join(' ');

    const subtasksByParent = new Map();
    for (const t of state.tasks.values()) {
      if (!t || t.deletedAt || !t.parentId) continue;
      if (!subtasksByParent.has(t.parentId)) subtasksByParent.set(t.parentId, []);
      subtasksByParent.get(t.parentId).push(t);
    }

    const courses = [];
    const exams = [];
    const events = [];
    const todos = [];

    if (!hasStructuredTaskFilters && (category === 'all' || category === 'courses' || category === 'exams')) {
      for (const course of state.courses.values()) {
        if (!course || course.deletedAt) continue;
        const targetCat = course.kind === 'EXAM' ? 'exams' : 'courses';
        if (category !== 'all' && category !== targetCat) continue;
        const score = scoreCourseHit(course, parsed.words, fullWordsQuery);
        if (score === null) continue;
        const subtitle = [course.teacher, course.room]
          .map((s) => String(s || '').trim())
          .filter(Boolean)
          .join(' · ');
        const hit = {
          id: course.id,
          category: targetCat,
          entityKind: 'course',
          title: course.name || '未命名课程',
          subtitle,
          score,
          record: course,
        };
        if (targetCat === 'exams') exams.push(hit);
        else courses.push(hit);
      }
    }

    if (!hasStructuredTaskFilters && (category === 'all' || category === 'events' || category === 'exams')) {
      for (const ev of state.events.values()) {
        if (!ev || ev.deletedAt) continue;
        const targetCat = ev.kind === 'EXAM' ? 'exams' : 'events';
        if (category !== 'all' && category !== targetCat) continue;
        const score = scoreEventHit(ev, parsed.words, fullWordsQuery);
        if (score === null) continue;
        const subtitle = [ev.location, ev.category]
          .map((s) => String(s || '').trim())
          .filter(Boolean)
          .join(' · ');
        const hit = {
          id: ev.id,
          category: targetCat,
          entityKind: 'event',
          title: ev.title || '未命名日程',
          subtitle,
          score,
          record: ev,
        };
        if (targetCat === 'exams') exams.push(hit);
        else events.push(hit);
      }
    }

    if (category === 'all' || category === 'todos' || category === 'exams') {
      for (const task of state.tasks.values()) {
        if (!task || task.deletedAt || task.parentId) continue;
        const targetCat = isTaskExamRecord(task) ? 'exams' : 'todos';
        if (category !== 'all' && category !== targetCat) continue;
        const subs = subtasksByParent.get(task.id) || [];
        const listObj = task.listId ? state.taskLists.get(task.listId) : null;
        const listName = listObj && !listObj.deletedAt ? listObj.name : '';
        const courseObj = task.courseId ? state.courses.get(task.courseId) : null;
        const linkedCourseName = courseObj && !courseObj.deletedAt ? courseObj.name : '';
        const score = scoreTaskHit(task, subs, listName, linkedCourseName, parsed, fullWordsQuery);
        if (score === null) continue;
        const extra = task.extra || {};
        const subParts = [
          linkedCourseName,
          listName,
          extra.location,
          extra.code || extra.pickupCode,
          extra.place || extra.pickupPlace,
        ]
          .map((s) => String(s || '').trim())
          .filter(Boolean);
        const subtitle = Array.from(new Set(subParts)).join(' · ');
        const hit = {
          id: task.id,
          category: targetCat,
          entityKind: 'task',
          title: task.title || '未命名任务',
          subtitle,
          score,
          record: task,
        };
        if (targetCat === 'exams') exams.push(hit);
        else todos.push(hit);
      }
    }

    const cmp = (a, b) => {
      if (b.score !== a.score) return b.score - a.score;
      const tCmp = a.title.toLowerCase().localeCompare(b.title.toLowerCase());
      if (tCmp !== 0) return tCmp;
      return String(a.id).localeCompare(String(b.id));
    };
    courses.sort(cmp);
    exams.sort(cmp);
    events.sort(cmp);
    todos.sort(cmp);

    const flat = [...courses, ...exams, ...events, ...todos];
    return { courses, exams, events, todos, flat };
  }

  function openCommandPalette(initialQuery = '') {
    closeWeekPopover(false, { restoreFocus: false });
    closeCreateMenu({ restoreFocus: false });
    closeCancelledModal({ restoreFocus: false });
    closeShortcutHelp({ restoreFocus: false });
    commandPaletteFocus.captureTrigger();
    state.commandPalette = {
      query: String(initialQuery || ''),
      category: 'all',
      activeIndex: 0,
    };
    renderCommandPalette();
    commandPaletteFocus.syncState();
    commandPaletteFocus.focusInitial();
  }

  function closeCommandPalette({ restoreFocus = true } = {}) {
    const wasOpen = Boolean(state.commandPalette);
    state.commandPalette = null;
    const modal = document.getElementById('command-palette-modal');
    if (modal) {
      modal.classList.add('hidden');
      modal.replaceChildren();
    }
    commandPaletteFocus.syncState();
    if (wasOpen && restoreFocus) commandPaletteFocus.restoreFocus();
    else commandPaletteFocus.clearTrigger();
  }

  function toggleCommandPalette() {
    if (state.commandPalette) closeCommandPalette({ restoreFocus: true });
    else openCommandPalette();
  }

  function activateCommandPaletteHit(hit) {
    if (!hit || !hit.record) return;
    closeCommandPalette({ restoreFocus: false });
    if (hit.entityKind === 'course') {
      const course = hit.record;
      const targetWeek = Array.isArray(course.weeks) && course.weeks.length > 0 ? course.weeks[0] : state.currentWeek;
      openCourseInspector(course, targetWeek, null, null);
    } else if (hit.entityKind === 'event') {
      openEventInspector(hit.record);
    } else if (hit.entityKind === 'task') {
      openTaskInspector(hit.record);
    }
  }

  function updateCommandPaletteResults() {
    const cp = state.commandPalette;
    const resultsEl = document.getElementById('command-palette-results');
    const inputEl = document.getElementById('command-palette-input');
    if (!cp || !resultsEl) return;

    const res = runGlobalSearch(cp.query, cp.category);
    if (cp.activeIndex >= res.flat.length) {
      cp.activeIndex = Math.max(0, res.flat.length - 1);
    }
    if (cp.activeIndex < 0) cp.activeIndex = 0;

    resultsEl.replaceChildren();
    if (!cp.query.trim()) {
      resultsEl.appendChild(
        el(
          'div',
          { className: 'command-palette-empty' },
          el('p', { className: 'body-md text-muted', text: '输入课程名、教师、教室、考试、日程或待办关键字' }),
          el('p', { className: 'label-md text-muted', text: '支持 #清单 @标签 !高 语法过滤待办，↑↓ 键选择，Enter 直达检查器' }),
        ),
      );
      if (inputEl) inputEl.removeAttribute('aria-activedescendant');
      return;
    }

    if (res.flat.length === 0) {
      resultsEl.appendChild(
        el(
          'div',
          { className: 'command-palette-empty' },
          el('p', { className: 'body-md text-muted', text: '没有找到匹配的记录' }),
          el('button', {
            type: 'button',
            className: 'btn btn-soft btn-pill btn-sm',
            id: 'command-palette-reset-btn',
            text: '清空搜索与筛选',
            onClick: () => {
              cp.query = '';
              cp.category = 'all';
              cp.activeIndex = 0;
              renderCommandPalette();
              const inp = document.getElementById('command-palette-input');
              if (inp) inp.focus();
            },
          }),
        ),
      );
      if (inputEl) inputEl.removeAttribute('aria-activedescendant');
      return;
    }

    const sections = [
      ['courses', res.courses],
      ['exams', res.exams],
      ['events', res.events],
      ['todos', res.todos],
    ].filter(([, items]) => items.length > 0);

    let flatIdx = 0;
    let activeDomId = '';
    for (const [secKey, items] of sections) {
      const secLabel = COMMAND_PALETTE_SECTION_LABELS[secKey] || secKey;
      const groupEl = el(
        'div',
        { className: 'command-palette-group', role: 'group', 'aria-label': secLabel },
        el('div', {
          className: 'command-palette-group-title label-md',
          text: `${secLabel}（${items.length}）`,
        }),
      );
      for (const hit of items) {
        const idx = flatIdx++;
        const isActive = idx === cp.activeIndex;
        const optId = `command-palette-opt-${idx}`;
        if (isActive) activeDomId = optId;
        const a11yLabel = hit.subtitle
          ? `${secLabel}：${hit.title}，${hit.subtitle}`
          : `${secLabel}：${hit.title}`;
        const row = el(
          'button',
          {
            type: 'button',
            id: optId,
            className: `command-palette-item${isActive ? ' is-active' : ''}`,
            role: 'option',
            'aria-selected': isActive ? 'true' : 'false',
            'aria-label': a11yLabel,
            dataset: {
              paletteIndex: String(idx),
              entityKind: hit.entityKind,
              entityId: hit.id,
            },
            onMouseMove: (e) => {
              if (!state.commandPalette) return;
              if (
                state.commandPalette.lastPointerX === e.clientX &&
                state.commandPalette.lastPointerY === e.clientY
              ) {
                return;
              }
              state.commandPalette.lastPointerX = e.clientX;
              state.commandPalette.lastPointerY = e.clientY;
              if (state.commandPalette.activeIndex === idx) return;
              state.commandPalette.activeIndex = idx;
              syncCommandPaletteActiveRow();
            },
            onClick: () => activateCommandPaletteHit(hit),
          },
          el(
            'span',
            { className: 'command-palette-item-main' },
            el('span', { className: 'command-palette-item-title body-md', text: hit.title }),
            hit.subtitle
              ? el('span', { className: 'command-palette-item-sub label-md text-muted', text: hit.subtitle })
              : null,
          ),
          el('span', { className: 'command-palette-badge label-sm', text: secLabel }),
        );
        groupEl.appendChild(row);
      }
      resultsEl.appendChild(groupEl);
    }

    if (inputEl) {
      if (activeDomId) inputEl.setAttribute('aria-activedescendant', activeDomId);
      else inputEl.removeAttribute('aria-activedescendant');
    }
  }

  function syncCommandPaletteActiveRow() {
    const cp = state.commandPalette;
    const resultsEl = document.getElementById('command-palette-results');
    const inputEl = document.getElementById('command-palette-input');
    if (!cp || !resultsEl) return;
    const rows = resultsEl.querySelectorAll('.command-palette-item');
    let activeId = '';
    rows.forEach((row) => {
      const idx = Number(row.dataset.paletteIndex);
      const active = idx === cp.activeIndex;
      row.classList.toggle('is-active', active);
      row.setAttribute('aria-selected', active ? 'true' : 'false');
      if (active) {
        activeId = row.id;
        if (typeof row.scrollIntoView === 'function') {
          row.scrollIntoView({ block: 'nearest' });
        }
      }
    });
    if (inputEl) {
      if (activeId) inputEl.setAttribute('aria-activedescendant', activeId);
      else inputEl.removeAttribute('aria-activedescendant');
    }
  }

  function renderCommandPalette() {
    const modal = document.getElementById('command-palette-modal');
    if (!modal) return;
    const cp = state.commandPalette;
    if (!cp) {
      modal.classList.add('hidden');
      modal.replaceChildren();
      commandPaletteFocus.syncState();
      return;
    }

    const inputEl = el('input', {
      type: 'text',
      id: 'command-palette-input',
      className: 'command-palette-input',
      placeholder: '搜索课程、教师、教室、考试、日程或待办（#清单 @标签 !高）',
      value: cp.query,
      autocomplete: 'off',
      spellcheck: 'false',
      role: 'combobox',
      'aria-autocomplete': 'list',
      'aria-expanded': 'true',
      'aria-controls': 'command-palette-results',
      'aria-label': '全局搜索',
      dataset: { overlayInitial: 'true' },
      onInput: (e) => {
        if (!state.commandPalette) return;
        state.commandPalette.query = e.target.value;
        state.commandPalette.activeIndex = 0;
        updateCommandPaletteResults();
      },
      onKeydown: (e) => {
        if (!state.commandPalette) return;
        if (e.isComposing || e.keyCode === 229 || state.isComposing) return;
        const res = runGlobalSearch(state.commandPalette.query, state.commandPalette.category);
        if (e.key === 'ArrowDown') {
          if (res.flat.length === 0) return;
          e.preventDefault();
          state.commandPalette.activeIndex = (state.commandPalette.activeIndex + 1) % res.flat.length;
          syncCommandPaletteActiveRow();
        } else if (e.key === 'ArrowUp') {
          if (res.flat.length === 0) return;
          e.preventDefault();
          state.commandPalette.activeIndex =
            (state.commandPalette.activeIndex - 1 + res.flat.length) % res.flat.length;
          syncCommandPaletteActiveRow();
        } else if (e.key === 'Enter') {
          if (res.flat.length === 0) return;
          const hit = res.flat[state.commandPalette.activeIndex] || res.flat[0];
          if (hit) {
            e.preventDefault();
            activateCommandPaletteHit(hit);
          }
        }
      },
    });

    const card = el(
      'section',
      { className: 'command-palette-card surface-card' },
      el('h2', { id: 'command-palette-title', className: 'sr-only', text: '全局搜索命令面板' }),
      el(
        'div',
        { className: 'command-palette-head' },
        icon('search', 'ic-18 text-muted'),
        inputEl,
        el(
          'button',
          {
            type: 'button',
            className: 'icon-btn',
            'aria-label': '关闭全局搜索',
            onClick: () => closeCommandPalette({ restoreFocus: true }),
          },
          icon('close', 'ic-18'),
        ),
      ),
      el(
        'div',
        { className: 'command-palette-chips', role: 'tablist', 'aria-label': '搜索分类筛选' },
        COMMAND_PALETTE_CATEGORIES.map(([catKey, label]) =>
          el('button', {
            type: 'button',
            className: `chip${cp.category === catKey ? ' is-active' : ''}`,
            role: 'tab',
            'aria-selected': cp.category === catKey ? 'true' : 'false',
            dataset: { paletteCategory: catKey },
            text: label,
            onClick: () => {
              if (!state.commandPalette) return;
              state.commandPalette.category = catKey;
              state.commandPalette.activeIndex = 0;
              renderCommandPalette();
              const inp = document.getElementById('command-palette-input');
              if (inp) inp.focus();
            },
          }),
        ),
      ),
      el('div', {
        id: 'command-palette-results',
        className: 'command-palette-results',
        role: 'listbox',
        'aria-label': '搜索结果',
      }),
      el(
        'div',
        { className: 'command-palette-footer label-sm text-muted' },
        el(
          'div',
          { className: 'command-palette-hints' },
          el('span', null, el('span', { className: 'kbd', text: '↑↓' }), ' 选择'),
          el('span', null, el('span', { className: 'kbd', text: 'Enter' }), ' 打开检查器'),
          el('span', null, el('span', { className: 'kbd', text: 'Esc' }), ' 关闭'),
        ),
        el('span', { text: '纯内存实时检索' }),
      ),
    );

    modal.replaceChildren(card);
    modal.classList.remove('hidden');
    updateCommandPaletteResults();
    commandPaletteFocus.syncState();
  }

  function openCancelledWeekModal() {
    closeWeekPopover(false, { restoreFocus: false });
    closeCreateMenu({ restoreFocus: false });
    closeShortcutHelp({ restoreFocus: false });
    cancelledModalFocus.captureTrigger({ itemKind: 'cancelled-week' });
    state.cancelledModal = { mode: 'week' };
    renderCancelledModal();
  }

  function openCancelledGhostModal(item) {
    if (!item || !item.course) return;
    closeWeekPopover(false, { restoreFocus: false });
    closeCreateMenu({ restoreFocus: false });
    closeShortcutHelp({ restoreFocus: false });
    const startP = Math.min(Math.max(item.startPeriod || 1, 1), 12);
    cancelledModalFocus.captureTrigger({
      itemKind: 'course',
      itemId: item.course.id,
      day: item.dayOfWeek,
      start: startP,
    });
    state.cancelledModal = { mode: 'ghost', courseId: item.course.id, week: item.week };
    renderCancelledModal();
  }

  function closeCancelledModal({ restoreFocus = true } = {}) {
    const wasOpen = Boolean(state.cancelledModal);
    state.cancelledModal = null;
    const modal = document.getElementById('cancelled-recovery-modal');
    if (modal) {
      modal.classList.add('hidden');
      modal.replaceChildren();
    }
    cancelledModalFocus.syncState();
    if (wasOpen && restoreFocus) cancelledModalFocus.restoreFocus();
    else cancelledModalFocus.clearTrigger();
  }

  function openSlotPickerModal(dayOfWeek, startPeriod, endPeriod, entries) {
    if (!Array.isArray(entries) || entries.length === 0) return;
    slotPickerFocus.captureTrigger();
    state.slotPickerModal = {
      dayOfWeek,
      startPeriod,
      endPeriod,
      entries,
    };
    renderSlotPickerModal();
    slotPickerFocus.focusInitial();
  }

  function closeSlotPickerModal({ restoreFocus = true } = {}) {
    const wasOpen = Boolean(state.slotPickerModal);
    state.slotPickerModal = null;
    const modal = document.getElementById('slot-picker-modal');
    if (modal) {
      modal.classList.add('hidden');
      modal.replaceChildren();
    }
    slotPickerFocus.syncState();
    if (wasOpen && restoreFocus) slotPickerFocus.restoreFocus();
    else slotPickerFocus.clearTrigger();
  }

  function renderSlotPickerModal() {
    const modal = document.getElementById('slot-picker-modal');
    if (!modal) return;
    const cfg = state.slotPickerModal;
    if (!cfg || state.view !== 'timetable' || !Array.isArray(cfg.entries) || cfg.entries.length === 0) {
      modal.classList.add('hidden');
      modal.replaceChildren();
      slotPickerFocus.syncState();
      return;
    }

    const dayLabel = DAY_NAMES[cfg.dayOfWeek] || '';
    const periodLabel = cfg.startPeriod === cfg.endPeriod ? `第 ${cfg.startPeriod} 节` : `第 ${cfg.startPeriod}-${cfg.endPeriod} 节`;
    const list = el('div', { className: 'slot-picker-list' });

    cfg.entries.forEach((entry, idx) => {
      const topRow = el(
        'div',
        { className: 'course-block-top' },
        el('span', { className: 'title-sm truncate', text: entry.title }),
      );
      if (entry.isExam) {
        topRow.appendChild(el('span', { className: 'badge badge--sm badge--tag badge--solid-danger', text: '考试' }));
      } else if (entry.isShift) {
        topRow.appendChild(el('span', { className: 'badge badge--sm badge--tag badge--solid-primary', text: '勤工' }));
      } else if (entry.entryType === 'event') {
        topRow.appendChild(
          el('span', {
            className: 'badge badge--sm badge--surface',
            text: entry.event && entry.event.source === 'IMPORT' ? '校园活动' : '日程',
          }),
        );
      }

      const subParts = [entry.timeLabel, entry.location, entry.teacher].filter(Boolean);
      const itemBtn = el(
        'button',
        {
          type: 'button',
          className: 'slot-picker-item',
          dataset: {
            slotEntryType: entry.entryType,
            slotEntryId: entry.id,
            overlayInitial: idx === 0 ? 'true' : null,
          },
          onClick: () => {
            closeSlotPickerModal({ restoreFocus: false });
            if (entry.entryType === 'course') {
              openCourseInspector(entry.course, entry.occ.originalWeek);
            } else if (entry.entryType === 'event') {
              openEventInspector(entry.event);
            }
          },
        },
        el('span', {
          className: `slot-picker-bar${entry.isExam ? ' is-exam' : ''}`,
          dataset: { color: entry.colorIdx },
          'aria-hidden': 'true',
        }),
        el(
          'div',
          { className: 'slot-picker-body' },
          topRow,
          subParts.length > 0
            ? el('span', { className: 'label-md text-muted tabular truncate', text: subParts.join(' · ') })
            : null,
        ),
      );
      list.appendChild(itemBtn);
    });

    modal.replaceChildren(
      el(
        'section',
        { className: 'slot-picker-modal surface-card' },
        el(
          'div',
          { className: 'section-head' },
          el(
            'div',
            null,
            el('h2', { id: 'slot-picker-title', className: 'title-md', text: `${dayLabel} ${periodLabel} · ${cfg.entries.length} 项重叠` }),
            el('span', { className: 'label-md text-muted', text: '选择要查看或编辑的课程与日程' }),
          ),
          el(
            'button',
            {
              type: 'button',
              className: 'icon-btn',
              'aria-label': '关闭重叠选择列表',
              onClick: () => closeSlotPickerModal({ restoreFocus: true }),
            },
            icon('close', 'ic-18'),
          ),
        ),
        list,
      ),
    );
    modal.classList.remove('hidden');
    slotPickerFocus.syncState();
  }

  function formatCancelledSlotText(item) {
    const startP = Math.min(Math.max(item.startPeriod || 1, 1), 12);
    const endP = Math.min(Math.max(item.endPeriod || startP, startP), 12);
    const dayLabel = DAY_NAMES[item.dayOfWeek] || '';
    const periodLabel = startP === endP ? `第 ${startP} 节` : `第 ${startP}-${endP} 节`;
    const roomText = formatRoomCompact(item.room);
    return roomText ? `${dayLabel} ${periodLabel} · ${roomText}` : `${dayLabel} ${periodLabel}`;
  }

  function renderCancelledModal() {
    const modal = document.getElementById('cancelled-recovery-modal');
    if (!modal) return;
    const cfg = state.cancelledModal;
    if (!cfg || state.view !== 'timetable') {
      if (cfg && state.view !== 'timetable') {
        closeCancelledModal({ restoreFocus: false });
        return;
      }
      if (cfg) {
        closeCancelledModal({ restoreFocus: false });
      } else {
        modal.classList.add('hidden');
        modal.replaceChildren();
        cancelledModalFocus.syncState();
      }
      return;
    }
    const sem = getActiveSemester();
    const cancelledAll = expandCancelledWeekCourses(sem, state.currentWeek);
    if (cfg.mode === 'week') {
      if (cancelledAll.length === 0) {
        closeCancelledModal({ restoreFocus: true });
        return;
      }
      const list = el('div', { className: 'cancelled-modal-list' });
      for (let idx = 0; idx < cancelledAll.length; idx += 1) {
        const item = cancelledAll[idx];
        const c = item.course;
        const isExam = c.kind === 'EXAM';
        const isShift = isShiftCourse(c);
        const titleRow = el(
          'div',
          { className: 'course-block-top' },
          el('span', { className: 'label-lg', text: c.name || '未命名课程' }),
        );
        if (isExam) {
          titleRow.appendChild(el('span', { className: 'badge badge--sm badge--tag badge--solid-danger', text: '考试' }));
        } else if (isShift) {
          titleRow.appendChild(el('span', { className: 'badge badge--sm badge--tag badge--solid-primary', text: '勤工' }));
        }
        list.appendChild(
          el(
            'div',
            { className: 'cancelled-modal-item', dataset: { courseId: c.id } },
            el(
              'div',
              { className: 'cancelled-modal-meta' },
              titleRow,
              el('span', { className: 'label-md text-muted tabular', text: formatCancelledSlotText(item) }),
            ),
            el(
              'div',
              { className: 'cancelled-modal-actions' },
              el('button', {
                type: 'button',
                className: 'btn btn-primary btn-sm',
                text: '恢复上课',
                dataset: idx === 0 ? { overlayInitial: 'true' } : undefined,
                onClick: async () => {
                  const ok = await restoreCourseException(item.exception);
                  if (ok && cancelledAll.length <= 1) closeCancelledModal({ restoreFocus: true });
                },
              }),
              el('button', {
                type: 'button',
                className: 'btn btn-soft btn-sm',
                text: '课程详情',
                onClick: () => {
                  closeCancelledModal({ restoreFocus: false });
                  openCourseInspector(c, item.week);
                  const inspectorPanel = document.getElementById('inspector');
                  if (state.inspector && inspectorPanel && !inspectorPanel.contains(document.activeElement)) {
                    inspectorFocus.focusInitial();
                  }
                },
              }),
            ),
          ),
        );
      }
      modal.replaceChildren(
        el(
          'section',
          { className: 'cancelled-modal surface-card' },
          el(
            'div',
            { className: 'section-head' },
            el(
              'div',
              null,
              el('h2', { id: 'cancelled-recovery-title', className: 'title-md', text: `第 ${state.currentWeek} 周已停课` }),
              el('span', { className: 'label-md text-muted', text: '点击即可一键恢复原排课，恢复后仍可撤销' }),
            ),
            el(
              'button',
              {
                type: 'button',
                className: 'icon-btn',
                'aria-label': '关闭停课列表',
                onClick: () => closeCancelledModal({ restoreFocus: true }),
              },
              icon('close', 'ic-18'),
            ),
          ),
          list,
        ),
      );
      modal.classList.remove('hidden');
      cancelledModalFocus.syncState();
      return;
    }

    const target = cancelledAll.find((it) => it.course.id === cfg.courseId && it.week === cfg.week);
    if (!target) {
      closeCancelledModal({ restoreFocus: true });
      return;
    }
    const c = target.course;
    const startP = Math.min(Math.max(target.startPeriod || 1, 1), 12);
    const endP = Math.min(Math.max(target.endPeriod || startP, startP), 12);
    modal.replaceChildren(
      el(
        'section',
        { className: 'cancelled-modal surface-card' },
        el(
          'div',
          { className: 'section-head' },
          el(
            'div',
            null,
            el('h2', { id: 'cancelled-recovery-title', className: 'title-md', text: c.name || '未命名课程' }),
            el('span', {
              className: 'label-md text-muted tabular',
              text: `第 ${target.week} 周已停课 · ${formatCancelledSlotText(target)}`,
            }),
          ),
          el(
            'button',
            {
              type: 'button',
              className: 'icon-btn',
              'aria-label': '关闭恢复弹窗',
              onClick: () => closeCancelledModal({ restoreFocus: true }),
            },
            icon('close', 'ic-18'),
          ),
        ),
        el(
          'div',
          { className: 'cancelled-modal-actions' },
          el('button', {
            type: 'button',
            className: 'btn btn-primary btn-sm',
            text: '恢复上课',
            dataset: { overlayInitial: 'true' },
            onClick: async () => {
              const ok = await restoreCourseException(target.exception);
              if (ok) closeCancelledModal({ restoreFocus: true });
            },
          }),
          el('button', {
            type: 'button',
            className: 'btn btn-soft btn-sm',
            text: '课程详情',
            onClick: () => {
              closeCancelledModal({ restoreFocus: false });
              openCourseInspector(c, target.week);
              const inspectorPanel = document.getElementById('inspector');
              if (state.inspector && inspectorPanel && !inspectorPanel.contains(document.activeElement)) {
                inspectorFocus.focusInitial();
              }
            },
          }),
          el('button', {
            type: 'button',
            className: 'btn btn-soft btn-sm',
            text: '在此节次新建',
            onClick: () => {
              closeCancelledModal({ restoreFocus: false });
              openCourseInspector(null, target.week, null, {
                dayOfWeek: target.dayOfWeek,
                startPeriod: startP,
                endPeriod: endP,
              });
              const inspectorPanel = document.getElementById('inspector');
              if (state.inspector && inspectorPanel && !inspectorPanel.contains(document.activeElement)) {
                inspectorFocus.focusInitial();
              }
            },
          }),
        ),
      ),
    );
    modal.classList.remove('hidden');
    cancelledModalFocus.syncState();
  }

  function switchSemester(semesterId, options = {}) {
    if (!semesterId || !state.semesters.has(semesterId)) return false;
    const currentSem = getActiveSemester();
    if (currentSem && currentSem.id === semesterId) return true;

    const hasCourseInspector = Boolean(state.inspector && state.inspector.kind === 'course');
    if (hasCourseInspector && !options.force && isInspectorDirty()) {
      const targetSem = state.semesters.get(semesterId);
      const semLabel = (targetSem && targetSem.name) || semesterId;
      requestInspectorAction({
        label: `切换到「${semLabel}」`,
        run: () => switchSemester(semesterId, { force: true }),
      });
      return false;
    }

    state.selectedSemesterId = semesterId;
    state.serverWorkStudy = null;
    const nextSem = getActiveSemester();
    if (nextSem) state.currentWeek = computeCurrentWeek(nextSem);
    state.weekPopoverOpen = false;
    weekPopoverFocus.clearTrigger();
    if (hasCourseInspector) {
      closeInspector(false, true);
    }
    renderAll();
    return true;
  }

  function setCurrentWeek(targetWeek, options = {}) {
    const sem = getActiveSemester();
    const maxW = (sem && sem.totalWeeks) || 20;
    const nextWeek = Math.min(Math.max(Number(targetWeek) || 1, 1), maxW);
    const weekChanged = state.currentWeek !== nextWeek;
    state.currentWeek = nextWeek;

    let contextWeekChanged = false;
    if (state.view === 'timetable' && state.inspector && state.inspector.kind === 'course') {
      const inspectorSem = getCourseSemester(state.inspector.draft);
      const inspectorTotalWeeks = (inspectorSem && inspectorSem.totalWeeks) || 20;
      const nextContextWeek = Math.min(Math.max(nextWeek, 1), inspectorTotalWeeks);
      if (state.inspector.contextWeek !== nextContextWeek) {
        state.inspector.contextWeek = nextContextWeek;
        state.inspector.showRescheduleForm = false;
        state.inspector.rescheduleDraft = null;
        contextWeekChanged = true;
      }
    }

    const closePopover = Boolean(options.closePopover);
    const wasPopoverOpen = state.weekPopoverOpen;
    if (closePopover) {
      state.weekPopoverOpen = false;
    }

    if (options.scrubberLive) {
      if (typeof options.onWeekLabelUpdate === 'function') {
        options.onWeekLabelUpdate(nextWeek);
      }
      if (weekChanged) renderMainStage();
      if (contextWeekChanged) renderInspector();
      if (closePopover) {
        renderTopbar();
        weekPopoverFocus.syncState();
        if (options.restorePopoverFocus) weekPopoverFocus.restoreFocus();
        else weekPopoverFocus.clearTrigger();
      }
      return { weekChanged, contextWeekChanged };
    }

    if (weekChanged || (closePopover && wasPopoverOpen)) {
      renderAll({ skipInspectorRender: !contextWeekChanged });
      if (closePopover && wasPopoverOpen) {
        weekPopoverFocus.syncState();
        if (options.restorePopoverFocus) weekPopoverFocus.restoreFocus();
        else weekPopoverFocus.clearTrigger();
      }
    } else if (contextWeekChanged) {
      renderInspector();
    }
    return { weekChanged, contextWeekChanged };
  }

  function renderSemesterControl(sem) {
    const sems = Array.from(state.semesters.values());
    if (sems.length > 1) {
      return el(
        'select',
        {
          className: 'semester-select',
          'aria-label': '选择学期',
          onChange: (e) => {
            const nextSemesterId = e.target.value;
            const prevSemesterId = state.selectedSemesterId || (sem ? sem.id : '');
            if (!switchSemester(nextSemesterId)) {
              e.target.value = prevSemesterId || '';
            }
          },
        },
        sems.map((s) => el('option', { value: s.id, selected: sem && s.id === sem.id, text: s.name })),
      );
    }
    if (sem) {
      return el('span', { className: 'badge badge--semester truncate', text: sem.name, title: sem.name });
    }
    return null;
  }

  function switchView(view, options = {}) {
    const incompatibleInspector = Boolean(state.inspector && !isInspectorCompatible(state.inspector.kind, view));
    if (incompatibleInspector && !options.force && isInspectorDirty()) {
      const viewLabel = VIEW_LABELS[view] || view;
      requestInspectorAction({
        label: `切换到「${viewLabel}」`,
        run: () => switchView(view, { force: true }),
      });
      return;
    }
    state.view = view;
    state.weekPopoverOpen = false;
    state.bulkPopover = null;
    closeCreateMenu({ restoreFocus: false });
    if (view !== 'tasks' && view !== 'today') {
      state.selectedTaskIds.clear();
      state.lastSelectedTaskId = null;
    }
    weekPopoverFocus.clearTrigger();
    if (state.slotPickerModal) {
      closeSlotPickerModal({ restoreFocus: false });
    }
    document.querySelectorAll('#nav-list .nav-item').forEach((btn) => {
      const active = btn.dataset.view === view;
      btn.classList.toggle('is-active', active);
      if (active) btn.setAttribute('aria-current', 'page');
      else btn.removeAttribute('aria-current');
    });
    if (incompatibleInspector) {
      closeInspector(false, true);
    }
    if (view === 'mcp') {
      fetchMcpStatus(false);
    }
    renderAll();
  }

  function renderTopbar() {
    const left = document.getElementById('topbar-left');
    const center = document.getElementById('topbar-center');
    const createBtn = document.getElementById('primary-create-btn');
    const createLabel = document.getElementById('primary-create-label');
    left.replaceChildren();
    center.replaceChildren();

    if (state.view === 'timetable') {
      const sem = getActiveSemester();
      const semCtrl = renderSemesterControl(sem);
      const headingWeek = el('span', { className: 'sr-only', text: ` · 第 ${state.currentWeek} 周` });
      left.appendChild(
        el('h1', { id: 'timetable-heading', className: 'title-md' }, '周课表', headingWeek),
      );
      if (semCtrl) {
        left.appendChild(semCtrl);
      }

      const maxW = (sem && sem.totalWeeks) || 20;
      const realCurrentWeek = computeCurrentWeek(sem);
      const weekLabelBtn = el('button', {
        className: `week-label week-label-btn tabular${state.weekPopoverOpen ? ' is-open' : ''}`,
        type: 'button',
        'aria-haspopup': 'dialog',
        'aria-expanded': String(state.weekPopoverOpen),
        title: '点击快速跳转周次',
        text: `第 ${state.currentWeek} 周`,
        onClick: () => {
          if (state.weekPopoverOpen) {
            closeWeekPopover(true, { restoreFocus: true });
          } else {
            closeCreateMenu({ restoreFocus: false });
            weekPopoverFocus.captureTrigger();
            state.weekPopoverOpen = true;
            renderTopbar();
            weekPopoverFocus.syncState();
          }
        },
      });
      const weekSwitcher = el(
        'div',
        { className: 'week-switcher' },
        el(
          'button',
          {
            className: 'icon-btn',
            type: 'button',
            'aria-label': '上一周',
            onClick: () => {
              if (state.currentWeek > 1) {
                setCurrentWeek(state.currentWeek - 1, { closePopover: true });
              }
            },
          },
          icon('left', 'ic-18'),
        ),
        weekLabelBtn,
        el(
          'button',
          {
            className: 'icon-btn',
            type: 'button',
            'aria-label': '下一周',
            onClick: () => {
              if (state.currentWeek < maxW) {
                setCurrentWeek(state.currentWeek + 1, { closePopover: true });
              }
            },
          },
          icon('right', 'ic-18'),
        ),
      );

      if (state.weekPopoverOpen) {
        const scrubber = renderWeekScrubber({
          selectedWeek: state.currentWeek,
          currentWeek: realCurrentWeek,
          totalWeeks: maxW,
          onSelect: (w, meta) => {
            const commitClose = Boolean(meta && meta.commit && !meta.wasDrag);
            setCurrentWeek(w, {
              scrubberLive: true,
              closePopover: commitClose,
              restorePopoverFocus: commitClose,
              onWeekLabelUpdate: (resolved) => {
                weekLabelBtn.textContent = `第 ${resolved} 周`;
                headingWeek.textContent = ` · 第 ${resolved} 周`;
              },
            });
          },
          onJumpToCurrent: () => {
            setCurrentWeek(realCurrentWeek, {
              closePopover: true,
              restorePopoverFocus: true,
            });
          },
          onClose: () => {
            closeWeekPopover(true, { restoreFocus: true });
          },
        });
        weekSwitcher.appendChild(
          el(
            'div',
            { className: 'week-jump-popover', role: 'dialog', 'aria-label': '快速选择周次' },
            el(
              'div',
              { className: 'week-jump-head' },
              el('span', { className: 'label-md text-muted tabular', text: `${sem ? sem.name : '当前学期'} · 共 ${maxW} 周` }),
            ),
            scrubber.el,
          ),
        );
      }

      left.appendChild(weekSwitcher);

      left.appendChild(
        el('button', {
          className: 'btn btn-soft btn-pill btn-sm',
          type: 'button',
          text: '回到本周',
          onClick: () => {
            setCurrentWeek(computeCurrentWeek(sem), { closePopover: true });
          },
        }),
      );

      const filters = [
        ['all', '全部'],
        ['NORMAL', '课程'],
        ['EXAM', '考试'],
        ['SHIFT', '勤工'],
      ];
      center.appendChild(
        renderSegmentedControl({
          ariaLabel: '课表筛选',
          options: filters,
          activeValue: state.timetableFilter,
          onSelect: (val) => {
            state.timetableFilter = val;
            renderAll();
          },
        }),
      );

      createBtn.classList.remove('hidden');
      createLabel.textContent = '+ 新建课程';
    } else if (state.view === 'today') {
      const now = new Date();
      const sem = getActiveSemester();
      const wk = sem ? computeCurrentWeek(sem) : null;
      const title = `${now.getMonth() + 1} 月 ${now.getDate()} 日 · ${DAY_NAMES[isoDayOfWeek(now)]}`;
      left.appendChild(el('h1', { className: 'title-md', text: title }));
      if (wk) {
        left.appendChild(el('span', { className: 'badge tabular', text: `第 ${wk} 周` }));
      }
      const semCtrl = renderSemesterControl(sem);
      if (semCtrl) left.appendChild(semCtrl);
      createBtn.classList.remove('hidden');
      createLabel.textContent = '+ 新建待办';
    } else if (state.view === 'tasks') {
      left.appendChild(el('h1', { className: 'title-md', text: '任务与快递' }));
      const searchInput = el('input', {
        id: 'task-search-input',
        type: 'search',
        placeholder: '搜索待办、取件码、课程…',
        value: state.taskSearch,
        onInput: (e) => {
          state.taskSearch = e.target.value;
          renderMainStage();
        },
      });
      left.appendChild(
        el(
          'div',
          { className: 'search-box' },
          el('label', { className: 'sr-only', for: 'task-search-input', text: '搜索待办、取件码、课程' }),
          icon('search', 'ic-16'),
          searchInput,
        ),
      );

      const filters = [
        ['all', '全部'],
        ['today', '今日'],
        ['parcel', '快递'],
        ['exam', '考试'],
        ['dropped', '不做了'],
        ['done', '已完成'],
      ];
      center.appendChild(
        renderSegmentedControl({
          ariaLabel: '任务筛选',
          options: filters,
          activeValue: state.taskFilter,
          onSelect: (val) => {
            state.taskFilter = val;
            renderAll();
          },
        }),
      );

      if (state.taskListFilter && !state.taskLists.has(state.taskListFilter)) {
        state.taskListFilter = '';
      }
      const syncedLists = Array.from(state.taskLists.values()).sort((a, b) => (a.sort || 0) - (b.sort || 0));
      if (syncedLists.length > 0) {
        center.appendChild(
          el(
            'select',
            {
              id: 'task-list-filter',
              className: 'task-list-select',
              'aria-label': '按清单筛选',
              onChange: (e) => {
                state.taskListFilter = e.target.value || '';
                renderAll();
              },
            },
            el('option', { value: '', selected: !state.taskListFilter, text: '全部清单' }),
            syncedLists.map((l) => el('option', { value: l.id, selected: state.taskListFilter === l.id, text: l.name })),
          ),
        );
      }

      center.appendChild(
        el(
          'button',
          {
            id: 'topbar-focus-stats-btn',
            type: 'button',
            className: 'btn btn-soft btn-pill btn-sm',
            title: '专注统计',
            'aria-label': '专注统计',
            onClick: () => openFocusModal({ tab: 'stats' }),
          },
          icon('chart', 'ic-16'),
          ' 统计',
        ),
      );

      createBtn.classList.remove('hidden');
      createLabel.textContent =
        state.taskFilter === 'parcel'
          ? '+ 新建快递'
          : state.taskFilter === 'exam'
            ? '+ 新建考试'
            : '+ 新建待办';
    } else if (state.view === 'workstudy') {
      const sem = getActiveSemester();
      const [y, m] = state.workStudyMonth.split('-').map(Number);
      left.appendChild(el('h1', { className: 'title-md', text: '勤工助学' }));
      const semCtrl = renderSemesterControl(sem);
      if (semCtrl) left.appendChild(semCtrl);
      left.appendChild(
        el(
          'div',
          { className: 'week-switcher' },
          el(
            'button',
            {
              className: 'icon-btn',
              type: 'button',
              'aria-label': '上个月',
              onClick: () => {
                state.workStudyMonth = shiftYearMonth(state.workStudyMonth, -1);
                renderAll();
              },
            },
            icon('left', 'ic-18'),
          ),
          el('span', { className: 'week-label tabular', text: `${y} 年 ${m} 月` }),
          el(
            'button',
            {
              className: 'icon-btn',
              type: 'button',
              'aria-label': '下个月',
              onClick: () => {
                state.workStudyMonth = shiftYearMonth(state.workStudyMonth, 1);
                renderAll();
              },
            },
            icon('right', 'ic-18'),
          ),
        ),
      );
      left.appendChild(
        el('button', {
          className: 'btn btn-soft btn-pill btn-sm',
          type: 'button',
          text: '回到本月',
          onClick: () => {
            state.workStudyMonth = currentYearMonth();
            renderAll();
          },
        }),
      );
      createBtn.classList.remove('hidden');
      createLabel.textContent = '+ 新增排班';
    } else if (state.view === 'mcp') {
      left.appendChild(el('h1', { className: 'title-md', text: '连接与本地 MCP 中心' }));
      createBtn.classList.remove('hidden');
      createLabel.textContent = '刷新 MCP';
    }

    const createSplit = document.getElementById('primary-create-split');
    const createMenuBtn = document.getElementById('primary-create-menu-btn');
    const showCreateMenu = isInspectorCompatible('event', state.view);
    if (createSplit) createSplit.classList.toggle('has-split', showCreateMenu);
    if (createMenuBtn) createMenuBtn.classList.toggle('hidden', !showCreateMenu);
    if (!showCreateMenu && state.createMenuOpen) {
      closeCreateMenu({ restoreFocus: false });
    } else if (state.createMenuOpen) {
      renderCreateMenu();
    }
  }

  /* ==================== View 1: Weekly Timetable ==================== */
  function renderTimetableView(stage) {
    const sem = getActiveSemester();
    const periods = getSemesterPeriods(sem);
    const today = new Date();
    const todayStr = formatDate(today);
    const nowMin = today.getHours() * 60 + today.getMinutes();

    const weekDates = [];
    for (let d = 1; d <= 7; d += 1) {
      weekDates.push(dateForWeekDay(sem, state.currentWeek, d));
    }
    const todayColDay = weekDates.findIndex((dt) => formatDate(dt) === todayStr) + 1;

    const card = el('div', { className: 'timetable-card' });

    // Day Headers
    const daysRow = el('div', { className: 'tt-days-row' });
    daysRow.appendChild(el('div', { className: 'tt-month-cell tabular', text: `${weekDates[0].getMonth() + 1}月` }));
    for (let d = 1; d <= 7; d += 1) {
      const dt = weekDates[d - 1];
      const isToday = d === todayColDay;
      daysRow.appendChild(
        el(
          'div',
          { className: `tt-day-head${isToday ? ' is-today' : ''}` },
          el('span', { className: 'label-md', text: isToday ? `${DAY_NAMES[d]} · 今日` : DAY_NAMES[d] }),
          el('span', { className: 'label-lg tabular', text: String(dt.getDate()) }),
        ),
      );
    }
    card.appendChild(daysRow);

    // Collapsible All-Day / >3h Flexible Window Strip
    const flexByDay = Array.from({ length: 8 }, () => []);
    for (const task of state.tasks.values()) {
      if (task.done || task.dropped || task.parentId) continue;
      const parcel = isParcelTask(task);
      const exam = isExamTask(task);
      const longBlock = (task.blockMinutes || 0) > 180;
      if (!parcel && !exam && !longBlock) continue;

      const targetDt = parseLocalDateTime(task.blockStart || task.due) || (parcel ? today : null);
      if (!targetDt) continue;
      const targetStr = formatDate(targetDt);
      const dayIdx = weekDates.findIndex((dt) => formatDate(dt) === targetStr) + 1;
      if (dayIdx >= 1 && dayIdx <= 7) {
        flexByDay[dayIdx].push({ type: 'task', task, parcel, exam });
      }
    }

    // Expand synced events for the visible week
    const weekEventOccs = expandEventsForRange(weekDates[0], weekDates[6]).filter((occ) =>
      matchesEventTimetableFilter(occ.event),
    );
    const timedEventEntries = [];
    for (const occ of weekEventOccs) {
      const ev = occ.event;
      const allDayOrLong = isEventAllDayOrLong(ev, occ.start, occ.end);
      const colorIdx = ((ev.colorIndex != null ? ev.colorIndex : 4) % 8 + 8) % 8;
      const isExam = ev.kind === 'EXAM';
      const isShift = ev.kind === 'SHIFT';

      if (allDayOrLong) {
        const startStr = formatDate(occ.start);
        const endsAtMidnight =
          !ev.allDay &&
          occ.end.getHours() === 0 &&
          occ.end.getMinutes() === 0 &&
          occ.end.getSeconds() === 0 &&
          formatDate(occ.end) !== startStr;
        const effectiveEnd = endsAtMidnight ? addDays(occ.end, -1) : occ.end;
        const endStr = formatDate(effectiveEnd);
        for (let d = 1; d <= 7; d += 1) {
          const ds = formatDate(weekDates[d - 1]);
          if (ds >= startStr && ds <= endStr) {
            flexByDay[d].push({
              type: 'event',
              event: ev,
              occ,
              colorIdx,
              isExam,
              timePrefix: '',
            });
          }
        }
        continue;
      }

      const occDateStr = formatDate(occ.start);
      const dayIdx = weekDates.findIndex((dt) => formatDate(dt) === occDateStr) + 1;
      if (dayIdx < 1 || dayIdx > 7) continue;

      const startMin = occ.start.getHours() * 60 + occ.start.getMinutes();
      const rawEndMin =
        formatDate(occ.end) === occDateStr
          ? occ.end.getHours() * 60 + occ.end.getMinutes()
          : 24 * 60;
      const endMin = Math.max(startMin, rawEndMin);
      const startTimeStr = `${pad2(occ.start.getHours())}:${pad2(occ.start.getMinutes())}`;
      const endTimeStr = `${pad2(occ.end.getHours())}:${pad2(occ.end.getMinutes())}`;
      const timeLabel = endMin > startMin ? `${startTimeStr}-${endTimeStr}` : startTimeStr;
      const mapped = mapTimedEventToPeriods(startMin, endMin, periods);

      if (!mapped) {
        // Out-of-hours timed event: fall back to all-day strip with explicit HH:mm label
        flexByDay[dayIdx].push({
          type: 'event',
          event: ev,
          occ,
          colorIdx,
          isExam,
          timePrefix: timeLabel,
        });
        continue;
      }

      const span = Math.max(1, mapped.endPeriod - mapped.startPeriod + 1);
      const isPast = occDateStr < todayStr || (occDateStr === todayStr && endMin <= nowMin);
      const isSelected = Boolean(state.inspector && state.inspector.kind === 'event' && state.inspector.id === ev.id);

      timedEventEntries.push({
        entryType: 'event',
        isCourse: false,
        id: ev.id,
        event: ev,
        occ,
        dayOfWeek: dayIdx,
        startPeriod: mapped.startPeriod,
        endPeriod: mapped.endPeriod,
        span,
        sortStartMin: startMin,
        sortEndMin: endMin,
        title: ev.title || '未命名日程',
        location: formatRoomCompact(ev.location || ''),
        teacher: ev.category || '',
        timeLabel,
        customTime: true,
        colorIdx,
        isExam,
        isShift,
        isPast,
        isSelected,
        persistent: false,
      });
    }

    const hasFlex = flexByDay.some((arr) => arr.length > 0);
    if (hasFlex) {
      const allDayRow = el('div', { className: 'tt-allday-row' });
      allDayRow.appendChild(el('div', { className: 'tt-allday-label', text: '全天' }));
      for (let d = 1; d <= 7; d += 1) {
        const col = el('div', { className: 'tt-allday-col' });
        for (const item of flexByDay[d].slice(0, 4)) {
          if (item.type === 'event') {
            const ev = item.event;
            const evTitle = ev.title || '未命名日程';
            const lbl = item.timePrefix ? `${item.timePrefix} ${evTitle}` : evTitle;
            const isSelected = Boolean(state.inspector && state.inspector.kind === 'event' && state.inspector.id === ev.id);
            col.appendChild(
              el(
                'button',
                {
                  className: `badge badge--interactive badge--flex-item${item.isExam ? ' badge--danger' : ''}${isSelected ? ' is-selected' : ''}`,
                  type: 'button',
                  title: lbl,
                  'aria-label': `${DAY_NAMES[d]} · ${item.timePrefix ? item.timePrefix : '全天'} · ${evTitle}`,
                  dataset: {
                    eventId: ev.id,
                    color: item.isExam ? null : item.colorIdx,
                  },
                  onClick: () => openEventInspector(ev),
                },
                item.isExam ? icon('exam', 'ic-14') : null,
                el('span', { className: 'truncate', text: lbl }),
              ),
            );
          } else {
            const meta = item.parcel ? getParcelMeta(item.task) : null;
            const lbl = item.parcel
              ? `${meta.place}${meta.code ? ` · ${meta.code}` : ''}`
              : item.task.title;
            col.appendChild(
              el(
                'button',
                {
                  className: `badge badge--interactive badge--flex-item${item.exam ? ' badge--danger' : item.parcel ? ' badge--primary' : ''}`,
                  type: 'button',
                  dataset: { taskId: item.task.id },
                  onClick: () => openTaskInspector(item.task),
                },
                icon(item.parcel ? 'parcel' : 'exam', 'ic-14'),
                el('span', { className: 'truncate', text: lbl }),
              ),
            );
          }
        }
        allDayRow.appendChild(col);
      }
      card.appendChild(allDayRow);
    }

    const cancelledAll = expandCancelledWeekCourses(sem, state.currentWeek);
    if (cancelledAll.length > 0) {
      card.appendChild(
        el(
          'div',
          {
            className: 'tt-cancelled-strip',
            dataset: { cancelledCount: String(cancelledAll.length) },
            onClick: () => openCancelledWeekModal(),
          },
          el(
            'div',
            { className: 'tt-cancelled-strip-info' },
            el('span', { className: 'badge badge--sm badge--cancelled', text: '已停课' }),
            el('span', { className: 'tabular', text: `本周已停课 ${cancelledAll.length} 节` }),
          ),
          el('button', {
            type: 'button',
            className: 'btn btn-soft btn-sm',
            text: '查看恢复',
            onClick: (e) => {
              e.stopPropagation();
              openCancelledWeekModal();
            },
          }),
        ),
      );
    }

    // 1-12 Period Grid
    const grid = el('div', { className: 'tt-grid' });
    for (let i = 1; i <= 12; i += 1) {
      const p = periods.find((item) => item.index === i) || GDUT_PERIODS[i - 1];
      grid.appendChild(
        el(
          'div',
          { className: 'tt-period-cell tabular', dataset: { start: i } },
          el('span', { className: 'tt-period-num', text: String(i) }),
          el('span', { className: 'tt-period-time', text: p ? p.start.slice(0, 5) : '' }),
        ),
      );
    }

    if (todayColDay >= 1 && todayColDay <= 7) {
      grid.appendChild(el('div', { className: 'tt-today-col', dataset: { day: todayColDay } }));
    }

    const courseEntries = expandWeekCourses(sem, state.currentWeek)
      .filter((occ) => matchesTimetableFilter(occ.course))
      .map((occ) => {
        const c = occ.course;
        const startP = Math.min(Math.max(occ.startPeriod || 1, 1), 12);
        const endP = Math.min(Math.max(occ.endPeriod || startP, startP), 12);
        const span = Math.max(1, endP - startP + 1);
        const range = courseTimeRange(occ, periods);
        const occDate = weekDates[occ.dayOfWeek - 1];
        const occDateStr = formatDate(occDate);
        const startMin = parseMinutes(range.start) || 0;
        const endMin = parseMinutes(range.end) || 0;
        const isPast = occDateStr < todayStr || (occDateStr === todayStr && endMin <= nowMin);
        const isSelected = Boolean(state.inspector && state.inspector.kind === 'course' && state.inspector.id === c.id);
        const colorIdx = ((c.colorIndex || 0) % 8 + 8) % 8;
        return {
          entryType: 'course',
          isCourse: true,
          id: c.id,
          course: c,
          occ,
          dayOfWeek: occ.dayOfWeek,
          startPeriod: startP,
          endPeriod: endP,
          span,
          sortStartMin: startMin,
          sortEndMin: endMin,
          title: c.name || '未命名课程',
          location: formatRoomCompact(occ.room),
          teacher: c.teacher || '',
          timeLabel: range.custom ? `${range.start}-${range.end}` : `${startP}-${endP}节`,
          customTime: range.custom,
          colorIdx,
          isExam: c.kind === 'EXAM',
          isShift: isShiftCourse(c),
          isPast,
          isSelected,
          persistent: Boolean(c.remindPersistent),
        };
      });

    const gridEntries = courseEntries.concat(timedEventEntries).sort((a, b) => {
      const dayDiff = (a.dayOfWeek || 0) - (b.dayOfWeek || 0);
      if (dayDiff !== 0) return dayDiff;
      const startDiff = (a.startPeriod || 1) - (b.startPeriod || 1);
      if (startDiff !== 0) return startDiff;
      const endDiff = (a.endPeriod || a.startPeriod || 1) - (b.endPeriod || b.startPeriod || 1);
      if (endDiff !== 0) return endDiff;
      return String(a.title || '').localeCompare(String(b.title || ''));
    });

    const occupiedSlots = new Set();
    for (const entry of gridEntries) {
      for (let p = entry.startPeriod; p <= entry.endPeriod; p += 1) {
        occupiedSlots.add(`${entry.dayOfWeek}-${p}`);
      }
    }

    const maxLanes = computeTimetableMaxLanes();
    state.timetableMaxLanes = maxLanes;
    const { slots: entrySlots, peeks } = layoutTimetableEntries(gridEntries, maxLanes);

    for (const peek of peeks) {
      grid.appendChild(
        el('div', {
          className: 'tt-stack-peek',
          'aria-hidden': 'true',
          dataset: {
            day: peek.dayOfWeek,
            start: peek.startPeriod,
            span: peek.span,
            color: peek.colorIdx,
            peekDepth: peek.depth,
          },
        }),
      );
    }

    gridEntries.forEach((entry, idx) => {
      const slot = entrySlots[idx];
      if (slot.hidden) return;

      const topRow = el(
        'div',
        { className: 'course-block-top' },
        el('span', { className: 'course-block-name', text: entry.title }),
      );
      if (slot.stacked && slot.overlap > 1) {
        topRow.appendChild(
          el('span', {
            className: 'badge badge--sm badge--overlap',
            dataset: { overlapBadge: 'true' },
            text: `+${slot.overlap - 1}`,
          }),
        );
      } else if (entry.isExam) {
        topRow.appendChild(el('span', { className: 'badge badge--sm badge--tag badge--solid-danger', text: '考试' }));
      } else if (entry.isShift) {
        topRow.appendChild(el('span', { className: 'badge badge--sm badge--tag badge--solid-primary', text: '勤工' }));
      } else if (entry.persistent) {
        topRow.appendChild(icon('bell', 'ic-14', '持续提醒'));
      }

      const metaLines = el('div', { className: 'course-block-meta' });
      if (entry.location) metaLines.appendChild(el('span', { className: 'truncate', text: entry.location }));
      const metaTimeText = entry.teacher ? `${entry.timeLabel} · ${entry.teacher}` : entry.timeLabel;
      metaLines.appendChild(el('span', { className: 'tabular truncate', text: metaTimeText }));

      const dayLabel = DAY_NAMES[entry.dayOfWeek] || '';
      const periodLabel = entry.startPeriod === entry.endPeriod ? `第 ${entry.startPeriod} 节` : `第 ${entry.startPeriod}-${entry.endPeriod} 节`;
      const kindLabel = entry.isExam ? '考试' : entry.isShift ? '勤工' : entry.entryType === 'event' ? '日程' : '';
      const overlapLabel = slot.stacked && slot.overlap > 1 ? `另有 ${slot.overlap - 1} 项重叠，点击选择` : '';
      const persistentLabel =
        entry.entryType === 'course' && !entry.isExam && !entry.isShift && entry.course?.remindPersistent
          ? '持续提醒'
          : '';
      const ariaLabel = formatTimetableBlockAriaLabel({
        visibleParts: [entry.title, kindLabel, entry.location, metaTimeText],
        dayLabel,
        periodLabel,
        extraLabels: [persistentLabel, overlapLabel],
      });

      const clusterSelected =
        slot.stacked &&
        Array.isArray(slot.clusterEntries) &&
        slot.clusterEntries.some((ce) => ce.isSelected);
      const isSelected = entry.isSelected || clusterSelected;

      const blockDataset = {
        day: entry.dayOfWeek,
        start: entry.startPeriod,
        span: entry.span,
        color: entry.colorIdx,
      };
      if (entry.entryType === 'course') blockDataset.courseId = entry.id;
      else blockDataset.eventId = entry.id;
      if (slot.lanes > 1) {
        blockDataset.lanes = slot.lanes;
        blockDataset.lane = slot.lane;
      }
      if (slot.stacked && slot.overlap > 1) {
        blockDataset.stacked = 'true';
        blockDataset.overlapCount = slot.overlap;
        blockDataset.clusterIds = (slot.clusterEntries || []).map((ce) => ce.id).join(',');
      }

      const block = el(
        'button',
        {
          type: 'button',
          className: `course-block${entry.isPast ? ' is-past' : ''}${isSelected ? ' is-selected' : ''}${entry.isExam ? ' is-exam' : ''}${slot.stacked ? ' is-stacked' : ''}${entry.entryType === 'event' ? ' is-event' : ''}`,
          'aria-label': ariaLabel,
          dataset: blockDataset,
          onClick: () => {
            if (slot.stacked && Array.isArray(slot.clusterEntries) && slot.clusterEntries.length > 1) {
              const minStart = Math.min(...slot.clusterEntries.map((ce) => ce.startPeriod));
              const maxEnd = Math.max(...slot.clusterEntries.map((ce) => ce.endPeriod));
              openSlotPickerModal(entry.dayOfWeek, minStart, maxEnd, slot.clusterEntries);
            } else if (entry.entryType === 'course') {
              openCourseInspector(entry.course, entry.occ.originalWeek);
            } else {
              openEventInspector(entry.event);
            }
          },
        },
        topRow,
        metaLines,
      );
      grid.appendChild(block);
    });

    const cancelledGhosts = cancelledAll.filter((item) => {
      if (!matchesTimetableFilter(item.course)) return false;
      const startP = Math.min(Math.max(item.startPeriod || 1, 1), 12);
      const endP = Math.min(Math.max(item.endPeriod || startP, startP), 12);
      for (let p = startP; p <= endP; p += 1) {
        if (occupiedSlots.has(`${item.dayOfWeek}-${p}`)) return false;
      }
      return true;
    });

    for (const item of cancelledGhosts) {
      const c = item.course;
      const startP = Math.min(Math.max(item.startPeriod || 1, 1), 12);
      const endP = Math.min(Math.max(item.endPeriod || startP, startP), 12);
      const span = Math.max(1, endP - startP + 1);
      for (let p = startP; p <= endP; p += 1) {
        occupiedSlots.add(`${item.dayOfWeek}-${p}`);
      }
      const courseName = c.name || '未命名课程';
      const roomText = formatRoomCompact(item.room);
      const dayLabel = DAY_NAMES[item.dayOfWeek] || '';
      const periodLabel = startP === endP ? `第 ${startP} 节` : `第 ${startP}-${endP} 节`;
      const topRow = el(
        'div',
        { className: 'course-block-top' },
        el('span', { className: 'course-block-name', text: courseName }),
        el('span', { className: 'badge badge--sm badge--tag badge--cancelled', text: '已停课' }),
      );
      const metaLines = el('div', { className: 'course-block-meta' });
      if (roomText) metaLines.appendChild(el('span', { className: 'truncate', text: roomText }));
      const compactPeriodText = `${startP}-${endP}节`;
      metaLines.appendChild(el('span', { className: 'tabular', text: compactPeriodText }));
      const cancelledAriaLabel = formatTimetableBlockAriaLabel({
        visibleParts: [courseName, '已停课', roomText, compactPeriodText],
        dayLabel,
        periodLabel,
      });

      grid.appendChild(
        el(
          'button',
          {
            type: 'button',
            className: 'course-block is-cancelled',
            'aria-label': cancelledAriaLabel,
            dataset: {
              cancelledCourseId: c.id,
              day: item.dayOfWeek,
              start: startP,
              span,
            },
            onClick: () => openCancelledGhostModal(item),
          },
          topRow,
          metaLines,
        ),
      );
    }

    const emptySlots = [];
    let activeEmptySlot = null;
    const setActiveEmptySlot = (slotItem) => {
      if (!slotItem || activeEmptySlot === slotItem) return;
      if (activeEmptySlot) {
        activeEmptySlot.btn.setAttribute('tabindex', '-1');
      }
      activeEmptySlot = slotItem;
      activeEmptySlot.btn.setAttribute('tabindex', '0');
    };
    const findEmptySlotInDay = (targetDay, targetPeriod) => {
      let best = null;
      let bestDist = Infinity;
      for (const item of emptySlots) {
        if (item.day !== targetDay) continue;
        const dist = Math.abs(item.period - targetPeriod);
        if (dist < bestDist) {
          best = item;
          bestDist = dist;
        }
      }
      return best;
    };

    for (let d = 1; d <= 7; d += 1) {
      for (let p = 1; p <= 12; p += 1) {
        if (occupiedSlots.has(`${d}-${p}`)) continue;
        const isFirst = emptySlots.length === 0;
        const slotItem = { btn: null, day: d, period: p };
        const btn = el(
          'button',
          {
            type: 'button',
            className: 'tt-empty-slot',
            tabindex: isFirst ? '0' : '-1',
            dataset: { day: d, start: p, span: 1 },
            'aria-label': `在${DAY_NAMES[d]}第 ${p} 节新建课程`,
            title: `${DAY_NAMES[d]} 第 ${p} 节 · 点击新建课程`,
            onFocus: () => setActiveEmptySlot(slotItem),
            onKeydown: (e) => {
              let next = null;
              const idx = emptySlots.indexOf(slotItem);
              if (e.key === 'ArrowDown') {
                if (idx >= 0 && idx < emptySlots.length - 1) next = emptySlots[idx + 1];
              } else if (e.key === 'ArrowUp') {
                if (idx > 0) next = emptySlots[idx - 1];
              } else if (e.key === 'ArrowRight') {
                for (let td = d + 1; td <= 7; td += 1) {
                  next = findEmptySlotInDay(td, p);
                  if (next) break;
                }
              } else if (e.key === 'ArrowLeft') {
                for (let td = d - 1; td >= 1; td -= 1) {
                  next = findEmptySlotInDay(td, p);
                  if (next) break;
                }
              } else if (e.key === 'Home') {
                next = emptySlots[0] || null;
              } else if (e.key === 'End') {
                next = emptySlots[emptySlots.length - 1] || null;
              } else {
                return;
              }
              e.preventDefault();
              if (next && next !== slotItem) {
                setActiveEmptySlot(next);
                next.btn.focus();
              }
            },
            onClick: () =>
              openCourseInspector(null, state.currentWeek, null, {
                dayOfWeek: d,
                startPeriod: p,
                endPeriod: p,
              }),
          },
          el('span', { className: 'tt-empty-slot-plus', 'aria-hidden': 'true', text: '+' }),
        );
        slotItem.btn = btn;
        emptySlots.push(slotItem);
        if (isFirst) activeEmptySlot = slotItem;
        grid.appendChild(btn);
      }
    }

    card.appendChild(grid);
    const scrollWrap = el(
      'div',
      {
        className: 'timetable-scroll-wrap',
        role: 'region',
        tabindex: '0',
        'aria-labelledby': 'timetable-heading',
      },
      card,
    );
    stage.appendChild(scrollWrap);

    if (gridEntries.length === 0) {
      stage.appendChild(
        el(
          'div',
          { className: 'empty-state' },
          icon('timetable', 'ic-24'),
          el('div', { className: 'title-md', text: '本周暂无排课' }),
          el('button', {
            id: 'empty-new-course-btn',
            className: 'btn btn-tonal btn-pill',
            type: 'button',
            text: '+ 新建课程',
            onClick: () => openCourseInspector(null),
          }),
        ),
      );
    }
  }

  /* ==================== View 2: Today Agenda ==================== */
  function fillTodaySlots(timelineSlot, parcelSlot, overdueSlot, todoCountEl, todoListSlot) {
    const today = new Date();
    const todayStr = formatDate(today);
    const nowMin = today.getHours() * 60 + today.getMinutes();
    const sem = getActiveSemester();
    const periods = getSemesterPeriods(sem);
    const wk = sem ? computeCurrentWeek(sem) : 1;
    const dow = isoDayOfWeek(today);

    // Left column: All-day/long synced events + chronological timeline (courses + timed events + timed tasks)
    const todayAllDayEvents = [];
    const timelineItems = [];
    if (sem) {
      for (const occ of expandWeekCourses(sem, wk)) {
        if (occ.dayOfWeek !== dow) continue;
        const range = courseTimeRange(occ, periods);
        timelineItems.push({
          sortMin: parseMinutes(range.start) || 0,
          endMin: parseMinutes(range.end) || 0,
          start: range.start,
          end: range.end,
          title: occ.course.name,
          subtitle: [formatRoomCompact(occ.room), occ.course.teacher].filter(Boolean).join(' · '),
          color: ((occ.course.colorIndex || 0) % 8 + 8) % 8,
          isExam: occ.course.kind === 'EXAM',
          isShift: isShiftCourse(occ.course),
          isSelected: Boolean(state.inspector && state.inspector.kind === 'course' && state.inspector.id === occ.course.id),
          persistent: Boolean(occ.course.remindPersistent),
          dataset: { courseId: occ.course.id },
          onClick: () => openCourseInspector(occ.course, occ.originalWeek),
        });
      }
    }

    for (const occ of expandEventsForRange(today, today)) {
      const ev = occ.event;
      const colorIdx = ((ev.colorIndex != null ? ev.colorIndex : 4) % 8 + 8) % 8;
      const isExam = ev.kind === 'EXAM';
      const isShift = ev.kind === 'SHIFT';
      const isSelected = Boolean(state.inspector && state.inspector.kind === 'event' && state.inspector.id === ev.id);
      if (isEventAllDayOrLong(ev, occ.start, occ.end)) {
        todayAllDayEvents.push({
          event: ev,
          title: ev.title || '未命名日程',
          location: formatRoomCompact(ev.location || ''),
          color: colorIdx,
          isExam,
          isSelected,
        });
      } else {
        const startMin = occ.start.getHours() * 60 + occ.start.getMinutes();
        const endMin =
          formatDate(occ.end) === todayStr
            ? occ.end.getHours() * 60 + occ.end.getMinutes()
            : 24 * 60;
        const startStr = `${pad2(occ.start.getHours())}:${pad2(occ.start.getMinutes())}`;
        const endStr = endMin > startMin ? `${pad2(occ.end.getHours())}:${pad2(occ.end.getMinutes())}` : '';
        timelineItems.push({
          sortMin: startMin,
          endMin: Math.max(startMin, endMin),
          start: startStr,
          end: endStr,
          title: ev.title || '未命名日程',
          subtitle: [formatRoomCompact(ev.location || ''), ev.category || ev.note || (ev.source === 'IMPORT' ? '校园活动' : '')]
            .filter(Boolean)
            .join(' · '),
          color: colorIdx,
          isExam,
          isShift,
          isSelected,
          persistent: false,
          dataset: { eventId: ev.id },
          onClick: () => openEventInspector(ev),
        });
      }
    }

    for (const task of state.tasks.values()) {
      if (task.parentId || task.done || task.dropped || isParcelTask(task)) continue;
      if (!task.dueHasTime || !task.due) continue;
      const dt = parseLocalDateTime(task.due);
      if (!dt || formatDate(dt) !== todayStr) continue;
      const startStr = `${pad2(dt.getHours())}:${pad2(dt.getMinutes())}`;
      const startMin = dt.getHours() * 60 + dt.getMinutes();
      timelineItems.push({
        sortMin: startMin,
        endMin: startMin + (task.blockMinutes || 30),
        start: startStr,
        end: '',
        title: task.title,
        subtitle: task.note || '今日定时待办',
        color: 1,
        isExam: isExamTask(task),
        isShift: false,
        isSelected: Boolean(state.inspector && state.inspector.kind === 'task' && state.inspector.id === task.id),
        persistent: Boolean(task.remindPersistent),
        dataset: { taskId: task.id },
        onClick: () => openTaskInspector(task),
      });
    }

    for (const subEv of state.subscribedEvents || []) {
      if (!subEv || subEv.date !== todayStr) continue;
      const isAllDay = Boolean(subEv.allDay);
      const startMin = isAllDay ? -1 : parseMinutes(subEv.startTime) || 0;
      const endMin = isAllDay ? 0 : parseMinutes(subEv.endTime) || startMin + 60;
      const subMeta = [subEv.subscriptionTitle, subEv.location].filter(Boolean).join(' · ');
      timelineItems.push({
        sortMin: startMin,
        endMin,
        start: isAllDay ? '全天' : subEv.startTime || '',
        end: isAllDay ? '' : subEv.endTime || '',
        title: subEv.title || '(无标题)',
        subtitle: subMeta,
        color: (((subEv.colorIndex || 0) % 8) + 8) % 8,
        isExam: false,
        isShift: false,
        isSubscribed: true,
        persistent: false,
        dataset: { subscribedEventId: subEv.id },
        onClick: () => openSubscribedEventInspector(subEv),
      });
    }
    timelineItems.sort((a, b) => a.sortMin - b.sortMin);

    const totalTodayItems = todayAllDayEvents.length + timelineItems.length;
    timelineSlot.replaceChildren(
      el(
        'div',
        { className: 'section-head' },
        el(
          'div',
          { className: 'section-head-title' },
          el('h2', { className: 'title-md', text: '今日时间轴' }),
          el('span', { className: 'label-md text-muted tabular', text: `${totalTodayItems} 项` }),
        ),
        el(
          'button',
          {
            id: 'today-new-event-btn',
            type: 'button',
            className: 'btn btn-tonal btn-pill btn-sm',
            title: '新建日程 (E)',
            onClick: () => openEventInspector(null),
          },
          '+ 新建日程',
        ),
      ),
    );

    if (todayAllDayEvents.length > 0) {
      const strip = el('div', { className: 'today-allday-strip', 'aria-label': '今日全天日程' });
      for (const item of todayAllDayEvents) {
        const chip = el(
          'button',
          {
            type: 'button',
            className: `today-allday-chip${item.isExam ? ' is-exam' : ''}${item.isSelected ? ' is-selected' : ''}`,
            dataset: { eventId: item.event.id, color: item.color },
            'aria-label': `全天日程 · ${item.title}${item.location ? ` · ${item.location}` : ''}`,
            onClick: () => openEventInspector(item.event),
          },
          el('span', { className: 'badge badge--sm badge--surface', text: item.isExam ? '考试' : '全天' }),
          el('span', { className: 'truncate', text: item.title }),
          item.location ? el('span', { className: 'label-md text-muted truncate', text: item.location }) : null,
        );
        strip.appendChild(chip);
      }
      timelineSlot.appendChild(strip);
    }

    if (totalTodayItems === 0) {
      timelineSlot.appendChild(
        el(
          'div',
          { className: 'surface-card empty-state' },
          icon('today', 'ic-24'),
          el('div', { className: 'title-md', text: '今日暂无安排' }),
        ),
      );
    } else if (timelineItems.length > 0) {
      const list = el('div', { className: 'timeline-list' });
      for (const item of timelineItems) {
        const isPast = item.endMin > 0 && item.endMin <= nowMin;
        const head = el(
          'div',
          { className: 'course-block-top' },
          el('span', { className: 'label-lg truncate', text: item.title }),
        );
        if (item.isExam) head.appendChild(el('span', { className: 'badge badge--sm badge--tag badge--solid-danger', text: '考试' }));
        else if (item.isShift) head.appendChild(el('span', { className: 'badge badge--sm badge--tag badge--solid-primary', text: '勤工' }));
        else if (item.isSubscribed) head.appendChild(el('span', { className: 'badge badge--sm badge--tag', text: '只读' }));
        else if (item.persistent) head.appendChild(icon('bell', 'ic-14', '持续提醒'));

        list.appendChild(
          el(
            'button',
            {
              type: 'button',
              className: `timeline-item${isPast ? ' is-past' : ''}${item.isSelected ? ' is-selected' : ''}`,
              dataset: item.dataset,
              onClick: item.onClick,
            },
            el(
              'div',
              { className: 'timeline-time tabular' },
              el('span', { className: 'label-md', text: item.start }),
              item.end ? el('span', { className: 'label-md text-muted', text: item.end }) : null,
            ),
            el('div', {
              className: `timeline-bar${item.isExam ? ' is-exam' : ''}`,
              dataset: { color: item.color },
            }),
            el(
              'div',
              { className: 'timeline-content' },
              head,
              item.subtitle ? el('span', { className: 'label-md text-muted truncate', text: item.subtitle }) : null,
            ),
          ),
        );
      }
      timelineSlot.appendChild(list);
    }

    // Right column: Pending Parcels + Actionable Todos (excluding timed tasks already in timeline)
    const pendingParcels = Array.from(state.tasks.values()).filter((t) => !t.parentId && !t.done && !t.dropped && isParcelTask(t));
    const actionableTodos = Array.from(state.tasks.values()).filter((t) => {
      if (t.parentId || t.done || t.dropped || isParcelTask(t)) return false;
      if (t.dueHasTime && t.due && formatDate(parseLocalDateTime(t.due)) === todayStr) return false;
      if (!t.due) return true;
      const dt = parseLocalDateTime(t.due);
      return dt && diffDays(dt, today) <= 1;
    });

    parcelSlot.replaceChildren();
    if (pendingParcels.length > 0) {
      parcelSlot.appendChild(renderParcelSection(pendingParcels, '待取快递'));
    }

    if (overdueSlot) {
      renderOverdueTriageSection(overdueSlot);
    }

    todoCountEl.textContent = `${actionableTodos.length} 项`;
    todoListSlot.replaceChildren();
    state.visibleTaskIds = actionableTodos.map((t) => t.id);
    pruneSelectedTasks();
    if (actionableTodos.length === 0) {
      todoListSlot.appendChild(
        el(
          'div',
          { className: 'empty-state' },
          icon('check', 'ic-24'),
          el('div', { className: 'title-md', text: '今日待办已清空' }),
        ),
      );
    } else {
      const tList = el('div', { className: 'todo-list' });
      for (const task of actionableTodos) tList.appendChild(renderTaskRow(task));
      todoListSlot.appendChild(tList);
    }
    renderBulkActionBar();
  }

  function renderTodayView(stage) {
    const wrap = el('div', { className: 'page-center' });
    const leftCol = el('section', { id: 'today-timeline-slot', className: 'section-block' });
    const parcelSlot = el('div', { id: 'today-parcel-slot' });
    const overdueSlot = el('div', { id: 'today-overdue-slot' });
    const todoCountEl = el('span', { id: 'today-todo-count', className: 'label-md text-muted tabular' });
    const todoListSlot = el('div', { id: 'today-todo-list-slot' });

    const todoBlock = el(
      'section',
      { className: 'section-block' },
      el(
        'div',
        { className: 'section-head' },
        el('h2', { className: 'title-md', text: '今日待办' }),
        todoCountEl,
      ),
      overdueSlot,
      renderQuickAddBar({
        placeholder: '输入今日待办（支持时间、!高、#清单、@标签、/课程、提醒），回车新建…',
        overrides: () => ({ due: formatDate(new Date()), dueHasTime: false }),
      }),
      todoListSlot,
    );

    const rightCol = el('div', { className: 'section-block' }, parcelSlot, todoBlock);
    fillTodaySlots(leftCol, parcelSlot, overdueSlot, todoCountEl, todoListSlot);

    wrap.appendChild(el('div', { className: 'today-grid' }, leftCol, rightCol));
    stage.appendChild(wrap);
  }

  /* ==================== View 3: Unified Tasks & Parcels ==================== */
  function renderInteractiveRow({
    className,
    leading = null,
    triggerClassName = '',
    triggerContent = [],
    trailing = null,
    isSelected = false,
    fallbackLabel = null,
    onActivate,
  }) {
    const triggerAttrs = {
      type: 'button',
      className: `row-trigger${triggerClassName ? ` ${triggerClassName}` : ''}`,
      'aria-expanded': isSelected ? 'true' : 'false',
      'aria-current': isSelected ? 'true' : null,
      'aria-label': fallbackLabel,
      onClick: onActivate,
    };
    const trigger = el('button', triggerAttrs, ...triggerContent);
    return el(
      'div',
      { className: `interactive-row ${className}${isSelected ? ' is-selected' : ''}` },
      leading,
      trigger,
      trailing,
    );
  }

  function renderParcelSection(parcels, heading = '待取快递') {
    const activeCount = parcels.filter((p) => !p.done && !p.dropped).length;
    const section = el(
      'section',
      { className: 'section-block' },
      el(
        'div',
        { className: 'section-head' },
        el('h2', { className: 'title-md', text: heading }),
        el('span', { className: 'label-md text-muted tabular', text: `${activeCount} 件待取` }),
      ),
    );

    const card = el('div', { className: 'parcel-list' });
    for (const task of parcels) {
      const meta = getParcelMeta(task);
      const isDone = Boolean(task.done || task.dropped);
      const isSelected = Boolean(state.inspector && state.inspector.kind === 'task' && state.inspector.id === task.id);
      const winText = meta.windowStart && meta.windowEnd ? `${meta.windowStart}–${meta.windowEnd}` : '';

      const checkBtn = el(
        'button',
        {
          type: 'button',
          className: `mint-check${isDone ? ' is-checked' : ''}`,
          'aria-label': isDone ? '标记未取' : '标记已取件',
          onClick: (e) => {
            e.stopPropagation();
            toggleTaskDone(task);
          },
        },
        isDone ? icon('check', 'ic-14') : null,
      );

      const mainInfo = el(
        'span',
        { className: 'parcel-main' },
        icon('parcel', 'ic-18'),
        renderHighlightedPlace(meta.place, task.id),
        meta.company ? el('span', { className: 'label-md text-muted', text: `· ${meta.company}` }) : null,
        winText ? el('span', { className: 'badge tabular', text: winText }) : null,
      );

      const actions = el('div', { className: 'parcel-actions' });
      if (meta.code) {
        actions.appendChild(el('span', { className: 'parcel-code mono', text: meta.code }));
        if (!isDone) {
          actions.appendChild(
            el('button', {
              type: 'button',
              className: 'btn btn-tonal btn-pill btn-sm',
              text: '一键复制',
              onClick: (e) => {
                e.stopPropagation();
                copyText(meta.code, `已复制取件码 ${meta.code}`);
              },
            }),
          );
        }
      }

      const fallbackLabel =
        !meta.place && !meta.company && !winText
          ? meta.code
            ? `查看快递 ${meta.code}`
            : '查看快递详情'
          : null;

      const row = renderInteractiveRow({
        className: `parcel-row${isDone ? ' is-done' : ''}`,
        leading: checkBtn,
        triggerClassName: 'parcel-row-trigger',
        triggerContent: [mainInfo],
        trailing: actions,
        isSelected,
        fallbackLabel,
        onActivate: () => openTaskInspector(task),
      });
      card.appendChild(row);
    }
    section.appendChild(card);
    return section;
  }

  /* ==================== NLP Quick-Add, Overdue Triage & Bulk Actions ==================== */
  const QUICK_ADD_DEBOUNCE_MS = 120;
  const QUICK_ADD_PARSE_TIMEOUT_MS = 2500;
  const MAX_PUSH_BATCH = 1000;
  const DISMISS_AS_LITERAL_KINDS = new Set(['DATE', 'TIME', 'REPEAT']);

  function isTaskOverdue(task, now = new Date()) {
    if (!task || task.parentId || task.done || task.dropped || isParcelTask(task) || !task.due) return false;
    const dt = parseLocalDateTime(task.due);
    if (!dt) return false;
    if (task.dueHasTime) return dt.getTime() < now.getTime();
    return formatDate(dt) < formatDate(now);
  }

  function getOverdueTasks(now = new Date()) {
    return Array.from(state.tasks.values())
      .filter((t) => isTaskOverdue(t, now))
      .sort((a, b) => {
        const da = parseLocalDateTime(a.due);
        const db = parseLocalDateTime(b.due);
        const ta = da ? da.getTime() : 0;
        const tb = db ? db.getTime() : 0;
        if (ta !== tb) return ta - tb;
        return (b.priority || 0) - (a.priority || 0);
      });
  }

  function buildRescheduledTask(task, targetDateStr, clearTimeIfPastNow = null) {
    if (!targetDateStr) {
      return Object.assign({}, task, {
        due: null,
        dueHasTime: false,
        startDate: null,
        blockStart: null,
        dueBeforeNextClass: false,
      });
    }
    const origDt = task.dueHasTime && task.due ? parseLocalDateTime(task.due) : null;
    let dropPastTime = false;
    if (origDt && clearTimeIfPastNow) {
      const candidate = parseLocalDateTime(`${targetDateStr}T${pad2(origDt.getHours())}:${pad2(origDt.getMinutes())}`);
      if (candidate && candidate.getTime() < clearTimeIfPastNow.getTime()) {
        dropPastTime = true;
      }
    }
    const hasTime = Boolean(origDt && !dropPastTime);
    const dueStr = hasTime
      ? `${targetDateStr}T${pad2(origDt.getHours())}:${pad2(origDt.getMinutes())}`
      : `${targetDateStr}T23:59`;
    return Object.assign({}, task, {
      due: dueStr,
      dueHasTime: hasTime,
      startDate: null,
      blockStart: null,
      dueBeforeNextClass: false,
    });
  }

  async function triageOverdueTasks(tasks, action) {
    if (!Array.isArray(tasks) || tasks.length === 0) return;
    const now = new Date();
    const todayStr = formatDate(now);
    const tomorrowStr = formatDate(addDays(now, 1));
    const wireRecords = [];
    const undoSnaps = [];
    let clearedPastTime = false;

    for (const task of tasks) {
      let updated = null;
      if (action === 'today') {
        const origDt = task.dueHasTime && task.due ? parseLocalDateTime(task.due) : null;
        if (origDt) {
          const candidate = parseLocalDateTime(`${todayStr}T${pad2(origDt.getHours())}:${pad2(origDt.getMinutes())}`);
          if (candidate && candidate.getTime() < now.getTime()) clearedPastTime = true;
        }
        updated = buildRescheduledTask(task, todayStr, now);
      } else if (action === 'tomorrow') {
        updated = buildRescheduledTask(task, tomorrowStr, null);
      } else if (action === 'drop') {
        updated = Object.assign({}, task, {
          done: true,
          dropped: true,
          doneAt: Date.now(),
        });
      }
      if (updated) {
        undoSnaps.push(cloneRecord(task));
        wireRecords.push(buildWireRecord('task', 'Task', updated));
      }
    }
    if (wireRecords.length === 0) return;
    const batch = wireRecords.slice(0, MAX_PUSH_BATCH);
    const batchSnaps = undoSnaps.slice(0, batch.length);
    const n = batch.length;
    let msg = '';
    let undoMsg = '';
    if (action === 'today') {
      msg = clearedPastTime
        ? `已将 ${n} 项移到今天（已过时间已清除）`
        : `已将 ${n} 项逾期任务移到今天`;
      undoMsg = `已撤销将 ${n} 项逾期任务移到今天`;
    } else if (action === 'tomorrow') {
      msg = `已将 ${n} 项逾期任务移到明天`;
      undoMsg = `已撤销将 ${n} 项逾期任务移到明天`;
    } else {
      msg = `已将 ${n} 项逾期任务标记为不做了`;
      undoMsg = `已恢复 ${n} 项逾期任务`;
    }
    const ok = await pushWireRecords(batch, null, {
      preserveInspector: true,
      preserveTopbar: true,
      preserveQuickAdd: true,
    });
    if (ok) {
      pushUndoableEntry({
        message: msg,
        undoMessage: undoMsg,
        items: batchSnaps.map((rec, i) => ({
          typeTag: 'task',
          kindName: 'Task',
          record: Object.assign({}, rec, { updatedAt: batch[i].updatedAt, deletedAt: null }),
          tombstone: false,
        })),
      });
      if (getOverdueTasks().length === 0) {
        state.overdueTriageExpanded = false;
      }
    }
  }

  function renderOverdueTriageSection(slot) {
    slot.replaceChildren();
    const overdue = getOverdueTasks();
    if (overdue.length === 0) {
      state.overdueTriageExpanded = false;
      return;
    }

    const wrap = el('div', { className: 'overdue-triage-wrap', id: 'overdue-triage-wrap' });
    const banner = el(
      'div',
      { className: 'overdue-banner', role: 'region', 'aria-label': '逾期任务整理' },
      el(
        'div',
        { className: 'overdue-banner-main' },
        icon('alert', 'ic-18'),
        el('span', { text: `${overdue.length} 项逾期任务待整理` }),
      ),
      el(
        'div',
        { className: 'overdue-banner-actions' },
        el('button', {
          type: 'button',
          className: 'overdue-btn-outline',
          dataset: { overdueAction: 'all-today' },
          text: '全部移到今天',
          onClick: () => triageOverdueTasks(overdue, 'today'),
        }),
        el('button', {
          type: 'button',
          className: 'overdue-btn-outline',
          dataset: { overdueAction: 'all-tomorrow' },
          text: '全部移到明天',
          onClick: () => triageOverdueTasks(overdue, 'tomorrow'),
        }),
        el('button', {
          type: 'button',
          className: 'overdue-btn-solid',
          dataset: { overdueAction: 'toggle-panel' },
          'aria-expanded': state.overdueTriageExpanded ? 'true' : 'false',
          text: state.overdueTriageExpanded ? '收起整理' : '展开整理',
          onClick: () => {
            state.overdueTriageExpanded = !state.overdueTriageExpanded;
            renderOverdueTriageSection(slot);
          },
        }),
      ),
    );
    wrap.appendChild(banner);

    if (state.overdueTriageExpanded) {
      const list = el('div', { className: 'overdue-triage-list' });
      for (const task of overdue) {
        const dueText = formatRelativeDue(task) || '已逾期';
        list.appendChild(
          el(
            'div',
            { className: 'overdue-triage-row', dataset: { taskId: task.id } },
            el(
              'div',
              { className: 'overdue-triage-info' },
              task.priority > 0 ? renderPriorityIndicator(task.priority) : null,
              el('span', { className: 'body-md truncate', text: task.title || '未命名任务' }),
              el('span', { className: 'overdue-triage-due tabular', text: dueText }),
            ),
            el(
              'div',
              { className: 'overdue-triage-actions' },
              el('button', {
                type: 'button',
                className: 'btn btn-soft btn-pill btn-sm',
                dataset: { triageItemAction: 'today', taskId: task.id },
                text: '今天',
                onClick: () => triageOverdueTasks([task], 'today'),
              }),
              el('button', {
                type: 'button',
                className: 'btn btn-soft btn-pill btn-sm',
                dataset: { triageItemAction: 'tomorrow', taskId: task.id },
                text: '明天',
                onClick: () => triageOverdueTasks([task], 'tomorrow'),
              }),
              el('button', {
                type: 'button',
                className: 'btn btn-ghost btn-pill btn-sm',
                dataset: { triageItemAction: 'drop', taskId: task.id },
                text: '不做了',
                onClick: () => triageOverdueTasks([task], 'drop'),
              }),
            ),
          ),
        );
      }

      const panel = el(
        'div',
        { className: 'overdue-triage-panel', id: 'overdue-triage-panel' },
        list,
        el(
          'div',
          { className: 'overdue-triage-footer' },
          el('span', { className: 'label-md text-muted', text: '移到今天会自动清除已过的具体时间，本页支持撤销（Ctrl+Z），删除项保留在手机回收站' }),
          el('button', {
            type: 'button',
            className: 'btn btn-ghost btn-pill btn-sm',
            dataset: { overdueAction: 'all-drop' },
            text: '全部不做了',
            onClick: () => {
              const count = overdue.length;
              openConfirmDialog({
                title: `确认将 ${count} 项逾期任务全部标记为不做了？`,
                message: `这 ${count} 项逾期任务将被标记为「不做了」。操作后可在当前电脑端会话中点击撤销或按 Ctrl+Z 恢复。`,
                confirmLabel: `确认全部不做了 (${count})`,
                cancelLabel: '取消',
                danger: true,
                onConfirm: () => triageOverdueTasks(overdue, 'drop'),
              });
            },
          }),
        ),
      );
      wrap.appendChild(panel);
    }

    slot.appendChild(wrap);
  }

  async function parseTasksViaServer(text, { multiline = false, ignoredTokens = [], timeoutMs = QUICK_ADD_PARSE_TIMEOUT_MS } = {}) {
    if (!state.token || !text || !text.trim()) {
      return { ok: true, data: { mode: multiline ? 'multiline' : 'single', item: null, items: [] } };
    }
    try {
      const res = await apiFetch(
        '/api/v1/tasks/parse',
        {
          method: 'POST',
          body: JSON.stringify({
            text,
            multiline: Boolean(multiline),
            ignoredTokens: Array.isArray(ignoredTokens) ? ignoredTokens : [],
          }),
        },
        timeoutMs,
      );
      if (!res.ok) {
        return { ok: false, status: res.status };
      }
      const data = await res.json();
      return { ok: true, data };
    } catch (err) {
      return { ok: false, error: err };
    }
  }

  function formatBlockDuration(minutes) {
    if (typeof minutes !== 'number' || !Number.isFinite(minutes) || minutes <= 0) return '';
    const total = Math.trunc(minutes);
    if (total < 60) return `${total}分钟`;
    const hours = Math.floor(total / 60);
    const rem = total % 60;
    return rem === 0 ? `${hours}小时` : `${hours}小时${rem}分钟`;
  }

  function formatParsedBlockTimeRange(parsed) {
    if (!parsed || parsed.courseId || !parsed.blockStart) return '';
    if (typeof parsed.blockMinutes !== 'number' || !Number.isFinite(parsed.blockMinutes) || parsed.blockMinutes <= 0) {
      return '';
    }
    const startDt = parseLocalDateTime(parsed.blockStart);
    if (!startDt) return '';
    const minutes = Math.trunc(parsed.blockMinutes);
    const endDt = new Date(startDt.getTime() + minutes * 60000);
    const startText = `${pad2(startDt.getHours())}:${pad2(startDt.getMinutes())}`;
    const endText = `${pad2(endDt.getHours())}:${pad2(endDt.getMinutes())}`;
    const durationText = formatBlockDuration(minutes);
    return durationText ? `${startText}–${endText} · ${durationText}` : `${startText}–${endText}`;
  }

  function formatParsedDatePrefix(d) {
    const today = new Date();
    const diff = diffDays(d, today);
    if (diff === 0) return '今天';
    if (diff === 1) return '明天';
    if (diff === 2) return '后天';
    const dow = DAY_NAMES[isoDayOfWeek(d)] || '';
    if (diff > 0 && diff <= 6) return dow;
    return `${d.getMonth() + 1}/${d.getDate()}`;
  }

  function formatParsedDueChip(parsed) {
    if (!parsed) return '';
    const blockRange = formatParsedBlockTimeRange(parsed);
    if (blockRange) {
      const startDt = parseLocalDateTime(parsed.blockStart);
      if (startDt) {
        return `${formatParsedDatePrefix(startDt)} ${blockRange}`;
      }
    }
    if (!parsed.due) return '';
    const d = parseLocalDateTime(parsed.due);
    if (!d) return '';
    const timePart = parsed.dueHasTime ? ` ${pad2(d.getHours())}:${pad2(d.getMinutes())}` : '';
    return `${formatParsedDatePrefix(d)}${timePart}`;
  }

  function formatRemindChipLabel(parsed) {
    if (!parsed || !Array.isArray(parsed.remindMinutesList) || parsed.remindMinutesList.length === 0) return '';
    const parts = parsed.remindMinutesList.map((m) => {
      if (m === 0) return '准时';
      if (m >= 1440 && m % 1440 === 0) return `提前${m / 1440}天`;
      if (m >= 60 && m % 60 === 0) return `提前${m / 60}小时`;
      return `提前${m}分钟`;
    });
    return `${parts.join(' / ')}${parsed.remindPersistent ? '持续提醒' : '提醒'}`;
  }

  function formatRepeatChipLabel(repeat) {
    if (!repeat || !repeat.freq) return '';
    const interval = repeat.interval || 1;
    const freqMap = { DAILY: '天', WEEKLY: '周', MONTHLY: '月', YEARLY: '年' };
    const unit = freqMap[repeat.freq] || repeat.freq;
    const base = interval === 1 ? `每${unit}` : `每${interval}${unit}`;
    if (repeat.freq === 'WEEKLY' && Array.isArray(repeat.byDays) && repeat.byDays.length > 0) {
      const days = repeat.byDays.slice().sort((a, b) => a - b).map((d) => (DAY_NAMES[d] || '').replace('周', '')).join('、');
      return `${base}${days ? `(${days})` : ''}`;
    }
    return base;
  }

  function formatTokenChipDisplay(token, parsed) {
    const kind = (token.kind || '').toUpperCase();
    if (kind === 'PRIORITY') {
      const pMeta = PRIORITY_META[parsed && parsed.priority];
      return pMeta ? pMeta.label : token.text;
    }
    if (kind === 'COURSE' && parsed && parsed.courseDisplayName) {
      const nextDue = parsed.nextClassDue ? formatRelativeDue({ due: parsed.nextClassDue, dueHasTime: true }) : '';
      return nextDue ? `/${parsed.courseDisplayName} · ${nextDue}` : `/${parsed.courseDisplayName}`;
    }
    if (kind === 'REMIND') {
      return formatRemindChipLabel(parsed) || token.text;
    }
    if (kind === 'REPEAT') {
      return formatRepeatChipLabel(parsed && parsed.repeat) || token.text;
    }
    if (kind === 'TIME') {
      return formatParsedBlockTimeRange(parsed) || token.text;
    }
    if (kind === 'DATE') {
      return token.text;
    }
    return token.text;
  }

  function removeTokenTextFromInput(raw, tokenText) {
    if (!raw || !tokenText) return raw;
    const idx = raw.indexOf(tokenText);
    if (idx < 0) return raw;
    const before = raw.slice(0, idx);
    const after = raw.slice(idx + tokenText.length);
    return `${before} ${after}`.replace(/\s{2,}/g, ' ').trim();
  }

  function buildWireRecordsFromParsedItems(items, resolvedOverrides = {}) {
    const wireRecords = [];
    const createdListsByName = new Map();
    const existingLists = Array.from(state.taskLists.values());
    let nextSort = existingLists.length;
    const generatedTaskIds = [];
    const resolvedListIds = [];

    for (let i = 0; i < items.length; i += 1) {
      const item = items[i];
      const parentIdx = typeof item.parentIndex === 'number' && item.parentIndex >= 0 && item.parentIndex < i ? item.parentIndex : null;
      const parentId = parentIdx !== null ? generatedTaskIds[parentIdx] : null;

      let listId = parentIdx !== null ? resolvedListIds[parentIdx] : (resolvedOverrides.listId || null);
      if (item.listId && state.taskLists.has(item.listId)) {
        listId = item.listId;
      } else if (item.listName) {
        const lower = item.listName.toLowerCase();
        const existing = existingLists.find((l) => l.name === item.listName) || existingLists.find((l) => (l.name || '').toLowerCase() === lower);
        if (existing) {
          listId = existing.id;
        } else if (createdListsByName.has(lower)) {
          listId = createdListsByName.get(lower).id;
        } else {
          const newList = {
            id: uuid(),
            name: item.listName,
            colorIndex: nextSort % 8,
            sort: nextSort,
            updatedAt: 0,
          };
          nextSort += 1;
          createdListsByName.set(lower, newList);
          wireRecords.push(buildWireRecord('taskList', 'TaskList', newList));
          listId = newList.id;
        }
      }

      const hasCourse = Boolean(item.courseId);
      let due = hasCourse ? null : (item.due || null);
      let dueHasTime = hasCourse ? false : Boolean(item.dueHasTime);
      if (!hasCourse && !due && parentIdx === null && resolvedOverrides.due) {
        due = resolvedOverrides.due;
        dueHasTime = Boolean(resolvedOverrides.dueHasTime);
      }
      const hasBlock =
        !hasCourse &&
        Boolean(item.blockStart) &&
        typeof item.blockMinutes === 'number' &&
        Number.isFinite(item.blockMinutes) &&
        item.blockMinutes > 0;
      const blockStart = hasBlock ? item.blockStart : null;
      const blockMinutes = hasBlock ? Math.trunc(item.blockMinutes) : null;

      const remindList = Array.isArray(item.remindMinutesList) ? item.remindMinutesList.slice() : [];
      const taskObj = createBlankTask(
        Object.assign({}, resolvedOverrides, {
          title: (item.title || '').trim() || '未命名任务',
          listId,
          tags: Array.isArray(item.tags) ? item.tags.slice() : [],
          priority: typeof item.priority === 'number' ? item.priority : 0,
          due,
          dueHasTime,
          blockStart,
          blockMinutes,
          courseId: hasCourse ? item.courseId : (resolvedOverrides.courseId || null),
          dueBeforeNextClass: hasCourse ? Boolean(item.dueBeforeNextClass !== false) : false,
          parentId,
          remindMinutes: remindList.length > 0 ? remindList[0] : null,
          remindMinutesList: remindList,
          remindPersistent: Boolean(item.remindPersistent && remindList.length > 0),
          repeat: item.repeat || null,
          extra: Object.assign({}, resolvedOverrides.extra || {}),
        }),
      );
      generatedTaskIds.push(taskObj.id);
      resolvedListIds.push(listId);
      wireRecords.push(buildWireRecord('task', 'Task', taskObj));
    }
    return wireRecords;
  }

  function localFallbackSplitLines(rawText) {
    const out = [];
    let lastTop = null;
    const lines = String(rawText || '').split(/\r?\n/);
    for (const raw of lines) {
      if (!raw.trim()) continue;
      const indented = /^\s+/.test(raw);
      const dash = /^\s*[-–—*•]\s+/.test(raw);
      const body = raw.trim().replace(/^(?:[-–—*•]|(?:\d+[.、)）]))\s*/, '').trim();
      if (!body) continue;
      const parentIndex = (indented || dash) && lastTop !== null ? lastTop : null;
      out.push({
        title: body,
        due: null,
        dueHasTime: false,
        blockStart: null,
        blockMinutes: null,
        priority: 0,
        listName: null,
        listId: null,
        tags: [],
        courseName: null,
        courseId: null,
        dueBeforeNextClass: false,
        remindMinutesList: [],
        remindPersistent: false,
        repeat: null,
        tokens: [],
        parentIndex,
      });
      if (parentIndex === null) lastTop = out.length - 1;
    }
    return out;
  }

  function closeBatchPreviewModal() {
    state.batchPreview = null;
    const modal = document.getElementById('batch-preview-modal');
    if (modal) {
      modal.classList.add('hidden');
      modal.replaceChildren();
    }
    const input = document.getElementById('quick-add-input');
    if (input) input.focus();
  }

  function renderBatchPreviewModal() {
    const modal = document.getElementById('batch-preview-modal');
    if (!modal) return;
    if (!state.batchPreview) {
      modal.classList.add('hidden');
      modal.replaceChildren();
      return;
    }

    const { items, offline, submitting } = state.batchPreview;
    const parentCount = items.filter((it) => it.parentIndex === null || it.parentIndex === undefined).length;
    const subCount = items.length - parentCount;

    const listEl = el('div', { className: 'batch-preview-list' });
    for (const item of items) {
      const isSub = typeof item.parentIndex === 'number';
      const badges = el('div', { className: 'batch-preview-badges' });
      const dueLabel = item.courseId ? '' : formatParsedDueChip(item);
      if (dueLabel) {
        const hasBlock = Boolean(formatParsedBlockTimeRange(item));
        badges.appendChild(el('span', { className: `quick-token-chip ${hasBlock ? 'is-time' : 'is-date'}`, text: dueLabel }));
      }
      if (item.priority > 0 && PRIORITY_META[item.priority]) {
        badges.appendChild(el('span', { className: 'quick-token-chip is-priority', text: PRIORITY_META[item.priority].label }));
      }
      if (item.listName) badges.appendChild(el('span', { className: 'quick-token-chip is-list', text: `#${item.listName}` }));
      if (Array.isArray(item.tags)) {
        for (const tag of item.tags) {
          badges.appendChild(el('span', { className: 'quick-token-chip is-tag', text: `@${tag}` }));
        }
      }
      if (item.courseDisplayName || item.courseName) {
        badges.appendChild(el('span', { className: 'quick-token-chip is-course', text: `/${item.courseDisplayName || item.courseName}` }));
      }
      const remindLabel = formatRemindChipLabel(item);
      if (remindLabel) badges.appendChild(el('span', { className: 'quick-token-chip is-remind', text: remindLabel }));
      const repeatLabel = formatRepeatChipLabel(item.repeat);
      if (repeatLabel) badges.appendChild(el('span', { className: 'quick-token-chip is-repeat', text: repeatLabel }));

      listEl.appendChild(
        el(
          'div',
          { className: `batch-preview-item${isSub ? ' is-subtask' : ''}` },
          el(
            'div',
            { className: 'batch-preview-item-head' },
            isSub ? el('span', { className: 'batch-preview-subtask-tag', text: '子任务' }) : null,
            el('span', { className: 'body-md', text: item.title || '未命名任务' }),
          ),
          badges.childNodes.length > 0 ? badges : null,
        ),
      );
    }

    const summaryText = subCount > 0
      ? `共 ${items.length} 项（${parentCount} 条主任务，${subCount} 条子任务）`
      : `共 ${items.length} 条任务`;

    const card = el(
      'div',
      { className: 'modal-card batch-preview-card' },
      el(
        'div',
        { className: 'modal-header' },
        el('h2', { id: 'batch-preview-title', className: 'title-lg', text: '批量新建预览' }),
        el(
          'button',
          {
            type: 'button',
            className: 'icon-btn',
            'aria-label': '关闭批量预览',
            onClick: closeBatchPreviewModal,
          },
          icon('close', 'ic-18'),
        ),
      ),
      offline
        ? el('p', { className: 'label-md text-muted', text: '解析服务暂不可用，已按行拆分并保留原始标题' })
        : null,
      listEl,
      el(
        'div',
        { className: 'batch-preview-footer' },
        el('span', { className: 'label-md text-muted tabular', text: summaryText }),
        el(
          'div',
          { className: 'batch-preview-footer-actions' },
          el('button', {
            type: 'button',
            className: 'btn btn-soft btn-pill',
            text: '取消',
            disabled: submitting,
            onClick: closeBatchPreviewModal,
          }),
          el('button', {
            id: 'batch-preview-confirm-btn',
            type: 'button',
            className: 'btn btn-primary btn-pill',
            text: submitting ? '正在创建…' : `确认新建 ${items.length} 项`,
            disabled: submitting || items.length === 0,
            onClick: commitBatchPreview,
          }),
        ),
      ),
    );

    modal.replaceChildren(card);
    modal.classList.remove('hidden');
    modal.onclick = (e) => {
      if (e.target === modal && !state.batchPreview?.submitting) closeBatchPreviewModal();
    };
  }

  async function commitBatchPreview() {
    if (!state.batchPreview || state.batchPreview.submitting) return;
    const { items, options } = state.batchPreview;
    if (!items || items.length === 0) {
      closeBatchPreviewModal();
      return;
    }
    state.batchPreview.submitting = true;
    renderBatchPreviewModal();
    try {
      const resolvedOverrides =
        typeof options.overrides === 'function' ? options.overrides() : (options.overrides || {});
      const wireRecords = buildWireRecordsFromParsedItems(items, resolvedOverrides);
      if (wireRecords.length > MAX_PUSH_BATCH) {
        toast(`单次最多推送 ${MAX_PUSH_BATCH} 条记录，已自动截断`, true);
      }
      const pushedWireRecords = wireRecords.slice(0, MAX_PUSH_BATCH);
      const createdTaskWires = pushedWireRecords.filter((w) => w.kind === 'Task');
      const ok = await pushWireRecords(
        pushedWireRecords,
        null,
        {
          preserveInspector: true,
          preserveTopbar: true,
          preserveQuickAdd: true,
        },
      );
      if (ok) {
        if (createdTaskWires.length > 0) {
          pushUndoableEntry({
            message: `已批量新建 ${createdTaskWires.length} 项任务`,
            undoMessage: `已撤销批量新建 ${createdTaskWires.length} 项任务`,
            items: createdTaskWires.map((w) => ({
              typeTag: 'task',
              kindName: 'Task',
              record: Object.assign({}, cloneRecord(w.data), { updatedAt: w.updatedAt }),
              tombstone: true,
            })),
          });
        }
        state.quickAdd.text = '';
        state.quickAdd.ignoredTokens = [];
        state.quickAdd.parsed = null;
        state.quickAdd.offline = false;
        const input = document.getElementById('quick-add-input');
        if (input) input.value = '';
        const chipsSlot = document.getElementById('quick-add-chips');
        if (chipsSlot) {
          chipsSlot.replaceChildren();
          chipsSlot.classList.add('hidden');
        }
        const statusSlot = document.getElementById('quick-add-status');
        if (statusSlot) {
          statusSlot.replaceChildren();
          statusSlot.classList.add('hidden');
        }
        closeBatchPreviewModal();
      } else if (state.batchPreview) {
        state.batchPreview.submitting = false;
        renderBatchPreviewModal();
      }
    } catch (_) {
      if (state.batchPreview) {
        state.batchPreview.submitting = false;
        renderBatchPreviewModal();
      }
    }
  }

  function renderQuickAddBar(options = {}) {
    const placeholder = options.placeholder || '输入待办（支持时间、!高、#清单、@标签、/课程、提醒），回车新建…';
    let submitting = false;

    const chipsSlot = el('div', { id: 'quick-add-chips', className: 'quick-add-chips hidden', 'aria-live': 'polite' });
    const statusSlot = el('div', { id: 'quick-add-status', className: 'quick-add-status hidden', role: 'status' });

    function updateChipsAndStatus() {
      chipsSlot.replaceChildren();
      statusSlot.replaceChildren();

      const parsed = state.quickAdd.parsed;
      const tokens = parsed && Array.isArray(parsed.tokens) ? parsed.tokens : [];
      if (tokens.length > 0 && input.value.trim()) {
        // Deduplicate DATE + TIME into a crisp combined preview when both exist or show each token chip
        for (const tok of tokens) {
          const kindLower = String(tok.kind || 'date').toLowerCase();
          const label = formatTokenChipDisplay(tok, parsed);
          const chip = el(
            'span',
            {
              className: `quick-token-chip is-${kindLower}`,
              dataset: { tokenKind: tok.kind, tokenText: tok.text },
            },
            kindLower === 'remind' ? icon('bell', 'ic-14') : kindLower === 'repeat' ? icon('repeat', 'ic-14') : null,
            el('span', { text: label }),
            el(
              'button',
              {
                type: 'button',
                className: 'quick-token-chip-close',
                'aria-label': `取消识别 ${tok.text}`,
                title: DISMISS_AS_LITERAL_KINDS.has(tok.kind) ? '点击保留为普通标题文字' : '点击移除此标记',
                onClick: (e) => {
                  e.preventDefault();
                  e.stopPropagation();
                  if (DISMISS_AS_LITERAL_KINDS.has(tok.kind)) {
                    const exists = state.quickAdd.ignoredTokens.some((t) => t.text === tok.text && t.kind === tok.kind);
                    if (!exists) {
                      state.quickAdd.ignoredTokens.push({ text: tok.text, kind: tok.kind });
                    }
                  } else {
                    input.value = removeTokenTextFromInput(input.value, tok.text);
                    state.quickAdd.text = input.value;
                  }
                  triggerParseNow();
                  input.focus();
                },
              },
              icon('close', 'ic-14'),
            ),
          );
          chipsSlot.appendChild(chip);
        }
        chipsSlot.classList.remove('hidden');
      } else {
        chipsSlot.classList.add('hidden');
      }

      if (state.quickAdd.offline && input.value.trim()) {
        statusSlot.className = 'quick-add-status is-offline';
        statusSlot.appendChild(icon('alert', 'ic-14'));
        statusSlot.appendChild(el('span', { text: '智能解析暂不可用，回车将按纯文本标题新建' }));
      } else {
        statusSlot.className = 'quick-add-status hidden';
      }
    }

    async function triggerParseNow() {
      const raw = input.value;
      state.quickAdd.text = raw;
      state.quickAdd.ignoredTokens = state.quickAdd.ignoredTokens.filter((t) => raw.includes(t.text));
      if (!raw.trim()) {
        state.quickAdd.parsed = null;
        state.quickAdd.offline = false;
        updateChipsAndStatus();
        return;
      }
      const seq = ++state.quickAdd.reqSeq;
      const res = await parseTasksViaServer(raw, {
        multiline: false,
        ignoredTokens: state.quickAdd.ignoredTokens,
      });
      if (seq !== state.quickAdd.reqSeq) return;
      if (res.ok && res.data && res.data.item) {
        state.quickAdd.parsed = res.data.item;
        state.quickAdd.offline = false;
      } else if (res.ok) {
        state.quickAdd.parsed = null;
        state.quickAdd.offline = false;
      } else {
        state.quickAdd.parsed = null;
        state.quickAdd.offline = true;
      }
      updateChipsAndStatus();
    }

    function scheduleDebouncedParse() {
      if (state.quickAdd.debounceTimer) {
        clearTimeout(state.quickAdd.debounceTimer);
      }
      const raw = input.value;
      state.quickAdd.text = raw;
      state.quickAdd.ignoredTokens = state.quickAdd.ignoredTokens.filter((t) => raw.includes(t.text));
      enterBtn.disabled = !raw.trim() || submitting;
      if (!raw.trim()) {
        state.quickAdd.parsed = null;
        state.quickAdd.offline = false;
        updateChipsAndStatus();
        return;
      }
      state.quickAdd.debounceTimer = setTimeout(() => {
        state.quickAdd.debounceTimer = null;
        triggerParseNow();
      }, QUICK_ADD_DEBOUNCE_MS);
    }

    async function submitQuickAdd() {
      if (submitting) return;
      const rawText = input.value.trim();
      if (!rawText) return;
      if (state.quickAdd.debounceTimer) {
        clearTimeout(state.quickAdd.debounceTimer);
        state.quickAdd.debounceTimer = null;
      }
      submitting = true;
      input.disabled = true;
      enterBtn.disabled = true;
      rowWrap.classList.add('is-submitting');
      try {
        let parsedItem = state.quickAdd.parsed && state.quickAdd.text.trim() === rawText ? state.quickAdd.parsed : null;
        if (!parsedItem && !state.quickAdd.offline) {
          const res = await parseTasksViaServer(rawText, {
            multiline: false,
            ignoredTokens: state.quickAdd.ignoredTokens,
            timeoutMs: 1500,
          });
          if (res.ok && res.data && res.data.item) {
            parsedItem = res.data.item;
            state.quickAdd.offline = false;
          } else if (!res.ok) {
            state.quickAdd.offline = true;
          }
        }
        const resolvedOverrides =
          typeof options.overrides === 'function' ? options.overrides() : (options.overrides || {});
        const wireRecords = parsedItem
          ? buildWireRecordsFromParsedItems([parsedItem], resolvedOverrides)
          : [
              buildWireRecord(
                'task',
                'Task',
                createBlankTask(
                  Object.assign({}, resolvedOverrides, {
                    title: rawText,
                    extra: Object.assign({}, resolvedOverrides.extra || {}),
                  }),
                ),
              ),
            ];
        const createdTitle = parsedItem ? parsedItem.title : rawText;
        const ok = await pushWireRecords(wireRecords, `已新建「${createdTitle}」`, {
          preserveInspector: true,
          preserveTopbar: true,
          preserveQuickAdd: true,
        });
        if (ok) {
          input.value = '';
          state.quickAdd.text = '';
          state.quickAdd.ignoredTokens = [];
          state.quickAdd.parsed = null;
          state.quickAdd.offline = false;
          updateChipsAndStatus();
        }
      } finally {
        submitting = false;
        input.disabled = false;
        enterBtn.disabled = !input.value.trim();
        rowWrap.classList.remove('is-submitting');
        if (!state.inspector) {
          const activeQuickAdd = document.getElementById('quick-add-input');
          if (activeQuickAdd) activeQuickAdd.focus();
        }
      }
    }

    const input = el('input', {
      id: 'quick-add-input',
      type: 'text',
      placeholder,
      value: state.quickAdd.text || '',
      onInput: () => scheduleDebouncedParse(),
      onPaste: async (e) => {
        const clip = e.clipboardData && e.clipboardData.getData('text/plain');
        if (!clip || !/[\r\n]/.test(clip)) return;
        const nonBlankLines = clip.split(/\r?\n/).filter((l) => l.trim().length > 0);
        if (nonBlankLines.length < 2) return;
        e.preventDefault();
        const res = await parseTasksViaServer(clip, { multiline: true, timeoutMs: 3000 });
        let items = [];
        let offline = false;
        if (res.ok && res.data && Array.isArray(res.data.items) && res.data.items.length > 0) {
          items = res.data.items;
        } else {
          items = localFallbackSplitLines(clip);
          offline = !res.ok;
        }
        if (items.length > 0) {
          state.batchPreview = {
            rawText: clip,
            items,
            options,
            offline,
            submitting: false,
          };
          renderBatchPreviewModal();
        }
      },
      onKeydown: async (e) => {
        if (e.key !== 'Enter') return;
        if (e.isComposing || e.keyCode === 229 || state.isComposing) return;
        if (submitting) return;
        if (!input.value.trim()) return;
        e.preventDefault();
        await submitQuickAdd();
      },
    });

    const enterBtn = el(
      'button',
      {
        id: 'quick-add-submit-btn',
        type: 'button',
        className: 'quick-add-enter-btn',
        disabled: !(state.quickAdd.text || '').trim(),
        onClick: () => submitQuickAdd(),
      },
      el('span', { text: 'Enter' }),
      icon('enter', 'ic-14'),
    );

    const rowWrap = el(
      'div',
      { className: 'quick-add' },
      el('label', { className: 'sr-only', for: 'quick-add-input', text: '快速新建待办' }),
      icon('plus', 'ic-18'),
      input,
      enterBtn,
    );

    const card = el('div', { className: 'quick-add-card' }, rowWrap, chipsSlot, statusSlot);
    updateChipsAndStatus();
    return card;
  }

  /* ==================== Multi-Select & Floating Batch Bar ==================== */
  function pruneSelectedTasks() {
    for (const id of Array.from(state.selectedTaskIds)) {
      if (!state.tasks.has(id)) state.selectedTaskIds.delete(id);
    }
    if (state.lastSelectedTaskId && !state.tasks.has(state.lastSelectedTaskId)) {
      state.lastSelectedTaskId = null;
    }
    if (state.selectedTaskIds.size === 0) {
      state.bulkPopover = null;
    }
  }

  function clearTaskSelection() {
    if (state.selectedTaskIds.size === 0 && !state.bulkPopover) return;
    state.selectedTaskIds.clear();
    state.lastSelectedTaskId = null;
    state.bulkPopover = null;
    syncTaskSelectionDom();
    renderBulkActionBar();
  }

  function toggleTaskSelection(taskId) {
    if (state.selectedTaskIds.has(taskId)) {
      state.selectedTaskIds.delete(taskId);
    } else {
      state.selectedTaskIds.add(taskId);
    }
    state.lastSelectedTaskId = taskId;
    if (state.selectedTaskIds.size === 0) state.bulkPopover = null;
    syncTaskSelectionDom();
    renderBulkActionBar();
  }

  function selectTaskRange(targetTaskId) {
    const visible = state.visibleTaskIds;
    if (!Array.isArray(visible) || visible.length === 0) {
      toggleTaskSelection(targetTaskId);
      return;
    }
    const toIdx = visible.indexOf(targetTaskId);
    if (toIdx < 0) {
      toggleTaskSelection(targetTaskId);
      return;
    }
    const fromIdx = state.lastSelectedTaskId ? visible.indexOf(state.lastSelectedTaskId) : toIdx;
    const start = Math.min(fromIdx >= 0 ? fromIdx : toIdx, toIdx);
    const end = Math.max(fromIdx >= 0 ? fromIdx : toIdx, toIdx);
    for (let i = start; i <= end; i += 1) {
      state.selectedTaskIds.add(visible[i]);
    }
    state.lastSelectedTaskId = targetTaskId;
    syncTaskSelectionDom();
    renderBulkActionBar();
  }

  function moveKeyboardRangeSelection(delta) {
    const visible = state.visibleTaskIds;
    if (!Array.isArray(visible) || visible.length === 0) return false;
    let curIdx = state.lastSelectedTaskId ? visible.indexOf(state.lastSelectedTaskId) : -1;
    if (curIdx < 0) {
      curIdx = delta > 0 ? 0 : visible.length - 1;
      state.selectedTaskIds.add(visible[curIdx]);
      state.lastSelectedTaskId = visible[curIdx];
    } else {
      const nextIdx = Math.max(0, Math.min(visible.length - 1, curIdx + delta));
      state.selectedTaskIds.add(visible[curIdx]);
      state.selectedTaskIds.add(visible[nextIdx]);
      state.lastSelectedTaskId = visible[nextIdx];
    }
    syncTaskSelectionDom();
    renderBulkActionBar();
    return true;
  }

  function syncTaskSelectionDom() {
    document.querySelectorAll('.todo-row[data-task-id]').forEach((row) => {
      const id = row.dataset.taskId;
      const selected = state.selectedTaskIds.has(id);
      row.classList.toggle('is-bulk-selected', selected);
      const cb = row.querySelector('.task-select-check');
      if (cb) cb.checked = selected;
    });
  }

  async function commitBulkAction(action, value = null) {
    const selectedTasks = Array.from(state.selectedTaskIds)
      .map((id) => state.tasks.get(id))
      .filter(Boolean);
    if (selectedTasks.length === 0) return;

    const now = new Date();
    const wireRecords = [];
    const undoSnaps = [];
    let msg = '';
    let undoMsg = '';

    if (action === 'reschedule') {
      const todayStr = formatDate(now);
      const clearIfPast = value === todayStr ? now : null;
      for (const task of selectedTasks) {
        undoSnaps.push(cloneRecord(task));
        wireRecords.push(buildWireRecord('task', 'Task', buildRescheduledTask(task, value, clearIfPast)));
      }
      msg = value ? `已改期 ${selectedTasks.length} 项任务` : `已清除 ${selectedTasks.length} 项任务的日期`;
      undoMsg = `已撤销 ${selectedTasks.length} 项任务的日期修改`;
    } else if (action === 'list') {
      for (const task of selectedTasks) {
        undoSnaps.push(cloneRecord(task));
        wireRecords.push(buildWireRecord('task', 'Task', Object.assign({}, task, { listId: value || null })));
      }
      const listObj = value ? state.taskLists.get(value) : null;
      msg = listObj
        ? `已将 ${selectedTasks.length} 项移至「${listObj.name}」`
        : `已将 ${selectedTasks.length} 项移出清单`;
      undoMsg = `已撤销 ${selectedTasks.length} 项任务的清单移动`;
    } else if (action === 'priority') {
      const p = Number(value) || 0;
      for (const task of selectedTasks) {
        undoSnaps.push(cloneRecord(task));
        wireRecords.push(buildWireRecord('task', 'Task', Object.assign({}, task, { priority: p })));
      }
      msg = `已更新 ${selectedTasks.length} 项优先级`;
      undoMsg = `已撤销 ${selectedTasks.length} 项任务的优先级修改`;
    } else if (action === 'complete') {
      const doneAt = Date.now();
      for (const task of selectedTasks) {
        undoSnaps.push(cloneRecord(task));
        wireRecords.push(buildWireRecord('task', 'Task', Object.assign({}, task, { done: true, dropped: false, doneAt })));
      }
      msg = `已完成 ${selectedTasks.length} 项任务`;
      undoMsg = `已撤销完成 ${selectedTasks.length} 项任务`;
    } else if (action === 'drop') {
      const doneAt = Date.now();
      for (const task of selectedTasks) {
        undoSnaps.push(cloneRecord(task));
        wireRecords.push(buildWireRecord('task', 'Task', Object.assign({}, task, { done: true, dropped: true, doneAt })));
      }
      msg = `已将 ${selectedTasks.length} 项标记为不做了`;
      undoMsg = `已恢复 ${selectedTasks.length} 项任务`;
    } else if (action === 'delete') {
      const deletedAt = Date.now();
      const seen = new Set();
      for (const task of selectedTasks) {
        if (!seen.has(task.id)) {
          seen.add(task.id);
          undoSnaps.push(cloneRecord(task));
          wireRecords.push(buildWireRecord('task', 'Task', task, deletedAt));
        }
        for (const sub of collectDescendantTasks(task.id)) {
          if (!seen.has(sub.id)) {
            seen.add(sub.id);
            undoSnaps.push(cloneRecord(sub));
            wireRecords.push(buildWireRecord('task', 'Task', sub, deletedAt));
          }
        }
      }
      msg = `已删除 ${selectedTasks.length} 项任务（已移至手机回收站）`;
      undoMsg = `已恢复删除的 ${undoSnaps.length} 项任务`;
    }

    if (wireRecords.length === 0) return;
    state.bulkPopover = null;
    const batch = wireRecords.slice(0, MAX_PUSH_BATCH);
    const batchSnaps = undoSnaps.slice(0, batch.length);
    const ok = await pushWireRecords(batch, null, {
      preserveInspector: true,
      preserveTopbar: true,
      preserveQuickAdd: true,
    });
    if (ok) {
      pushUndoableEntry({
        message: msg,
        undoMessage: undoMsg,
        items: batchSnaps.map((rec, i) => ({
          typeTag: 'task',
          kindName: 'Task',
          record: Object.assign({}, rec, { updatedAt: batch[i].updatedAt, deletedAt: null }),
          tombstone: false,
        })),
      });
      if (action === 'delete' && state.inspector && state.inspector.kind === 'task' && state.selectedTaskIds.has(state.inspector.id)) {
        closeInspector(false, true);
      }
      state.selectedTaskIds.clear();
      state.lastSelectedTaskId = null;
      syncTaskSelectionDom();
      renderBulkActionBar();
    }
  }

  function renderBulkPopover(kind) {
    const pop = el('div', { className: 'bulk-popover', role: 'menu' });
    const now = new Date();
    const todayStr = formatDate(now);
    const tomorrowStr = formatDate(addDays(now, 1));
    const daysToNextMon = ((8 - isoDayOfWeek(now)) % 7) || 7;
    const nextMonStr = formatDate(addDays(now, daysToNextMon));

    if (kind === 'reschedule') {
      pop.appendChild(
        el('button', {
          type: 'button',
          className: 'bulk-popover-item',
          dataset: { bulkReschedule: 'today' },
          text: '今天',
          onClick: () => commitBulkAction('reschedule', todayStr),
        }),
      );
      pop.appendChild(
        el('button', {
          type: 'button',
          className: 'bulk-popover-item',
          dataset: { bulkReschedule: 'tomorrow' },
          text: '明天',
          onClick: () => commitBulkAction('reschedule', tomorrowStr),
        }),
      );
      pop.appendChild(
        el('button', {
          type: 'button',
          className: 'bulk-popover-item',
          dataset: { bulkReschedule: 'next-monday' },
          text: `下周一 (${nextMonStr.slice(5)})`,
          onClick: () => commitBulkAction('reschedule', nextMonStr),
        }),
      );
      pop.appendChild(
        el('button', {
          type: 'button',
          className: 'bulk-popover-item',
          dataset: { bulkReschedule: 'clear' },
          text: '清除日期',
          onClick: () => commitBulkAction('reschedule', null),
        }),
      );
      const dateInput = el('input', {
        type: 'date',
        className: 'bulk-date-input',
        value: todayStr,
        'aria-label': '选择自定义日期',
      });
      pop.appendChild(
        el(
          'div',
          { className: 'bulk-date-row' },
          dateInput,
          el('button', {
            type: 'button',
            className: 'btn btn-primary btn-sm',
            text: '确定',
            onClick: () => {
              if (dateInput.value) commitBulkAction('reschedule', dateInput.value);
            },
          }),
        ),
      );
    } else if (kind === 'list') {
      pop.appendChild(
        el('button', {
          type: 'button',
          className: 'bulk-popover-item',
          dataset: { bulkList: '' },
          text: '无清单',
          onClick: () => commitBulkAction('list', null),
        }),
      );
      const lists = Array.from(state.taskLists.values()).sort((a, b) => (a.sort || 0) - (b.sort || 0));
      for (const l of lists) {
        pop.appendChild(
          el('button', {
            type: 'button',
            className: 'bulk-popover-item',
            dataset: { bulkList: l.id },
            text: l.name,
            onClick: () => commitBulkAction('list', l.id),
          }),
        );
      }
    } else if (kind === 'priority') {
      for (const [val, label] of [
        [3, '高优先级'],
        [2, '中优先级'],
        [1, '低优先级'],
        [0, '无优先级'],
      ]) {
        pop.appendChild(
          el('button', {
            type: 'button',
            className: 'bulk-popover-item',
            dataset: { bulkPriority: String(val) },
            text: label,
            onClick: () => commitBulkAction('priority', val),
          }),
        );
      }
    } else if (kind === 'delete') {
      pop.appendChild(
        el('button', {
          type: 'button',
          className: 'bulk-popover-item is-danger',
          dataset: { bulkDeleteConfirm: 'true' },
          text: `确认删除这 ${state.selectedTaskIds.size} 项`,
          onClick: () => commitBulkAction('delete'),
        }),
      );
      pop.appendChild(
        el('button', {
          type: 'button',
          className: 'bulk-popover-item',
          text: '取消',
          onClick: () => {
            state.bulkPopover = null;
            renderBulkActionBar();
          },
        }),
      );
    }
    return pop;
  }

  function clearBulkPopover() {
    const popRoot = document.getElementById('bulk-popover-root');
    if (!popRoot) return;
    popRoot.classList.add('hidden');
    popRoot.replaceChildren();
  }

  function positionBulkPopover() {
    if (!state.bulkPopover) {
      clearBulkPopover();
      return;
    }
    const bar = document.getElementById('bulk-action-bar');
    const popRoot = document.getElementById('bulk-popover-root');
    const pop = popRoot ? popRoot.querySelector('.bulk-popover') : null;
    if (!bar || bar.classList.contains('hidden') || !pop) {
      clearBulkPopover();
      return;
    }
    const trigger = bar.querySelector(`[data-bulk-action="${state.bulkPopover}"]`);
    if (!trigger) {
      clearBulkPopover();
      return;
    }
    const barRect = bar.getBoundingClientRect();
    const anchorRect = trigger.getBoundingClientRect();
    if (anchorRect.right <= barRect.left + 2 || anchorRect.left >= barRect.right - 2) {
      state.bulkPopover = null;
      renderBulkActionBar();
      return;
    }
    const margin = 8;
    const maxHeight = Math.min(280, Math.max(120, Math.floor(barRect.top - 18)));
    pop.style.maxHeight = `${maxHeight}px`;
    const popRect = pop.getBoundingClientRect();
    const idealLeft = anchorRect.left + anchorRect.width / 2 - popRect.width / 2;
    const maxLeft = Math.max(margin, window.innerWidth - popRect.width - margin);
    const clampedLeft = Math.min(Math.max(idealLeft, margin), maxLeft);
    const bottomPx = Math.max(margin, window.innerHeight - barRect.top + 10);
    pop.style.left = `${Math.round(clampedLeft)}px`;
    pop.style.bottom = `${Math.round(bottomPx)}px`;
    pop.style.top = 'auto';
  }

  function renderBulkActionBar() {
    const bar = document.getElementById('bulk-action-bar');
    const popRoot = document.getElementById('bulk-popover-root');
    const stage = document.getElementById('main-stage');
    if (!bar) return;
    pruneSelectedTasks();
    const visible = (state.view === 'tasks' || state.view === 'today') && state.selectedTaskIds.size > 0;
    if (stage) stage.classList.toggle('has-bulk-bar', visible);
    if (!visible) {
      bar.classList.add('hidden');
      bar.replaceChildren();
      clearBulkPopover();
      return;
    }

    const prevScrollLeft = bar.scrollLeft;

    const makeAnchor = (popKind, iconName, label, isDanger = false) => {
      const active = state.bulkPopover === popKind;
      return el(
        'div',
        { className: 'bulk-bar-anchor' },
        el(
          'button',
          {
            type: 'button',
            className: `bulk-bar-btn${active ? ' is-active' : ''}${isDanger ? ' is-danger' : ''}`,
            dataset: { bulkAction: popKind },
            'aria-expanded': active ? 'true' : 'false',
            onClick: (e) => {
              e.stopPropagation();
              state.bulkPopover = active ? null : popKind;
              renderBulkActionBar();
            },
          },
          icon(iconName, 'ic-16'),
          el('span', { text: label }),
        ),
      );
    };

    bar.replaceChildren(
      el('span', { id: 'bulk-selected-count', className: 'bulk-bar-count tabular', text: `已选 ${state.selectedTaskIds.size} 项` }),
      el('span', { className: 'bulk-bar-divider', 'aria-hidden': 'true' }),
      makeAnchor('reschedule', 'calendar', '改期'),
      makeAnchor('list', 'list', '清单'),
      makeAnchor('priority', 'flag', '优先级'),
      el(
        'button',
        {
          type: 'button',
          className: 'bulk-bar-btn',
          dataset: { bulkAction: 'complete' },
          onClick: () => commitBulkAction('complete'),
        },
        icon('check', 'ic-16'),
        el('span', { text: '完成' }),
      ),
      el(
        'button',
        {
          type: 'button',
          className: 'bulk-bar-btn',
          dataset: { bulkAction: 'drop' },
          onClick: () => commitBulkAction('drop'),
        },
        icon('drop', 'ic-16'),
        el('span', { text: '不做了' }),
      ),
      makeAnchor('delete', 'trash', '删除', true),
      el('span', { className: 'bulk-bar-divider', 'aria-hidden': 'true' }),
      el(
        'button',
        {
          id: 'bulk-clear-btn',
          type: 'button',
          className: 'bulk-bar-close',
          'aria-label': '取消多选',
          title: '取消多选 (Esc)',
          onClick: clearTaskSelection,
        },
        icon('close', 'ic-16'),
      ),
    );
    bar.classList.remove('hidden');
    if (prevScrollLeft > 0) bar.scrollLeft = prevScrollLeft;

    if (popRoot && state.bulkPopover) {
      popRoot.replaceChildren(renderBulkPopover(state.bulkPopover));
      popRoot.classList.remove('hidden');
      positionBulkPopover();
    } else {
      clearBulkPopover();
    }
  }

  function renderTaskRow(task) {
    const isDropped = Boolean(task.dropped);
    const isDone = Boolean(task.done && !isDropped);
    const isInspectorSelected = Boolean(state.inspector && state.inspector.kind === 'task' && state.inspector.id === task.id);
    const isBulkSelected = state.selectedTaskIds.has(task.id);
    const overdue = isTaskOverdue(task);
    const course = task.courseId ? state.courses.get(task.courseId) : null;
    const taskList = task.listId ? state.taskLists.get(task.listId) : null;
    const courseWeek = task.extra && task.extra.courseWeek ? task.extra.courseWeek : '';
    const subtasks = Array.from(state.tasks.values()).filter((t) => t.parentId === task.id);
    const subDone = subtasks.filter((t) => t.done).length;

    const selectCheck = el('input', {
      type: 'checkbox',
      className: 'task-select-check',
      checked: isBulkSelected,
      'aria-label': `选择任务 ${task.title || ''}`.trim(),
      onClick: (e) => {
        e.stopPropagation();
        if (e.shiftKey) {
          selectTaskRange(task.id);
        } else {
          toggleTaskSelection(task.id);
        }
      },
    });

    const checkBtn = el(
      'button',
      {
        type: 'button',
        className: `mint-check${isDropped ? ' is-dropped' : isDone ? ' is-checked' : ''}`,
        'aria-label': isDropped ? '恢复任务' : isDone ? '取消完成' : '标记完成',
        onClick: (e) => {
          e.stopPropagation();
          toggleTaskDone(task);
        },
      },
      isDropped ? icon('close', 'ic-14') : isDone ? icon('check', 'ic-14') : null,
    );

    const leadingGroup = el('span', { className: 'todo-row-leading' }, selectCheck, checkBtn);

    const left = el(
      'span',
      { className: 'todo-left' },
      task.priority > 0 ? renderPriorityIndicator(task.priority) : null,
      el('span', {
        className: 'todo-title body-lg truncate',
        text: isDropped ? `${task.title} · 已标记不做了` : task.title,
      }),
    );

    if (course) {
      const chipText = courseWeek ? `${course.name} · 第${courseWeek}周` : course.name;
      left.appendChild(
        el('span', {
          className: 'course-chip',
          dataset: { color: ((course.colorIndex || 0) % 8 + 8) % 8 },
          text: chipText,
        }),
      );
    } else if (isExamTask(task)) {
      left.appendChild(el('span', { className: 'badge badge--sm badge--tag badge--solid-danger', text: '考试' }));
    }

    if (taskList && taskList.name) {
      left.appendChild(
        el('span', {
          className: 'badge badge--sm badge--surface task-list-badge truncate',
          text: taskList.name,
          title: taskList.name,
        }),
      );
    }

    if (task.remindPersistent && !isDone && !isDropped) {
      left.appendChild(icon('bell', 'ic-16', '持续提醒'));
    }

    const right = el('span', { className: 'todo-right tabular' });
    const focusedMin = getFocusedMinutesForTask(task.id);
    if (focusedMin > 0) {
      const est = Number(task.estimateMinutes);
      const focusLabel = est > 0 ? `专注 ${focusedMin}/${est}m` : `专注 ${focusedMin}m`;
      right.appendChild(el('span', { className: 'badge badge--sm badge--focus', text: focusLabel }));
    }
    if (Array.isArray(task.attachments) && task.attachments.length > 0) {
      right.appendChild(
        el(
          'span',
          { className: 'badge', title: '附件保存在手机本机' },
          icon('attach', 'ic-14'),
          ` ${task.attachments.length}`,
          el('span', { className: 'sr-only', text: '个本地附件' }),
        ),
      );
    }
    if (subtasks.length > 0) {
      right.appendChild(el('span', { className: 'badge', text: `${subDone}/${subtasks.length}` }));
    }
    const dueStr = formatRelativeDue(task);
    if (dueStr) {
      right.appendChild(
        el('span', {
          className: `label-md${overdue ? ' todo-due-overdue' : ' text-muted'}`,
          text: dueStr,
        }),
      );
    }

    const canStartFocus = !isDone && !isDropped && !isParcelTask(task);
    const focusTrailing = canStartFocus
      ? el(
          'button',
          {
            type: 'button',
            className: 'icon-btn todo-focus-btn',
            title: `开始专注：${task.title || ''}`.trim(),
            'aria-label': `开始专注 ${task.title || ''}`.trim(),
            dataset: { focusTaskId: task.id },
            onClick: (e) => {
              e.stopPropagation();
              openFocusModalForTask(task.id);
            },
          },
          icon('play', 'ic-16'),
        )
      : null;

    const row = renderInteractiveRow({
      className: `todo-row${isDone ? ' is-done' : ''}${isDropped ? ' is-dropped' : ''}${isBulkSelected ? ' is-bulk-selected' : ''}`,
      leading: leadingGroup,
      trailing: focusTrailing,
      triggerClassName: 'todo-row-trigger',
      triggerContent: right.childNodes.length > 0 ? [left, right] : [left],
      isSelected: isInspectorSelected,
      fallbackLabel: task.title ? null : '查看任务详情',
      onActivate: (e) => {
        if (e && (e.ctrlKey || e.metaKey)) {
          e.preventDefault();
          toggleTaskSelection(task.id);
          return;
        }
        if (e && e.shiftKey) {
          e.preventDefault();
          selectTaskRange(task.id);
          return;
        }
        openTaskInspector(task);
      },
    });
    row.dataset.taskId = task.id;
    return row;
  }

  function renderExamEventRow(ev) {
    const isSelected = Boolean(state.inspector && state.inspector.kind === 'event' && state.inspector.id === ev.id);
    const startDt = parseLocalDateTime(ev.start);
    const endDt = parseLocalDateTime(ev.end);
    const isPast = Boolean(endDt ? endDt.getTime() < Date.now() : startDt && diffDays(startDt, new Date()) < 0);
    const countdown = formatEventCountdown(ev);

    const dateLabel = startDt
      ? `${startDt.getMonth() + 1}/${startDt.getDate()}${ev.allDay ? ' 全天' : ` ${pad2(startDt.getHours())}:${pad2(startDt.getMinutes())}`}`
      : '';
    const detailParts = [dateLabel, formatRoomCompact(ev.location || '')].filter(Boolean);

    const left = el(
      'span',
      { className: 'todo-left' },
      el('span', { className: 'todo-title body-lg truncate', text: ev.title || '未命名考试' }),
      el('span', { className: 'badge badge--sm badge--tag badge--solid-danger', text: '考试' }),
      detailParts.length > 0
        ? el('span', { className: 'label-md text-muted tabular truncate', text: detailParts.join(' · ') })
        : null,
    );

    const right = el('span', { className: 'todo-right tabular' });
    if (countdown) {
      right.appendChild(
        el('span', {
          className: `badge badge--sm${isPast ? ' badge--surface' : ' badge--danger'}`,
          text: countdown,
        }),
      );
    }

    const row = renderInteractiveRow({
      className: `todo-row event-exam-row${isPast ? ' is-done' : ''}`,
      leading: el('span', { className: 'event-exam-dot', 'aria-hidden': 'true' }),
      triggerClassName: 'todo-row-trigger',
      triggerContent: right.childNodes.length > 0 ? [left, right] : [left],
      isSelected,
      fallbackLabel: `查看考试日程 ${ev.title || ''}`.trim(),
      onActivate: () => openEventInspector(ev),
    });
    row.dataset.eventId = ev.id;
    return row;
  }

  function fillTasksSlots(wsSlot, searchCueSlot, parcelSlot, overdueSlot, todoCountEl, todoListSlot) {
    const q = state.taskSearch.trim().toLowerCase();
    const todayStr = formatDate(new Date());
    if (state.taskListFilter && !state.taskLists.has(state.taskListFilter)) {
      state.taskListFilter = '';
    }
    const activeListFilter = state.taskListFilter;

    const topLevel = Array.from(state.tasks.values()).filter((t) => !t.parentId);
    const matchesSearch = (t) => {
      if (!q) return true;
      const meta = getParcelMeta(t);
      const course = t.courseId ? state.courses.get(t.courseId) : null;
      const taskList = t.listId ? state.taskLists.get(t.listId) : null;
      const hay = [t.title, t.note, meta.code, meta.place, meta.company, course ? course.name : '', taskList ? taskList.name : ''].join(' ').toLowerCase();
      return hay.includes(q);
    };

    const searchMatched = topLevel.filter(matchesSearch);
    const filtered = activeListFilter ? searchMatched.filter((t) => t.listId === activeListFilter) : searchMatched;
    const parcels = filtered.filter((t) => isParcelTask(t));
    const regular = filtered.filter((t) => !isParcelTask(t));

    // Compact Work-Study preview strip on "all" filter if shifts exist
    wsSlot.replaceChildren();
    if (state.taskFilter === 'all' && !activeListFilter && !q) {
      const ws = summarizeWorkStudyMonth(state.workStudyMonth);
      if (ws.shifts.length > 0) {
        const [, m] = state.workStudyMonth.split('-').map(Number);
        wsSlot.appendChild(
          el(
            'div',
            { className: 'ws-summary-card' },
            el(
              'div',
              { className: 'ws-metrics tabular' },
              el('span', { className: 'title-md', text: `勤工助学 · ${m}月台账` }),
              el('div', { className: 'ws-metric' }, el('span', { className: 'label-md text-muted', text: '本月已上' }), el('span', { className: 'ws-metric-val', text: `${ws.workedHours.toFixed(1)} h` })),
              el('div', { className: 'ws-metric' }, el('span', { className: 'label-md text-muted', text: '本月预计' }), el('span', { className: 'ws-metric-val', text: `${ws.totalHours.toFixed(1)} h` })),
              el('div', { className: 'ws-metric' }, el('span', { className: 'label-md text-muted', text: '预计薪酬' }), el('span', { className: 'ws-metric-val text-primary', text: `¥${ws.estimatedWage.toFixed(2)}` })),
            ),
            el('button', {
              type: 'button',
              className: 'btn btn-soft btn-pill btn-sm',
              text: '排班明细 ›',
              onClick: () => switchView('workstudy'),
            }),
          ),
        );
      }
    }

    // Parcel section
    parcelSlot.replaceChildren();
    const showParcels = state.taskFilter === 'all' || state.taskFilter === 'parcel' || state.taskFilter === 'today';
    const visibleParcels = parcels
      .filter((p) => {
        if (state.taskFilter === 'parcel') return true;
        if (state.taskFilter === 'today') return !p.done && !p.dropped;
        if (q) return true;
        return !p.dropped;
      })
      .sort((a, b) => Number(a.done) - Number(b.done) || (b.updatedAt || 0) - (a.updatedAt || 0));

    if (showParcels && (visibleParcels.length > 0 || state.taskFilter === 'parcel')) {
      if (visibleParcels.length > 0) {
        parcelSlot.appendChild(renderParcelSection(visibleParcels));
      } else {
        parcelSlot.appendChild(
          el(
            'div',
            { className: 'surface-card empty-state' },
            icon('parcel', 'ic-24'),
            el('div', { className: 'title-md', text: '暂无快递记录' }),
            el('button', {
              id: 'empty-new-parcel-btn',
              type: 'button',
              className: 'btn btn-tonal btn-pill',
              text: '+ 添加快递取件',
              onClick: () => openTaskInspector(null, true, { defaults: activeListFilter ? { listId: activeListFilter } : {} }),
            }),
          ),
        );
      }
    }

    // Overdue triage banner & panel (shown on 'all' and 'today' views when overdue tasks exist)
    if (overdueSlot) {
      if ((state.taskFilter === 'all' || state.taskFilter === 'today') && !q) {
        renderOverdueTriageSection(overdueSlot);
      } else {
        overdueSlot.replaceChildren();
      }
    }

    // Todos section
    let visibleTodoCount = 0;
    state.visibleTaskIds = [];
    if (todoCountEl && todoListSlot && state.taskFilter !== 'parcel') {
      const visibleTodos = regular
        .filter((t) => {
          if (state.taskFilter === 'dropped') return Boolean(t.dropped);
          if (state.taskFilter === 'done') return Boolean(t.done && !t.dropped);
          if (state.taskFilter === 'exam') return isExamTask(t) && !t.dropped;
          if (state.taskFilter === 'today') {
            if (t.done || t.dropped) return false;
            const dt = parseLocalDateTime(t.due);
            return !dt || formatDate(dt) <= todayStr;
          }
          // 'all': when searching, include completed and dropped tasks; otherwise active + dropped
          if (q) return true;
          return !t.done || t.dropped;
        })
        .sort((a, b) => {
          const scoreA = a.dropped ? 2 : a.done ? 1 : 0;
          const scoreB = b.dropped ? 2 : b.done ? 1 : 0;
          if (scoreA !== scoreB) return scoreA - scoreB;
          if ((b.priority || 0) !== (a.priority || 0)) return (b.priority || 0) - (a.priority || 0);
          return (b.updatedAt || 0) - (a.updatedAt || 0);
        });

      const visibleExamEvents =
        state.taskFilter === 'exam' && !activeListFilter
          ? Array.from(state.events.values())
              .filter((ev) => {
                if (!ev || ev.deletedAt != null || ev.kind !== 'EXAM') return false;
                if (!q) return true;
                const hay = [ev.title, ev.location, ev.note, ev.category].join(' ').toLowerCase();
                return hay.includes(q);
              })
              .sort((a, b) => {
                const da = parseLocalDateTime(a.start);
                const db = parseLocalDateTime(b.start);
                const nowMs = Date.now();
                const pastA = da ? da.getTime() < nowMs : false;
                const pastB = db ? db.getTime() < nowMs : false;
                if (pastA !== pastB) return pastA ? 1 : -1;
                return (da ? da.getTime() : 0) - (db ? db.getTime() : 0);
              })
          : [];

      visibleTodoCount = visibleTodos.length + visibleExamEvents.length;
      state.visibleTaskIds = visibleTodos.map((t) => t.id);
      pruneSelectedTasks();
      const activeCount = visibleTodos.filter((t) => !t.done && !t.dropped).length + visibleExamEvents.length;
      todoCountEl.textContent = `${state.taskViewMode === 'matrix' ? activeCount : q || state.taskFilter === 'dropped' || state.taskFilter === 'done' ? visibleTodoCount : activeCount} 项`;
      todoListSlot.replaceChildren();

      if (state.taskViewMode === 'matrix') {
        todoListSlot.appendChild(renderEisenhowerMatrix(visibleTodos));
      } else if (visibleTodoCount === 0) {
        todoListSlot.appendChild(
          el(
            'div',
            { className: 'empty-state' },
            icon('tasks', 'ic-24'),
            el('div', { className: 'title-md', text: '暂无匹配待办' }),
          ),
        );
      } else {
        const list = el('div', { className: 'todo-list' });
        for (const ev of visibleExamEvents) list.appendChild(renderExamEventRow(ev));
        for (const t of visibleTodos) list.appendChild(renderTaskRow(t));
        todoListSlot.appendChild(list);
      }
    }
    renderBulkActionBar();

    // Hidden-matches recovery cue when active tab or list filter hides matching search results
    if (searchCueSlot) {
      searchCueSlot.replaceChildren();
      const visibleCount = (showParcels ? visibleParcels.length : 0) + visibleTodoCount;
      const hiddenCount = Math.max(0, searchMatched.length - visibleCount);
      if (q && hiddenCount > 0 && (state.taskFilter !== 'all' || activeListFilter)) {
        searchCueSlot.appendChild(
          el(
            'div',
            { id: 'tasks-search-scope-cue', className: 'search-scope-cue', role: 'status' },
            el('span', {
              className: 'body-md',
              text: visibleCount === 0
                ? `当前筛选下无结果，其他标签或清单中还有 ${hiddenCount} 项匹配`
                : `当前筛选隐藏了另外 ${hiddenCount} 项匹配结果`,
            }),
            el('button', {
              id: 'search-show-all-btn',
              type: 'button',
              className: 'btn btn-tonal btn-pill btn-sm',
              text: `查看全部 ${searchMatched.length} 项匹配`,
              onClick: () => {
                state.taskFilter = 'all';
                state.taskListFilter = '';
                renderAll();
                const searchInput = document.getElementById('task-search-input');
                if (searchInput) searchInput.focus();
              },
            }),
          ),
        );
      }
    }
  }

  function renderEisenhowerMatrix(tasks) {
    const now = new Date();
    const grouped = groupTasksByQuadrant(tasks, now);
    const grid = el('div', {
      id: 'eisenhower-matrix-grid',
      className: 'matrix-grid',
      role: 'region',
      'aria-label': '艾森豪威尔四象限视图',
    });

    for (const meta of MATRIX_QUADRANTS) {
      const qTasks = grouped[meta.id] || [];
      const isAdding = state.matrixAddingQuadrant === meta.id;

      const card = el('section', {
        className: `matrix-quadrant surface-card ${meta.cls}`,
        dataset: { quadrant: meta.id },
        'aria-label': `${meta.title}，${qTasks.length} 项待办`,
      });

      card.addEventListener('dragover', (e) => {
        e.preventDefault();
        if (e.dataTransfer) e.dataTransfer.dropEffect = 'move';
        card.classList.add('is-drag-over');
      });
      card.addEventListener('dragleave', (e) => {
        if (!card.contains(e.relatedTarget)) {
          card.classList.remove('is-drag-over');
        }
      });
      card.addEventListener('drop', async (e) => {
        e.preventDefault();
        card.classList.remove('is-drag-over');
        const draggedId = e.dataTransfer ? e.dataTransfer.getData('text/plain') : '';
        if (!draggedId) return;
        const draggedTask = state.tasks.get(draggedId);
        if (!draggedTask) return;
        await moveTaskToQuadrant(draggedTask, meta.id);
      });

      const addBtn = el(
        'button',
        {
          type: 'button',
          className: 'icon-btn matrix-add-btn',
          'aria-label': `添加到${meta.title}`,
          title: `添加到${meta.title}`,
          dataset: { matrixAdd: meta.id },
          onClick: () => {
            state.matrixAddingQuadrant = isAdding ? null : meta.id;
            refreshMainStagePreservingQuickAdd();
            if (!isAdding) {
              const inp = document.getElementById(`matrix-quick-add-${meta.id}`);
              if (inp) inp.focus();
            }
          },
        },
        icon('plus', 'ic-16'),
      );

      const header = el(
        'div',
        { className: 'matrix-quadrant-head' },
        el(
          'div',
          { className: 'matrix-quadrant-title-wrap' },
          el('span', { className: `matrix-dot ${meta.cls}`, 'aria-hidden': 'true' }),
          el('h3', { className: 'matrix-quadrant-title title-sm truncate', text: meta.title }),
        ),
        el(
          'div',
          { className: 'matrix-quadrant-actions' },
          el('span', {
            className: 'matrix-quadrant-count label-sm tabular',
            dataset: { matrixCount: meta.id },
            text: `${qTasks.length}`,
          }),
          addBtn,
        ),
      );
      card.appendChild(header);

      if (isAdding) {
        const inputEl = el('input', {
          id: `matrix-quick-add-${meta.id}`,
          type: 'text',
          className: 'matrix-quick-input',
          placeholder: `添加到${meta.title}，回车创建…`,
          'aria-label': `在${meta.title}中新建待办`,
        });
        const submitForm = async () => {
          const val = inputEl.value.trim();
          if (!val) return;
          inputEl.disabled = true;
          const ok = await quickAddInQuadrant(meta.id, val);
          if (!ok) inputEl.disabled = false;
        };
        inputEl.addEventListener('keydown', (e) => {
          if (e.key === 'Enter' && !e.isComposing && e.keyCode !== 229) {
            e.preventDefault();
            submitForm();
          } else if (e.key === 'Escape') {
            e.preventDefault();
            state.matrixAddingQuadrant = null;
            refreshMainStagePreservingQuickAdd();
          }
        });
        const formRow = el(
          'div',
          { className: 'matrix-quick-form' },
          inputEl,
          el('button', {
            type: 'button',
            className: 'btn btn-tonal btn-sm',
            text: '添加',
            onClick: () => submitForm(),
          }),
        );
        card.appendChild(formRow);
      }

      const body = el('div', { className: 'matrix-quadrant-body' });
      if (qTasks.length === 0) {
        body.appendChild(el('div', { className: 'matrix-empty label-md text-muted', text: '暂无待办' }));
      } else {
        for (const t of qTasks) {
          body.appendChild(renderMatrixTaskCard(t, meta.id));
        }
      }
      card.appendChild(body);
      grid.appendChild(card);
    }

    return grid;
  }

  function renderMatrixTaskCard(task, currentQuadrant) {
    const overdue = isTaskOverdue(task);
    const dueStr = formatRelativeDue(task);
    const isMenuOpen = state.matrixOpenMoveMenuTaskId === task.id;

    const checkBtn = el(
      'button',
      {
        type: 'button',
        className: 'mint-check matrix-task-check',
        'aria-label': `标记完成 ${task.title || ''}`.trim(),
        onClick: (e) => {
          e.stopPropagation();
          toggleTaskDone(task);
        },
      },
    );

    const metaRow = el('div', { className: 'matrix-task-meta' });
    if (task.priority > 0) metaRow.appendChild(renderPriorityIndicator(task.priority));
    if (isExactExamTask(task)) {
      metaRow.appendChild(el('span', { className: 'badge badge--sm badge--tag badge--solid-danger', text: '考试' }));
    }
    if (dueStr) {
      metaRow.appendChild(
        el('span', {
          className: `label-sm tabular${overdue ? ' todo-due-overdue' : ' text-muted'}`,
          text: dueStr,
        }),
      );
    }

    const moveWrap = el('div', { className: 'matrix-move-wrap' });
    const moveBtn = el(
      'button',
      {
        type: 'button',
        className: 'icon-btn matrix-move-btn',
        'aria-label': `移动「${task.title || ''}」到其他象限`,
        'aria-expanded': isMenuOpen ? 'true' : 'false',
        title: '移至象限',
        dataset: { matrixMoveTrigger: task.id },
        onClick: (e) => {
          e.stopPropagation();
          state.matrixOpenMoveMenuTaskId = isMenuOpen ? null : task.id;
          refreshMainStagePreservingQuickAdd();
        },
      },
      el('span', { className: 'matrix-move-dots', 'aria-hidden': 'true', text: '⋮' }),
    );
    moveWrap.appendChild(moveBtn);

    if (isMenuOpen) {
      const menu = el(
        'div',
        { className: 'matrix-move-menu', role: 'menu', 'aria-label': '选择目标象限' },
        MATRIX_QUADRANTS.filter((q) => q.id !== currentQuadrant).map((target) =>
          el(
            'button',
            {
              type: 'button',
              role: 'menuitem',
              className: 'matrix-move-item',
              dataset: { matrixMoveTarget: target.id, matrixMoveTask: task.id },
              onClick: async (e) => {
                e.stopPropagation();
                await moveTaskToQuadrant(task, target.id);
              },
            },
            el('span', { className: `matrix-dot ${target.cls}`, 'aria-hidden': 'true' }),
            el('span', { text: target.title }),
          ),
        ),
      );
      moveWrap.appendChild(menu);
    }

    const card = el(
      'div',
      {
        className: 'matrix-task',
        draggable: 'true',
        dataset: { taskId: task.id, quadrant: currentQuadrant },
        onClick: () => openTaskInspector(task),
      },
      checkBtn,
      el(
        'div',
        { className: 'matrix-task-content' },
        el('div', { className: 'matrix-task-title body-md', text: task.title || '' }),
        metaRow.childNodes.length > 0 ? metaRow : null,
      ),
      moveWrap,
    );

    card.addEventListener('dragstart', (e) => {
      if (e.dataTransfer) {
        e.dataTransfer.effectAllowed = 'move';
        e.dataTransfer.setData('text/plain', task.id);
      }
      card.classList.add('is-dragging');
    });
    card.addEventListener('dragend', () => {
      card.classList.remove('is-dragging');
      document.querySelectorAll('.matrix-quadrant.is-drag-over').forEach((n) => n.classList.remove('is-drag-over'));
    });

    return card;
  }

  function renderTasksView(stage) {
    const wrap = el('div', { className: 'page-center' });
    const wsSlot = el('div', { id: 'tasks-ws-slot' });
    const searchCueSlot = el('div', { id: 'tasks-search-cue-slot' });
    const parcelSlot = el('div', { id: 'tasks-parcel-slot' });
    wrap.appendChild(wsSlot);
    wrap.appendChild(searchCueSlot);
    wrap.appendChild(parcelSlot);

    let overdueSlot = null;
    let todoCountEl = null;
    let todoListSlot = null;
    if (state.taskFilter !== 'parcel') {
      overdueSlot = el('div', { id: 'tasks-overdue-slot' });
      todoCountEl = el('span', { id: 'tasks-todo-count', className: 'label-md text-muted tabular' });
      todoListSlot = el('div', { id: 'tasks-todo-list-slot' });
      const activeListOverrides = () =>
        state.taskListFilter && state.taskLists.has(state.taskListFilter) ? { listId: state.taskListFilter } : {};
      let quickAddBar = null;
      if (state.taskFilter === 'exam') {
        quickAddBar = renderQuickAddBar({
          placeholder: '输入考试或倒计时（支持时间、!高、#清单、@标签、提醒），回车新建…',
          overrides: () => Object.assign(activeListOverrides(), { extra: { kind: 'EXAM' } }),
        });
      } else if (state.taskFilter === 'today') {
        quickAddBar = renderQuickAddBar({
          placeholder: '输入今日待办（支持时间、!高、#清单、@标签、/课程、提醒），回车新建…',
          overrides: () => Object.assign(activeListOverrides(), { due: formatDate(new Date()), dueHasTime: false }),
        });
      } else if (state.taskFilter !== 'done' && state.taskFilter !== 'dropped') {
        quickAddBar = renderQuickAddBar({
          overrides: activeListOverrides,
        });
      }
      const viewModeSwitcher = renderSegmentedControl({
        ariaLabel: '任务视图模式',
        options: [
          ['list', '列表'],
          ['matrix', '四象限'],
        ],
        activeValue: state.taskViewMode,
        onSelect: (val) => {
          if (val === state.taskViewMode) return;
          state.taskViewMode = val;
          state.matrixAddingQuadrant = null;
          state.matrixOpenMoveMenuTaskId = null;
          writeLocalStorage(STORAGE.taskViewMode, val);
          renderAll();
        },
      });
      const todoSec = el(
        'section',
        { className: 'section-block' },
        el(
          'div',
          { className: 'section-head' },
          el('h2', { className: 'title-md', text: state.taskFilter === 'dropped' ? '不做了的任务' : '待办与提醒' }),
          el('div', { className: 'section-head-actions' }, viewModeSwitcher, todoCountEl),
        ),
        overdueSlot,
        quickAddBar,
        todoListSlot,
      );
      wrap.appendChild(todoSec);
    }

    fillTasksSlots(wsSlot, searchCueSlot, parcelSlot, overdueSlot, todoCountEl, todoListSlot);
    stage.appendChild(wrap);
  }

  function refreshMainStagePreservingQuickAdd() {
    if (state.view === 'tasks') {
      const wsSlot = document.getElementById('tasks-ws-slot');
      const searchCueSlot = document.getElementById('tasks-search-cue-slot');
      const parcelSlot = document.getElementById('tasks-parcel-slot');
      const overdueSlot = document.getElementById('tasks-overdue-slot');
      const todoCountEl = document.getElementById('tasks-todo-count');
      const todoListSlot = document.getElementById('tasks-todo-list-slot');
      if (wsSlot && parcelSlot) {
        fillTasksSlots(wsSlot, searchCueSlot, parcelSlot, overdueSlot, todoCountEl, todoListSlot);
        return;
      }
    } else if (state.view === 'today') {
      const timelineSlot = document.getElementById('today-timeline-slot');
      const parcelSlot = document.getElementById('today-parcel-slot');
      const overdueSlot = document.getElementById('today-overdue-slot');
      const todoCountEl = document.getElementById('today-todo-count');
      const todoListSlot = document.getElementById('today-todo-list-slot');
      if (timelineSlot && parcelSlot && todoCountEl && todoListSlot) {
        fillTodaySlots(timelineSlot, parcelSlot, overdueSlot, todoCountEl, todoListSlot);
        return;
      }
    }
    renderMainStage();
  }

  /* ==================== View 4: Work-Study Shifts & Ledger ==================== */
  function renderWorkStudyView(stage) {
    const wrap = el('div', { className: 'page-center' });
    const summary = summarizeWorkStudyMonth(state.workStudyMonth);

    const wageInput = el('input', {
      type: 'number',
      min: '0',
      step: '0.5',
      className: 'wage-input tabular',
      value: String(state.hourlyWage),
      'aria-label': '时薪（元/小时）',
      onChange: (e) => {
        const v = Math.max(0, parseFloat(e.target.value) || 0);
        state.hourlyWage = v;
        state.wsWageTouched = true;
        writeLocalStorage(STORAGE.wage, String(v));
        renderMainStage();
      },
    });

    const p1hBtn = renderToggleButton(
      {
        className: 'inline-tab-item',
        onClick: () => {
          state.onePeriodOneHour = !state.onePeriodOneHour;
          state.wsOnePeriodOneHourTouched = true;
          writeLocalStorage(STORAGE.onePeriodOneHour, String(state.onePeriodOneHour));
          renderMainStage();
        },
      },
      state.onePeriodOneHour,
      state.onePeriodOneHour ? '1 节 = 1 小时：开' : '按实际分钟折算',
    );

    wrap.appendChild(
      el(
        'div',
        { className: 'ws-summary-card' },
        el(
          'div',
          { className: 'ws-metrics tabular' },
          el('div', { className: 'ws-metric' }, el('span', { className: 'label-md text-muted', text: '本月已上' }), el('span', { className: 'ws-metric-val', text: `${summary.workedHours.toFixed(1)} h` })),
          el('div', { className: 'ws-metric' }, el('span', { className: 'label-md text-muted', text: '本月预计' }), el('span', { className: 'ws-metric-val', text: `${summary.totalHours.toFixed(1)} h` })),
          el('div', { className: 'ws-metric' }, el('span', { className: 'label-md text-muted', text: '预计薪酬' }), el('span', { className: 'ws-metric-val text-primary', text: `¥${summary.estimatedWage.toFixed(2)}` })),
        ),
        el(
          'div',
          { className: 'ws-controls' },
          el('label', { className: 'wage-input-wrap label-md text-muted' }, '¥', wageInput, '/h'),
          p1hBtn,
        ),
      ),
    );

    if (summary.shifts.length === 0) {
      wrap.appendChild(
        el(
          'div',
          { className: 'surface-card empty-state' },
          icon('workstudy', 'ic-24'),
          el('div', { className: 'title-md', text: '本月暂无排班' }),
          el('button', {
            id: 'empty-new-shift-btn',
            type: 'button',
            className: 'btn btn-tonal btn-pill',
            text: '+ 新增排班',
            onClick: () => openWorkStudyShiftInspector(),
          }),
        ),
      );
    } else {
      const grouped = new Map();
      for (const s of summary.shifts) {
        if (!grouped.has(s.dateStr)) grouped.set(s.dateStr, []);
        grouped.get(s.dateStr).push(s);
      }

      for (const [dateStr, items] of grouped.entries()) {
        const dt = items[0].date;
        const dayTotal = items.reduce((acc, s) => acc + s.hours, 0);
        const groupEl = el(
          'section',
          { className: 'shift-date-group' },
          el(
            'div',
            { className: 'section-head' },
            el('span', { className: 'label-lg tabular', text: `${dt.getMonth() + 1} 月 ${dt.getDate()} 日 · ${DAY_NAMES[isoDayOfWeek(dt)]}` }),
            el('span', { className: 'label-md text-muted tabular', text: `${dayTotal.toFixed(1)} h` }),
          ),
        );

        for (const s of items) {
          groupEl.appendChild(
            el(
              'button',
              {
                type: 'button',
                className: 'shift-row',
                dataset: { courseId: s.course.id, shiftDate: s.dateStr },
                onClick: () => openCourseInspector(s.course, s.week),
              },
              el(
                'div',
                { className: 'todo-left' },
                el('span', { className: 'badge badge--sm badge--tag badge--solid-primary', text: s.worked ? '已上' : '待上' }),
                el('span', { className: 'label-lg truncate', text: s.course.name || '排班' }),
                s.room ? el('span', { className: 'label-md text-muted truncate', text: `· ${s.room}` }) : null,
              ),
              el(
                'div',
                { className: 'todo-right tabular' },
                el('span', { className: 'label-md text-muted', text: `${s.start}–${s.end}` }),
                el('span', { className: 'badge', text: `${s.hours.toFixed(1)} h` }),
              ),
            ),
          );
        }
        wrap.appendChild(groupEl);
      }
    }

    stage.appendChild(wrap);
  }

  /* ==================== View 5: Connection & MCP Agent Hub ==================== */
  function renderMcpView(stage) {
    const wrap = el('div', { className: 'page-center' });
    const grid = el('div', { className: 'mcp-grid' });

    // Left Card: LAN Session & Sync + Theme + Shortcuts
    const lastSyncText = state.lastSyncAt
      ? `${pad2(state.lastSyncAt.getHours())}:${pad2(state.lastSyncAt.getMinutes())}:${pad2(state.lastSyncAt.getSeconds())}`
      : '尚未同步';

    const sessionCard = el(
      'section',
      { className: 'surface-card' },
      el('h2', { className: 'title-md', text: '局域网会话与同步' }),
      el(
        'div',
        { className: 'kv-list' },
        el('div', { className: 'kv-row' }, el('span', { className: 'label-md text-muted', text: '服务地址' }), el('span', { className: 'label-md mono', text: window.location.host || 'localhost' })),
        el('div', { className: 'kv-row' }, el('span', { className: 'label-md text-muted', text: '当前身份' }), el('span', { className: 'label-md', text: (state.user && state.user.username) || '本机 (局域网)' })),
        el('div', { className: 'kv-row' }, el('span', { className: 'label-md text-muted', text: '同步游标' }), el('span', { className: 'label-md mono', text: `#${state.cursor}` })),
        el('div', { className: 'kv-row' }, el('span', { className: 'label-md text-muted', text: '最近同步' }), el('span', { className: 'label-md mono', text: lastSyncText })),
      ),
      el(
        'div',
        { className: 'field-row' },
        el(
          'button',
          {
            type: 'button',
            className: 'btn btn-primary',
            onClick: () => pullSync(false),
          },
          icon('sync', 'ic-16'),
          '立即同步',
        ),
        el(
          'button',
          {
            type: 'button',
            className: 'btn btn-danger',
            onClick: doLogout,
          },
          icon('logout', 'ic-16'),
          '退出登录',
        ),
      ),
      el('p', { className: 'label-md text-muted', text: '电脑端修改会实时同步到手机；当前电脑端会话支持撤销（Ctrl+Z），已删除项保留在手机回收站。' }),
      el('h3', { className: 'label-lg', text: '外观与快捷键' }),
      renderSegmentedControl({
        ariaLabel: '外观主题',
        options: [
          ['light', '浅色'],
          ['dark', '深色'],
          ['system', '跟随系统'],
        ],
        activeValue: state.theme,
        onSelect: (val) => applyTheme(val),
        layout: 'pill',
        optionDataset: (val) => ({ themeChoice: val }),
      }),
      renderSwitchRow(
        '单键快捷键',
        '关闭后停用 1–5、N、/、[、]、?，Esc 保持可用',
        state.shortcutsEnabled,
        () => setShortcutsEnabled(!state.shortcutsEnabled),
        'mcp-shortcuts',
        {
          buttonId: 'shortcuts-toggle-btn',
          buttonDataset: { shortcutsToggle: 'true' },
        },
      ),
      el(
        'div',
        { className: 'kv-list' },
        SHORTCUT_ITEMS.map(([desc, keyText, kind]) =>
          el(
            'div',
            {
              className: `kv-row${kind !== 'escape' && !state.shortcutsEnabled ? ' is-disabled' : ''}`,
              dataset: { shortcutKind: kind },
            },
            el('span', { className: 'label-md text-muted', text: desc }),
            el('span', { className: 'kbd', text: keyText }),
          ),
        ),
      ),
    );

    // Right Card: Live Local MCP Agent Hub
    const mcp = state.mcpStatus;
    const running = Boolean(mcp && mcp.running);

    const mcpHeader = el(
      'div',
      { className: 'section-head' },
      el('div', null, el('h2', { className: 'title-md', text: '本地 MCP 连接中心' }), el('span', { className: 'label-md text-muted', text: 'Local MCP Agent Hub' })),
      el(
        'div',
        { className: 'badge badge--lg badge--surface' },
        el('span', { className: `status-dot ${running ? 'status-dot-ok' : 'status-dot-off'}` }),
        el('span', {
          className: 'label-md tabular',
          text: state.mcpLoading
            ? '读取中…'
            : running
              ? `运行中 · 端口 ${mcp.port || 17530}${typeof mcp.toolCount === 'number' ? ` · ${mcp.toolCount} 个工具` : ''}`
              : '未启动',
        }),
      ),
    );

    const mcpCard = el('section', { className: 'surface-card' }, mcpHeader);

    if (state.mcpError) {
      mcpCard.appendChild(el('p', { className: 'gate-error label-md', text: state.mcpError }));
    } else if (!mcp) {
      mcpCard.appendChild(el('p', { className: 'body-md text-muted', text: state.mcpLoading ? '正在向手机端查询本地 MCP 状态…' : '暂无 MCP 状态数据。' }));
    } else {
      const kv = el(
        'div',
        { className: 'kv-list' },
        el('div', { className: 'kv-row' }, el('span', { className: 'label-md text-muted', text: '监听地址' }), el('span', { className: 'label-md mono', text: `${mcp.host || '127.0.0.1'}:${mcp.port || 17530}` })),
        el('div', { className: 'kv-row' }, el('span', { className: 'label-md text-muted', text: '局域网访问' }), el('span', { className: 'label-md', text: mcp.allowLan ? '已开启' : '仅本机回环' })),
        el('div', { className: 'kv-row' }, el('span', { className: 'label-md text-muted', text: '访问令牌' }), el('span', { className: 'label-md', text: mcp.hasToken ? '已配置 Bearer Token' : '未配置' })),
      );

      if (mcp.endpoint) {
        kv.appendChild(
          el(
            'div',
            { className: 'kv-row' },
            el('span', { className: 'label-md text-muted', text: '本机端点' }),
            el(
              'div',
              { className: 'todo-right' },
              el('span', { className: 'label-md mono truncate', text: mcp.endpoint }),
              renderIconButton({
                iconName: 'copy',
                sizeClass: 'ic-16',
                ariaLabel: '复制端点',
                title: '复制端点',
                onClick: () => copyText(mcp.endpoint, '已复制本机端点'),
              }),
            ),
          ),
        );
      }

      if (mcp.lanEndpoint) {
        kv.appendChild(
          el(
            'div',
            { className: 'kv-row' },
            el('span', { className: 'label-md text-muted', text: '局域网端点' }),
            el(
              'div',
              { className: 'todo-right' },
              el('span', { className: 'label-md mono truncate', text: mcp.lanEndpoint }),
              renderIconButton({
                iconName: 'copy',
                sizeClass: 'ic-16',
                ariaLabel: '复制局域网端点',
                title: '复制局域网端点',
                onClick: () => copyText(mcp.lanEndpoint, '已复制局域网端点'),
              }),
            ),
          ),
        );
      }
      mcpCard.appendChild(kv);

      if (mcp.mcpServersJson) {
        mcpCard.appendChild(
          el(
            'div',
            { className: 'code-panel' },
            el(
              'div',
              { className: 'code-panel-head' },
              el('span', { className: 'label-md text-muted', text: 'Claude Code / Cursor / Cherry Studio 配置' }),
              el(
                'button',
                {
                  type: 'button',
                  className: 'btn btn-tonal btn-pill btn-sm',
                  onClick: () => copyText(mcp.mcpServersJson, '已复制 mcpServers 配置 JSON'),
                },
                icon('copy', 'ic-14'),
                '一键复制配置',
              ),
            ),
            el('pre', { className: 'code-pre', text: mcp.mcpServersJson }),
          ),
        );
      } else {
        mcpCard.appendChild(el('p', { className: 'label-md text-muted', text: '在手机端开启本地 MCP 服务后，此处将自动展示可一键复制的 mcpServers JSON 配置。' }));
      }
    }

    mcpCard.appendChild(
      el(
        'button',
        {
          type: 'button',
          className: 'btn btn-soft btn-pill btn-sm',
          onClick: () => fetchMcpStatus(false),
        },
        icon('sync', 'ic-14'),
        '刷新 MCP 状态',
      ),
    );

    grid.appendChild(sessionCard);
    grid.appendChild(mcpCard);
    wrap.appendChild(grid);
    stage.appendChild(wrap);
  }

  /* ==================== Right Inspector (Course & Task Editors) ==================== */
  function normalizeRemindList(record) {
    return Array.from(
      new Set([...(record.remindMinutesList || []), ...(record.remindMinutes != null ? [record.remindMinutes] : [])].filter((x) => x >= 0)),
    ).sort((a, b) => a - b);
  }

  function normalizeExtraForCompare(extra) {
    if (!extra || typeof extra !== 'object') return {};
    const out = {};
    for (const key of Object.keys(extra).sort()) {
      const val = extra[key];
      if (val === undefined || val === null || val === '') continue;
      out[key] = String(val);
    }
    return out;
  }

  function normalizeDraftForCompare(kind, draft) {
    if (!draft) return {};
    if (kind === 'course') {
      return {
        name: String(draft.name || ''),
        teacher: String(draft.teacher || ''),
        room: String(draft.room || ''),
        dayOfWeek: Number(draft.dayOfWeek || 1),
        startPeriod: Number(draft.startPeriod || 1),
        endPeriod: Number(draft.endPeriod || 1),
        weeks: Array.from(new Set((draft.weeks || []).map(Number))).sort((a, b) => a - b),
        colorIndex: Number(draft.colorIndex || 0),
        remindMinutesList: normalizeRemindList(draft),
        remindPersistent: Boolean(draft.remindPersistent),
        kind: String(draft.kind || 'NORMAL'),
        startTime: draft.startTime ? String(draft.startTime).slice(0, 5) : null,
        endTime: draft.endTime ? String(draft.endTime).slice(0, 5) : null,
        note: String(draft.note || ''),
      };
    }
    if (kind === 'event') {
      return {
        title: String(draft.title || ''),
        start: String(draft.start || ''),
        end: String(draft.end || ''),
        allDay: Boolean(draft.allDay),
        location: String(draft.location || ''),
        note: String(draft.note || ''),
        colorIndex: Number(draft.colorIndex != null ? draft.colorIndex : 4),
        category: String(draft.category || ''),
        kind: String(draft.kind || 'NORMAL'),
        remindMinutesList: normalizeRemindList(draft),
      };
    }
    return {
      title: String(draft.title || ''),
      note: String(draft.note || ''),
      listId: draft.listId || null,
      priority: Number(draft.priority || 0),
      due: draft.due || null,
      dueHasTime: Boolean(draft.dueHasTime),
      done: Boolean(draft.done),
      dropped: Boolean(draft.dropped),
      remindMinutesList: normalizeRemindList(draft),
      remindPersistent: Boolean(draft.remindPersistent),
      courseId: draft.courseId || null,
      dueBeforeNextClass: Boolean(draft.dueBeforeNextClass),
      source: String(draft.source || 'MANUAL'),
      extra: normalizeExtraForCompare(draft.extra),
    };
  }

  function isInspectorDirty() {
    if (!state.inspector) return false;
    if ((state.inspector.subtaskDraftText || '').trim().length > 0) return true;
    if (Array.isArray(state.inspector.draftSubtasks) && state.inspector.draftSubtasks.length > 0) return true;
    const current = JSON.stringify(normalizeDraftForCompare(state.inspector.kind, state.inspector.draft));
    return current !== state.inspector.baseline;
  }

  function renderInspectorBanners() {
    const container = document.getElementById('inspector-banners');
    if (!container) return;
    container.replaceChildren();

    if (!state.inspector) {
      container.classList.add('hidden');
      return;
    }

    const { pendingAction, remoteNotice, contextNotice } = state.inspector;
    if (!pendingAction && !remoteNotice && !contextNotice) {
      container.classList.add('hidden');
      return;
    }

    container.classList.remove('hidden');

    if (pendingAction) {
      const keepBtn = el('button', {
        id: 'inspector-keep-editing-btn',
        type: 'button',
        className: 'btn btn-soft btn-pill btn-sm',
        text: '继续编辑',
        onClick: () => {
          if (!state.inspector) return;
          state.inspector.pendingAction = null;
          renderInspectorBanners();
        },
      });
      const discardBtn = el('button', {
        id: 'inspector-discard-draft-btn',
        type: 'button',
        className: 'btn btn-danger btn-pill btn-sm',
        text: '放弃修改',
        onClick: () => {
          const action = state.inspector && state.inspector.pendingAction;
          if (state.inspector) state.inspector.pendingAction = null;
          if (action && typeof action.run === 'function') action.run();
        },
      });
      container.appendChild(
        el(
          'div',
          { className: 'inspector-banner is-warning', role: 'alert' },
          el('div', { className: 'inspector-banner-text', text: '有未保存的修改，确定放弃吗？' }),
          el('div', { className: 'inspector-banner-actions' }, keepBtn, discardBtn),
        ),
      );
    }

    if (remoteNotice === 'updated') {
      const reloadBtn = el('button', {
        id: 'inspector-reload-remote-btn',
        type: 'button',
        className: 'btn btn-primary btn-pill btn-sm',
        text: '加载最新',
        onClick: () => {
          if (!state.inspector || !state.inspector.id) return;
          if (state.inspector.kind === 'course') {
            const remote = state.courses.get(state.inspector.id);
            if (remote) openCourseInspector(remote, state.inspector.contextWeek, 'NORMAL', null, { force: true });
          } else if (state.inspector.kind === 'event') {
            const remote = state.events.get(state.inspector.id);
            if (remote) openEventInspector(remote, { force: true });
          } else {
            const remote = state.tasks.get(state.inspector.id);
            if (remote) openTaskInspector(remote, false, { force: true });
          }
        },
      });
      const dismissBtn = el('button', {
        type: 'button',
        className: 'btn btn-soft btn-pill btn-sm',
        text: '忽略',
        onClick: () => {
          if (!state.inspector) return;
          state.inspector.remoteNotice = null;
          renderInspectorBanners();
        },
      });
      container.appendChild(
        el(
          'div',
          { className: 'inspector-banner is-info', role: 'status' },
          el('div', { className: 'inspector-banner-text', text: '手机端已更新此内容，当前草稿已保留' }),
          el('div', { className: 'inspector-banner-actions' }, dismissBtn, reloadBtn),
        ),
      );
    } else if (remoteNotice === 'deleted') {
      const keepBtn = el('button', {
        type: 'button',
        className: 'btn btn-soft btn-pill btn-sm',
        text: '保留草稿',
        onClick: () => {
          if (!state.inspector) return;
          state.inspector.remoteNotice = null;
          renderInspectorBanners();
        },
      });
      const closeBtn = el('button', {
        type: 'button',
        className: 'btn btn-danger btn-pill btn-sm',
        text: '关闭草稿',
        onClick: () => closeInspector(true, true),
      });
      container.appendChild(
        el(
          'div',
          { className: 'inspector-banner is-info', role: 'status' },
          el('div', { className: 'inspector-banner-text', text: '手机端已删除此内容，保存可重新同步' }),
          el('div', { className: 'inspector-banner-actions' }, keepBtn, closeBtn),
        ),
      );
    }

    if (contextNotice) {
      const dismissBtn = el('button', {
        type: 'button',
        className: 'btn btn-soft btn-pill btn-sm',
        text: '知道了',
        onClick: () => {
          if (!state.inspector) return;
          state.inspector.contextNotice = null;
          renderInspectorBanners();
        },
      });
      container.appendChild(
        el(
          'div',
          { id: 'inspector-context-notice', className: 'inspector-banner is-info', role: 'status' },
          el('div', { className: 'inspector-banner-text', text: contextNotice }),
          el('div', { className: 'inspector-banner-actions' }, dismissBtn),
        ),
      );
    }
  }

  function requestInspectorAction(pendingAction) {
    if (!state.inspector) return;
    state.inspector.pendingAction = pendingAction;
    renderInspectorBanners();
    const keepBtn = document.getElementById('inspector-keep-editing-btn');
    if (keepBtn) keepBtn.focus();
  }

  function reconcileInspectorWithChanges(changedRecords) {
    if (!state.inspector) return;
    if (state.inspector.kind === 'task' && state.inspector.id) {
      let anyTaskChanged = false;
      for (const rec of changedRecords.values()) {
        if (rec.kind === 'task') {
          anyTaskChanged = true;
          break;
        }
      }
      if (anyTaskChanged) refreshInspectorSubtasks();
    }

    if (!state.inspector.id) return;
    const key = `${state.inspector.kind}:${state.inspector.id}`;
    const rec = changedRecords.get(key);
    if (!rec) return;

    if (rec.deleted) {
      state.inspector.remoteNotice = 'deleted';
      renderInspectorBanners();
      return;
    }

    const remote =
      state.inspector.kind === 'course'
        ? state.courses.get(state.inspector.id)
        : state.inspector.kind === 'event'
          ? state.events.get(state.inspector.id)
          : state.tasks.get(state.inspector.id);
    if (!remote) return;

    const remoteNorm = JSON.stringify(normalizeDraftForCompare(state.inspector.kind, remote));
    const draftNorm = JSON.stringify(normalizeDraftForCompare(state.inspector.kind, state.inspector.draft));
    if (remoteNorm === draftNorm) {
      state.inspector.baseline = remoteNorm;
      state.inspector.remoteBaseline = remoteNorm;
      if (state.inspector.remoteNotice) {
        state.inspector.remoteNotice = null;
        renderInspectorBanners();
      }
      return;
    }

    if (remoteNorm !== state.inspector.remoteBaseline) {
      state.inspector.remoteBaseline = remoteNorm;
      state.inspector.remoteNotice = 'updated';
      renderInspectorBanners();
    }
  }

  function reconcileInspectorAfterFullSync() {
    if (!state.inspector) return;
    if (state.inspector.kind === 'task' && state.inspector.id) {
      refreshInspectorSubtasks();
    }
    if (!state.inspector.id) return;
    const remote =
      state.inspector.kind === 'course'
        ? state.courses.get(state.inspector.id)
        : state.inspector.kind === 'event'
          ? state.events.get(state.inspector.id)
          : state.tasks.get(state.inspector.id);
    if (!remote) {
      state.inspector.remoteNotice = 'deleted';
      renderInspectorBanners();
      return;
    }
    const remoteNorm = JSON.stringify(normalizeDraftForCompare(state.inspector.kind, remote));
    const draftNorm = JSON.stringify(normalizeDraftForCompare(state.inspector.kind, state.inspector.draft));
    if (remoteNorm === draftNorm) {
      state.inspector.baseline = remoteNorm;
      state.inspector.remoteBaseline = remoteNorm;
      if (state.inspector.remoteNotice) {
        state.inspector.remoteNotice = null;
        renderInspectorBanners();
      }
      return;
    }
    if (!isInspectorDirty()) {
      const freshDraft = JSON.parse(JSON.stringify(remote));
      freshDraft.remindMinutesList = normalizeRemindList(freshDraft);
      if (state.inspector.kind === 'task' && !freshDraft.extra) freshDraft.extra = {};
      state.inspector.draft = freshDraft;
      state.inspector.baseline = remoteNorm;
      state.inspector.remoteBaseline = remoteNorm;
      state.inspector.remoteNotice = null;
      renderInspector();
      return;
    }
    if (state.inspector.remoteBaseline && remoteNorm !== state.inspector.remoteBaseline) {
      state.inspector.remoteBaseline = remoteNorm;
      state.inspector.remoteNotice = 'updated';
      renderInspectorBanners();
    }
  }


  function defaultWeeksForKind(kind, contextWeek, totalWeeks) {
    const clampedWeek = Math.min(Math.max(Number(contextWeek) || 1, 1), totalWeeks);
    if (kind === 'EXAM' || kind === 'SHIFT') {
      return [clampedWeek];
    }
    return Array.from({ length: Math.min(totalWeeks, 16) }, (_, i) => i + 1);
  }

  const MOBILE_INSPECTOR_MQ = window.matchMedia('(max-width: 1023px)');
  const OVERLAY_FOCUSABLE_SELECTOR = [
    'a[href]',
    'button:not([disabled])',
    'input:not([disabled]):not([type="hidden"])',
    'select:not([disabled])',
    'textarea:not([disabled])',
    '[tabindex]:not([tabindex="-1"])',
  ].join(', ');
  const INSPECTOR_INITIAL_INPUT_SELECTOR = [
    'input:not([disabled]):not([type="hidden"])',
    'textarea:not([disabled])',
    'select:not([disabled])',
  ].join(', ');

  function isElementFocusable(node) {
    if (!node || !(node instanceof Element)) return false;
    if (node.closest('.hidden') || node.hasAttribute('disabled') || node.hasAttribute('inert') || node.closest('[inert]')) return false;
    if (typeof node.matches !== 'function') return false;
    return node.matches(OVERLAY_FOCUSABLE_SELECTOR) && (node.getClientRects().length > 0 || node === document.activeElement);
  }

  function findElementByFocusKey(root, focusKey) {
    if (!root || !focusKey) return null;
    const key = String(focusKey);
    return (
      Array.from(root.querySelectorAll('[data-focus-key]')).find(
        (node) => node.dataset.focusKey === key && isElementFocusable(node),
      ) || null
    );
  }

  function restoreElementFocus(target, { preventScroll = true } = {}) {
    if (!target || typeof target.focus !== 'function') return false;
    try {
      target.focus(preventScroll ? { preventScroll: true } : undefined);
    } catch (_) {
      target.focus();
    }
    return document.activeElement === target;
  }

  const registeredModalControllers = [];

  function isAnyModalOpen() {
    return registeredModalControllers.some((entry) => entry.isModalOpen());
  }

  function createOverlayFocusController({
    mode = 'modal',
    getPanel,
    getInitialFocus,
    getBackgroundContainers = () => [],
    isOpen,
    isModalActive,
    resolveTrigger,
    onSyncState,
  }) {
    let triggerDescriptor = null;
    let triggerElement = null;
    let trapBound = false;

    const isModalMode = () => mode === 'modal' && isOpen() && (typeof isModalActive === 'function' ? isModalActive() : true);

    if (mode === 'modal') {
      registeredModalControllers.push({
        isModalOpen: isModalMode,
        getBackgroundContainers,
      });
    }

    function getFocusableInside(panel) {
      if (!panel) return [];
      return Array.from(panel.querySelectorAll(OVERLAY_FOCUSABLE_SELECTOR)).filter(isElementFocusable);
    }

    function focusInitial() {
      const panel = getPanel();
      if (!panel || panel.classList.contains('hidden')) return;
      const custom = typeof getInitialFocus === 'function' ? getInitialFocus(panel) : null;
      const target = (isElementFocusable(custom) ? custom : null) || getFocusableInside(panel)[0];
      if (target) target.focus();
    }

    function handleTrapKeydown(e) {
      if (e.key !== 'Tab' || !isModalMode()) return;
      const panel = getPanel();
      if (!panel) return;
      const focusables = getFocusableInside(panel);
      if (focusables.length === 0) {
        e.preventDefault();
        return;
      }
      const first = focusables[0];
      const last = focusables[focusables.length - 1];
      const active = document.activeElement;
      if (e.shiftKey) {
        if (active === first || !panel.contains(active)) {
          e.preventDefault();
          last.focus();
        }
      } else if (active === last || !panel.contains(active)) {
        e.preventDefault();
        first.focus();
      }
    }

    function setTrapActive(active) {
      if (active && !trapBound) {
        document.addEventListener('keydown', handleTrapKeydown, true);
        trapBound = true;
      } else if (!active && trapBound) {
        document.removeEventListener('keydown', handleTrapKeydown, true);
        trapBound = false;
      }
    }

    function syncState() {
      const panel = getPanel();
      const modal = isModalMode();

      if (typeof onSyncState === 'function') {
        onSyncState({ panel, modal, open: isOpen() });
      }

      if (mode === 'modal') {
        for (const container of getBackgroundContainers()) {
          const shouldInert =
            modal ||
            registeredModalControllers.some(
              (entry) => entry.isModalOpen() && entry.getBackgroundContainers().includes(container),
            );
          container.inert = shouldInert;
          if (shouldInert) container.setAttribute('inert', '');
          else container.removeAttribute('inert');
        }
        setTrapActive(modal);
        if (modal && panel && !panel.contains(document.activeElement)) {
          focusInitial();
        }
      } else if (isOpen() && panel && !panel.contains(document.activeElement)) {
        focusInitial();
      }
    }

    function captureTrigger(meta = {}) {
      const panel = getPanel();
      const active = document.activeElement instanceof Element ? document.activeElement : null;
      const activeOutside =
        active && (!panel || !panel.contains(active)) && active !== document.body && active !== document.documentElement
          ? active
          : null;

      triggerElement = activeOutside;
      triggerDescriptor = {
        controlId: activeOutside && activeOutside.id ? activeOutside.id : null,
        itemKind: meta.itemKind || null,
        itemId: meta.itemId || null,
        day:
          (activeOutside && activeOutside.dataset && activeOutside.dataset.day) ||
          (meta.day != null ? String(meta.day) : null),
        start:
          (activeOutside && activeOutside.dataset && activeOutside.dataset.start) ||
          (meta.start != null ? String(meta.start) : null),
        shiftDate: activeOutside && activeOutside.dataset ? activeOutside.dataset.shiftDate || null : null,
        navView:
          activeOutside && activeOutside.closest('#nav-list') && activeOutside.dataset
            ? activeOutside.dataset.view || null
            : null,
      };
    }

    function resolveTriggerElement() {
      const desc = triggerDescriptor;
      const stage = document.getElementById('main-stage');

      if (mode === 'popover' && typeof resolveTrigger === 'function') {
        const popoverTrigger = resolveTrigger(desc);
        if (isElementFocusable(popoverTrigger)) return popoverTrigger;
      }

      if (triggerElement && triggerElement.isConnected && isElementFocusable(triggerElement)) {
        return triggerElement;
      }

      if (!desc) return stage;

      if (desc.controlId) {
        const byId = document.getElementById(desc.controlId);
        if (isElementFocusable(byId)) return byId;
      }

      if (typeof resolveTrigger === 'function') {
        const custom = resolveTrigger(desc);
        if (isElementFocusable(custom)) return custom;
      }

      if (desc.navView) {
        const navBtn = Array.from(document.querySelectorAll('#nav-list .nav-item')).find(
          (node) => node.dataset.view === desc.navView,
        );
        if (isElementFocusable(navBtn)) return navBtn;
      }

      return stage;
    }

    function restoreFocus() {
      const target = resolveTriggerElement();
      triggerDescriptor = null;
      triggerElement = null;
      if (target && typeof target.focus === 'function') {
        target.focus();
      }
    }

    function clearTrigger() {
      triggerDescriptor = null;
      triggerElement = null;
    }

    return {
      captureTrigger,
      clearTrigger,
      focusInitial,
      isModalOpen: isModalMode,
      restoreFocus,
      syncModalState: syncState,
      syncState,
    };
  }

  function createInspectorFocusController() {
    const controller = createOverlayFocusController({
      mode: 'modal',
      getPanel: () => document.getElementById('inspector'),
      getBackgroundContainers: () =>
        [
          document.getElementById('skip-to-main'),
          document.querySelector('.nav-rail'),
          document.querySelector('.topbar'),
          document.getElementById('main-stage'),
        ].filter(Boolean),
      isOpen: () => Boolean(state.inspector && state.token),
      isModalActive: () => MOBILE_INSPECTOR_MQ.matches,
      getInitialFocus: () => {
        const bodyEl = document.getElementById('inspector-body');
        const closeBtn = document.getElementById('inspector-close-btn');
        const primaryInput = bodyEl
          ? Array.from(bodyEl.querySelectorAll('[data-inspector-primary="true"]')).find(isElementFocusable)
          : null;
        const firstInput = bodyEl
          ? Array.from(bodyEl.querySelectorAll(INSPECTOR_INITIAL_INPUT_SELECTOR)).find(isElementFocusable)
          : null;
        return primaryInput || firstInput || (isElementFocusable(closeBtn) ? closeBtn : null);
      },
      onSyncState: ({ panel, modal }) => {
        const scrim = document.getElementById('drawer-scrim');
        if (panel) {
          if (modal) {
            panel.setAttribute('role', 'dialog');
            panel.setAttribute('aria-modal', 'true');
            panel.setAttribute('aria-labelledby', 'inspector-title');
            panel.removeAttribute('aria-label');
          } else {
            panel.removeAttribute('role');
            panel.removeAttribute('aria-modal');
            panel.removeAttribute('aria-labelledby');
            panel.setAttribute('aria-label', '详情检查器');
          }
        }
        if (scrim) {
          scrim.classList.toggle('hidden', !modal);
        }
      },
      resolveTrigger: (desc) => {
        const stage = document.getElementById('main-stage');
        if (!stage || !desc) return null;
        if (desc.itemKind === 'course' && desc.itemId) {
          const candidates = Array.from(stage.querySelectorAll('[data-course-id]')).filter(
            (node) => node.dataset.courseId === desc.itemId,
          );
          const exact = candidates.find((node) => {
            if (desc.shiftDate && node.dataset.shiftDate === desc.shiftDate) return true;
            if (desc.day && desc.start && node.dataset.day === desc.day && node.dataset.start === desc.start) return true;
            return false;
          });
          const match = exact || candidates[0];
          if (match) {
            if (isElementFocusable(match)) return match;
            const nestedBtn = match.querySelector('button:not([disabled])');
            if (isElementFocusable(nestedBtn)) return nestedBtn;
          }
        }
        if (desc.itemKind === 'task' && desc.itemId) {
          const match = Array.from(stage.querySelectorAll('[data-task-id]')).find(
            (node) => node.dataset.taskId === desc.itemId,
          );
          if (match) {
            if (isElementFocusable(match)) return match;
            const nestedBtn = match.querySelector('button:not([disabled])');
            if (isElementFocusable(nestedBtn)) return nestedBtn;
          }
        }
        if (desc.itemKind === 'event' && desc.itemId) {
          const match =
            Array.from(stage.querySelectorAll('[data-event-id]')).find((node) => node.dataset.eventId === desc.itemId) ||
            Array.from(stage.querySelectorAll('[data-cluster-ids]')).find((node) =>
              String(node.dataset.clusterIds || '')
                .split(',')
                .includes(desc.itemId),
            );
          if (match) {
            if (isElementFocusable(match)) return match;
            const nestedBtn = match.querySelector('button:not([disabled])');
            if (isElementFocusable(nestedBtn)) return nestedBtn;
          }
        }
        if (desc.itemKind === 'course' && desc.itemId) {
          const clusterAnchor = Array.from(stage.querySelectorAll('[data-cluster-ids]')).find((node) =>
            String(node.dataset.clusterIds || '')
              .split(',')
              .includes(desc.itemId),
          );
          if (clusterAnchor && isElementFocusable(clusterAnchor)) return clusterAnchor;
        }
        return null;
      },
    });

    function bindViewportListener() {
      const onViewportChange = () => controller.syncState();
      if (typeof MOBILE_INSPECTOR_MQ.addEventListener === 'function') {
        MOBILE_INSPECTOR_MQ.addEventListener('change', onViewportChange);
      } else if (typeof MOBILE_INSPECTOR_MQ.addListener === 'function') {
        MOBILE_INSPECTOR_MQ.addListener(onViewportChange);
      }
    }

    return Object.assign({}, controller, { bindViewportListener });
  }

  const shortcutHelpFocus = createOverlayFocusController({
    mode: 'modal',
    getPanel: () => document.getElementById('shortcut-help-modal'),
    getBackgroundContainers: () =>
      [document.getElementById('app-shell'), document.getElementById('gate-view')].filter(Boolean),
    isOpen: () => Boolean(state.shortcutHelpOpen),
    getInitialFocus: (panel) => panel.querySelector('[data-overlay-initial="true"]'),
  });

  const commandPaletteFocus = createOverlayFocusController({
    mode: 'modal',
    getPanel: () => document.getElementById('command-palette-modal'),
    getBackgroundContainers: () =>
      [document.getElementById('app-shell'), document.getElementById('gate-view')].filter(Boolean),
    isOpen: () => Boolean(state.commandPalette),
    getInitialFocus: (panel) => panel.querySelector('[data-overlay-initial="true"]'),
  });

  const slotPickerFocus = createOverlayFocusController({
    mode: 'modal',
    getPanel: () => document.getElementById('slot-picker-modal'),
    getBackgroundContainers: () =>
      [document.getElementById('app-shell'), document.getElementById('gate-view')].filter(Boolean),
    isOpen: () => Boolean(state.slotPickerModal),
    getInitialFocus: (panel) => panel.querySelector('[data-overlay-initial="true"]'),
  });

  const confirmDialogFocus = createOverlayFocusController({
    mode: 'modal',
    getPanel: () => document.getElementById('confirm-dialog-modal'),
    getBackgroundContainers: () =>
      [document.getElementById('app-shell'), document.getElementById('gate-view')].filter(Boolean),
    isOpen: () => Boolean(state.confirmDialog),
    getInitialFocus: (panel) => panel.querySelector('[data-overlay-initial="true"]'),
  });

  function openConfirmDialog({
    title,
    message,
    confirmLabel = '确认',
    cancelLabel = '取消',
    danger = false,
    onConfirm,
  }) {
    confirmDialogFocus.captureTrigger();
    state.confirmDialog = {
      title,
      message,
      confirmLabel,
      cancelLabel,
      danger: Boolean(danger),
      onConfirm,
      submitting: false,
    };
    renderConfirmDialog();
    confirmDialogFocus.syncState();
    confirmDialogFocus.focusInitial();
  }

  function closeConfirmDialog({ restoreFocus = false } = {}) {
    const wasOpen = Boolean(state.confirmDialog);
    if (!wasOpen) return;
    state.confirmDialog = null;
    const modal = document.getElementById('confirm-dialog-modal');
    if (modal) {
      modal.classList.add('hidden');
      modal.replaceChildren();
    }
    confirmDialogFocus.syncState();
    if (restoreFocus) confirmDialogFocus.restoreFocus();
    else confirmDialogFocus.clearTrigger();
  }

  function renderConfirmDialog() {
    const modal = document.getElementById('confirm-dialog-modal');
    if (!modal) return;
    if (!state.confirmDialog) {
      modal.classList.add('hidden');
      modal.replaceChildren();
      return;
    }
    const { title, message, confirmLabel, cancelLabel, danger, onConfirm, submitting } = state.confirmDialog;
    const card = el(
      'div',
      { className: 'confirm-dialog-card' },
      el(
        'div',
        { className: 'modal-header' },
        el('h2', { id: 'confirm-dialog-title', className: 'title-md', text: title }),
        el(
          'button',
          {
            type: 'button',
            className: 'icon-btn',
            'aria-label': '关闭确认框',
            disabled: submitting,
            onClick: () => closeConfirmDialog({ restoreFocus: true }),
          },
          icon('close', 'ic-18'),
        ),
      ),
      message ? el('p', { className: 'body-md text-muted confirm-dialog-body', text: message }) : null,
      el(
        'div',
        { className: 'confirm-dialog-actions' },
        el('button', {
          id: 'confirm-dialog-cancel-btn',
          type: 'button',
          className: 'btn btn-soft btn-pill',
          dataset: { overlayInitial: 'true', confirmAction: 'cancel' },
          disabled: submitting,
          text: cancelLabel,
          onClick: () => closeConfirmDialog({ restoreFocus: true }),
        }),
        el('button', {
          id: 'confirm-dialog-confirm-btn',
          type: 'button',
          className: `btn ${danger ? 'btn-danger-solid' : 'btn-primary'} btn-pill`,
          dataset: { confirmAction: 'confirm' },
          disabled: submitting,
          text: submitting ? '处理中…' : confirmLabel,
          onClick: async () => {
            if (!state.confirmDialog || state.confirmDialog.submitting) return;
            state.confirmDialog.submitting = true;
            renderConfirmDialog();
            try {
              if (typeof onConfirm === 'function') {
                await onConfirm();
              }
            } finally {
              closeConfirmDialog({ restoreFocus: false });
            }
          },
        }),
      ),
    );
    modal.replaceChildren(card);
    modal.classList.remove('hidden');
    modal.onclick = (e) => {
      if (e.target === modal && state.confirmDialog && !state.confirmDialog.submitting) {
        closeConfirmDialog({ restoreFocus: true });
      }
    };
  }

  const cancelledModalFocus = createOverlayFocusController({
    mode: 'modal',
    getPanel: () => document.getElementById('cancelled-recovery-modal'),
    getBackgroundContainers: () =>
      [document.getElementById('app-shell'), document.getElementById('gate-view')].filter(Boolean),
    isOpen: () => Boolean(state.cancelledModal && state.view === 'timetable'),
    getInitialFocus: (panel) => panel.querySelector('[data-overlay-initial="true"]'),
    resolveTrigger: (desc) => {
      const stage = document.getElementById('main-stage');
      if (!stage) return null;
      if (desc && desc.itemKind === 'course' && desc.itemId) {
        const candidates = Array.from(
          stage.querySelectorAll('[data-course-id], [data-cancelled-course-id]'),
        ).filter(
          (node) =>
            node.dataset.courseId === desc.itemId ||
            node.dataset.cancelledCourseId === desc.itemId,
        );
        const exact = candidates.find(
          (node) =>
            desc.day &&
            desc.start &&
            node.dataset.day === desc.day &&
            node.dataset.start === desc.start,
        );
        const match = exact || candidates[0];
        if (match && isElementFocusable(match)) return match;
      }
      const stripBtn = stage.querySelector('.tt-cancelled-strip button');
      if (isElementFocusable(stripBtn)) return stripBtn;
      return null;
    },
  });

  const weekPopoverFocus = createOverlayFocusController({
    mode: 'popover',
    getPanel: () => document.querySelector('#topbar-left .week-jump-popover'),
    isOpen: () => Boolean(state.weekPopoverOpen),
    getInitialFocus: (panel) =>
      panel.querySelector('.week-jump-btn.is-active') || panel.querySelector('.week-scrubber-track'),
    resolveTrigger: () => document.querySelector('#topbar-left .week-label-btn'),
  });

  const createMenuFocus = createOverlayFocusController({
    mode: 'popover',
    getPanel: () => document.getElementById('primary-create-menu'),
    isOpen: () => Boolean(state.createMenuOpen),
    getInitialFocus: (panel) => panel.querySelector('[data-overlay-initial="true"]'),
    resolveTrigger: () => document.getElementById('primary-create-menu-btn'),
  });

  const inspectorFocus = createInspectorFocusController();

  function isAnyBlockingModalOpen() {
    return inspectorFocus.isModalOpen() || cancelledModalFocus.isModalOpen();
  }

  // direct grid creation entry uses defaultKind = null so the timetable filter decides the kind
  function openCourseInspector(course, contextWeek = state.currentWeek, defaultKind = null, slotDefaults = null, options = {}) {
    if (!options.force && state.inspector && state.inspector.kind === 'course' && course && state.inspector.id === course.id) {
      const sem = getCourseSemester(state.inspector.draft);
      const totalWeeks = (sem && sem.totalWeeks) || 20;
      const resolvedWeek = Math.min(Math.max(Number(contextWeek) || state.currentWeek || 1, 1), totalWeeks);
      if (state.inspector.contextWeek !== resolvedWeek) {
        state.inspector.contextWeek = resolvedWeek;
        state.inspector.showRescheduleForm = false;
        state.inspector.rescheduleDraft = null;
        renderInspector();
      }
      return;
    }
    if (!options.force && isInspectorDirty()) {
      requestInspectorAction({
        label: '切换课程',
        run: () => openCourseInspector(course, contextWeek, defaultKind, slotDefaults, Object.assign({}, options, { force: true })),
      });
      return;
    }
    inspectorFocus.captureTrigger({ itemKind: 'course', itemId: course ? course.id : null });
    const sem = getCourseSemester(course);
    const totalWeeks = (sem && sem.totalWeeks) || 20;
    const resolvedWeek = Math.min(Math.max(Number(contextWeek) || state.currentWeek || 1, 1), totalWeeks);
    const resolvedKind =
      defaultKind ||
      (state.timetableFilter === 'NORMAL' || state.timetableFilter === 'EXAM' || state.timetableFilter === 'SHIFT'
        ? state.timetableFilter
        : 'NORMAL');
    const slotDay =
      slotDefaults && Number(slotDefaults.dayOfWeek) >= 1 && Number(slotDefaults.dayOfWeek) <= 7
        ? Number(slotDefaults.dayOfWeek)
        : isoDayOfWeek(new Date());
    const slotStart =
      slotDefaults && Number(slotDefaults.startPeriod) >= 1 && Number(slotDefaults.startPeriod) <= 12
        ? Number(slotDefaults.startPeriod)
        : 1;
    const slotEnd =
      slotDefaults && Number(slotDefaults.endPeriod) >= 1 && Number(slotDefaults.endPeriod) <= 12
        ? Math.max(slotStart, Number(slotDefaults.endPeriod))
        : slotDefaults && slotDefaults.startPeriod
          ? slotStart
          : 2;

    const hasSlotPeriod = Boolean(slotDefaults && (slotDefaults.startPeriod != null || slotDefaults.endPeriod != null));
    const base = course
      ? JSON.parse(JSON.stringify(course))
      : {
          id: uuid(),
          semesterId: sem ? sem.id : 'default',
          name: resolvedKind === 'SHIFT' ? '排班' : '',
          teacher: '',
          room: '',
          dayOfWeek: slotDay,
          startPeriod: slotStart,
          endPeriod: slotEnd,
          weeks: defaultWeeksForKind(resolvedKind, resolvedWeek, totalWeeks),
          colorIndex: resolvedKind === 'SHIFT' ? 5 : resolvedKind === 'EXAM' ? 6 : 1,
          remindMinutes: null,
          remindMinutesList: [15],
          remindPersistent: false,
          kind: resolvedKind,
          startTime: resolvedKind === 'SHIFT' && !hasSlotPeriod ? '14:30' : null,
          endTime: resolvedKind === 'SHIFT' && !hasSlotPeriod ? '17:30' : null,
          note: '',
          source: 'MANUAL',
          updatedAt: 0,
        };

    base.remindMinutesList = normalizeRemindList(base);
    const baseline = JSON.stringify(normalizeDraftForCompare('course', base));

    state.inspector = {
      kind: 'course',
      id: course ? course.id : null,
      contextWeek: resolvedWeek,
      draft: base,
      baseline,
      remoteBaseline: course ? baseline : null,
      pendingAction: null,
      remoteNotice: null,
      contextNotice: options.contextNotice || null,
      subtaskDraftText: '',
      shouldFocusPrimary: true,
      errors: {},
      weeksTouched: Boolean(course),
      customTimeEnabled: Boolean(base.startTime || base.endTime || base.kind === 'SHIFT' || base.kind === 'EXAM'),
      showRescheduleForm: false,
      rescheduleDraft: null,
      submitting: false,
      confirmDelete: false,
    };
    renderInspector({ focusInitial: true });
    renderMainStage();
  }

  function createBlankTask(overrides = {}) {
    return Object.assign(
      {
        id: uuid(),
        title: '',
        note: '',
        listId: null,
        tags: [],
        priority: 0,
        startDate: null,
        due: null,
        dueHasTime: false,
        estimateMinutes: null,
        done: false,
        doneAt: null,
        dropped: false,
        parentId: null,
        repeat: null,
        remindMinutes: null,
        remindMinutesList: [],
        remindPersistent: false,
        courseId: null,
        dueBeforeNextClass: false,
        blockStart: null,
        blockMinutes: null,
        sortOrder: 0,
        source: 'MANUAL',
        extra: {},
        attachments: [],
        updatedAt: 0,
      },
      overrides,
    );
  }

  function buildTaskContextDefaults() {
    const defaults = {};
    if (state.view === 'tasks') {
      if (state.taskFilter === 'parcel') {
        defaults.source = 'PARCEL';
        defaults.extra = { code: '', place: '', company: '', windowStart: '10:00', windowEnd: '20:00' };
      } else if (state.taskFilter === 'exam') {
        defaults.extra = { kind: 'EXAM' };
      } else if (state.taskFilter === 'today') {
        defaults.due = formatDate(new Date());
        defaults.dueHasTime = false;
      }
      if (state.taskListFilter && state.taskLists.has(state.taskListFilter)) {
        defaults.listId = state.taskListFilter;
      }
    } else if (state.view === 'today') {
      defaults.due = formatDate(new Date());
      defaults.dueHasTime = false;
    }
    return defaults;
  }

  function openTaskInspector(task, asParcel = false, options = {}) {
    if (!options.force && state.inspector && state.inspector.kind === 'task' && task && state.inspector.id === task.id) {
      return;
    }
    if (!options.force && isInspectorDirty()) {
      requestInspectorAction({
        label: '切换任务',
        run: () => openTaskInspector(task, asParcel, Object.assign({}, options, { force: true })),
      });
      return;
    }
    inspectorFocus.captureTrigger({ itemKind: 'task', itemId: task ? task.id : null });
    const extraDefaults = options && options.defaults ? options.defaults : {};
    const parcelMode = Boolean(asParcel || extraDefaults.source === 'PARCEL');
    const mergedDefaults = Object.assign(
      {},
      parcelMode
        ? { source: 'PARCEL', extra: { code: '', place: '', company: '', windowStart: '10:00', windowEnd: '20:00' } }
        : {},
      extraDefaults,
    );
    if (parcelMode || extraDefaults.extra) {
      mergedDefaults.extra = Object.assign(
        {},
        parcelMode ? { code: '', place: '', company: '', windowStart: '10:00', windowEnd: '20:00' } : {},
        extraDefaults.extra || {},
      );
    }
    const base = task
      ? JSON.parse(JSON.stringify(task))
      : createBlankTask(mergedDefaults);
    base.remindMinutesList = normalizeRemindList(base);
    if (!base.extra) base.extra = {};
    const baseline = JSON.stringify(normalizeDraftForCompare('task', base));

    state.inspector = {
      kind: 'task',
      id: task ? task.id : null,
      draft: base,
      baseline,
      remoteBaseline: task ? baseline : null,
      pendingAction: null,
      remoteNotice: null,
      subtaskDraftText: '',
      draftSubtasks: [],
      titleEdited: Boolean(task && task.title && task.title.trim()),
      shouldFocusPrimary: true,
      errors: {},
      submitting: false,
      confirmDelete: false,
    };
    renderInspector({ focusInitial: true });
    renderMainStage();
  }

  function openEventInspector(event, options = {}) {
    if (!options.force && state.inspector && state.inspector.kind === 'event' && event && state.inspector.id === event.id) {
      return;
    }
    if (!options.force && isInspectorDirty()) {
      requestInspectorAction({
        label: '切换日程',
        run: () => openEventInspector(event, Object.assign({}, options, { force: true })),
      });
      return;
    }
    inspectorFocus.captureTrigger({ itemKind: 'event', itemId: event ? event.id : null });
    const now = new Date();
    const defaultStart = formatLocalDateTime(new Date(now.getFullYear(), now.getMonth(), now.getDate(), 9, 0));
    const defaultEnd = formatLocalDateTime(new Date(now.getFullYear(), now.getMonth(), now.getDate(), 10, 0));
    const base = event
      ? JSON.parse(JSON.stringify(event))
      : {
          id: uuid(),
          title: '',
          start: defaultStart,
          end: defaultEnd,
          allDay: false,
          location: '',
          note: '',
          colorIndex: 4,
          category: '',
          remindMinutes: null,
          remindMinutesList: [],
          recurrence: null,
          kind: 'NORMAL',
          source: 'MANUAL',
          updatedAt: 0,
          deletedAt: null,
          userId: null,
        };
    base.remindMinutesList = normalizeRemindList(base);
    if (base.colorIndex == null) base.colorIndex = 4;
    if (!base.kind) base.kind = 'NORMAL';
    if (!base.source) base.source = 'MANUAL';
    const baseline = JSON.stringify(normalizeDraftForCompare('event', base));

    state.inspector = {
      kind: 'event',
      id: event ? event.id : null,
      draft: base,
      baseline,
      remoteBaseline: event ? baseline : null,
      pendingAction: null,
      remoteNotice: null,
      shouldFocusPrimary: true,
      errors: {},
      submitting: false,
      confirmDelete: false,
    };
    renderInspector({ focusInitial: true });
    renderMainStage();
  }

  function applyFieldError(controlEl, errorEl, message) {
    if (controlEl) {
      controlEl.classList.add('is-invalid');
      controlEl.setAttribute('aria-invalid', 'true');
      if (errorEl && errorEl.id) controlEl.setAttribute('aria-describedby', errorEl.id);
    }
    if (errorEl) {
      errorEl.textContent = message;
      errorEl.classList.remove('hidden');
    }
  }

  function clearFieldError(controlEl, errorEl) {
    if (controlEl) {
      controlEl.classList.remove('is-invalid');
      controlEl.removeAttribute('aria-invalid');
      controlEl.removeAttribute('aria-describedby');
    }
    if (errorEl) {
      errorEl.textContent = '';
      errorEl.classList.add('hidden');
    }
  }

  function syncInspectorActionButtons(inspector) {
    if (!inspector || state.inspector !== inspector) return;
    const panel = document.getElementById('inspector');
    if (!panel) return;
    const disabled = Boolean(inspector.submitting);
    panel.querySelectorAll('[data-inspector-action]').forEach((btn) => {
      btn.disabled = disabled;
    });
  }

  async function runInspectorSubmit(taskFn) {
    const inspector = state.inspector;
    if (!inspector || inspector.submitting) return false;
    inspector.submitting = true;
    syncInspectorActionButtons(inspector);
    try {
      const ok = await taskFn();
      if (ok && state.inspector === inspector) {
        closeInspector(true, true);
      }
      return ok;
    } finally {
      inspector.submitting = false;
      syncInspectorActionButtons(inspector);
    }
  }

  function openSubscribedEventInspector(subEv) {
    if (!subEv) return;
    if (isInspectorDirty()) {
      requestInspectorAction({
        label: '查看订阅日程',
        run: () => openSubscribedEventInspector(subEv),
      });
      return;
    }
    inspectorFocus.captureTrigger({ itemKind: 'subscribed', itemId: subEv.id });
    state.inspector = {
      kind: 'subscribed',
      id: subEv.id,
      draft: subEv,
      baseline: '{}',
      remoteBaseline: '{}',
      pendingAction: null,
      remoteNotice: null,
      subtaskDraftText: '',
      draftSubtasks: [],
    };
    const panel = document.getElementById('inspector');
    const titleEl = document.getElementById('inspector-title');
    const bodyEl = document.getElementById('inspector-body');
    const footerEl = document.getElementById('inspector-footer');
    if (titleEl) titleEl.textContent = subEv.title || '(无标题)';
    if (bodyEl) {
      const timeText = subEv.allDay
        ? `${subEv.date} · 全天`
        : `${subEv.date} ${subEv.startTime || ''}${subEv.endTime ? `–${subEv.endTime}` : ''}`;
      const rows = [
        el('div', { className: 'field-group' }, el('span', { className: 'label-md text-muted', text: '来源' }), el('div', { className: 'body-md', text: `${subEv.subscriptionTitle || '日历订阅'}（只读）` })),
        el('div', { className: 'field-group' }, el('span', { className: 'label-md text-muted', text: '时间' }), el('div', { className: 'body-md tabular', text: timeText })),
      ];
      if (subEv.location) {
        rows.push(el('div', { className: 'field-group' }, el('span', { className: 'label-md text-muted', text: '地点' }), el('div', { className: 'body-md', text: subEv.location })));
      }
      if (subEv.note) {
        rows.push(el('div', { className: 'field-group' }, el('span', { className: 'label-md text-muted', text: '备注' }), el('div', { className: 'body-md', text: subEv.note })));
      }
      bodyEl.replaceChildren(...rows);
    }
    if (footerEl) {
      footerEl.replaceChildren(
        el('span', { className: 'label-md text-muted', text: '订阅日程为只读，无法在此编辑' }),
        el('button', { type: 'button', className: 'btn btn-tonal btn-pill', text: '关闭', onClick: () => closeInspector(true, true) }),
      );
    }
    if (panel) panel.classList.remove('hidden');
    inspectorFocus.syncModalState();
  }

  function closeInspector(rerender = true, force = false) {
    if (!state.inspector) {
      document.getElementById('inspector').classList.add('hidden');
      renderInspectorBanners();
      inspectorFocus.syncModalState();
      return;
    }
    if (!force && isInspectorDirty()) {
      requestInspectorAction({
        label: '关闭检查器',
        run: () => closeInspector(true, true),
      });
      return;
    }
    state.inspector = null;
    const formEl = document.getElementById('inspector-form');
    if (formEl) formEl.onsubmit = null;
    document.getElementById('inspector').classList.add('hidden');
    renderInspectorBanners();
    inspectorFocus.syncModalState();
    if (rerender) renderMainStage();
    if (rerender) inspectorFocus.restoreFocus();
    else inspectorFocus.clearTrigger();
  }

  function renderInspector(options = {}) {
    const panel = document.getElementById('inspector');
    const formEl = document.getElementById('inspector-form');
    const titleEl = document.getElementById('inspector-title');
    const bodyEl = document.getElementById('inspector-body');
    const footerEl = document.getElementById('inspector-footer');

    if (!state.inspector) {
      if (formEl) formEl.onsubmit = null;
      panel.classList.add('hidden');
      inspectorFocus.syncModalState();
      renderInspectorBanners();
      return;
    }

    const prevActive = panel.contains(document.activeElement) ? document.activeElement : null;
    const prevActiveFocusKey = prevActive && prevActive.dataset ? prevActive.dataset.focusKey || null : null;
    const prevActiveId = prevActive && prevActive.id ? prevActive.id : null;
    const prevActiveLabelledBy = prevActive ? prevActive.getAttribute('aria-labelledby') : null;
    const wasFocusedInsideInspector = Boolean(prevActive);
    const explicitFocusKey = options && options.focusKey ? String(options.focusKey) : null;
    const prevBodyScrollTop = bodyEl.scrollTop;
    panel.classList.remove('hidden');
    renderInspectorBanners();
    bodyEl.replaceChildren();
    footerEl.replaceChildren();

    if (state.inspector.kind === 'course') {
      renderCourseInspectorContent(titleEl, bodyEl, footerEl, formEl);
    } else if (state.inspector.kind === 'event') {
      renderEventInspectorContent(titleEl, bodyEl, footerEl, formEl);
    } else {
      renderTaskInspectorContent(titleEl, bodyEl, footerEl, formEl);
    }

    bodyEl.scrollTop = prevBodyScrollTop;

    const shouldFocusPrimary = Boolean(state.inspector.shouldFocusPrimary || options.focusInitial);
    state.inspector.shouldFocusPrimary = false;

    if (shouldFocusPrimary) {
      inspectorFocus.focusInitial();
    } else if (explicitFocusKey || (wasFocusedInsideInspector && !panel.contains(document.activeElement))) {
      const byId = prevActiveId ? document.getElementById(prevActiveId) : null;
      const sameControl =
        findElementByFocusKey(panel, explicitFocusKey) ||
        findElementByFocusKey(panel, prevActiveFocusKey) ||
        (byId && panel.contains(byId) && isElementFocusable(byId) ? byId : null) ||
        (prevActiveLabelledBy &&
          Array.from(panel.querySelectorAll('[aria-labelledby]')).find(
            (node) => node.getAttribute('aria-labelledby') === prevActiveLabelledBy && isElementFocusable(node),
          )) ||
        null;
      if (sameControl) {
        restoreElementFocus(sameControl, { preventScroll: true });
      } else {
        inspectorFocus.focusInitial();
      }
    }

    inspectorFocus.syncModalState();
  }

  function renderCourseInspectorContent(titleEl, bodyEl, footerEl, formEl) {
    const isNew = !state.inspector.id;
    const d = state.inspector.draft;
    const errors = state.inspector.errors || {};
    const sem = getCourseSemester(d);
    const totalWeeks = (sem && sem.totalWeeks) || 20;

    titleEl.textContent = isNew ? '新建课程 / 排班' : '课程详情 / 快捷编辑';

    const nameErrorEl = el('p', {
      id: 'inspector-course-name-error',
      className: `field-error${errors.name ? '' : ' hidden'}`,
      role: 'alert',
      text: errors.name || '',
    });
    const nameInput = el('input', {
      id: 'inspector-course-name',
      className: `tonal-input${errors.name ? ' is-invalid' : ''}`,
      type: 'text',
      placeholder: '课程、考试或排班名称',
      value: d.name || '',
      dataset: { inspectorPrimary: 'true' },
      'aria-invalid': errors.name ? 'true' : null,
      'aria-describedby': errors.name ? 'inspector-course-name-error' : null,
      onInput: (e) => {
        d.name = e.target.value;
        if (state.inspector && state.inspector.errors && state.inspector.errors.name && e.target.value.trim()) {
          delete state.inspector.errors.name;
          clearFieldError(nameInput, nameErrorEl);
        }
      },
    });

    // Basic fields tray
    bodyEl.appendChild(
      el(
        'div',
        { className: 'tonal-tray' },
        renderLabeledField(
          'inspector-course-name',
          '名称',
          nameInput,
          nameErrorEl,
        ),
        el(
          'div',
          { className: 'field-row' },
          renderLabeledField(
            'inspector-course-room',
            '地点',
            el('input', {
              className: 'tonal-input',
              type: 'text',
              placeholder: '教室 / 岗位',
              value: d.room || '',
              onInput: (e) => { d.room = e.target.value; },
            }),
          ),
          renderLabeledField(
            'inspector-course-teacher',
            '教师 / 备注人',
            el('input', {
              className: 'tonal-input',
              type: 'text',
              placeholder: '可选',
              value: d.teacher || '',
              onInput: (e) => { d.teacher = e.target.value; },
            }),
          ),
        ),
      ),
    );

    // Kind segmented
    bodyEl.appendChild(
      el(
        'div',
        { className: 'field' },
        el('span', { className: 'label-md text-muted', text: '日程类型' }),
        renderSegmentedControl({
          ariaLabel: '日程类型',
          layout: 'grid-3',
          focusKeyPrefix: 'inspector-course-kind',
          options: [
            ['NORMAL', '课程'],
            ['EXAM', '考试'],
            ['SHIFT', '勤工'],
          ],
          activeValue: d.kind,
          onSelect: (val) => {
            d.kind = val;
            if (isNew && !state.inspector.weeksTouched) {
              d.weeks = defaultWeeksForKind(val, state.inspector.contextWeek || state.currentWeek, totalWeeks);
            }
            if (val === 'EXAM' || val === 'SHIFT') {
              state.inspector.customTimeEnabled = true;
            }
            renderInspector();
          },
        }),
      ),
    );

    // Day & Periods
    let endSelect;
    const startSelect = el(
      'select',
      {
        className: 'tonal-select tabular',
        onChange: (e) => {
          d.startPeriod = Number(e.target.value);
          if (d.endPeriod < d.startPeriod) {
            d.endPeriod = d.startPeriod;
            endSelect.value = String(d.endPeriod);
          }
        },
      },
      Array.from({ length: 12 }, (_, i) => i + 1).map((p) =>
        el('option', { value: String(p), selected: d.startPeriod === p, text: `第 ${p} 节` }),
      ),
    );

    endSelect = el(
      'select',
      {
        className: 'tonal-select tabular',
        onChange: (e) => {
          const nextEnd = Number(e.target.value);
          if (nextEnd < d.startPeriod) {
            d.endPeriod = d.startPeriod;
            endSelect.value = String(d.endPeriod);
          } else {
            d.endPeriod = nextEnd;
          }
        },
      },
      Array.from({ length: 12 }, (_, i) => i + 1).map((p) =>
        el('option', { value: String(p), selected: d.endPeriod === p, text: `第 ${p} 节` }),
      ),
    );

    const showCustomTimeSection = d.kind === 'SHIFT' || d.kind === 'EXAM' || Boolean(d.startTime) || Boolean(d.endTime);
    const customTimeStartInput = el('input', {
      className: 'tonal-input tabular',
      type: 'time',
      value: (d.startTime || '').slice(0, 5),
      onChange: (e) => { d.startTime = e.target.value || null; },
    });
    const customTimeEndInput = el('input', {
      className: 'tonal-input tabular',
      type: 'time',
      value: (d.endTime || '').slice(0, 5),
      onChange: (e) => { d.endTime = e.target.value || null; },
    });
    const customTimeInputsRow = el(
      'div',
      { className: `field-row${state.inspector.customTimeEnabled ? '' : ' hidden'}` },
      renderLabeledField('inspector-course-start-time', '自定义开始时间', customTimeStartInput),
      renderLabeledField('inspector-course-end-time', '自定义结束时间', customTimeEndInput),
    );

    const timeTray = el(
      'div',
      { className: 'tonal-tray' },
      el(
        'div',
        { className: 'field-row-3' },
        renderLabeledField(
          'inspector-course-day',
          '星期',
          el(
            'select',
            {
              className: 'tonal-select',
              onChange: (e) => { d.dayOfWeek = Number(e.target.value); },
            },
            [1, 2, 3, 4, 5, 6, 7].map((day) =>
              el('option', { value: String(day), selected: d.dayOfWeek === day, text: DAY_NAMES[day] }),
            ),
          ),
        ),
        renderLabeledField('inspector-course-start-period', '起始节', startSelect),
        renderLabeledField('inspector-course-end-period', '结束节', endSelect),
      ),
    );

    if (showCustomTimeSection) {
      const toggleBtn = el(
        'button',
        {
          type: 'button',
          role: 'switch',
          'aria-checked': String(Boolean(state.inspector.customTimeEnabled)),
          'aria-label': '自定义起止时间',
          className: 'switch-btn',
          onClick: () => {
            const next = !state.inspector.customTimeEnabled;
            state.inspector.customTimeEnabled = next;
            toggleBtn.setAttribute('aria-checked', String(next));
            customTimeInputsRow.classList.toggle('hidden', !next);
            if (!next) {
              d.startTime = null;
              d.endTime = null;
              customTimeStartInput.value = '';
              customTimeEndInput.value = '';
            }
          },
        },
        el('span', { className: 'switch-knob' }),
      );
      timeTray.appendChild(
        el(
          'div',
          { className: 'custom-time-toggle' },
          el('span', { className: 'label-md text-muted', text: '自定义起止时间' }),
          toggleBtn,
        ),
      );
      timeTray.appendChild(customTimeInputsRow);
    }

    bodyEl.appendChild(timeTray);

    // Continuous Week Range Track + Borderless Preset Strip
    const weekSet = new Set(d.weeks || []);
    const weekErrorEl = el('p', {
      id: 'inspector-course-weeks-error',
      className: `field-error${errors.weeks ? '' : ' hidden'}`,
      role: 'alert',
      text: errors.weeks || '',
    });
    const ctxWeek = Math.min(Math.max(Number(state.inspector.contextWeek || state.currentWeek) || 1, 1), totalWeeks);
    const halfWeek = Math.ceil(totalWeeks / 2);

    const weekCountLabel = el('span', { className: 'label-md text-muted tabular', text: `已选 ${weekSet.size} 周` });
    const allWeeks = Array.from({ length: totalWeeks }, (_, i) => i + 1);
    const weekPresets = [
      { label: '全周', weeks: allWeeks },
      { label: '单周', weeks: allWeeks.filter((w) => w % 2 === 1) },
      { label: '双周', weeks: allWeeks.filter((w) => w % 2 === 0) },
      { label: '前半学期', weeks: Array.from({ length: halfWeek }, (_, i) => i + 1) },
      {
        label: '后半学期',
        weeks: Array.from({ length: Math.max(0, totalWeeks - halfWeek) }, (_, i) => halfWeek + i + 1),
      },
      { label: '仅本周', weeks: [ctxWeek] },
      { label: '清空', weeks: [], destructive: true },
    ];

    let presetStrip;
    let wTrack;

    function syncWeeksModel() {
      d.weeks = Array.from(weekSet).sort((a, b) => a - b);
      state.inspector.weeksTouched = true;
      weekCountLabel.textContent = `已选 ${weekSet.size} 周`;
      if (presetStrip) presetStrip.sync();
      if (weekSet.size > 0) {
        if (state.inspector && state.inspector.errors) delete state.inspector.errors.weeks;
        if (wTrack) clearFieldError(wTrack.focusEl, weekErrorEl);
      }
    }

    presetStrip = renderInlinePresetStrip({
      ariaLabel: '周次预设',
      options: weekPresets,
      activePredicate: (opt) => !opt.destructive && setsEqual(weekSet, opt.weeks),
      onSelect: (opt) => {
        weekSet.clear();
        for (const w of opt.weeks) weekSet.add(w);
        syncWeeksModel();
        if (wTrack) wTrack.sync({ announce: true });
      },
    });

    wTrack = renderWeekRangeTrack({
      weekSet,
      totalWeeks,
      currentWeek: ctxWeek,
      isInvalid: Boolean(errors.weeks),
      errorId: 'inspector-course-weeks-error',
      labelledBy: 'inspector-course-weeks-label',
      onChange: () => {
        syncWeeksModel();
      },
    });

    const weekSection = el('div', { className: 'field' });
    weekSection.appendChild(
      el(
        'div',
        { className: 'week-picker-head' },
        el(
          'div',
          { className: 'week-picker-title-row' },
          el('span', { id: 'inspector-course-weeks-label', className: 'label-md text-muted', text: '上课周次' }),
          weekCountLabel,
        ),
        presetStrip.el,
      ),
    );
    weekSection.appendChild(wTrack.el);
    weekSection.appendChild(weekErrorEl);
    bodyEl.appendChild(weekSection);

    // 8 Botanical Color Dots
    bodyEl.appendChild(
      el(
        'div',
        { className: 'field' },
        el('span', { className: 'label-md text-muted', text: '植物色板' }),
        el(
          'div',
          { className: 'color-dots' },
          COLOR_NAMES.map((name, idx) =>
            renderToggleButton(
              {
                className: 'color-dot',
                dataset: { color: idx },
                focusKey: `inspector-course-color-${idx}`,
                'aria-label': name,
                title: name,
                onClick: () => {
                  d.colorIndex = idx;
                  renderInspector();
                },
              },
              ((d.colorIndex || 0) % 8) === idx,
            ),
          ),
        ),
      ),
    );

    // Reminders & Persistent Toggle (Borderless FlatOptionRow)
    const remSet = new Set(d.remindMinutesList || []);
    bodyEl.appendChild(
      el(
        'div',
        { className: 'field' },
        el('span', { className: 'label-md text-muted', text: '课前提醒' }),
        renderFlatOptionGroup({
          ariaLabel: '课前提醒',
          focusKeyPrefix: 'inspector-course-remind',
          options: REMIND_PRESETS.map((min) => ({ value: min, label: `课前 ${min} 分钟` })),
          isSelected: (min) => remSet.has(min),
          onToggle: (min) => {
            if (remSet.has(min)) remSet.delete(min);
            else remSet.add(min);
            d.remindMinutesList = Array.from(remSet).sort((a, b) => a - b);
            d.remindMinutes = d.remindMinutesList[0] ?? null;
            renderInspector();
          },
        }),
      ),
    );

    bodyEl.appendChild(
      renderSwitchRow(
        '持续提醒',
        '响铃直到手动确认或稍后提醒',
        Boolean(d.remindPersistent),
        (next) => {
          d.remindPersistent = next;
          renderInspector();
        },
        'inspector-course-remind-persistent',
      ),
    );

    // Note
    bodyEl.appendChild(
      renderLabeledField(
        'inspector-course-note',
        '备注',
        el('textarea', {
          className: 'tonal-textarea tonal-input-flat',
          placeholder: '补充课程要求、教室变动说明…',
          value: d.note || '',
          onInput: (e) => { d.note = e.target.value; },
        }),
      ),
    );

    // Exception management section for saved courses
    if (!isNew) {
      const courseExceptions = Array.from(state.courseExceptions.values())
        .filter((ex) => ex.courseId === d.id)
        .sort((a, b) => (a.week || 0) - (b.week || 0));
      const existingCtxEx = courseExceptions.find((ex) => ex.week === ctxWeek) || null;

      const exSection = el('div', { className: 'tonal-tray exception-section' });
      exSection.appendChild(
        el(
          'div',
          { className: 'exception-head' },
          el('span', { className: 'label-md text-muted', text: '单周例外（停课 / 调课）' }),
          el('span', { className: 'label-md text-muted tabular', text: `第 ${ctxWeek} 周` }),
        ),
      );

      if (courseExceptions.length > 0) {
        const exListEl = el('div', { className: 'exception-list' });
        for (const ex of courseExceptions) {
          const isReschedule = ex.type === 'RESCHEDULE';
          const targetWeek = ex.newWeek != null ? ex.newWeek : ex.week;
          const targetDay = ex.newDayOfWeek || d.dayOfWeek;
          const targetStart = ex.newStartPeriod || d.startPeriod;
          const targetEnd = ex.newEndPeriod || d.endPeriod;
          const detailText = isReschedule
            ? `调至第 ${targetWeek} 周 ${DAY_NAMES[targetDay] || ''} ${targetStart}-${targetEnd}节${ex.newRoom ? ` · ${ex.newRoom}` : ''}`
            : '停课';
          exListEl.appendChild(
            el(
              'div',
              { className: 'exception-row' },
              el(
                'div',
                { className: 'exception-info' },
                el('span', { className: `badge${isReschedule ? ' badge--primary' : ' badge--danger'}`, text: `第 ${ex.week} 周` }),
                el('span', { className: 'body-md exception-desc', text: detailText }),
              ),
              el('button', {
                type: 'button',
                className: 'btn btn-soft btn-sm',
                text: '恢复',
                onClick: async () => {
                  const ok = await restoreCourseException(ex, { preserveInspector: true });
                  if (ok) renderInspector();
                },
              }),
            ),
          );
        }
        exSection.appendChild(exListEl);
      } else {
        exSection.appendChild(el('p', { className: 'label-md text-muted exception-empty', text: '暂无单周例外记录' }));
      }

      exSection.appendChild(
        el(
          'div',
          { className: 'exception-actions' },
          el('button', {
            type: 'button',
            className: 'btn btn-soft btn-sm',
            dataset: { focusKey: 'inspector-course-exception-cancel' },
            text: `第 ${ctxWeek} 周停课`,
            onClick: async () => {
              const prevSnap = existingCtxEx ? cloneRecord(existingCtxEx) : null;
              const ex = {
                id: existingCtxEx ? existingCtxEx.id : uuid(),
                courseId: d.id,
                week: ctxWeek,
                type: 'CANCEL',
                newWeek: null,
                newDayOfWeek: null,
                newStartPeriod: null,
                newEndPeriod: null,
                newRoom: null,
                updatedAt: existingCtxEx ? existingCtxEx.updatedAt || 0 : 0,
              };
              const wire = buildWireRecord('courseException', 'CourseException', ex);
              const ok = await pushWireRecords(
                [wire],
                null,
                { preserveInspector: true },
              );
              if (ok) {
                pushUndoableEntry({
                  message: `已添加第 ${ctxWeek} 周停课例外`,
                  undoMessage: `已撤销第 ${ctxWeek} 周停课例外`,
                  items: [
                    {
                      typeTag: 'courseException',
                      kindName: 'CourseException',
                      record: prevSnap
                        ? Object.assign({}, prevSnap, { updatedAt: wire.updatedAt, deletedAt: null })
                        : Object.assign({}, ex, { updatedAt: wire.updatedAt }),
                      tombstone: !prevSnap,
                    },
                  ],
                });
                state.inspector.showRescheduleForm = false;
                state.inspector.rescheduleDraft = null;
                renderInspector();
              }
            },
          }),
          el('button', {
            type: 'button',
            className: `btn btn-soft btn-sm${state.inspector.showRescheduleForm ? ' is-active' : ''}`,
            dataset: { focusKey: 'inspector-course-reschedule-toggle' },
            'aria-expanded': String(Boolean(state.inspector.showRescheduleForm)),
            'aria-controls': state.inspector.showRescheduleForm ? 'inspector-reschedule-form' : null,
            text: `第 ${ctxWeek} 周调课`,
            onClick: () => {
              state.inspector.showRescheduleForm = !state.inspector.showRescheduleForm;
              if (state.inspector.showRescheduleForm && !state.inspector.rescheduleDraft) {
                const init = existingCtxEx && existingCtxEx.type === 'RESCHEDULE' ? existingCtxEx : null;
                state.inspector.rescheduleDraft = {
                  newWeek: init && init.newWeek != null ? init.newWeek : ctxWeek,
                  newDayOfWeek: (init && init.newDayOfWeek) || d.dayOfWeek,
                  newStartPeriod: (init && init.newStartPeriod) || d.startPeriod,
                  newEndPeriod: Math.max((init && init.newStartPeriod) || d.startPeriod, (init && init.newEndPeriod) || d.endPeriod),
                  newRoom: (init && init.newRoom) || d.room || '',
                };
              }
              renderInspector();
            },
          }),
        ),
      );

      if (state.inspector.showRescheduleForm) {
        const rd = state.inspector.rescheduleDraft || {
          newWeek: ctxWeek,
          newDayOfWeek: d.dayOfWeek,
          newStartPeriod: d.startPeriod,
          newEndPeriod: d.endPeriod,
          newRoom: d.room || '',
        };
        state.inspector.rescheduleDraft = rd;

        let rdEndSelect;
        const rdStartSelect = el(
          'select',
          {
            className: 'tonal-select tabular',
            onChange: (e) => {
              rd.newStartPeriod = Number(e.target.value);
              if (rd.newEndPeriod < rd.newStartPeriod) {
                rd.newEndPeriod = rd.newStartPeriod;
                rdEndSelect.value = String(rd.newEndPeriod);
              }
            },
          },
          Array.from({ length: 12 }, (_, i) => i + 1).map((p) =>
            el('option', { value: String(p), selected: rd.newStartPeriod === p, text: `第 ${p} 节` }),
          ),
        );
        rdEndSelect = el(
          'select',
          {
            className: 'tonal-select tabular',
            onChange: (e) => {
              const nextEnd = Number(e.target.value);
              if (nextEnd < rd.newStartPeriod) {
                rd.newEndPeriod = rd.newStartPeriod;
                rdEndSelect.value = String(rd.newEndPeriod);
              } else {
                rd.newEndPeriod = nextEnd;
              }
            },
          },
          Array.from({ length: 12 }, (_, i) => i + 1).map((p) =>
            el('option', { value: String(p), selected: rd.newEndPeriod === p, text: `第 ${p} 节` }),
          ),
        );

        exSection.appendChild(
          el(
            'div',
            { id: 'inspector-reschedule-form', className: 'reschedule-form' },
            el(
              'div',
              { className: 'field-row' },
              renderLabeledField(
                'inspector-reschedule-week',
                '调至周次',
                el(
                  'select',
                  {
                    className: 'tonal-select tabular',
                    onChange: (e) => { rd.newWeek = Number(e.target.value); },
                  },
                  Array.from({ length: totalWeeks }, (_, i) => i + 1).map((w) =>
                    el('option', { value: String(w), selected: rd.newWeek === w, text: `第 ${w} 周` }),
                  ),
                ),
              ),
              renderLabeledField(
                'inspector-reschedule-day',
                '调至星期',
                el(
                  'select',
                  {
                    className: 'tonal-select',
                    onChange: (e) => { rd.newDayOfWeek = Number(e.target.value); },
                  },
                  [1, 2, 3, 4, 5, 6, 7].map((day) =>
                    el('option', { value: String(day), selected: rd.newDayOfWeek === day, text: DAY_NAMES[day] }),
                  ),
                ),
              ),
            ),
            el(
              'div',
              { className: 'field-row' },
              renderLabeledField('inspector-reschedule-start', '新起始节', rdStartSelect),
              renderLabeledField('inspector-reschedule-end', '新结束节', rdEndSelect),
            ),
            renderLabeledField(
              'inspector-reschedule-room',
              '新地点',
              el('input', {
                className: 'tonal-input',
                type: 'text',
                placeholder: '留空沿用原地点',
                value: rd.newRoom || '',
                onInput: (e) => { rd.newRoom = e.target.value; },
              }),
            ),
            el(
              'div',
              { className: 'exception-actions' },
              el('button', {
                type: 'button',
                className: 'btn btn-primary btn-sm',
                dataset: { focusKey: 'inspector-course-reschedule-confirm' },
                text: '确认调课',
                onClick: async () => {
                  if (Number(rd.newEndPeriod) < Number(rd.newStartPeriod)) {
                    toast('调课结束节不能早于起始节', true);
                    return;
                  }
                  const prevSnap = existingCtxEx ? cloneRecord(existingCtxEx) : null;
                  const trimmedRoom = (rd.newRoom || '').trim();
                  const ex = {
                    id: existingCtxEx ? existingCtxEx.id : uuid(),
                    courseId: d.id,
                    week: ctxWeek,
                    type: 'RESCHEDULE',
                    newWeek: Number(rd.newWeek),
                    newDayOfWeek: Number(rd.newDayOfWeek),
                    newStartPeriod: Number(rd.newStartPeriod),
                    newEndPeriod: Number(rd.newEndPeriod),
                    newRoom: trimmedRoom || null,
                    updatedAt: existingCtxEx ? existingCtxEx.updatedAt || 0 : 0,
                  };
                  const wire = buildWireRecord('courseException', 'CourseException', ex);
                  const ok = await pushWireRecords(
                    [wire],
                    null,
                    { preserveInspector: true },
                  );
                  if (ok) {
                    pushUndoableEntry({
                      message: `已将第 ${ctxWeek} 周调课并同步`,
                      undoMessage: `已撤销第 ${ctxWeek} 周调课`,
                      items: [
                        {
                          typeTag: 'courseException',
                          kindName: 'CourseException',
                          record: prevSnap
                            ? Object.assign({}, prevSnap, { updatedAt: wire.updatedAt, deletedAt: null })
                            : Object.assign({}, ex, { updatedAt: wire.updatedAt }),
                          tombstone: !prevSnap,
                        },
                      ],
                    });
                    state.inspector.showRescheduleForm = false;
                    state.inspector.rescheduleDraft = null;
                    renderInspector({ focusKey: 'inspector-course-reschedule-toggle' });
                  }
                },
              }),
              el('button', {
                type: 'button',
                className: 'btn btn-soft btn-sm',
                dataset: { focusKey: 'inspector-course-reschedule-cancel' },
                text: '取消',
                onClick: () => {
                  state.inspector.showRescheduleForm = false;
                  renderInspector({ focusKey: 'inspector-course-reschedule-toggle' });
                },
              }),
            ),
          ),
        );
      }

      bodyEl.appendChild(exSection);
    }

    // Form submit & Footer actions
    const submitCourse = async (e) => {
      if (e) e.preventDefault();
      if (Number(d.endPeriod) < Number(d.startPeriod)) {
        toast('结束节不能早于起始节', true);
        return;
      }
      const nextErrors = {};
      if (!d.name || !d.name.trim()) {
        nextErrors.name = '请填写名称';
      }
      if (!d.weeks || d.weeks.length === 0) {
        nextErrors.weeks = '请至少选择一个上课周次';
      }
      if (Object.keys(nextErrors).length > 0) {
        state.inspector.errors = nextErrors;
        if (nextErrors.name) applyFieldError(nameInput, nameErrorEl, nextErrors.name);
        else clearFieldError(nameInput, nameErrorEl);
        if (nextErrors.weeks) applyFieldError(wTrack.focusEl, weekErrorEl, nextErrors.weeks);
        else clearFieldError(wTrack.focusEl, weekErrorEl);

        if (nextErrors.name) {
          nameInput.focus();
        } else if (nextErrors.weeks) {
          wTrack.focusEl.focus();
        }
        return;
      }
      state.inspector.errors = {};
      clearFieldError(nameInput, nameErrorEl);
      clearFieldError(wTrack.focusEl, weekErrorEl);
      if (d.endPeriod < d.startPeriod) {
        toast('结束节不能早于起始节', true);
        return;
      }
      d.name = d.name.trim();
      d.remindMinutes = d.remindMinutesList[0] ?? null;
      return runInspectorSubmit(async () => {
        const existingCourse = !isNew ? state.courses.get(d.id) : null;
        const prevSnap = existingCourse ? cloneRecord(existingCourse) : null;
        const wire = buildWireRecord('course', 'Course', d);
        const ok = await pushWireRecords([wire], null, { preserveInspector: true });
        if (ok) {
          pushUndoableEntry({
            message: '已同步到手机（可撤销）',
            undoMessage: prevSnap
              ? `已撤销对课程「${prevSnap.name || '未命名'}」的修改`
              : `已撤销新建课程「${d.name || '未命名'}」`,
            items: [
              {
                typeTag: 'course',
                kindName: 'Course',
                record: prevSnap
                  ? Object.assign({}, prevSnap, { updatedAt: wire.updatedAt, deletedAt: null })
                  : Object.assign({}, cloneRecord(d), { updatedAt: wire.updatedAt }),
                tombstone: !prevSnap,
              },
            ],
          });
        }
        return ok;
      });
    };
    if (formEl) formEl.onsubmit = submitCourse;

    footerEl.appendChild(
      el(
        'button',
        {
          type: 'submit',
          className: 'btn btn-primary btn-pill btn-block',
          disabled: Boolean(state.inspector.submitting),
          dataset: { inspectorAction: '1' },
          onClick: (e) => {
            e.preventDefault();
            if (formEl) {
              if (typeof formEl.requestSubmit === 'function') formEl.requestSubmit();
              else formEl.dispatchEvent(new Event('submit', { cancelable: true, bubbles: true }));
            } else {
              submitCourse();
            }
          },
        },
        icon('sync', 'ic-16'),
        '保存并同步到手机',
      ),
    );

    if (!isNew) {
      footerEl.appendChild(
        renderInspectorDeleteZone({
          triggerLabel: '删除课程',
          confirmText: `确认删除课程「${d.name || '未命名'}」？`,
          onConfirm: () =>
            runInspectorSubmit(async () => {
              const snap = cloneRecord(state.courses.get(d.id) || d);
              const wire = buildWireRecord('course', 'Course', snap, Date.now());
              const ok = await pushWireRecords([wire], null);
              if (ok) {
                pushUndoableEntry({
                  message: `已删除课程「${snap.name || '未命名'}」`,
                  undoMessage: `已恢复课程「${snap.name || '未命名'}」`,
                  items: [
                    {
                      typeTag: 'course',
                      kindName: 'Course',
                      record: Object.assign({}, snap, { updatedAt: wire.updatedAt, deletedAt: null }),
                      tombstone: false,
                    },
                  ],
                });
              }
              return ok;
            }),
        }),
      );
    }

    footerEl.appendChild(
      el('span', { className: 'label-md text-muted gate-hint', text: '当前会话支持撤销（Ctrl+Z），删除项保留在手机回收站' }),
    );
  }

  function renderTaskInspectorContent(titleEl, bodyEl, footerEl, formEl) {
    const isNew = !state.inspector.id;
    const d = state.inspector.draft;
    const errors = state.inspector.errors || {};
    const isParcel = isParcelTask(d);
    const isExam = isExamTask(d);
    titleEl.textContent = isNew ? (isParcel ? '新建快递取件' : isExam ? '新建考试' : '新建待办') : '任务详情 / 编辑';

    const titleErrorEl = el('p', {
      id: 'inspector-task-title-error',
      className: `field-error${errors.title ? '' : ' hidden'}`,
      role: 'alert',
      text: errors.title || '',
    });
    const titleInput = el('input', {
      id: 'inspector-task-title',
      className: `tonal-input${errors.title ? ' is-invalid' : ''}`,
      type: 'text',
      placeholder: isParcel ? '例如：西区菜鸟驿站快递' : '输入待办标题',
      value: d.title || '',
      dataset: { inspectorPrimary: 'true' },
      'aria-invalid': errors.title ? 'true' : null,
      'aria-describedby': errors.title ? 'inspector-task-title-error' : null,
      onInput: (e) => {
        d.title = e.target.value;
        state.inspector.titleEdited = Boolean(e.target.value.trim());
        if (state.inspector && state.inspector.errors && state.inspector.errors.title && e.target.value.trim()) {
          delete state.inspector.errors.title;
          clearFieldError(titleInput, titleErrorEl);
        }
      },
    });

    // Title & Note
    bodyEl.appendChild(
      el(
        'div',
        { className: 'tonal-tray' },
        renderLabeledField(
          'inspector-task-title',
          '标题',
          titleInput,
          titleErrorEl,
        ),
        renderLabeledField(
          'inspector-task-note',
          '备注',
          el('textarea', {
            className: 'tonal-textarea',
            placeholder: '补充详情…',
            value: d.note || '',
            onInput: (e) => { d.note = e.target.value; },
          }),
        ),
      ),
    );

    // Focus timer launch card for existing non-parcel tasks
    if (!isNew && !isParcel) {
      const taskFocusedMin = getFocusedMinutesForTask(d.id);
      const estMin = Number(d.estimateMinutes);
      const summaryText =
        estMin > 0
          ? `已专注 ${taskFocusedMin} 分钟 / 预计 ${estMin} 分钟`
          : taskFocusedMin > 0
            ? `已累计专注 ${taskFocusedMin} 分钟`
            : '开启番茄钟或正计时，专注记录将自动同步';
      bodyEl.appendChild(
        el(
          'div',
          { className: 'inspector-focus-card' },
          el(
            'div',
            { className: 'inspector-focus-meta' },
            el('span', { className: 'label-lg', text: '专注计时' }),
            el('span', { className: 'label-md text-muted tabular', text: summaryText }),
          ),
          el(
            'button',
            {
              id: 'inspector-start-focus-btn',
              type: 'button',
              className: 'btn btn-primary btn-pill btn-sm',
              onClick: () => openFocusModalForTask(d.id),
            },
            icon('play', 'ic-14'),
            ' 开始专注',
          ),
        ),
      );
    }

    // Parcel fields (if parcel or toggled)
    bodyEl.appendChild(
      renderSwitchRow(
        '快递取件卡片',
        '高亮取件点并提供一键复制取件码',
        isParcel,
        (next) => {
          d.source = next ? 'PARCEL' : 'MANUAL';
          if (!d.extra) d.extra = {};
          if (next) {
            if (!d.extra.code) d.extra.code = '';
            if (d.extra.kind === 'EXAM' || d.extra.kind === 'COUNTDOWN') {
              delete d.extra.kind;
            }
          } else {
            delete d.extra.code;
            delete d.extra.pickupCode;
          }
          renderInspector();
        },
        'inspector-task-parcel',
      ),
    );

    // Exam toggle
    bodyEl.appendChild(
      renderSwitchRow(
        '考试 / 倒计时',
        '归入考试标签并在任务列表中突出显示',
        isExam,
        (next) => {
          if (!d.extra) d.extra = {};
          if (next) {
            d.source = 'MANUAL';
            delete d.extra.code;
            delete d.extra.pickupCode;
            d.extra.kind = 'EXAM';
          } else {
            delete d.extra.kind;
          }
          renderInspector();
        },
        'inspector-task-exam',
      ),
    );

    if (isParcel) {
      const meta = getParcelMeta(d);
      bodyEl.appendChild(
        el(
          'div',
          { className: 'tonal-tray' },
          el(
            'div',
            { className: 'field-row' },
            renderLabeledField(
              'inspector-parcel-code',
              '取件码',
              el('input', {
                className: 'tonal-input mono',
                type: 'text',
                placeholder: '例如 3-2-4081',
                value: meta.code,
                onInput: (e) => { d.extra.code = e.target.value; },
              }),
            ),
            renderLabeledField(
              'inspector-parcel-company',
              '快递公司',
              el('input', {
                className: 'tonal-input',
                type: 'text',
                placeholder: '中通 / 顺丰…',
                value: meta.company,
                onInput: (e) => { d.extra.company = e.target.value; },
              }),
            ),
          ),
          renderLabeledField(
            'inspector-parcel-place',
            '取件地点',
            el('input', {
              className: 'tonal-input',
              type: 'text',
              placeholder: '例如 西区菜鸟驿站 3号货架',
              value: meta.place,
              onInput: (e) => {
                d.extra.place = e.target.value;
                if (!state.inspector.titleEdited) {
                  d.title = e.target.value;
                  titleInput.value = e.target.value;
                  if (state.inspector && state.inspector.errors && state.inspector.errors.title && e.target.value.trim()) {
                    delete state.inspector.errors.title;
                    clearFieldError(titleInput, titleErrorEl);
                  }
                }
              },
            }),
          ),
          el(
            'div',
            { className: 'field-row' },
            renderLabeledField(
              'inspector-parcel-window-start',
              '取件窗开始',
              el('input', {
                className: 'tonal-input tabular',
                type: 'time',
                value: meta.windowStart,
                onChange: (e) => { d.extra.windowStart = e.target.value; },
              }),
            ),
            renderLabeledField(
              'inspector-parcel-window-end',
              '取件窗结束',
              el('input', {
                className: 'tonal-input tabular',
                type: 'time',
                value: meta.windowEnd,
                onChange: (e) => { d.extra.windowEnd = e.target.value; },
              }),
            ),
          ),
        ),
      );
    }

    // Priority
    bodyEl.appendChild(
      el(
        'div',
        { className: 'field' },
        el('span', { className: 'label-md text-muted', text: '优先级' }),
        renderSegmentedControl({
          ariaLabel: '优先级',
          layout: 'grid-4',
          focusKeyPrefix: 'inspector-task-priority',
          options: [
            [0, '无'],
            [1, '低'],
            [2, '中'],
            [3, '高'],
          ],
          activeValue: d.priority || 0,
          onSelect: (p) => {
            d.priority = p;
            renderInspector();
          },
        }),
      ),
    );

    // Due Date & Time + List
    const readDueParts = () => {
      const dt = parseLocalDateTime(d.due);
      return {
        dateVal: dt ? formatDate(dt) : '',
        timeVal: dt && d.dueHasTime ? `${pad2(dt.getHours())}:${pad2(dt.getMinutes())}` : '',
      };
    };
    const initialDue = readDueParts();
    const lists = Array.from(state.taskLists.values()).sort((a, b) => (a.sort || 0) - (b.sort || 0));

    let dueTimeInput;
    const dueDateInput = el('input', {
      className: 'tonal-input tabular',
      type: 'date',
      value: initialDue.dateVal,
      onChange: (e) => {
        if (!e.target.value) {
          d.due = null;
          d.dueHasTime = false;
          if (dueTimeInput) dueTimeInput.value = '';
        } else {
          const { timeVal } = readDueParts();
          const t = timeVal || '23:59';
          d.due = `${e.target.value}T${t}`;
        }
      },
    });
    dueTimeInput = el('input', {
      className: 'tonal-input tabular',
      type: 'time',
      value: initialDue.timeVal,
      onChange: (e) => {
        const { dateVal } = readDueParts();
        if (e.target.value) {
          const datePart = dateVal || formatDate(new Date());
          d.due = `${datePart}T${e.target.value}`;
          d.dueHasTime = true;
          dueDateInput.value = datePart;
        } else {
          d.dueHasTime = false;
          if (dateVal) d.due = `${dateVal}T00:00`;
        }
      },
    });

    bodyEl.appendChild(
      el(
        'div',
        { className: 'tonal-tray' },
        el(
          'div',
          { className: 'field-row' },
          renderLabeledField(
            'inspector-task-due-date',
            '截止日期',
            dueDateInput,
          ),
          renderLabeledField(
            'inspector-task-due-time',
            '截止时刻（可选）',
            dueTimeInput,
          ),
        ),
        lists.length > 0
          ? renderLabeledField(
              'inspector-task-list',
              '所属清单',
              el(
                'select',
                {
                  className: 'tonal-select',
                  onChange: (e) => { d.listId = e.target.value || null; },
                },
                el('option', { value: '', selected: !d.listId, text: '收件箱（无清单）' }),
                lists.map((l) => el('option', { value: l.id, selected: d.listId === l.id, text: l.name })),
              ),
            )
          : null,
      ),
    );

    // Course Link + courseWeek (grouped by semester, active semester first)
    const allCourses = Array.from(state.courses.values());
    if (allCourses.length > 0) {
      const activeSem = getActiveSemester();
      const coursesBySemId = new Map();
      const ungroupedCourses = [];
      for (const c of allCourses) {
        if (c.semesterId && state.semesters.has(c.semesterId)) {
          if (!coursesBySemId.has(c.semesterId)) coursesBySemId.set(c.semesterId, []);
          coursesBySemId.get(c.semesterId).push(c);
        } else {
          ungroupedCourses.push(c);
        }
      }

      const courseGroups = [];
      if (activeSem && coursesBySemId.has(activeSem.id)) {
        courseGroups.push(
          el(
            'optgroup',
            { label: `${activeSem.name}（当前学期）` },
            coursesBySemId.get(activeSem.id).map((c) =>
              el('option', { value: c.id, selected: d.courseId === c.id, text: `${c.name} (${DAY_NAMES[c.dayOfWeek] || ''})` }),
            ),
          ),
        );
      }
      for (const sem of state.semesters.values()) {
        if (activeSem && sem.id === activeSem.id) continue;
        const list = coursesBySemId.get(sem.id);
        if (!list || list.length === 0) continue;
        courseGroups.push(
          el(
            'optgroup',
            { label: sem.name },
            list.map((c) => el('option', { value: c.id, selected: d.courseId === c.id, text: `${c.name} (${DAY_NAMES[c.dayOfWeek] || ''})` })),
          ),
        );
      }
      if (ungroupedCourses.length > 0) {
        courseGroups.push(
          el(
            'optgroup',
            { label: '其他学期' },
            ungroupedCourses.map((c) => el('option', { value: c.id, selected: d.courseId === c.id, text: `${c.name} (${DAY_NAMES[c.dayOfWeek] || ''})` })),
          ),
        );
      }

      bodyEl.appendChild(
        el(
          'div',
          { className: 'tonal-tray' },
          el(
            'div',
            { className: 'field-row' },
            renderLabeledField(
              'inspector-task-course',
              '关联课程',
              el(
                'select',
                {
                  className: 'tonal-select',
                  onChange: (e) => {
                    d.courseId = e.target.value || null;
                    if (!d.courseId) {
                      delete d.extra.courseWeek;
                      d.dueBeforeNextClass = false;
                    }
                    renderInspector();
                  },
                },
                el('option', { value: '', selected: !d.courseId, text: '不关联课程' }),
                courseGroups,
              ),
            ),
            renderLabeledField(
              'inspector-task-course-week',
              '绑定课次周数',
              el('input', {
                className: 'tonal-input tabular',
                type: 'number',
                min: '1',
                max: '30',
                placeholder: '第几周',
                disabled: !d.courseId,
                value: (d.extra && d.extra.courseWeek) || '',
                onInput: (e) => {
                  const v = e.target.value.trim();
                  if (v) d.extra.courseWeek = v;
                  else delete d.extra.courseWeek;
                },
              }),
            ),
          ),
        ),
      );
    }

    // Reminders & Persistent (Borderless FlatOptionRow)
    const remSet = new Set(d.remindMinutesList || []);
    bodyEl.appendChild(
      el(
        'div',
        { className: 'field' },
        el('span', { className: 'label-md text-muted', text: '提前提醒' }),
        renderFlatOptionGroup({
          ariaLabel: '提前提醒',
          focusKeyPrefix: 'inspector-task-remind',
          options: REMIND_PRESETS.map((min) => ({ value: min, label: `提前 ${min} 分钟` })),
          isSelected: (min) => remSet.has(min),
          onToggle: (min) => {
            if (remSet.has(min)) remSet.delete(min);
            else remSet.add(min);
            d.remindMinutesList = Array.from(remSet).sort((a, b) => a - b);
            d.remindMinutes = d.remindMinutesList[0] ?? null;
            renderInspector();
          },
        }),
      ),
    );

    bodyEl.appendChild(
      renderSwitchRow(
        '持续提醒',
        '通知铃声持续循环直到完成或稍后',
        Boolean(d.remindPersistent),
        (next) => {
          d.remindPersistent = next;
          renderInspector();
        },
        'inspector-task-remind-persistent',
      ),
    );

    // Dropped ("不做了") toggle
    bodyEl.appendChild(
      renderSwitchRow(
        '标记为「不做了」',
        '放弃此任务（退灰加删除线，归入不做了）',
        Boolean(d.dropped),
        (next) => {
          d.dropped = next;
          if (next) {
            d.done = true;
            d.doneAt = d.doneAt || Date.now();
          } else {
            d.done = false;
            d.doneAt = null;
          }
          renderInspector();
        },
        'inspector-task-dropped',
      ),
    );

    // Subtasks (for both new draft tasks and existing tasks)
    if (!Array.isArray(state.inspector.draftSubtasks)) {
      state.inspector.draftSubtasks = [];
    }

    const getSubtasks = () =>
      isNew
        ? state.inspector.draftSubtasks
        : Array.from(state.tasks.values())
            .filter((t) => t.parentId === d.id)
            .sort((a, b) => (a.sortOrder || 0) - (b.sortOrder || 0));

    const subCountEl = el('span', { id: 'inspector-subtask-count', className: 'label-md text-muted' });
    const subWrap = el('div', { className: 'field' }, subCountEl);
    const subList = el('div', { id: 'inspector-subtask-list', className: 'subtask-list' });

    const renderSubtaskRow = (st, rowIndex) => {
      let lastCommittedTitle = st.title || '';
      const subtaskId = st.id || `idx-${rowIndex}`;
      const toggleBtn = renderSubtaskToggleButton({
        title: st.title,
        done: st.done,
        dataset: { subtaskId, subtaskRole: 'toggle', focusKey: `inspector-subtask-${subtaskId}-toggle` },
        onClick: async () => {
          if (isNew) {
            st.done = !st.done;
            st.doneAt = st.done ? Date.now() : null;
            patchSubtaskSection();
          } else {
            const ok = await toggleTaskDone(st);
            if (ok) patchSubtaskSection();
          }
        },
      });
      const titleInput = el('input', {
        type: 'text',
        className: `subtask-title-input${st.done ? ' is-done' : ''}`,
        value: st.title || '',
        dataset: {
          subtaskId,
          subtaskRole: 'title',
          focusKey: `inspector-subtask-${subtaskId}-title`,
        },
        'aria-label': '编辑子任务标题',
        onInput: (e) => {
          if (isNew) {
            st.title = e.target.value;
            if (st.title.trim()) lastCommittedTitle = st.title;
          }
        },
        onKeydown: (e) => {
          if (e.key === 'Enter' && !e.isComposing) {
            e.preventDefault();
            titleInput.blur();
          }
        },
        onBlur: async () => {
          const trimmed = titleInput.value.trim();
          if (!trimmed) {
            titleInput.value = lastCommittedTitle;
            if (isNew) st.title = lastCommittedTitle;
            return;
          }
          if (isNew) {
            st.title = trimmed;
            titleInput.value = trimmed;
            lastCommittedTitle = trimmed;
            toggleBtn.setAttribute('aria-label', formatSubtaskToggleLabel(trimmed));
            return;
          }
          if (trimmed === lastCommittedTitle) {
            titleInput.value = trimmed;
            return;
          }
          const updated = Object.assign({}, st, { title: trimmed });
          const ok = await pushWireRecords([buildWireRecord('task', 'Task', updated)], '已更新子任务', {
            preserveInspector: true,
            preserveTopbar: true,
          });
          if (ok) {
            st.title = trimmed;
            lastCommittedTitle = trimmed;
            titleInput.value = trimmed;
            toggleBtn.setAttribute('aria-label', formatSubtaskToggleLabel(trimmed));
          } else {
            titleInput.value = lastCommittedTitle;
          }
        },
      });

      return el(
        'div',
        { className: 'subtask-row', dataset: { subtaskId } },
        toggleBtn,
        titleInput,
        el(
          'button',
          {
            type: 'button',
            className: 'icon-btn',
            dataset: {
              subtaskId,
              subtaskRole: 'delete',
              focusKey: `inspector-subtask-${subtaskId}-delete`,
            },
            'aria-label': '删除子任务',
            onClick: async () => {
              if (isNew) {
                const idx = state.inspector.draftSubtasks.indexOf(st);
                if (idx >= 0) state.inspector.draftSubtasks.splice(idx, 1);
                patchSubtaskSection();
              } else {
                const snap = cloneRecord(st);
                const wire = buildWireRecord('task', 'Task', snap, Date.now());
                const ok = await pushWireRecords([wire], null, {
                  preserveInspector: true,
                  preserveTopbar: true,
                });
                if (ok) {
                  pushUndoableEntry({
                    message: `已删除子任务「${snap.title || '未命名'}」`,
                    undoMessage: `已恢复子任务「${snap.title || '未命名'}」`,
                    items: [
                      {
                        typeTag: 'task',
                        kindName: 'Task',
                        record: Object.assign({}, snap, { updatedAt: wire.updatedAt, deletedAt: null }),
                        tombstone: false,
                      },
                    ],
                  });
                  patchSubtaskSection();
                }
              }
            },
          },
          icon('close', 'ic-14'),
        ),
      );
    };

    const patchSubtaskSection = () => {
      const activeEl = subList.contains(document.activeElement) ? document.activeElement : null;
      let focusSnapshot = null;
      if (activeEl) {
        const rows = Array.from(subList.querySelectorAll('.subtask-row'));
        const activeRow = activeEl.closest('.subtask-row');
        const rowIndex = activeRow ? rows.indexOf(activeRow) : -1;
        focusSnapshot = {
          subtaskId:
            (activeEl.dataset && activeEl.dataset.subtaskId) ||
            (activeRow && activeRow.dataset ? activeRow.dataset.subtaskId : null) ||
            null,
          role: (activeEl.dataset && activeEl.dataset.subtaskRole) || null,
          rowIndex,
        };
      }

      const items = getSubtasks();
      subCountEl.textContent = `子任务 (${items.length})`;
      subList.replaceChildren(...items.map((st, idx) => renderSubtaskRow(st, idx)));

      if (focusSnapshot && !subList.contains(document.activeElement)) {
        let target = null;
        if (focusSnapshot.subtaskId && focusSnapshot.role) {
          target =
            Array.from(subList.querySelectorAll('[data-subtask-id][data-subtask-role]')).find(
              (node) =>
                node.dataset.subtaskId === focusSnapshot.subtaskId &&
                node.dataset.subtaskRole === focusSnapshot.role &&
                isElementFocusable(node),
            ) || null;
        }
        if (!target) {
          const nextRows = Array.from(subList.querySelectorAll('.subtask-row'));
          if (nextRows.length > 0) {
            const fallbackIndex = Math.min(Math.max(focusSnapshot.rowIndex, 0), nextRows.length - 1);
            const fallbackRole = focusSnapshot.role || 'delete';
            const row = nextRows[fallbackIndex];
            const rowControls = Array.from(row.querySelectorAll('[data-subtask-role]'));
            target =
              rowControls.find((node) => node.dataset.subtaskRole === fallbackRole && isElementFocusable(node)) ||
              rowControls.find((node) => node.dataset.subtaskRole === 'delete' && isElementFocusable(node)) ||
              rowControls.find(isElementFocusable) ||
              null;
          } else {
            const addInput = document.getElementById('inspector-task-subtask-input');
            if (isElementFocusable(addInput)) target = addInput;
          }
        }
        if (target) {
          restoreElementFocus(target, { preventScroll: true });
        }
      }
    };

    patchSubtaskSection();
    if (state.inspector) state.inspector.refreshSubtasks = patchSubtaskSection;

    let subSubmitting = false;
    const subInput = el('input', {
      id: 'inspector-task-subtask-input',
      className: 'tonal-input tonal-input-flat',
      type: 'text',
      placeholder: '添加子任务，回车提交…',
      value: state.inspector.subtaskDraftText || '',
      onInput: (e) => {
        if (state.inspector) state.inspector.subtaskDraftText = e.target.value;
      },
      onKeydown: (e) => {
        if (e.key !== 'Enter' || e.ctrlKey || e.metaKey) return;
        if (e.isComposing || e.keyCode === 229 || state.isComposing) return;
        e.preventDefault();
        submitSubtask();
      },
    });

    const submitSubtask = async () => {
      const subTitle = subInput.value.trim();
      if (!subTitle || subSubmitting) {
        subInput.focus();
        return;
      }
      subSubmitting = true;
      subInput.disabled = true;
      subAddRow.classList.add('is-submitting');
      try {
        const items = getSubtasks();
        const nextOrder = items.reduce((maxOrder, t) => Math.max(maxOrder, t.sortOrder || 0), 0) + 1;
        if (isNew) {
          state.inspector.draftSubtasks.push(
            createBlankTask({ title: subTitle, parentId: d.id, listId: d.listId, sortOrder: nextOrder }),
          );
          subInput.value = '';
          state.inspector.subtaskDraftText = '';
          patchSubtaskSection();
        } else {
          const child = createBlankTask({ title: subTitle, parentId: d.id, sortOrder: nextOrder });
          const ok = await pushWireRecords([buildWireRecord('task', 'Task', child)], '已添加子任务', {
            preserveInspector: true,
            preserveTopbar: true,
          });
          if (ok) {
            subInput.value = '';
            state.inspector.subtaskDraftText = '';
            patchSubtaskSection();
          }
        }
      } finally {
        subSubmitting = false;
        subInput.disabled = false;
        subAddRow.classList.remove('is-submitting');
        subInput.focus();
      }
    };

    const subAddBtn = el(
      'button',
      {
        type: 'button',
        className: 'btn btn-tonal btn-sm subtask-add-btn',
        'aria-label': '添加子任务',
        onClick: () => submitSubtask(),
      },
      icon('plus', 'ic-14'),
      '添加',
    );

    const subAddRow = el(
      'div',
      { className: 'subtask-add-row' },
      el('label', { className: 'sr-only', for: 'inspector-task-subtask-input', text: '添加子任务' }),
      subInput,
      subAddBtn,
    );
    subWrap.appendChild(subList);
    subWrap.appendChild(subAddRow);
    bodyEl.appendChild(subWrap);

    // Read-only attachments metadata list (plain stacked items, no pill stacks)
    if (Array.isArray(d.attachments) && d.attachments.length > 0) {
      const attBox = el(
        'div',
        { className: 'tonal-tray' },
        el('span', { className: 'label-md text-muted', text: '附件（文件本体保存在手机本机，桌面端仅查看）' }),
        el(
          'ul',
          { className: 'attachment-meta-list' },
          d.attachments.map((att) =>
            el('li', { className: 'attachment-meta-item body-md', text: att.name || att.file }),
          ),
        ),
      );
      bodyEl.appendChild(attBox);
    }

    // Form submit & Footer actions
    const submitTask = async (e) => {
      if (e) e.preventDefault();
      if (!d.title || !d.title.trim()) {
        if (isParcel && d.extra && d.extra.place && d.extra.place.trim()) {
          d.title = d.extra.place.trim();
        } else {
          state.inspector.errors = { title: '请填写待办标题' };
          applyFieldError(titleInput, titleErrorEl, state.inspector.errors.title);
          titleInput.focus();
          return;
        }
      }
      state.inspector.errors = {};
      clearFieldError(titleInput, titleErrorEl);
      d.title = d.title.trim();
      d.remindMinutes = d.remindMinutesList[0] ?? null;
      return runInspectorSubmit(async () => {
        const existingTask = !isNew ? state.tasks.get(d.id) : null;
        const prevSnap = existingTask ? cloneRecord(existingTask) : null;
        const pendingTitle = (state.inspector.subtaskDraftText || '').trim();
        const taskWire = buildWireRecord('task', 'Task', d);
        const wireRecords = [taskWire];
        const createdSubtasks = [];
        if (isNew) {
          const localDrafts = state.inspector.draftSubtasks.slice();
          if (pendingTitle) {
            const items = getSubtasks();
            const nextOrder = items.reduce((maxOrder, t) => Math.max(maxOrder, t.sortOrder || 0), 0) + 1;
            localDrafts.push(
              createBlankTask({ title: pendingTitle, parentId: d.id, listId: d.listId, sortOrder: nextOrder }),
            );
          }
          const validDrafts = localDrafts
            .map((st) => Object.assign({}, st, { title: (st.title || '').trim() }))
            .filter((st) => st.title.length > 0);
          validDrafts.forEach((st, idx) => {
            const subRec = Object.assign({}, st, { parentId: d.id, listId: d.listId, sortOrder: idx + 1 });
            const subWire = buildWireRecord('task', 'Task', subRec);
            wireRecords.push(subWire);
            createdSubtasks.push({ record: subRec, wire: subWire });
          });
        } else if (pendingTitle) {
          const items = getSubtasks();
          const nextOrder = items.reduce((maxOrder, t) => Math.max(maxOrder, t.sortOrder || 0), 0) + 1;
          const subRec = createBlankTask({ title: pendingTitle, parentId: d.id, sortOrder: nextOrder });
          const subWire = buildWireRecord('task', 'Task', subRec);
          wireRecords.push(subWire);
          createdSubtasks.push({ record: subRec, wire: subWire });
        }
        const ok = await pushWireRecords(wireRecords, null, { preserveInspector: true });
        if (ok) {
          if (isNew) {
            state.inspector.draftSubtasks = [];
            state.inspector.subtaskDraftText = '';
          } else if (pendingTitle) {
            state.inspector.subtaskDraftText = '';
          }
          pushUndoableEntry({
            message: '已同步到手机（可撤销）',
            undoMessage: prevSnap
              ? `已撤销对任务「${prevSnap.title || '未命名'}」的修改`
              : `已撤销新建任务「${d.title || '未命名'}」`,
            items: [
              {
                typeTag: 'task',
                kindName: 'Task',
                record: prevSnap
                  ? Object.assign({}, prevSnap, { updatedAt: taskWire.updatedAt, deletedAt: null })
                  : Object.assign({}, cloneRecord(d), { updatedAt: taskWire.updatedAt }),
                tombstone: !prevSnap,
              },
              ...createdSubtasks.map(({ record, wire }) => ({
                typeTag: 'task',
                kindName: 'Task',
                record: Object.assign({}, cloneRecord(record), { updatedAt: wire.updatedAt }),
                tombstone: true,
              })),
            ],
          });
        }
        return ok;
      });
    };
    if (formEl) formEl.onsubmit = submitTask;

    footerEl.appendChild(
      el(
        'button',
        {
          type: 'submit',
          className: 'btn btn-primary btn-pill btn-block',
          disabled: Boolean(state.inspector.submitting),
          dataset: { inspectorAction: '1' },
          onClick: (e) => {
            e.preventDefault();
            if (formEl) {
              if (typeof formEl.requestSubmit === 'function') formEl.requestSubmit();
              else formEl.dispatchEvent(new Event('submit', { cancelable: true, bubbles: true }));
            } else {
              submitTask();
            }

          },
        },
        icon('sync', 'ic-16'),
        '保存并同步到手机',
      ),
    );

    if (!isNew) {
      const descendants = collectDescendantTasks(d.id);
      const confirmText =
        descendants.length > 0
          ? `将同时删除 ${descendants.length} 个子任务，确认删除？`
          : `确认删除任务「${d.title || '未命名'}」？`;

      footerEl.appendChild(
        renderInspectorDeleteZone({
          triggerLabel: '删除任务',
          confirmText,
          onConfirm: () =>
            runInspectorSubmit(async () => {
              const parentSnap = cloneRecord(state.tasks.get(d.id) || d);
              const childSnaps = collectDescendantTasks(d.id).map(cloneRecord);
              const deletedAt = Date.now();
              const allSnaps = [parentSnap, ...childSnaps];
              const wireRecords = allSnaps.map((rec) => buildWireRecord('task', 'Task', rec, deletedAt));
              const ok = await pushWireRecords(wireRecords, null);
              if (ok) {
                const msg =
                  childSnaps.length > 0
                    ? `已删除任务及 ${childSnaps.length} 个子任务`
                    : `已删除任务「${parentSnap.title || '未命名'}」`;
                const undoMsg =
                  childSnaps.length > 0
                    ? `已恢复任务及 ${childSnaps.length} 个子任务`
                    : `已恢复任务「${parentSnap.title || '未命名'}」`;
                pushUndoableEntry({
                  message: msg,
                  undoMessage: undoMsg,
                  items: allSnaps.map((rec, i) => ({
                    typeTag: 'task',
                    kindName: 'Task',
                    record: Object.assign({}, rec, { updatedAt: wireRecords[i].updatedAt, deletedAt: null }),
                    tombstone: false,
                  })),
                });
              }
              return ok;
            }),
        }),
      );
    }

    footerEl.appendChild(
      el('span', { className: 'label-md text-muted gate-hint', text: '当前会话支持撤销（Ctrl+Z），删除项保留在手机回收站' }),
    );
  }

  function renderEventInspectorContent(titleEl, bodyEl, footerEl, formEl) {
    const isNew = !state.inspector.id;
    const d = state.inspector.draft;
    const errors = state.inspector.errors || {};

    titleEl.textContent = isNew ? '新建日程' : '日程详情';

    const parseParts = (iso, fallbackDate, fallbackTime) => {
      const dt = parseLocalDateTime(iso);
      if (!dt) return { date: fallbackDate, time: fallbackTime };
      return {
        date: formatDate(dt),
        time: `${pad2(dt.getHours())}:${pad2(dt.getMinutes())}`,
      };
    };
    const todayStr = formatDate(new Date());
    const startParts = parseParts(d.start, todayStr, '09:00');
    const endParts = parseParts(d.end, startParts.date, '10:00');

    const syncDateTimeDraft = (sDate, sTime, eDate, eTime) => {
      const effStartTime = d.allDay ? '00:00' : sTime || '09:00';
      const effEndTime = d.allDay ? '23:59' : eTime || effStartTime;
      d.start = `${sDate}T${effStartTime}`;
      d.end = `${eDate}T${effEndTime}`;
    };

    const titleErr = el('p', {
      id: 'inspector-event-title-error',
      className: `field-error${errors.title ? '' : ' hidden'}`,
      role: 'alert',
      text: errors.title || '',
    });
    const titleInput = el('input', {
      className: `tonal-input${errors.title ? ' is-invalid' : ''}`,
      type: 'text',
      placeholder: '例如：微积分随堂测验 / 创新创业讲座',
      value: d.title || '',
      dataset: { inspectorPrimary: 'true' },
      'aria-invalid': errors.title ? 'true' : null,
      'aria-describedby': errors.title ? titleErr.id : null,
      onInput: (e) => {
        d.title = e.target.value;
        if (errors.title && d.title.trim()) {
          delete errors.title;
          clearFieldError(titleInput, titleErr);
        }
      },
    });
    bodyEl.appendChild(renderLabeledField('inspector-event-title', '标题', titleInput, titleErr));

    const EVENT_KIND_OPTIONS = [
      ['NORMAL', '普通日程'],
      ['EXAM', '手动考试'],
      ['COUNTDOWN', '倒计时'],
      ['SHIFT', '勤工排班'],
    ];
    bodyEl.appendChild(
      renderLabeledField(
        'inspector-event-kind',
        '分类',
        el(
          'select',
          {
            className: 'tonal-select',
            onChange: (e) => {
              d.kind = e.target.value;
              renderInspector();
            },
          },
          EVENT_KIND_OPTIONS.map(([val, label]) =>
            el('option', { value: val, selected: (d.kind || 'NORMAL') === val, text: label }),
          ),
        ),
      ),
    );

    bodyEl.appendChild(
      renderSwitchRow(
        '全天日程',
        '开启后展示在周课表与今日顶部全天条中',
        Boolean(d.allDay),
        (next) => {
          d.allDay = next;
          const sp = parseParts(d.start, todayStr, '09:00');
          const ep = parseParts(d.end, sp.date, '10:00');
          syncDateTimeDraft(
            sp.date,
            next ? '00:00' : sp.time === '00:00' ? '09:00' : sp.time,
            ep.date,
            next ? '23:59' : ep.time === '23:59' ? '10:00' : ep.time,
          );
          renderInspector({ focusKey: 'inspector-event-allday' });
        },
        'inspector-event-allday',
        { buttonDataset: { focusKey: 'inspector-event-allday' } },
      ),
    );

    const timeErr = el('p', {
      id: 'inspector-event-time-error',
      className: `field-error${errors.time ? '' : ' hidden'}`,
      role: 'alert',
      text: errors.time || '',
    });

    const startDateInput = el('input', {
      className: 'tonal-input tabular',
      type: 'date',
      value: startParts.date,
      onChange: (e) => {
        const nextDate = e.target.value || todayStr;
        const curStart = parseParts(d.start, nextDate, '09:00');
        const curEnd = parseParts(d.end, nextDate, '10:00');
        const nextEndDate = curEnd.date < nextDate ? nextDate : curEnd.date;
        syncDateTimeDraft(nextDate, curStart.time, nextEndDate, curEnd.time);
        endDateInput.value = nextEndDate;
        if (errors.time) {
          delete errors.time;
          clearFieldError(endDateInput, timeErr);
        }
      },
    });
    const endDateInput = el('input', {
      className: `tonal-input tabular${errors.time ? ' is-invalid' : ''}`,
      type: 'date',
      value: endParts.date,
      onChange: (e) => {
        const nextEndDate = e.target.value || startParts.date;
        const curStart = parseParts(d.start, todayStr, '09:00');
        const curEnd = parseParts(d.end, nextEndDate, '10:00');
        syncDateTimeDraft(curStart.date, curStart.time, nextEndDate, curEnd.time);
        if (errors.time) {
          delete errors.time;
          clearFieldError(endDateInput, timeErr);
        }
      },
    });

    if (d.allDay) {
      bodyEl.appendChild(
        el(
          'div',
          { className: 'field-row' },
          renderLabeledField('inspector-event-start-date', '开始日期', startDateInput),
          renderLabeledField('inspector-event-end-date', '结束日期', endDateInput, timeErr),
        ),
      );
    } else {
      const startTimeInput = el('input', {
        className: 'tonal-input tabular',
        type: 'time',
        value: startParts.time,
        onChange: (e) => {
          const curStart = parseParts(d.start, todayStr, '09:00');
          const curEnd = parseParts(d.end, curStart.date, '10:00');
          syncDateTimeDraft(curStart.date, e.target.value || '09:00', curEnd.date, curEnd.time);
          if (errors.time) {
            delete errors.time;
            clearFieldError(endTimeInput, timeErr);
          }
        },
      });
      const endTimeInput = el('input', {
        className: `tonal-input tabular${errors.time ? ' is-invalid' : ''}`,
        type: 'time',
        value: endParts.time,
        onChange: (e) => {
          const curStart = parseParts(d.start, todayStr, '09:00');
          const curEnd = parseParts(d.end, curStart.date, '10:00');
          syncDateTimeDraft(curStart.date, curStart.time, curEnd.date, e.target.value || curStart.time);
          if (errors.time) {
            delete errors.time;
            clearFieldError(endTimeInput, timeErr);
          }
        },
      });
      bodyEl.appendChild(
        el(
          'div',
          { className: 'field-row' },
          renderLabeledField('inspector-event-start-date', '开始日期', startDateInput),
          renderLabeledField('inspector-event-start-time', '开始时间', startTimeInput),
        ),
      );
      bodyEl.appendChild(
        el(
          'div',
          { className: 'field-row' },
          renderLabeledField('inspector-event-end-date', '结束日期', endDateInput),
          renderLabeledField('inspector-event-end-time', '结束时间', endTimeInput, timeErr),
        ),
      );
    }

    bodyEl.appendChild(
      renderLabeledField(
        'inspector-event-location',
        '地点',
        el('input', {
          className: 'tonal-input',
          type: 'text',
          placeholder: '例如：教4-108 / 大学生活动中心',
          value: d.location || '',
          onInput: (e) => { d.location = e.target.value; },
        }),
      ),
    );

    bodyEl.appendChild(
      renderLabeledField(
        'inspector-event-category',
        '分组 / 标签',
        el('input', {
          className: 'tonal-input',
          type: 'text',
          placeholder: '例如：第二课堂 / 社团活动',
          value: d.category || '',
          onInput: (e) => { d.category = e.target.value; },
        }),
      ),
    );

    bodyEl.appendChild(
      el(
        'div',
        { className: 'field' },
        el('span', { className: 'label-md text-muted', text: '色板标识' }),
        el(
          'div',
          { className: 'color-dots' },
          COLOR_NAMES.map((name, idx) =>
            renderToggleButton(
              {
                className: 'color-dot',
                dataset: { color: idx },
                focusKey: `inspector-event-color-${idx}`,
                'aria-label': name,
                title: name,
                onClick: () => {
                  d.colorIndex = idx;
                  renderInspector();
                },
              },
              ((d.colorIndex != null ? d.colorIndex : 4) % 8) === idx,
            ),
          ),
        ),
      ),
    );

    bodyEl.appendChild(
      renderLabeledField(
        'inspector-event-note',
        '备注',
        el('textarea', {
          className: 'tonal-textarea',
          placeholder: '添加备注信息…',
          value: d.note || '',
          onInput: (e) => { d.note = e.target.value; },
        }),
      ),
    );

    if (d.source === 'IMPORT') {
      bodyEl.appendChild(
        el(
          'div',
          { className: 'label-md text-muted' },
          '来源：手机端导入（修改后将同步回手机）',
        ),
      );
    }

    const submitEvent = async (e) => {
      if (e) e.preventDefault();
      const nextErrors = {};
      if (!d.title || !d.title.trim()) {
        nextErrors.title = '请填写日程标题';
      }
      const sDt = parseLocalDateTime(d.start);
      const eDt = parseLocalDateTime(d.end);
      if (!sDt || !eDt || eDt.getTime() < sDt.getTime()) {
        nextErrors.time = '结束时间不能早于开始时间';
      }
      if (Object.keys(nextErrors).length > 0) {
        state.inspector.errors = nextErrors;
        if (nextErrors.title) {
          applyFieldError(titleInput, titleErr, nextErrors.title);
          titleInput.focus();
        } else if (nextErrors.time) {
          applyFieldError(endDateInput, timeErr, nextErrors.time);
          endDateInput.focus();
        }
        return;
      }

      const prevSnap = !isNew && state.events.has(d.id) ? cloneRecord(state.events.get(d.id)) : null;
      const remindList = normalizeRemindList(d);
      const saved = {
        id: d.id || uuid(),
        title: d.title.trim(),
        start: formatLocalDateTime(sDt),
        end: formatLocalDateTime(eDt),
        allDay: Boolean(d.allDay),
        location: (d.location || '').trim(),
        note: (d.note || '').trim(),
        colorIndex: ((Number(d.colorIndex != null ? d.colorIndex : 4) % 8) + 8) % 8,
        category: (d.category || '').trim(),
        remindMinutes: remindList.length > 0 ? remindList[0] : null,
        remindMinutesList: remindList,
        recurrence: d.recurrence || null,
        kind: d.kind || 'NORMAL',
        source: d.source || 'MANUAL',
        updatedAt: d.updatedAt || 0,
        deletedAt: null,
        userId: d.userId || null,
      };

      const wire = buildWireRecord('event', 'Event', saved);
      await runInspectorSubmit(async () => {
        const ok = await pushWireRecords([wire], null);
        if (ok) {
          pushUndoableEntry({
            message: isNew ? `已新建日程「${saved.title}」` : `已保存日程「${saved.title}」`,
            undoMessage: isNew ? `已撤销新建「${saved.title}」` : `已撤销对「${saved.title}」的修改`,
            items: [
              {
                typeTag: 'event',
                kindName: 'Event',
                record: prevSnap
                  ? Object.assign({}, prevSnap, { updatedAt: wire.updatedAt, deletedAt: null })
                  : Object.assign({}, saved, { updatedAt: wire.updatedAt }),
                tombstone: !prevSnap,
              },
            ],
          });
        }
        return ok;
      });
    };

    if (formEl) formEl.onsubmit = submitEvent;

    footerEl.appendChild(
      el('button', {
        id: 'inspector-event-save-btn',
        type: 'submit',
        className: 'btn btn-primary btn-pill btn-block',
        disabled: Boolean(state.inspector.submitting),
        dataset: { inspectorAction: '1' },
        text: isNew ? '创建并同步' : '保存修改',
      }),
    );

    if (!isNew) {
      footerEl.appendChild(
        renderInspectorDeleteZone({
          triggerLabel: '删除日程',
          confirmText: `确定删除「${d.title || '未命名日程'}」吗？`,
          focusKeyPrefix: 'inspector-event-delete',
          onConfirm: () =>
            runInspectorSubmit(async () => {
              const snap = cloneRecord(state.events.get(d.id) || d);
              const wire = buildWireRecord('event', 'Event', snap, Date.now());
              const ok = await pushWireRecords([wire], null);
              if (ok) {
                pushUndoableEntry({
                  message: `已删除日程「${snap.title || '未命名日程'}」`,
                  undoMessage: `已恢复日程「${snap.title || '未命名日程'}」`,
                  items: [
                    {
                      typeTag: 'event',
                      kindName: 'Event',
                      record: Object.assign({}, snap, { updatedAt: wire.updatedAt, deletedAt: null }),
                      tombstone: false,
                    },
                  ],
                });
              }
              return ok;
            }),
        }),
      );
    }

    footerEl.appendChild(
      el('span', { className: 'label-md text-muted gate-hint', text: '当前会话支持撤销（Ctrl+Z），删除项保留在手机回收站' }),
    );
  }

  function renderInspectorDeleteZone({
    triggerLabel,
    confirmText,
    onConfirm,
    focusKeyPrefix = 'inspector-delete',
  }) {
    const triggerFocusKey = `${focusKeyPrefix}-trigger`;
    const cancelFocusKey = `${focusKeyPrefix}-cancel`;
    const confirmFocusKey = `${focusKeyPrefix}-confirm`;
    const zone = el('div', { className: 'inspector-danger-zone' });
    if (state.inspector && state.inspector.confirmDelete) {
      const confirmBtn = el(
        'button',
        {
          type: 'button',
          className: 'btn btn-danger-solid btn-pill',
          dataset: { focusKey: confirmFocusKey },
          text: '确认删除',
          onClick: async () => {
            confirmBtn.disabled = true;
            try {
              await onConfirm();
            } finally {
              confirmBtn.disabled = false;
            }
          },
        },
      );
      zone.appendChild(
        el(
          'div',
          { className: 'delete-confirm-box', role: 'alert' },
          el('span', { className: 'delete-confirm-text', text: confirmText }),
          el(
            'div',
            { className: 'delete-confirm-actions' },
            el('button', {
              type: 'button',
              className: 'btn btn-soft btn-pill',
              dataset: { focusKey: cancelFocusKey },
              text: '取消',
              onClick: () => {
                if (state.inspector) {
                  state.inspector.confirmDelete = false;
                  renderInspector({ focusKey: triggerFocusKey });
                }
              },
            }),
            confirmBtn,
          ),
        ),
      );
    } else {
      zone.appendChild(
        el(
          'button',
          {
            type: 'button',
            className: 'btn btn-danger btn-pill btn-block',
            disabled: Boolean(state.inspector.submitting),
            dataset: { inspectorAction: '1', focusKey: triggerFocusKey },
            onClick: () => {
              if (state.inspector) {
                state.inspector.confirmDelete = true;
                renderInspector({ focusKey: cancelFocusKey });
              }
            },
          },
          icon('trash', 'ic-16'),
          triggerLabel,
        ),
      );
    }
    return zone;
  }

  function renderSwitchRow(title, subtitle, checked, onChange, id, options = {}) {
    const baseId = id || `switch-${Array.from(title).map((ch) => ch.codePointAt(0).toString(36)).join('')}`;
    const titleId = `${baseId}-title`;
    const descId = subtitle ? `${baseId}-desc` : null;
    const buttonAttrs = {
      type: 'button',
      role: 'switch',
      'aria-checked': String(Boolean(checked)),
      'aria-labelledby': titleId,
      'aria-describedby': descId,
      className: 'switch-btn',
      onClick: () => onChange(!checked),
    };
    if (options && options.buttonId) buttonAttrs.id = options.buttonId;
    if (options && options.buttonDataset) buttonAttrs.dataset = options.buttonDataset;
    return el(
      'div',
      { className: 'switch-row' },
      el(
        'div',
        { className: 'brand-text' },
        el('span', { id: titleId, className: 'label-lg', text: title }),
        subtitle ? el('span', { id: descId, className: 'label-md text-muted', text: subtitle }) : null,
      ),
      el(
        'button',
        buttonAttrs,
        el('span', { className: 'switch-knob', 'aria-hidden': 'true' }),
      ),
    );
  }

  function fillInspectorSubtaskList(subList, subCountEl, parentId) {
    const subtasks = Array.from(state.tasks.values()).filter((t) => t.parentId === parentId);
    if (subCountEl) subCountEl.textContent = `子任务 (${subtasks.length})`;
    subList.replaceChildren();
    for (const st of subtasks) {
      subList.appendChild(
        el(
          'div',
          { className: 'subtask-row' },
          renderSubtaskToggleButton({
            title: st.title,
            done: st.done,
            onClick: () => toggleTaskDone(st),
          }),
          el('span', { className: `subtask-title truncate${st.done ? ' is-done' : ''}`, text: st.title }),
          el(
            'button',
            {
              type: 'button',
              className: 'icon-btn',
              'aria-label': '删除子任务',
              onClick: async () => {
                const snap = cloneRecord(st);
                const wire = buildWireRecord('task', 'Task', snap, Date.now());
                const ok = await pushWireRecords([wire], null, {
                  preserveInspector: true,
                  preserveTopbar: true,
                });
                if (ok) {
                  pushUndoableEntry({
                    message: `已删除子任务「${snap.title || '未命名'}」`,
                    undoMessage: `已恢复子任务「${snap.title || '未命名'}」`,
                    items: [
                      {
                        typeTag: 'task',
                        kindName: 'Task',
                        record: Object.assign({}, snap, { updatedAt: wire.updatedAt, deletedAt: null }),
                        tombstone: false,
                      },
                    ],
                  });
                  refreshInspectorSubtasks();
                }
              },
            },
            icon('close', 'ic-14'),
          ),
        ),
      );
    }
  }

  function refreshInspectorSubtasks() {
    if (!state.inspector || state.inspector.kind !== 'task') return;
    if (typeof state.inspector.refreshSubtasks === 'function') {
      state.inspector.refreshSubtasks();
      return;
    }
    if (!state.inspector.id) return;
    const subList = document.getElementById('inspector-subtask-list');
    const subCountEl = document.getElementById('inspector-subtask-count');
    if (subList) {
      fillInspectorSubtaskList(subList, subCountEl, state.inspector.id);
    }
  }

  async function toggleTaskDone(task) {
    const prevSnap = cloneRecord(task);
    const nextDone = task.dropped ? false : !task.done;
    const updated = Object.assign({}, task, {
      done: nextDone,
      dropped: false,
      doneAt: nextDone ? Date.now() : null,
    });
    const wire = buildWireRecord('task', 'Task', updated);
    const ok = await pushWireRecords([wire], null, {
      preserveInspector: true,
      preserveTopbar: true,
    });
    if (ok) {
      pushUndoableEntry({
        message: nextDone ? '已标记完成' : '已恢复未完成',
        undoMessage: nextDone ? '已撤销完成状态' : '已撤销未完成状态',
        items: [
          {
            typeTag: 'task',
            kindName: 'Task',
            record: Object.assign({}, prevSnap, { updatedAt: wire.updatedAt, deletedAt: null }),
            tombstone: false,
          },
        ],
      });
      if (state.inspector && state.inspector.kind === 'task') {
        if (task.parentId && task.parentId === state.inspector.id) {
          refreshInspectorSubtasks();
        } else if (state.inspector.id === task.id && !isInspectorDirty()) {
          const fresh = state.tasks.get(task.id);
          if (fresh) openTaskInspector(fresh, false, { force: true });
        }
      }
    }
    return ok;
  }

  /* ==================== Master Render ==================== */
  function renderMainStage() {
    const stage = document.getElementById('main-stage');
    const prevTop = stage.scrollTop;
    const prevLeft = stage.scrollLeft;
    stage.replaceChildren();
    if (state.view === 'timetable') renderTimetableView(stage);
    else if (state.view === 'today') renderTodayView(stage);
    else if (state.view === 'tasks') renderTasksView(stage);
    else if (state.view === 'workstudy') renderWorkStudyView(stage);
    else if (state.view === 'mcp') renderMcpView(stage);
    if (state.view !== 'tasks' && state.view !== 'today') {
      renderBulkActionBar();
    }
    stage.scrollTop = prevTop;
    stage.scrollLeft = prevLeft;
  }

  function flushDeferredBackgroundRefreshes() {
    if (state.isComposing) return;
    const activeEl = document.activeElement;
    if (state.pendingTopbarRefresh) {
      const topbarEl = document.querySelector('.topbar');
      if (!topbarEl || !topbarEl.contains(activeEl) || !isEditableElement(activeEl)) {
        state.pendingTopbarRefresh = false;
        renderTopbar();
      }
    }
    if (state.pendingMainStageRefresh) {
      const mainStageEl = document.getElementById('main-stage');
      if (!mainStageEl || !mainStageEl.contains(activeEl) || !isEditableElement(activeEl)) {
        state.pendingMainStageRefresh = false;
        renderMainStage();
      }
    }
  }

  function renderAll(options = {}) {
    renderTopbar();
    renderMainStage();
    renderCancelledModal();
    renderFocusModal();
    updateTopbarFocusPill();
    if (state.inspector && !options.skipInspectorRender) renderInspector();
  }

  /* ==================== Focus Timer & Focus Statistics ==================== */
  function getFocusedMinutesForTask(taskId) {
    if (!taskId) return 0;
    let sum = 0;
    for (const s of state.focusSessions.values()) {
      if (s.deletedAt != null) continue;
      if (s.status !== 'COMPLETED') continue;
      if (s.taskId === taskId) sum += Math.max(0, Number(s.focusedMinutes) || 0);
    }
    return sum;
  }

  function focusElapsedMs(timer, nowMs = Date.now()) {
    if (!timer) return 0;
    const ref = timer.pausedAtMs != null ? timer.pausedAtMs : nowMs;
    return Math.max(0, ref - timer.startedAtMs - (timer.accumulatedPausedMs || 0));
  }

  function focusTargetMs(timer) {
    if (!timer || timer.mode !== 'POMODORO') return 0;
    const mins = timer.phase === 'BREAK' ? timer.breakMinutes : timer.workMinutes;
    return Math.max(1, mins) * 60000;
  }

  function focusRemainingMs(timer, nowMs = Date.now()) {
    if (!timer || timer.mode !== 'POMODORO') return 0;
    return Math.max(0, focusTargetMs(timer) - focusElapsedMs(timer, nowMs));
  }

  function formatFocusClock(ms) {
    const totalSec = Math.max(0, Math.floor(ms / 1000));
    const hrs = Math.floor(totalSec / 3600);
    const mins = Math.floor((totalSec % 3600) / 60);
    const secs = totalSec % 60;
    if (hrs > 0) return `${pad2(hrs)}:${pad2(mins)}:${pad2(secs)}`;
    return `${pad2(mins)}:${pad2(secs)}`;
  }

  function formatDateKey(ms) {
    const d = new Date(ms);
    return `${d.getFullYear()}-${pad2(d.getMonth() + 1)}-${pad2(d.getDate())}`;
  }

  function ensureFocusTicker() {
    if (state.focusTickTimer) {
      clearInterval(state.focusTickTimer);
      state.focusTickTimer = null;
    }
    if (!state.focusTimer || state.focusTimer.pausedAtMs != null) return;
    state.focusTickTimer = setInterval(() => {
      refreshFocusTimerTick();
    }, 1000);
  }

  function stopFocusTicker() {
    if (state.focusTickTimer) {
      clearInterval(state.focusTickTimer);
      state.focusTickTimer = null;
    }
  }

  function updateTopbarFocusPill() {
    const pill = document.getElementById('topbar-focus-pill');
    const txt = document.getElementById('topbar-focus-text');
    if (!pill || !txt) return;
    const t = state.focusTimer;
    if (!t || t.completedBanner) {
      pill.classList.add('hidden');
      return;
    }
    const now = Date.now();
    const displayMs = t.mode === 'POMODORO' ? focusRemainingMs(t, now) : focusElapsedMs(t, now);
    const prefix = t.phase === 'BREAK' ? '休息 ' : t.pausedAtMs != null ? '已暂停 ' : '专注 ';
    txt.textContent = `${prefix}${formatFocusClock(displayMs)}`;
    pill.classList.remove('hidden');
  }

  async function refreshFocusTimerTick() {
    const t = state.focusTimer;
    if (!t || t.completedBanner) {
      stopFocusTicker();
      updateTopbarFocusPill();
      return;
    }
    const now = Date.now();
    if (t.mode === 'POMODORO' && t.pausedAtMs == null && focusRemainingMs(t, now) <= 0) {
      await handlePomodoroComplete(now);
      return;
    }
    updateTopbarFocusPill();
    const clockEl = document.getElementById('focus-clock-digits');
    if (clockEl) {
      const displayMs = t.mode === 'POMODORO' ? focusRemainingMs(t, now) : focusElapsedMs(t, now);
      clockEl.textContent = formatFocusClock(displayMs);
    }
  }

  async function persistFocusSessionRecord(timer, nowMs) {
    if (!timer || timer.phase !== 'WORK') return null;
    const elapsedMs = focusElapsedMs(timer, nowMs);
    const focusedMinutes = Math.floor(elapsedMs / 60000);
    if (focusedMinutes < 1) {
      return null;
    }
    const session = {
      id: uuid(),
      taskId: timer.taskId,
      courseId: timer.courseId || null,
      mode: timer.mode,
      startedAt: timer.startedAtMs,
      endedAt: nowMs,
      focusedMinutes,
      status: 'COMPLETED',
      updatedAt: nowMs,
      deletedAt: null,
    };
    const wire = buildWireRecord('focusSession', 'FocusSession', session);
    await pushWireRecords([wire], `已保存专注记录（${focusedMinutes} 分钟）`);
    return session;
  }

  async function handlePomodoroComplete(nowMs = Date.now()) {
    const t = state.focusTimer;
    if (!t) return;
    stopFocusTicker();
    if (t.phase === 'WORK') {
      const saved = await persistFocusSessionRecord(t, nowMs);
      const task = state.tasks.get(t.taskId);
      const minutes = saved ? saved.focusedMinutes : t.workMinutes;
      state.focusTimer = {
        taskId: t.taskId,
        courseId: t.courseId,
        mode: t.mode,
        phase: 'WORK',
        workMinutes: t.workMinutes,
        breakMinutes: t.breakMinutes,
        startedAtMs: t.startedAtMs,
        pausedAtMs: nowMs,
        accumulatedPausedMs: t.accumulatedPausedMs,
        completedBanner: {
          taskId: t.taskId,
          taskTitle: task ? task.title : '任务',
          focusedMinutes: minutes,
          breakMinutes: t.breakMinutes,
          fromBreak: false,
        },
      };
      toast(`专注完成！本次专注 ${minutes} 分钟`);
    } else {
      const task = state.tasks.get(t.taskId);
      state.focusTimer = {
        taskId: t.taskId,
        courseId: t.courseId,
        mode: t.mode,
        phase: 'BREAK',
        workMinutes: t.workMinutes,
        breakMinutes: t.breakMinutes,
        startedAtMs: t.startedAtMs,
        pausedAtMs: nowMs,
        accumulatedPausedMs: t.accumulatedPausedMs,
        completedBanner: {
          taskId: t.taskId,
          taskTitle: task ? task.title : '任务',
          focusedMinutes: 0,
          breakMinutes: t.breakMinutes,
          fromBreak: true,
        },
      };
      toast('休息结束，可以继续下一轮专注');
    }
    updateTopbarFocusPill();
    renderMainStage();
    renderFocusModal();
  }

  function openFocusModal({ tab = 'timer', taskId = null, switchPromptTaskId = null } = {}) {
    state.focusModal = {
      tab,
      taskId: taskId || (state.focusTimer && state.focusTimer.taskId) || null,
      switchPromptTaskId,
    };
    renderFocusModal();
  }

  function openFocusModalForTask(taskId) {
    const active = state.focusTimer && !state.focusTimer.completedBanner ? state.focusTimer : null;
    if (active && active.taskId !== taskId) {
      openFocusModal({ tab: 'timer', taskId: active.taskId, switchPromptTaskId: taskId });
      return;
    }
    openFocusModal({ tab: 'timer', taskId, switchPromptTaskId: null });
  }

  function closeFocusModal() {
    state.focusModal = null;
    const modal = document.getElementById('focus-modal');
    if (modal) {
      modal.classList.add('hidden');
      modal.replaceChildren();
    }
  }

  function startFocusTimerForTask(taskId, phase = 'WORK') {
    const task = state.tasks.get(taskId);
    if (!task) {
      toast('请先选择一个任务', true);
      return;
    }
    const now = Date.now();
    state.focusTimer = {
      taskId: task.id,
      courseId: task.courseId || null,
      mode: phase === 'BREAK' ? 'POMODORO' : state.focusConfig.mode,
      phase,
      workMinutes: state.focusConfig.workMinutes,
      breakMinutes: state.focusConfig.breakMinutes,
      startedAtMs: now,
      pausedAtMs: null,
      accumulatedPausedMs: 0,
      completedBanner: null,
    };
    if (state.focusModal) {
      state.focusModal.taskId = task.id;
      state.focusModal.switchPromptTaskId = null;
    }
    ensureFocusTicker();
    updateTopbarFocusPill();
    renderFocusModal();
  }

  function toggleFocusPause() {
    const t = state.focusTimer;
    if (!t || t.completedBanner) return;
    const now = Date.now();
    if (t.pausedAtMs == null) {
      t.pausedAtMs = now;
      stopFocusTicker();
    } else {
      t.accumulatedPausedMs += Math.max(0, now - t.pausedAtMs);
      t.pausedAtMs = null;
      ensureFocusTicker();
    }
    updateTopbarFocusPill();
    renderFocusModal();
  }

  async function stopAndSaveFocusTimer() {
    const t = state.focusTimer;
    if (!t) return;
    const now = Date.now();
    stopFocusTicker();
    state.focusTimer = null;
    updateTopbarFocusPill();
    if (t.phase === 'WORK') {
      const saved = await persistFocusSessionRecord(t, now);
      if (!saved) {
        toast('专注不足 1 分钟，已丢弃本次记录');
      }
    }
    renderMainStage();
    renderFocusModal();
  }

  function abandonFocusTimer() {
    stopFocusTicker();
    state.focusTimer = null;
    updateTopbarFocusPill();
    toast('已放弃本次专注');
    renderFocusModal();
  }

  function computeFocusAnalytics() {
    const completed = Array.from(state.focusSessions.values())
      .filter((s) => s.deletedAt == null && s.status === 'COMPLETED' && (Number(s.focusedMinutes) || 0) >= 1)
      .sort((a, b) => (b.startedAt || 0) - (a.startedAt || 0));

    let totalMinutes = 0;
    const byTask = new Map();
    const byCourse = new Map();
    const byDay = new Map();

    const today = new Date();
    today.setHours(0, 0, 0, 0);
    const weekStartMs = today.getTime() - 6 * 86400000;
    let weekMinutes = 0;

    for (const s of completed) {
      const mins = Math.max(0, Number(s.focusedMinutes) || 0);
      totalMinutes += mins;
      if (s.startedAt >= weekStartMs) weekMinutes += mins;

      const tPrev = byTask.get(s.taskId) || { taskId: s.taskId, minutes: 0, count: 0 };
      tPrev.minutes += mins;
      tPrev.count += 1;
      byTask.set(s.taskId, tPrev);

      const task = state.tasks.get(s.taskId);
      const cid = s.courseId || (task && task.courseId) || '__none__';
      const cPrev = byCourse.get(cid) || { courseId: cid === '__none__' ? null : cid, minutes: 0, count: 0 };
      cPrev.minutes += mins;
      cPrev.count += 1;
      byCourse.set(cid, cPrev);

      const dk = formatDateKey(s.startedAt);
      byDay.set(dk, (byDay.get(dk) || 0) + mins);
    }

    const dailyTrend = [];
    for (let i = 6; i >= 0; i -= 1) {
      const d = new Date(today.getTime() - i * 86400000);
      const dk = formatDateKey(d.getTime());
      dailyTrend.push({
        key: dk,
        label: `${d.getMonth() + 1}/${d.getDate()}`,
        minutes: byDay.get(dk) || 0,
      });
    }

    const taskStats = Array.from(byTask.values())
      .map((item) => {
        const task = state.tasks.get(item.taskId);
        return {
          taskId: item.taskId,
          title: task ? task.title : '已删除任务',
          estimateMinutes: task && Number(task.estimateMinutes) > 0 ? Number(task.estimateMinutes) : null,
          minutes: item.minutes,
          count: item.count,
        };
      })
      .sort((a, b) => b.minutes - a.minutes);

    const courseStats = Array.from(byCourse.values())
      .map((item) => {
        const course = item.courseId ? state.courses.get(item.courseId) : null;
        return {
          courseId: item.courseId,
          name: course ? course.name : '未关联课程',
          minutes: item.minutes,
          count: item.count,
        };
      })
      .sort((a, b) => b.minutes - a.minutes);

    return {
      totalMinutes,
      totalSessions: completed.length,
      weekMinutes,
      dailyTrend,
      taskStats,
      courseStats,
      timeline: completed.slice(0, 20),
    };
  }

  function renderFocusModal() {
    const modal = document.getElementById('focus-modal');
    if (!modal) return;
    if (!state.focusModal) {
      modal.classList.add('hidden');
      modal.replaceChildren();
      return;
    }
    const fm = state.focusModal;
    const card = el('section', { className: 'focus-modal-card surface-card' });

    const head = el(
      'div',
      { className: 'focus-modal-head' },
      el('h2', { id: 'focus-modal-title', className: 'title-md', text: fm.tab === 'stats' ? '专注统计' : '专注计时器' }),
      renderSegmentedControl({
        ariaLabel: '专注面板切换',
        options: [
          ['timer', '专注计时'],
          ['stats', '专注统计'],
        ],
        activeValue: fm.tab,
        onSelect: (val) => {
          fm.tab = val;
          renderFocusModal();
        },
      }),
      el(
        'button',
        {
          type: 'button',
          className: 'icon-btn',
          'aria-label': '关闭专注面板',
          onClick: () => closeFocusModal(),
        },
        icon('close', 'ic-18'),
      ),
    );
    card.appendChild(head);

    if (fm.tab === 'timer') {
      renderFocusTimerTab(card, fm);
    } else {
      renderFocusStatsTab(card);
    }

    modal.replaceChildren(card);
    modal.classList.remove('hidden');
  }

  function renderFocusTimerTab(container, fm) {
    const active = state.focusTimer && !state.focusTimer.completedBanner ? state.focusTimer : null;
    const banner = state.focusTimer && state.focusTimer.completedBanner ? state.focusTimer.completedBanner : null;

    if (fm.switchPromptTaskId && active) {
      const curTask = state.tasks.get(active.taskId);
      const nextTask = state.tasks.get(fm.switchPromptTaskId);
      container.appendChild(
        el(
          'div',
          { className: 'focus-alert-card', id: 'focus-switch-prompt' },
          el('strong', { className: 'label-lg', text: '切换专注任务？' }),
          el('p', {
            className: 'body-md',
            text: `当前正在专注「${curTask ? curTask.title : '当前任务'}」，是否结束当前计时并切换至「${nextTask ? nextTask.title : '新任务'}」？`,
          }),
          el(
            'div',
            { className: 'focus-alert-actions' },
            el(
              'button',
              {
                id: 'focus-switch-confirm-btn',
                type: 'button',
                className: 'btn btn-primary btn-pill btn-sm',
                onClick: async () => {
                  const targetId = fm.switchPromptTaskId;
                  await stopAndSaveFocusTimer();
                  startFocusTimerForTask(targetId, 'WORK');
                },
              },
              '结束并切换',
            ),
            el(
              'button',
              {
                type: 'button',
                className: 'btn btn-soft btn-pill btn-sm',
                onClick: () => {
                  fm.switchPromptTaskId = null;
                  renderFocusModal();
                },
              },
              '继续当前任务',
            ),
          ),
        ),
      );
    }

    if (banner) {
      const task = state.tasks.get(banner.taskId);
      container.appendChild(
        el(
          'div',
          { className: 'focus-alert-card', id: 'focus-completed-banner' },
          el('strong', {
            className: 'label-lg',
            text: banner.fromBreak ? '休息时间到' : `专注完成 · ${banner.focusedMinutes} 分钟`,
          }),
          el('p', {
            className: 'body-md',
            text: banner.fromBreak
              ? '准备好开始下一轮专注了吗？'
              : `已完成「${banner.taskTitle}」的一轮专注，休息 ${banner.breakMinutes} 分钟或标记任务完成？`,
          }),
          el(
            'div',
            { className: 'focus-alert-actions' },
            !banner.fromBreak
              ? el(
                  'button',
                  {
                    type: 'button',
                    className: 'btn btn-primary btn-pill btn-sm',
                    onClick: () => startFocusTimerForTask(banner.taskId, 'BREAK'),
                  },
                  `开始 ${banner.breakMinutes} 分钟休息`,
                )
              : null,
            !banner.fromBreak && task && !task.done
              ? el(
                  'button',
                  {
                    type: 'button',
                    className: 'btn btn-soft btn-pill btn-sm',
                    onClick: async () => {
                      await toggleTaskDone(task);
                      state.focusTimer = null;
                      renderFocusModal();
                    },
                  },
                  '标记任务完成',
                )
              : null,
            el(
              'button',
              {
                type: 'button',
                className: 'btn btn-soft btn-pill btn-sm',
                onClick: () => {
                  state.focusTimer = null;
                  renderFocusModal();
                },
              },
              '关闭提示',
            ),
          ),
        ),
      );
    }

    const activeTasks = Array.from(state.tasks.values()).filter((t) => !t.done && !t.dropped && !isParcelTask(t));
    if (!fm.taskId && activeTasks.length > 0) {
      fm.taskId = activeTasks[0].id;
    }
    const selectedTask = (active ? state.tasks.get(active.taskId) : null) || (fm.taskId ? state.tasks.get(fm.taskId) : null);
    const course = selectedTask && selectedTask.courseId ? state.courses.get(selectedTask.courseId) : null;

    const taskBanner = el(
      'div',
      { className: 'focus-task-banner' },
      el(
        'div',
        { className: 'inspector-focus-meta' },
        el('span', { className: 'label-md text-muted', text: '当前关联任务' }),
        el('strong', { className: 'body-lg', text: selectedTask ? selectedTask.title : '暂无未完成任务' }),
      ),
      course
        ? el('span', {
            className: 'course-chip',
            dataset: { color: ((course.colorIndex || 0) % 8 + 8) % 8 },
            text: course.name,
          })
        : null,
    );
    container.appendChild(taskBanner);

    if (!active && activeTasks.length > 1) {
      container.appendChild(
        el(
          'select',
          {
            id: 'focus-task-select',
            className: 'tonal-select',
            'aria-label': '选择专注任务',
            onChange: (e) => {
              fm.taskId = e.target.value;
              renderFocusModal();
            },
          },
          activeTasks.map((t) => el('option', { value: t.id, selected: fm.taskId === t.id, text: t.title })),
        ),
      );
    }

    if (!active) {
      container.appendChild(
        el(
          'div',
          { className: 'focus-presets-row' },
          renderSegmentedControl({
            ariaLabel: '计时模式',
            options: [
              ['POMODORO', '番茄钟'],
              ['STOPWATCH', '正计时'],
            ],
            activeValue: state.focusConfig.mode,
            onSelect: (val) => {
              state.focusConfig.mode = val;
              renderFocusModal();
            },
          }),
          state.focusConfig.mode === 'POMODORO'
            ? el(
                'div',
                { className: 'focus-preset-chips' },
                [15, 25, 45, 60].map((m) =>
                  el(
                    'button',
                    {
                      type: 'button',
                      className: `chip${state.focusConfig.workMinutes === m ? ' is-active' : ''}`,
                      onClick: () => {
                        state.focusConfig.workMinutes = m;
                        renderFocusModal();
                      },
                    },
                    `${m} 分钟`,
                  ),
                ),
              )
            : null,
        ),
      );
    }

    const now = Date.now();
    const displayMs = active
      ? active.mode === 'POMODORO'
        ? focusRemainingMs(active, now)
        : focusElapsedMs(active, now)
      : state.focusConfig.mode === 'POMODORO'
        ? state.focusConfig.workMinutes * 60000
        : 0;

    const phaseText = active
      ? active.phase === 'BREAK'
        ? '休息中'
        : active.pausedAtMs != null
          ? '已暂停'
          : active.mode === 'POMODORO'
            ? '番茄钟专注中'
            : '正计时专注中'
      : state.focusConfig.mode === 'POMODORO'
        ? `番茄钟 · 工作 ${state.focusConfig.workMinutes}m / 休息 ${state.focusConfig.breakMinutes}m`
        : '自由正计时 · 随时结束保存';

    const controls = el('div', { className: 'focus-controls' });
    if (!active) {
      controls.appendChild(
        el(
          'button',
          {
            id: 'focus-start-btn',
            type: 'button',
            className: 'btn btn-primary btn-pill',
            disabled: !selectedTask,
            onClick: () => startFocusTimerForTask(selectedTask.id, 'WORK'),
          },
          icon('play', 'ic-18'),
          ' 开始专注',
        ),
      );
    } else {
      controls.appendChild(
        el(
          'button',
          {
            id: 'focus-pause-btn',
            type: 'button',
            className: 'btn btn-primary btn-pill',
            onClick: () => toggleFocusPause(),
          },
          icon(active.pausedAtMs != null ? 'play' : 'pause', 'ic-18'),
          active.pausedAtMs != null ? ' 继续' : ' 暂停',
        ),
      );
      controls.appendChild(
        el(
          'button',
          {
            id: 'focus-finish-btn',
            type: 'button',
            className: 'btn btn-soft btn-pill',
            onClick: () => stopAndSaveFocusTimer(),
          },
          icon('check', 'ic-18'),
          ' 结束并保存',
        ),
      );
      controls.appendChild(
        el(
          'button',
          {
            id: 'focus-abandon-btn',
            type: 'button',
            className: 'btn btn-soft btn-pill',
            onClick: () => abandonFocusTimer(),
          },
          icon('stop', 'ic-18'),
          ' 放弃',
        ),
      );
    }

    container.appendChild(
      el(
        'div',
        { className: 'focus-clock-card' },
        el('span', { className: 'badge badge--focus', text: phaseText }),
        el('div', { id: 'focus-clock-digits', className: 'focus-clock-digits tabular', text: formatFocusClock(displayMs) }),
        controls,
      ),
    );
  }

  function renderFocusStatsTab(container) {
    const stats = computeFocusAnalytics();
    container.appendChild(
      el(
        'div',
        { className: 'focus-stats-grid' },
        el(
          'div',
          { className: 'focus-metric-card' },
          el('span', { className: 'label-md text-muted', text: '累计专注' }),
          el('span', { className: 'focus-metric-value tabular', text: `${stats.totalMinutes} 分钟` }),
        ),
        el(
          'div',
          { className: 'focus-metric-card' },
          el('span', { className: 'label-md text-muted', text: '专注次数' }),
          el('span', { className: 'focus-metric-value tabular', text: `${stats.totalSessions} 次` }),
        ),
        el(
          'div',
          { className: 'focus-metric-card' },
          el('span', { className: 'label-md text-muted', text: '近 7 天' }),
          el('span', { className: 'focus-metric-value tabular', text: `${stats.weekMinutes} 分钟` }),
        ),
      ),
    );

    // 7-day trend
    const maxDay = Math.max(1, ...stats.dailyTrend.map((d) => d.minutes));
    container.appendChild(
      el(
        'div',
        { className: 'focus-section' },
        el('h3', { className: 'label-lg', text: '近 7 天趋势' }),
        el(
          'div',
          { className: 'focus-trend-grid' },
          stats.dailyTrend.map((d) =>
            el(
              'div',
              { className: 'focus-trend-col' },
              el('span', { className: 'label-md tabular', text: `${d.minutes}m` }),
              el('progress', { className: 'focus-progress', value: d.minutes, max: maxDay, 'aria-label': `${d.label} ${d.minutes} 分钟` }),
              el('span', { className: 'label-md text-muted tabular', text: d.label }),
            ),
          ),
        ),
      ),
    );

    if (stats.totalSessions === 0) {
      container.appendChild(
        el('p', { className: 'body-md text-muted', text: '暂无专注记录，点击任意任务旁的播放按钮即可开始专注。' }),
      );
      return;
    }

    // Per-task vs estimate
    container.appendChild(
      el(
        'div',
        { className: 'focus-section' },
        el('h3', { className: 'label-lg', text: '任务专注统计（实际 vs 预计）' }),
        el(
          'div',
          { className: 'focus-list' },
          stats.taskStats.map((t) => {
            const maxVal = t.estimateMinutes ? Math.max(t.estimateMinutes, t.minutes) : Math.max(1, stats.taskStats[0].minutes);
            const rightLabel = t.estimateMinutes ? `${t.minutes} / ${t.estimateMinutes} 分钟` : `${t.minutes} 分钟 · ${t.count} 次`;
            return el(
              'div',
              { className: 'focus-stat-row' },
              el(
                'div',
                { className: 'focus-stat-row-top' },
                el('span', { className: 'body-md truncate', text: t.title }),
                el('span', { className: 'label-md text-muted tabular', text: rightLabel }),
              ),
              el('progress', { className: 'focus-progress', value: t.minutes, max: maxVal }),
            );
          }),
        ),
      ),
    );

    // Per-course breakdown
    container.appendChild(
      el(
        'div',
        { className: 'focus-section' },
        el('h3', { className: 'label-lg', text: '课程分布' }),
        el(
          'div',
          { className: 'focus-list' },
          stats.courseStats.map((c) =>
            el(
              'div',
              { className: 'focus-stat-row' },
              el(
                'div',
                { className: 'focus-stat-row-top' },
                el('span', { className: 'body-md truncate', text: c.name }),
                el('span', { className: 'label-md text-muted tabular', text: `${c.minutes} 分钟 · ${c.count} 次` }),
              ),
              el('progress', { className: 'focus-progress', value: c.minutes, max: Math.max(1, stats.totalMinutes) }),
            ),
          ),
        ),
      ),
    );

    // Timeline
    container.appendChild(
      el(
        'div',
        { className: 'focus-section' },
        el('h3', { className: 'label-lg', text: '最近专注记录' }),
        el(
          'div',
          { className: 'focus-list' },
          stats.timeline.map((s) => {
            const task = state.tasks.get(s.taskId);
            const d = new Date(s.startedAt);
            const ts = `${d.getMonth() + 1}/${d.getDate()} ${pad2(d.getHours())}:${pad2(d.getMinutes())}`;
            return el(
              'div',
              { className: 'focus-timeline-row' },
              el(
                'div',
                { className: 'inspector-focus-meta' },
                el('span', { className: 'body-md truncate', text: task ? task.title : '已删除任务' }),
                el('span', { className: 'label-md text-muted tabular', text: `${ts} · ${s.mode === 'POMODORO' ? '番茄钟' : '正计时'}` }),
              ),
              el('span', { className: 'badge badge--sm badge--focus tabular', text: `${s.focusedMinutes} 分钟` }),
            );
          }),
        ),
      ),
    );
  }

  /* ==================== Bootstrap & Event Binding ==================== */
  function hydrateStaticIcons() {
    document.querySelectorAll('[data-icon-slot]').forEach((slot) => {
      const name = slot.dataset.iconSlot;
      const size = slot.dataset.iconSize || 'ic-20';
      slot.replaceChildren(icon(name, size));
    });
  }

  function bindGlobalEvents() {
    document.querySelectorAll('[data-theme-choice]').forEach((btn) => {
      btn.addEventListener('click', () => applyTheme(btn.dataset.themeChoice));
    });

    document.querySelectorAll('#nav-list .nav-item').forEach((btn) => {
      btn.addEventListener('click', () => switchView(btn.dataset.view));
    });

    document.getElementById('sidebar-theme-btn').addEventListener('click', cycleTheme);
    document.getElementById('sidebar-logout-btn').addEventListener('click', doLogout);
    const topbarSearchBtn = document.getElementById('topbar-search-btn');
    if (topbarSearchBtn) topbarSearchBtn.addEventListener('click', () => openCommandPalette());
    const commandPaletteModal = document.getElementById('command-palette-modal');
    if (commandPaletteModal) {
      commandPaletteModal.addEventListener('click', (e) => {
        if (e.target === commandPaletteModal) closeCommandPalette({ restoreFocus: true });
      });
    }
    const topbarShortcutsBtn = document.getElementById('topbar-shortcuts-btn');
    if (topbarShortcutsBtn) topbarShortcutsBtn.addEventListener('click', toggleShortcutHelp);
    const topbarThemeBtn = document.getElementById('topbar-theme-btn');
    if (topbarThemeBtn) topbarThemeBtn.addEventListener('click', cycleTheme);
    const topbarLogoutBtn = document.getElementById('topbar-logout-btn');
    if (topbarLogoutBtn) topbarLogoutBtn.addEventListener('click', doLogout);
    const skipLink = document.getElementById('skip-to-main');
    if (skipLink) {
      skipLink.addEventListener('click', () => {
        const mainStage = document.getElementById('main-stage');
        if (mainStage) mainStage.focus();
      });
    }
    document.getElementById('sync-status-btn').addEventListener('click', () => pullSync(false));
    document.getElementById('connection-retry-btn').addEventListener('click', () => pullSync(false));
    document.getElementById('gate-retry-btn').addEventListener('click', async () => {
      const reachable = await probeGateHost();
      if (!reachable) return;
      const errEl = document.getElementById('gate-error');
      if (errEl) errEl.classList.add('hidden');
      if (state.token) {
        try {
          const res = await apiFetch('/api/v1/me');
          if (res.ok) {
            state.user = await res.json();
            setConnectionState('online');
            showWorkbench();
            await pullSync(true);
          }
        } catch (err) {
          if (!err || err.code !== 'unauthorized') {
            setGateHostStatus('offline');
            showGate((err && err.message) || '无法连接到手机端服务，请确认局域网服务已开启');
          }
        }
      }
    });
    document.getElementById('inspector-close-btn').addEventListener('click', () => closeInspector());
    document.getElementById('drawer-scrim').addEventListener('click', () => closeInspector());

    const onUserActivity = () => resetIdlePollBackoff({ reschedule: true });
    document.addEventListener('pointerdown', onUserActivity, { passive: true });
    document.addEventListener('keydown', onUserActivity, { passive: true });
    document.addEventListener('input', onUserActivity, { passive: true });

    document.addEventListener('visibilitychange', () => {
      if (document.visibilityState !== 'visible') {
        clearPollTimers();
        return;
      }
      refreshFocusTimerTick();
      resetIdlePollBackoff();
      if (state.token && state.pollingActive) {
        if (!state.pullInFlight) {
          pullSync(false, { passive: true });
        } else {
          scheduleNextSyncPoll();
        }
        scheduleNextMcpPoll();
      }
    });

    window.addEventListener('focus', () => {
      if (!state.token || !state.pollingActive || document.visibilityState !== 'visible') return;
      resetIdlePollBackoff({ reschedule: true });
      if (state.connectionState !== 'online' && !state.pullInFlight) {
        pullSync(false, { passive: true });
      } else if (!state.pollTimer) {
        scheduleNextSyncPoll();
      }
    });

    window.addEventListener('online', () => {
      if (state.token && state.pollingActive) {
        if (!state.pullInFlight) {
          pullSync(false, { passive: true });
        }
      } else if (!state.token) {
        probeGateHost();
      }
    });

    window.addEventListener('offline', () => {
      if (state.token) {
        state.consecutivePollFailures = Math.max(2, state.consecutivePollFailures);
        setConnectionState('offline', '当前设备已断开网络连接，恢复后将自动重连');
        clearPollTimers();
      } else {
        setGateHostStatus('offline');
      }
    });

    const shortcutModal = document.getElementById('shortcut-help-modal');
    if (shortcutModal) {
      shortcutModal.addEventListener('click', (e) => {
        if (e.target === shortcutModal) closeShortcutHelp({ restoreFocus: true });
      });
    }

    const cancelledModal = document.getElementById('cancelled-recovery-modal');
    if (cancelledModal) {
      cancelledModal.addEventListener('click', (e) => {
        if (e.target === cancelledModal) closeCancelledModal({ restoreFocus: true });
      });
    }

    const slotPickerModal = document.getElementById('slot-picker-modal');
    if (slotPickerModal) {
      slotPickerModal.addEventListener('click', (e) => {
        if (e.target === slotPickerModal) closeSlotPickerModal({ restoreFocus: true });
      });
    }

    const topbarFocusPill = document.getElementById('topbar-focus-pill');
    if (topbarFocusPill) {
      topbarFocusPill.addEventListener('click', () => openFocusModal({ tab: 'timer' }));
    }

    const focusModalEl = document.getElementById('focus-modal');
    if (focusModalEl) {
      focusModalEl.addEventListener('click', (e) => {
        if (e.target === focusModalEl) closeFocusModal();
      });
    }

    let resizeLaneTimer = null;
    window.addEventListener('resize', () => {
      if (resizeLaneTimer) clearTimeout(resizeLaneTimer);
      resizeLaneTimer = setTimeout(() => {
        resizeLaneTimer = null;
        const nextLanes = computeTimetableMaxLanes();
        if (nextLanes !== state.timetableMaxLanes) {
          state.timetableMaxLanes = nextLanes;
          if (state.token && state.view === 'timetable') {
            renderMainStage();
          }
        }
      }, 120);
    });

    document.addEventListener('click', (e) => {
      if (state.weekPopoverOpen && !(e.target && e.target.closest && e.target.closest('.week-switcher'))) {
        closeWeekPopover(true, { restoreFocus: false });
      }
      if (state.createMenuOpen && !(e.target && e.target.closest && e.target.closest('#primary-create-split'))) {
        closeCreateMenu({ restoreFocus: false });
      }
    });

    document.getElementById('primary-create-btn').addEventListener('click', () => {
      closeCreateMenu({ restoreFocus: false });
      if (state.view === 'timetable') openCourseInspector(null);
      else if (state.view === 'workstudy') openWorkStudyShiftInspector();
      else if (state.view === 'mcp') fetchMcpStatus(false);
      else {
        const defaults = buildTaskContextDefaults();
        openTaskInspector(null, defaults.source === 'PARCEL', { defaults });
      }
    });

    const createMenuBtn = document.getElementById('primary-create-menu-btn');
    if (createMenuBtn) {
      createMenuBtn.addEventListener('click', () => {
        toggleCreateMenu();
      });
    }

    // Track CJK IME composition & flush deferred background refreshes safely
    document.addEventListener('compositionstart', () => {
      state.isComposing = true;
    });
    document.addEventListener('compositionend', () => {
      state.isComposing = false;
      setTimeout(flushDeferredBackgroundRefreshes, 0);
    });
    document.addEventListener('focusout', () => {
      setTimeout(flushDeferredBackgroundRefreshes, 0);
    });

    inspectorFocus.bindViewportListener();

    // Close bulk action popover on outside click
    document.addEventListener('click', (e) => {
      if (!state.bulkPopover) return;
      const bar = document.getElementById('bulk-action-bar');
      const popRoot = document.getElementById('bulk-popover-root');
      const inBar = Boolean(bar && bar.contains(e.target));
      const inPopover = Boolean(popRoot && popRoot.contains(e.target));
      if (!inBar && !inPopover) {
        state.bulkPopover = null;
        renderBulkActionBar();
      }
    });

    const bulkBarEl = document.getElementById('bulk-action-bar');
    if (bulkBarEl) {
      bulkBarEl.addEventListener('scroll', () => {
        if (state.bulkPopover) positionBulkPopover();
      }, { passive: true });
    }
    window.addEventListener('resize', () => {
      if (state.bulkPopover) positionBulkPopover();
    }, { passive: true });

    // Desktop keyboard shortcuts
    document.addEventListener('keydown', (e) => {
      if (!state.token) return;
      if (e.isComposing || e.keyCode === 229 || state.isComposing) return;
      const target = e.target;
      const tag = (target && target.tagName) || '';
      const inEditable =
        tag === 'INPUT' ||
        tag === 'TEXTAREA' ||
        tag === 'SELECT' ||
        Boolean(target && target.isContentEditable);
      if (e.key === 'Escape') {
        if (state.confirmDialog) {
          if (!state.confirmDialog.submitting) closeConfirmDialog({ restoreFocus: true });
          return;
        }
        if (state.commandPalette) {
          closeCommandPalette({ restoreFocus: true });
          return;
        }
        if (state.focusModal) {
          closeFocusModal();
          return;
        }
        if (state.slotPickerModal) {
          closeSlotPickerModal({ restoreFocus: true });
          return;
        }
        if (state.batchPreview) {
          closeBatchPreviewModal();
          return;
        }
        if (state.bulkPopover) {
          state.bulkPopover = null;
          renderBulkActionBar();
          return;
        }
        if (state.cancelledModal) {
          closeCancelledModal({ restoreFocus: true });
          return;
        }
        if (state.shortcutHelpOpen) {
          closeShortcutHelp({ restoreFocus: true });
          return;
        }
        if (state.weekPopoverOpen) {
          closeWeekPopover(true, { restoreFocus: true });
          return;
        }
        if (state.createMenuOpen) {
          closeCreateMenu({ restoreFocus: true });
          return;
        }
        if (state.selectedTaskIds.size > 0 && !state.inspector) {
          clearTaskSelection();
          return;
        }
        if (state.inspector) closeInspector();
        return;
      }
      if (
        state.shortcutsEnabled &&
        !state.confirmDialog &&
        !state.batchPreview &&
        (e.metaKey || e.ctrlKey) &&
        !e.altKey &&
        !e.shiftKey &&
        e.key.toLowerCase() === 'k'
      ) {
        e.preventDefault();
        toggleCommandPalette();
        return;
      }
      if (state.batchPreview) return;
      if (
        !inEditable &&
        !state.inspector &&
        (state.view === 'tasks' || state.view === 'today') &&
        e.shiftKey &&
        !e.ctrlKey &&
        !e.metaKey &&
        !e.altKey &&
        (e.key === 'ArrowDown' || e.key === 'ArrowUp')
      ) {
        if (moveKeyboardRangeSelection(e.key === 'ArrowDown' ? 1 : -1)) {
          e.preventDefault();
          return;
        }
      }
      if (
        !shortcutHelpFocus.isModalOpen() &&
        !cancelledModalFocus.isModalOpen() &&
        state.inspector &&
        (e.ctrlKey || e.metaKey) &&
        e.key === 'Enter'
      ) {
        const panel = document.getElementById('inspector');
        const form = document.getElementById('inspector-form');
        if (panel && !panel.classList.contains('hidden') && form && (panel.contains(target) || !inEditable)) {
          e.preventDefault();
          if (typeof form.requestSubmit === 'function') {
            form.requestSubmit();
          } else {
            form.dispatchEvent(new Event('submit', { cancelable: true, bubbles: true }));
          }
        }
        return;
      }
      if (
        state.shortcutHelpOpen &&
        state.shortcutsEnabled &&
        !inEditable &&
        !e.ctrlKey &&
        !e.metaKey &&
        !e.altKey &&
        e.key === '?'
      ) {
        e.preventDefault();
        closeShortcutHelp({ restoreFocus: true });
        return;
      }
      if (isAnyModalOpen()) return;
      if ((e.ctrlKey || e.metaKey) && !e.shiftKey && !e.altKey && e.key.toLowerCase() === 'z') {
        if (!inEditable && state.undoStack.length > 0) {
          e.preventDefault();
          performUndo();
        }
        return;
      }
      if (!state.shortcutsEnabled || inEditable || e.ctrlKey || e.metaKey || e.altKey || e.isComposing) return;

      if (VIEW_SHORTCUT_MAP[e.key]) {
        e.preventDefault();
        switchView(VIEW_SHORTCUT_MAP[e.key]);
      } else if (e.key === '?') {
        e.preventDefault();
        toggleShortcutHelp();
      } else if (e.key === 'n' || e.key === 'N') {
        if (state.view === 'mcp') return;
        e.preventDefault();
        closeCreateMenu({ restoreFocus: false });
        if (state.view === 'timetable') openCourseInspector(null);
        else if (state.view === 'workstudy') openWorkStudyShiftInspector();
        else {
          const defaults = buildTaskContextDefaults();
          openTaskInspector(null, defaults.source === 'PARCEL', { defaults });
        }
      } else if (e.key === 'e' || e.key === 'E') {
        if (!isInspectorCompatible('event', state.view)) return;
        e.preventDefault();
        closeCreateMenu({ restoreFocus: false });
        openEventInspector(null);
      } else if (e.key === '/' && !e.ctrlKey && !e.metaKey && !e.altKey) {
        e.preventDefault();
        if (state.view !== 'tasks') {
          switchView('tasks');
          if (state.view !== 'tasks') return;
        }
        if (state.taskFilter !== 'all' || state.taskListFilter) {
          state.taskFilter = 'all';
          state.taskListFilter = '';
          renderAll();
        }
        const search = document.getElementById('task-search-input');
        if (search) {
          search.focus();
          search.select();
        }
      } else if (e.key === '[') {
        if (state.view === 'timetable') {
          if (state.currentWeek > 1) {
            setCurrentWeek(state.currentWeek - 1, { closePopover: true });
          }
        } else if (state.view === 'workstudy') {
          state.workStudyMonth = shiftYearMonth(state.workStudyMonth, -1);
          renderAll({ skipInspectorRender: true });
        }
      } else if (e.key === ']') {
        if (state.view === 'timetable') {
          const sem = getActiveSemester();
          const maxW = (sem && sem.totalWeeks) || 20;
          if (state.currentWeek < maxW) {
            setCurrentWeek(state.currentWeek + 1, { closePopover: true });
          }
        } else if (state.view === 'workstudy') {
          state.workStudyMonth = shiftYearMonth(state.workStudyMonth, 1);
          renderAll({ skipInspectorRender: true });
        }
      }
    });
  }

  async function boot() {
    applyTheme(state.theme);
    hydrateStaticIcons();
    initPinGate();
    bindGlobalEvents();

    const reachable = await probeGateHost();
    if (!reachable) {
      showGate('无法连接到手机端服务，请确认局域网服务已开启');
      return;
    }

    if (state.token) {
      try {
        const res = await apiFetch('/api/v1/me');
        if (res.ok) {
          state.user = await res.json();
          setConnectionState('online');
          showWorkbench();
          await pullSync(true);
          return;
        }
      } catch (err) {
        if (err && err.code === 'unauthorized') {
          return;
        }
        setGateHostStatus('offline');
        showGate((err && err.message) || '无法连接到手机端服务，请确认局域网服务已开启');
        return;
      }
    }
    showGate();
  }

  boot();
})();
