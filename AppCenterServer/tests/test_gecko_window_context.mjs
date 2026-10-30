import test from 'node:test';
import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';

const source = await readFile(new URL('../apps/tools/gecko/SpatialWindowContext.sys.mjs', import.meta.url), 'utf8');
let serial = 0;
const CHROME = 0x80000000, DIALOG = 0x40000000, DEPENDENT = 0x10000000;
const auxiliary = (CHROME | DIALOG | 0x80) >>> 0;

async function setup({ processType = 0, hasCreator = true, behavior } = {}) {
  const calls = [], observers = new Map(), notifications = new Set();
  const windows = [];
  const original = { createChromeWindow(parent, flags, info, cancel) {
    calls.push({ parent, flags, info, cancel });
    if (behavior) return behavior(parent, flags, info, cancel);
    cancel.value = false; return 'native-window';
  } };
  let factory, installs = 0;
  globalThis.Ci = { nsIWebBrowserChrome: {
    CHROME_OPENAS_CHROME: CHROME, CHROME_OPENAS_DIALOG: DIALOG, CHROME_DEPENDENT: DEPENDENT,
  }, nsIXULRuntime: { PROCESS_TYPE_DEFAULT: 0 } };
  globalThis.ChromeUtils = { generateQI: () => function () { return this; } };
  globalThis.Cc = { '@mozilla.org/toolkit/app-startup;1': {
    getService: () => ({ QueryInterface: () => original }),
  } };
  globalThis.Services = { appinfo: { processType }, ww: {
    hasWindowCreator: () => hasCreator,
    getWindowEnumerator: () => windows.values(),
    registerNotification: o => notifications.add(o),
    unregisterNotification: o => notifications.delete(o),
    setWindowCreator: c => { factory = c; installs++; },
  }, obs: {
    addObserver: (o, topic) => observers.set(topic, o),
    removeObserver: (_, topic) => observers.delete(topic),
  } };
  Object.defineProperty(Services, 'focus', { get() { throw new Error('focus guessing is forbidden'); } });
  const { SpatialWindowContext: integration } = await import('data:text/javascript;base64,' +
    Buffer.from(source + '\n// test-instance-' + serial++).toString('base64'));
  function window(system = true) {
    const handlers = new Map();
    const chrome = {};
    const win = { closed: false, document: { nodePrincipal: { isSystemPrincipal: system } },
      docShell: { treeOwner: { QueryInterface: () => ({ getInterface: () => chrome }) } },
      addEventListener: (type, handler) => handlers.set(type, handler),
      removeEventListener: type => handlers.delete(type),
    };
    windows.push(win);
    for (const observer of notifications) observer.observe(win, 'domwindowopened');
    return { win, chrome, handlers };
  }
  function dispatch(target, { trusted = true, owner = target.win } = {}) {
    const event = { isTrusted: trusted, eventPhase: 2, composedPath: () => [{ ownerGlobal: owner }] };
    target.handlers.get('command')(event);
    return event;
  }
  return { calls, observers, notifications, integration, window, dispatch,
    get factory() { return factory; }, get installs() { return installs; } };
}

test('dialog follows its dispatching second window, independent of application identity or focus', async () => {
  const s = await setup(); s.integration.install();
  s.window(); const second = s.window(); const event = s.dispatch(second);
  assert.equal(s.factory.createChromeWindow(null, auxiliary, null, {}), 'native-window');
  assert.equal(s.calls[0].parent, second.chrome);
  assert.equal(s.calls[0].flags, (auxiliary | DEPENDENT) >>> 0);
  event.eventPhase = 0;
});

test('explicit parent wins over another dispatching window', async () => {
  const s = await setup(); s.integration.install(); const a = s.window(), b = s.window();
  s.dispatch(b); s.factory.createChromeWindow(a.chrome, auxiliary, null, {});
  assert.equal(s.calls[0].parent, a.chrome);
});

test('dialog=no primary keeps its original flags and native creation behavior', async () => {
  const s = await setup(); s.integration.install(); const a = s.window(); s.dispatch(a);
  const flags = (CHROME | 0x80) >>> 0;
  s.factory.createChromeWindow(a.chrome, flags, null, {});
  assert.equal(s.calls[0].parent, a.chrome);
  assert.equal(s.calls[0].flags, flags);
});

