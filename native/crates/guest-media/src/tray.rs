use std::cell::{Cell, RefCell};
use std::collections::HashMap;
use std::os::fd::OwnedFd;
use std::rc::Rc;

use gio::glib::variant::{Handle, ObjectPath};
use gio::glib::{MainContext, Variant, VariantDict, VariantTy};
use gio::prelude::*;
use gio::{DBusConnection, DBusNodeInfo, DBusSignalFlags, DBusSignalRef, UnixFDList};
use guest_media::policy::{Action, Menu};
use guest_media::wire::{Command, QUIT, REMOVE, SHOW, UPDATE};
use rustix::process::{pidfd_send_signal, Signal};

use crate::bus::{self, call, flag, string, Inbox, Worker, DBUS, FLAGS, PROPERTIES, TIMEOUT_MS};
use crate::Session;

const WATCHER: &str = "org.kde.StatusNotifierWatcher";
const WATCH_PATH: &str = "/StatusNotifierWatcher";
const SNI: &str = "org.kde.StatusNotifierItem";
const FDO_SNI: &str = "org.freedesktop.StatusNotifierItem";
const MENU: &str = "com.canonical.dbusmenu";
const XML: &str = "<node><interface name='org.kde.StatusNotifierWatcher'>
    <method name='RegisterStatusNotifierItem'><arg type='s' direction='in'/></method>
    <method name='RegisterStatusNotifierHost'><arg type='s' direction='in'/></method>
    <property name='RegisteredStatusNotifierItems' type='as' access='read'/>
    <property name='IsStatusNotifierHostRegistered' type='b' access='read'/>
    <property name='ProtocolVersion' type='i' access='read'/>
    <signal name='StatusNotifierItemRegistered'><arg type='s'/></signal>
    <signal name='StatusNotifierItemUnregistered'><arg type='s'/></signal>
    <signal name='StatusNotifierHostRegistered'/>
</interface></node>";

fn signal(bus: &DBusConnection, member: &str, address: Option<&str>) {
    let args = address.map(|address| (address,).to_variant());
    let _ = bus.emit_signal(None, WATCH_PATH, WATCHER, member, args.as_ref());
}

struct Credentials {
    pid: u32,
    process: Option<OwnedFd>,
}

async fn credentials(bus: &DBusConnection, owner: &str) -> Option<Credentials> {
    let (reply, fds) = bus
        .call_with_unix_fd_list_future(
            Some(DBUS),
            bus::PATH,
            DBUS,
            "GetConnectionCredentials",
            Some(&(owner,).to_variant()),
            Some(VariantTy::new("(a{sv})").unwrap()),
            FLAGS,
            TIMEOUT_MS,
            None::<&UnixFDList>,
        )
        .await
        .ok()?;
    let props = VariantDict::new(Some(&reply.child_value(0)));
    let pid = props.lookup::<u32>("ProcessID").ok()??;
    if pid <= 1 || pid == std::process::id() {
        return None;
    }
    let process = props
        .lookup::<Handle>("ProcessFD")
        .ok()
        .flatten()
        .and_then(|index| fds?.get(index.0).ok());
    Some(Credentials { pid, process })
}

struct Item {
    session: Rc<Session>,
    name: String,
    owner: String,
    path: String,
    interface: &'static str,
    address: String,
    credentials: Credentials,
    token: Cell<Option<u32>>,
    menu_path: RefCell<String>,
    menu_exit: Cell<bool>,
}

struct Control {
    action: u8,
    token: u32,
    menu_exit: bool,
}

impl Item {
    fn remove(&self) {
        if let Some(token) = self.token.take() {
            self.session.send(REMOVE, token, |_| {}, &[]);
            signal(
                &self.session.bus,
                "StatusNotifierItemUnregistered",
                Some(&self.address),
            );
        }
    }

    async fn menu(&self, path: &str, title: &str) -> Menu {
        let mut menu = Menu::default();
        if path.is_empty() || path == "/" {
            return menu;
        }
        let fields = [
            "label",
            "enabled",
            "visible",
            "icon-name",
            "children-display",
        ];
        let args = (0i32, 1i32, fields.as_slice()).to_variant();
        let Ok(layout) = call(
            &self.session.bus,
            &self.owner,
            path,
            MENU,
            "GetLayout",
            args,
            "(u(ia{sv}av))",
        )
        .await
        else {
            menu.quit = Action::Blocked;
            return menu;
        };
        let children = layout.child_value(1).child_value(2);
        for row in children.iter().filter_map(|child| child.as_variant()) {
            if row.type_().as_str() != "(ia{sv}av)" {
                continue;
            }
            let id = row.child_get::<i32>(0);
            let props = VariantDict::new(Some(&row.child_value(1)));
            if id <= 0 || !string(&props, "children-display").is_empty() {
                continue;
            }
            let enabled = ["enabled", "visible"]
                .iter()
                .all(|key| props.lookup::<bool>(key).ok().flatten().unwrap_or(true));
            menu.row(
                id,
                title,
                &string(&props, "label"),
                string(&props, "icon-name") == "application-exit",
                enabled,
            );
        }
        menu
    }

