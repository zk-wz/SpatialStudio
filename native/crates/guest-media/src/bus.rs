use std::cell::{Cell, RefCell};
use std::collections::HashSet;
use std::future::Future;
use std::rc::Rc;

use futures_channel::mpsc::{unbounded, UnboundedReceiver, UnboundedSender};
use futures_util::StreamExt;
use gio::glib::{self, MainContext, Variant, VariantDict, VariantTy};
use gio::prelude::*;
use gio::{DBusCallFlags, DBusConnection, DBusSignalFlags, SignalSubscription};

pub const DBUS: &str = "org.freedesktop.DBus";
pub const PATH: &str = "/org/freedesktop/DBus";
pub const PROPERTIES: &str = "org.freedesktop.DBus.Properties";
pub const FLAGS: DBusCallFlags = DBusCallFlags::NO_AUTO_START;
pub const TIMEOUT_MS: i32 = 2000;

pub async fn call(
    bus: &DBusConnection,
    owner: &str,
    path: &str,
    interface: &str,
    method: &str,
    args: Variant,
    signature: &str,
) -> Result<Variant, glib::Error> {
    bus.call_future(
        Some(owner),
        path,
        interface,
        method,
        Some(&args),
        Some(VariantTy::new(signature).unwrap()),
        FLAGS,
        TIMEOUT_MS,
    )
    .await
}

pub async fn properties(
    bus: &DBusConnection,
    owner: &str,
    path: &str,
    interface: &str,
) -> Option<VariantDict> {
    let reply = call(
        bus,
        owner,
        path,
        PROPERTIES,
        "GetAll",
        (interface,).to_variant(),
        "(a{sv})",
    )
    .await
    .ok()?;
    Some(VariantDict::new(Some(&reply.child_value(0))))
}

pub fn string(dict: &VariantDict, key: &str) -> String {
    dict.lookup_value(key, Some(VariantTy::STRING))
        .and_then(|v| v.get())
        .unwrap_or_default()
}

pub fn flag(dict: &VariantDict, key: &str) -> bool {
    dict.lookup(key).ok().flatten().unwrap_or(false)
}

pub async fn owner(bus: &DBusConnection, name: &str) -> Option<String> {
    let reply = call(
        bus,
        DBUS,
        PATH,
        DBUS,
        "GetNameOwner",
        (name,).to_variant(),
        "(s)",
    )
    .await
    .ok()?;
    reply.child_value(0).get()
}

// Only startup calls to the bus daemon are synchronous. Calls to applications,
// including initial property reads, never block dispatch for other owners.
pub fn startup(
    bus: &DBusConnection,
    method: &str,
    args: Variant,
    signature: &str,
) -> Result<Variant, u8> {
    bus.call_sync(
        Some(DBUS),
        PATH,
        DBUS,
        method,
        Some(&args),
        Some(VariantTy::new(signature).unwrap()),
        FLAGS,
        TIMEOUT_MS,
        None::<&gio::Cancellable>,
    )
    .map_err(|_| 7)
}

pub fn watch_names(
    bus: &DBusConnection,
    namespace: Option<&str>,
    interested: fn(&str) -> bool,
    change: impl Fn(&str, &str, &str) + 'static,
) -> Result<SignalSubscription, u8> {
    let change = Rc::new(change);
    let initial = Rc::new(RefCell::new(HashSet::<String>::new()));
    let pending = initial.clone();
    let changed = change.clone();
    let flags = if namespace.is_some() {
        DBusSignalFlags::MATCH_ARG0_NAMESPACE
    } else {
        DBusSignalFlags::empty()
    };
    let subscription = bus.subscribe_to_signal(
        Some(DBUS),
        Some(DBUS),
        Some("NameOwnerChanged"),
        Some(PATH),
        namespace,
        flags,
        move |signal| {
            if let Some((name, old, next)) = signal.parameters.get::<(String, String, String)>() {
                // A queued bootstrap reply cannot resurrect a name after a handoff.
                pending.borrow_mut().remove(&name);
                changed(&name, &old, &next);
            }
        },
    );
    let list = startup(bus, "ListNames", ().to_variant(), "(as)")?;
    for name in list
        .child_value(0)
        .array_iter_str()
        .unwrap()
        .filter(|name| interested(name))
    {
        let name = name.to_owned();
        initial.borrow_mut().insert(name.clone());
        let (bus, pending, changed) = (bus.clone(), initial.clone(), change.clone());
        MainContext::ref_thread_default().spawn_local(async move {
            let current = owner(&bus, &name).await;
            if pending.borrow_mut().remove(&name) {
                if let Some(current) = current {
                    changed(&name, "", &current);
                }
            }
        });
    }
    Ok(subscription)
}

// Commands are ordered within one owner. Bursts of property invalidations need
// just one GetAll; a new invalidation during that call still gets another read.
pub struct Worker<T> {
    job: glib::JoinHandle<()>,
    tx: UnboundedSender<Option<T>>,
    refresh: Rc<Cell<bool>>,
}

pub struct Inbox<T> {
    rx: UnboundedReceiver<Option<T>>,
    refresh: Rc<Cell<bool>>,
}

impl<T> Inbox<T> {
    pub async fn next(&mut self) -> Option<Option<T>> {
        let work = self.rx.next().await?;
        if work.is_none() {
            self.refresh.set(false);
        }
        Some(work)
    }
}

impl<T> Worker<T> {
    pub fn new<F: Future<Output = ()> + 'static>(start: impl FnOnce(Inbox<T>) -> F) -> Self {
        let (tx, rx) = unbounded();
        let refresh = Rc::new(Cell::new(false));
        let job = MainContext::ref_thread_default().spawn_local(start(Inbox {
            rx,
            refresh: refresh.clone(),
        }));
        Self { job, tx, refresh }
    }

    pub fn post(&self, event: T) {
        let _ = self.tx.unbounded_send(Some(event));
    }

    pub fn refresh(&self) {
        if !self.refresh.replace(true) {
            let _ = self.tx.unbounded_send(None);
        }
    }
}

impl<T> Drop for Worker<T> {
    fn drop(&mut self) {
        // Cancels pending GIO futures and drops any queued controls on revocation.
        self.job.abort();
    }
}
