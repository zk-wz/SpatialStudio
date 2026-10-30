// Shared Gecko chrome-window integration. No application-specific window rules.
const INPUT_EVENTS = [
  "command", "click", "dblclick", "mousedown", "mouseup",
  "pointerdown", "pointerup", "keydown", "keypress", "keyup", "change", "submit",
];
const MAX_CONTEXTS = 32;
const contexts = [];
const listeners = new WeakMap();
let originalCreator;
let installed = false;
let stopping = false;

function isChromeWindow(win) {
  try {
    return !!win && !win.closed && win.document.nodePrincipal.isSystemPrincipal;
  } catch (_) {
    return false;
  }
}

function currentSource() {
  for (let i = contexts.length - 1; i >= 0; --i) {
    const event = contexts[i].event.deref();
    const win = contexts[i].window.deref();
    // Dispatch completion invalidates the context even if the event survives GC.
    if (event && event.eventPhase !== 0 && isChromeWindow(win)) return win;
  }
  return null;
}

function detach(win) {
  const capture = listeners.get(win);
  if (!capture) return;
  for (const type of INPUT_EVENTS) win.removeEventListener(type, capture, true);
  listeners.delete(win);
}

function attach(win) {
  if (!win || listeners.has(win)) return;
  const capture = event => {
    if (stopping || !event.isTrusted || !isChromeWindow(win)) return;
    if (event.composedPath()[0]?.ownerGlobal !== win) return;
    const live = contexts.filter(entry => {
      const previous = entry.event.deref();
      return previous && previous.eventPhase !== 0;
    }).slice(-(MAX_CONTEXTS - 1));
    contexts.splice(0, contexts.length, ...live, {
      event: new WeakRef(event), window: new WeakRef(win),
    });
  };
  listeners.set(win, capture);
  for (const type of INPUT_EVENTS) win.addEventListener(type, capture, true);
}

const creator = {
  QueryInterface: ChromeUtils.generateQI(["nsIWindowCreator"]),
  createChromeWindow(parent, flags, info, cancel) {
    if (stopping) return originalCreator.createChromeWindow(parent, flags, info, cancel);
    const chrome = Ci.nsIWebBrowserChrome;
    const auxiliary = !!(flags & chrome.CHROME_OPENAS_DIALOG) &&
      !!(flags & chrome.CHROME_OPENAS_CHROME);
    if (auxiliary && !parent) {
      const source = currentSource();
      if (source) {
        parent = source.docShell.treeOwner.QueryInterface(Ci.nsIInterfaceRequestor)
          .getInterface(Ci.nsIWebBrowserChrome);
      }
    }
    const normalized = auxiliary && parent
      ? (flags | chrome.CHROME_DEPENDENT) >>> 0 : flags;
    // Preserve the native error/cancel contract. Never retry without the parent.
    return originalCreator.createChromeWindow(parent, normalized, info, cancel);
  },
};

const observer = {
  observe(subject, topic) {
    if (topic === "domwindowopened") attach(subject);
    // Initial about:blank unloads during startup; only window closure retires it.
    if (topic === "domwindowclosed") detach(subject);
    if (topic === "quit-application-granted") {
      stopping = true;
      contexts.length = 0;
      for (const win of Services.ww.getWindowEnumerator()) detach(win);
      Services.ww.unregisterNotification(observer);
      Services.obs.removeObserver(observer, topic);
    }
  },
};

export const SpatialWindowContext = {
  install() {
    if (installed) return true;
    if (Services.appinfo.processType !== Ci.nsIXULRuntime.PROCESS_TYPE_DEFAULT) return false;
    if (!Services.ww.hasWindowCreator()) return false;
    originalCreator = Cc["@mozilla.org/toolkit/app-startup;1"]
      .getService(Ci.nsIAppStartup).QueryInterface(Ci.nsIWindowCreator);
    Services.ww.registerNotification(observer);
    for (const win of Services.ww.getWindowEnumerator()) attach(win);
    Services.obs.addObserver(observer, "quit-application-granted");
    Services.ww.setWindowCreator(creator);
    installed = true;
    return true;
  },
};