    async fn refresh(&self) -> Option<(Menu, bool)> {
        let props =
            bus::properties(&self.session.bus, &self.owner, &self.path, self.interface).await?;
        let id = string(&props, "Id");
        let title = string(&props, "Title");
        let title = if title.is_empty() { &id } else { &title };
        if title.is_empty() {
            return None;
        }
        let path = props
            .lookup::<ObjectPath>("Menu")
            .ok()
            .flatten()
            .map(String::from)
            .unwrap_or_default();
        let menu_only = flag(&props, "ItemIsMenu");
        let menu = self.menu(&path, title).await;
        *self.menu_path.borrow_mut() = path;
        let can_show = !menu_only || matches!(menu.show, Action::Click(_));
        let exit = matches!(menu.quit, Action::Click(_));
        let can_quit = exit || (menu.quit == Action::Missing && self.credentials.process.is_some());
        let flags = u8::from(can_show) * SHOW | u8::from(can_quit) * QUIT;
        if flags == 0 {
            return None;
        }
        self.menu_exit.set(exit);
        let token = self.token.get().unwrap_or_else(|| {
            let token = self.session.token();
            self.token.set(Some(token));
            signal(
                &self.session.bus,
                "StatusNotifierItemRegistered",
                Some(&self.address),
            );
            token
        });
        self.session.send(
            UPDATE,
            token,
            |out| {
                out.u32(self.credentials.pid);
                out.byte(flags);
                out.text(title);
                out.text(&id);
            },
            &[],
        );
        Some((menu, menu_only))
    }

    async fn observe(&self, mut inbox: Inbox<Control>) {
        while let Some(control) = inbox.next().await {
            if let Some(cmd) = &control {
                if self.token.get() != Some(cmd.token)
                    || bus::owner(&self.session.bus, &self.name).await.as_deref()
                        != Some(&self.owner)
                {
                    continue;
                }
            }
            // Resolve the requested action again; the application can reassign menu IDs.
            let Some((menu, menu_only)) = self.refresh().await else {
                self.remove();
                continue;
            };
            let Some(cmd) = control else { continue };
            let action = if cmd.action == QUIT {
                menu.quit
            } else {
                menu.show
            };
            if let Action::Click(id) = action {
                let args = (id, "clicked", 0i32.to_variant(), 0u32).to_variant();
                self.invoke(&self.menu_path.borrow(), MENU, "Event", args);
            } else if cmd.action == QUIT && !cmd.menu_exit && action == Action::Missing {
                // Never escalate a rejected or vanished menu command. The numeric
                // PID is for window correlation only; never signal by PID.
                if let Some(process) = &self.credentials.process {
                    let _ = pidfd_send_signal(process, Signal::TERM);
                }
            } else if cmd.action == SHOW && !menu_only {
                self.invoke(
                    &self.path,
                    self.interface,
                    "Activate",
                    (0i32, 0i32).to_variant(),
                );
            }
        }
    }

    fn invoke(&self, path: &str, interface: &str, method: &str, args: Variant) {
        self.session.bus.call(
            Some(&self.owner),
            path,
            interface,
            method,
            Some(&args),
            None,
            FLAGS,
            TIMEOUT_MS,
            None::<&gio::Cancellable>,
            |_| {},
        );
    }
}

struct Watcher {
    session: Rc<Session>,
    items: RefCell<HashMap<String, (Rc<Item>, Worker<Control>)>>,
}

impl Watcher {
    fn register(self: &Rc<Self>, owner: &str, service: &str) {
        let (name, path) = if service.starts_with('/') {
            (owner, service)
        } else {
            (service, "/StatusNotifierItem")
        };
        if !gio::dbus_is_name(name) || !Variant::is_object_path(path) {
            return;
        }
        let (owner, name, path) = (owner.to_owned(), name.to_owned(), path.to_owned());
        let watcher = self.clone();
        MainContext::ref_thread_default().spawn_local(async move {
            let address = format!("{owner}{path}");
            let bus = &watcher.session.bus;
            let Some(credentials) = credentials(bus, &owner).await else {
                return;
            };
            // Check the caller against the current owner after the credentials
            // round trip. A registration cannot claim somebody else's name.
            if bus::owner(bus, &name).await.as_deref() != Some(&owner) {
                return;
            }
            let mut items = watcher.items.borrow_mut();
            let (_, worker) = items.entry(address.clone()).or_insert_with(|| {
                let interface = if name.starts_with(FDO_SNI) {
                    FDO_SNI
                } else {
                    SNI
                };
                let item = Rc::new(Item {
                    session: watcher.session.clone(),
                    name,
                    owner,
                    path,
                    interface,
                    address,
                    credentials,
                    token: Cell::new(None),
                    menu_path: RefCell::default(),
                    menu_exit: Cell::new(false),
                });
                let target = item.clone();
                let worker = Worker::new(move |inbox| async move { target.observe(inbox).await });
                (item, worker)
            });
            worker.refresh();
        });
    }

