//! A standalone StatusNotifierItem on the private integration bus. Every
//! GetLayout rotates IDs, so replaying a cached numeric action is observable.
use std::cell::Cell;
use std::collections::HashMap;
use std::rc::Rc;

use gio::glib::{variant::ObjectPath, MainLoop, Variant};
use gio::prelude::*;
use gio::{BusNameWatcherFlags, BusType, DBusCallFlags, DBusNodeInfo, DBusSignalFlags};

const WATCHER: &str = "org.kde.StatusNotifierWatcher";
const ITEM: &str = "org.kde.StatusNotifierItem";
const MENU: &str = "com.canonical.dbusmenu";
const XML: &str = "<node><interface name='org.kde.StatusNotifierItem'>
    <method name='Activate'><arg type='i' direction='in'/><arg type='i' direction='in'/></method>
    <property name='Id' type='s' access='read'/><property name='Title' type='s' access='read'/>
    <property name='Menu' type='o' access='read'/><property name='ItemIsMenu' type='b' access='read'/>
    <signal name='NewTitle'/></interface><interface name='com.canonical.dbusmenu'>
    <method name='GetLayout'><arg type='i' direction='in'/><arg type='i' direction='in'/><arg type='as' direction='in'/>
        <arg type='u' direction='out'/><arg type='(ia{sv}av)' direction='out'/></method>
    <method name='Event'><arg type='i' direction='in'/><arg type='s' direction='in'/><arg type='v' direction='in'/><arg type='u' direction='in'/></method>
    <signal name='LayoutUpdated'><arg type='u'/><arg type='i'/></signal></interface></node>";

fn row(id: i32, label: &str, enabled: bool) -> Variant {
    let props = HashMap::from([
        ("label", label.to_variant()),
        ("enabled", enabled.to_variant()),
    ]);
    (id, props, Vec::<Variant>::new()).to_variant()
}

fn main() {
    let bus = gio::bus_get_sync(BusType::Session, None::<&gio::Cancellable>).unwrap();
    let node = DBusNodeInfo::for_xml(XML).unwrap();
    let disabled = Rc::new(Cell::new(false));
    let closed = disabled.clone();
    let shown = Rc::new(Cell::new(false));
    let visible = shown.clone();
    bus.register_object("/Indicator", &node.lookup_interface(ITEM).unwrap())
        .property(move |_, _, _, _, name| match name {
            "Menu" => ObjectPath::try_from("/Menu").unwrap().to_variant(),
            "Id" => "indicator".to_variant(),
            "Title" if visible.get() => "Visible".to_variant(),
            "Title" => "Indicator".to_variant(),
            "ItemIsMenu" => (!closed.get()).to_variant(),
            _ => unreachable!(),
        })
        .method_call(|_, _, _, _, method, _, request| {
            request.return_value(None);
            println!("{method}");
        })
        .build()
        .unwrap();
    let generation = Cell::new(0i32);
    bus.register_object("/Menu", &node.lookup_interface(MENU).unwrap())
        .method_call(move |bus, _, _, _, method, args, request| {
            if method == "GetLayout" {
                let id = generation.get() + 2;
                generation.set(id);
                let rows = vec![
                    row(id, "_Show", !disabled.get()),
                    row(id + 1, "退出", !disabled.get()),
                ];
                let root = (0i32, HashMap::<String, Variant>::new(), rows);
                request.return_value(Some(&(id as u32, root).to_variant()));
                return;
            }
            let id = args.child_get::<i32>(0);
            request.return_value(None);
            if args.child_get::<String>(1) != "clicked" || disabled.get() {
                println!("unexpected");
            } else if id == generation.get() {
                shown.set(true);
                bus.emit_signal(None, "/Indicator", ITEM, "NewTitle", None)
                    .unwrap();
                println!("shown");
            } else if id == generation.get() + 1 {
                disabled.set(true);
                bus.emit_signal(
                    None,
                    "/Menu",
                    MENU,
                    "LayoutUpdated",
                    Some(&(id as u32, 0i32).to_variant()),
                )
                .unwrap();
                println!("quit");
            } else {
                println!("stale");
            }
        })
        .build()
        .unwrap();
    let address = format!("{}/Indicator", bus.unique_name().unwrap());
    let _registered = bus.subscribe_to_signal(
        Some(WATCHER),
        Some(WATCHER),
        Some("StatusNotifierItemRegistered"),
        Some("/StatusNotifierWatcher"),
        None,
        DBusSignalFlags::empty(),
        move |signal| {
            if signal.parameters.child_get::<String>(0) == address {
                println!("registered");
            }
        },
    );
    let _watch = gio::bus_watch_name_on_connection(
        &bus,
        WATCHER,
        BusNameWatcherFlags::empty(),
        |bus, _, _| {
            bus.call_sync(
                Some(WATCHER),
                "/StatusNotifierWatcher",
                WATCHER,
                "RegisterStatusNotifierItem",
                Some(&("/Indicator",).to_variant()),
                None,
                DBusCallFlags::NO_AUTO_START,
                2000,
                None::<&gio::Cancellable>,
            )
            .unwrap();
        },
        |_, _| {},
    );
    MainLoop::new(None, false).run();
}