test('completed event is unusable even when its source and event objects still exist', async () => {
  const s = await setup(); s.integration.install(); const a = s.window();
  const event = s.dispatch(a); event.eventPhase = 0;
  s.factory.createChromeWindow(null, auxiliary, null, {});
  assert.equal(s.calls[0].parent, null); assert.equal(s.calls[0].flags, auxiliary);
});

test('untrusted events, content windows and different event owners cannot supply a parent', async () => {
  for (const kind of ['untrusted', 'content', 'foreign']) {
    const s = await setup(); s.integration.install(); const a = s.window(kind !== 'content');
    s.dispatch(a, { trusted: kind !== 'untrusted', owner: kind === 'foreign' ? {} : a.win });
    s.factory.createChromeWindow(null, auxiliary, null, {});
    assert.equal(s.calls[0].parent, null, kind);
  }
});

test('content-created windows do not gain a chrome parent', async () => {
  const s = await setup(); s.integration.install(); const a = s.window(); s.dispatch(a);
  s.factory.createChromeWindow(null, DIALOG, null, {});
  assert.equal(s.calls[0].parent, null); assert.equal(s.calls[0].flags, DIALOG);
});

test('closed source cannot supply a parent', async () => {
  const s = await setup(); s.integration.install(); const a = s.window(); s.dispatch(a);
  a.win.closed = true; s.factory.createChromeWindow(null, auxiliary, null, {});
  assert.equal(s.calls[0].parent, null);
});

test('native cancel and info are forwarded exactly once', async () => {
  const s = await setup({ behavior: (_, __, ___, cancel) => { cancel.value = true; return null; } });
  s.integration.install(); const a = s.window(); s.dispatch(a); const info = {}, cancel = {};
  assert.equal(s.factory.createChromeWindow(null, auxiliary, info, cancel), null);
  assert.equal(cancel.value, true); assert.equal(s.calls.length, 1); assert.equal(s.calls[0].info, info);
});

test('native exception propagates without retrying an unparented window', async () => {
  const failure = new Error('native creation rejected');
  const s = await setup({ behavior: () => { throw failure; } }); s.integration.install();
  const a = s.window(); s.dispatch(a);
  assert.throws(() => s.factory.createChromeWindow(null, auxiliary, null, {}), e => e === failure);
  assert.equal(s.calls.length, 1);
});

test('installation is idempotent and shutdown detaches context observation', async () => {
  const s = await setup(); const a = s.window();
  assert.equal(s.integration.install(), true); assert.equal(s.integration.install(), true);
  s.dispatch(a); const observer = s.observers.get('quit-application-granted');
  observer.observe(null, 'quit-application-granted');
  assert.equal(s.installs, 1); assert.equal(s.notifications.size, 0); assert.equal(a.handlers.size, 0);
  s.factory.createChromeWindow(null, auxiliary, null, {});
  assert.equal(s.calls[0].parent, null); assert.equal(s.calls[0].flags, auxiliary);
});

test('initial document unload does not retire a live chrome window', async () => {
  const s = await setup(); s.integration.install(); const a = s.window();
  a.handlers.get('unload')?.();
  assert.equal(typeof a.handlers.get('command'), 'function');
  s.dispatch(a); s.factory.createChromeWindow(null, auxiliary, null, {});
  assert.equal(s.calls[0].parent, a.chrome);
});

test('actual window closure retires its listeners', async () => {
  const s = await setup(); s.integration.install(); const a = s.window();
  for (const observer of s.notifications) observer.observe(a.win, 'domwindowclosed');
  assert.equal(a.handlers.size, 0);
});

test('non-parent processes and missing native creator do not install', async () => {
  for (const options of [{ processType: 1 }, { hasCreator: false }]) {
    const s = await setup(options);
    assert.equal(s.integration.install(), false); assert.equal(s.installs, 0);
    assert.equal(s.notifications.size, 0);
  }
});