    fn changed(&self, signal: DBusSignalRef<'_>) {
        if !matches!(
            signal.signal_name,
            "NewTitle"
                | "NewStatus"
                | "LayoutUpdated"
                | "ItemsPropertiesUpdated"
                | "PropertiesChanged"
        ) {
            return;
        }
        for (item, worker) in self.items.borrow().values() {
            if item.owner == signal.sender_name
                && (item.path == signal.object_path
                    || *item.menu_path.borrow() == signal.object_path)
            {
                worker.refresh();
            }
        }
    }

    fn property(&self, name: &str) -> Variant {
        match name {
            "ProtocolVersion" => 0i32.to_variant(),
            "IsStatusNotifierHostRegistered" => true.to_variant(),
            _ => self
                .items
                .borrow()
                .iter()
                .filter_map(|(address, (item, _))| item.token.get().map(|_| address.as_str()))
                .collect::<Vec<_>>()
                .to_variant(),
        }
    }

    fn command(&self, cmd: Command) {
        if !matches!(cmd.kind, SHOW | QUIT) {
            return;
        }
        for (item, worker) in self.items.borrow().values() {
            if item.token.get() == Some(cmd.token) {
                worker.post(Control {
                    action: cmd.kind,
                    token: cmd.token,
                    menu_exit: item.menu_exit.get(),
                });
                break;
            }
        }
    }
}

fn service(name: &str) -> bool {
    name.starts_with("org.kde.StatusNotifierItem-")
        || name.starts_with("org.freedesktop.StatusNotifierItem-")
}

pub fn run(session: Rc<Session>) -> Result<(), u8> {
    let bus = &session.bus;
    let watcher = Rc::new(Watcher {
        session: session.clone(),
        items: RefCell::default(),
    });
    let info = DBusNodeInfo::for_xml(XML)
        .ok()
        .and_then(|node| node.lookup_interface(WATCHER))
        .ok_or(7u8)?;
    let methods = watcher.clone();
    let properties = watcher.clone();
    let registration = bus
        .register_object(WATCH_PATH, &info)
        .method_call(move |_, sender, _, _, method, args, request| {
            // A registering application may wait synchronously for the reply.
            request.return_value(None);
            if method == "RegisterStatusNotifierItem" {
                if let Some(sender) = sender {
                    methods.register(sender, args.child_value(0).str().unwrap());
                }
            }
        })
        .property(move |_, _, _, _, name| properties.property(name))
        .build()
        .map_err(|_| 7u8)?;
    let mut subscriptions = Vec::new();
    for (interface, member, arg) in [
        (SNI, None, None),
        (FDO_SNI, None, None),
        (MENU, None, None),
        (PROPERTIES, Some("PropertiesChanged"), Some(SNI)),
        (PROPERTIES, Some("PropertiesChanged"), Some(FDO_SNI)),
    ] {
        let monitor = watcher.clone();
        subscriptions.push(bus.subscribe_to_signal(
            None,
            Some(interface),
            member,
            None,
            arg,
            DBusSignalFlags::empty(),
            move |signal| monitor.changed(signal),
        ));
    }
    let monitor = watcher.clone();
    let _names = bus::watch_names(bus, None, service, move |name, old, next| {
        if !old.is_empty() {
            monitor.items.borrow_mut().retain(|_, (item, _)| {
                if item.owner == old && (item.owner == name || item.name == name) {
                    item.remove();
                    return false;
                }
                true
            });
        }
        if service(name) && !next.is_empty() {
            monitor.register(next, name);
        }
    })?;
    let lease = bus::startup(bus, "RequestName", (WATCHER, 4u32).to_variant(), "(u)")?;
    if lease.child_get::<u32>(0) == 1 {
        signal(bus, "StatusNotifierHostRegistered", None);
    }
    session.listen(true, move |cmd| watcher.command(cmd));
    let _ = bus.unregister_object(registration);
    Ok(())
}
