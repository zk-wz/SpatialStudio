//! Exercise the pinned Smithay protocol implementation over a real Wayland socket.
//! No Android runtime, renderer, compositor process or system display is involved.

use std::io::{Read, Write};
use std::os::unix::net::UnixStream;
use std::sync::Arc;

use smithay::backend::input::{ButtonState, InputTime};
use smithay::input::dnd::{DnDGrab, DndGrabHandler, DndTarget, GrabType, Source};
use smithay::input::pointer::{ButtonEvent, Focus, MotionEvent};
use smithay::input::{Seat, SeatHandler, SeatState};
use smithay::reexports::wayland_server::{
    backend::ClientData, protocol::wl_surface::WlSurface, Client, Display, DisplayHandle,
};
use smithay::utils::{IsAlive, Logical, Point, Serial};
use smithay::wayland::compositor::{CompositorClientState, CompositorHandler, CompositorState};
use smithay::wayland::pointer_constraints::PointerConstraintsHandler;
use smithay::wayland::selection::data_device::{
    DataDeviceHandler, DataDeviceState, WaylandDndGrabHandler,
};
use smithay::wayland::selection::{SelectionHandler, SelectionSource, SelectionTarget};
use smithay::wayland::text_input::{TextInputActivation, TextInputManagerState, TextInputSeat};
use wayland_client::protocol::{
    wl_callback, wl_compositor, wl_data_device, wl_data_device_manager, wl_data_source,
    wl_registry, wl_seat, wl_surface,
};
use wayland_client::{delegate_noop, Connection, Dispatch, QueueHandle};
use wayland_protocols::wp::text_input::zv3::client::{
    zwp_text_input_manager_v3::ZwpTextInputManagerV3,
    zwp_text_input_v3::{ContentHint, ContentPurpose, Event, ZwpTextInputV3},
};

struct Server {
    display: DisplayHandle,
    compositor: CompositorState,
    seats: SeatState<Self>,
    devices: DataDeviceState,
    surface: Option<WlSurface>,
    selection: Option<SelectionSource>,
    dropped: Option<bool>,
}

#[derive(Default)]
struct GuestData(CompositorClientState);
impl ClientData for GuestData {}
smithay::delegate_dispatch2!(Server);

impl CompositorHandler for Server {
    fn compositor_state(&mut self) -> &mut CompositorState {
        &mut self.compositor
    }
    fn client_compositor_state<'a>(&self, client: &'a Client) -> &'a CompositorClientState {
        &client.get_data::<GuestData>().unwrap().0
    }
    fn commit(&mut self, surface: &WlSurface) {
        self.surface = Some(surface.clone());
    }
}
impl SeatHandler for Server {
    type KeyboardFocus = WlSurface;
    type PointerFocus = WlSurface;
    type TouchFocus = WlSurface;
    fn seat_state(&mut self) -> &mut SeatState<Self> {
        &mut self.seats
    }
}
impl PointerConstraintsHandler for Server {}
impl TextInputActivation for Server {}
impl DataDeviceHandler for Server {
    fn data_device_state(&mut self) -> &mut DataDeviceState {
        &mut self.devices
    }
}
impl SelectionHandler for Server {
    type SelectionUserData = ();
    fn new_selection(
        &mut self,
        target: SelectionTarget,
        source: Option<SelectionSource>,
        _: Seat<Self>,
    ) {
        assert_eq!(target, SelectionTarget::Clipboard);
        self.selection = source;
    }
}
impl WaylandDndGrabHandler for Server {
    fn dnd_requested<S: Source>(
        &mut self,
        source: S,
        _: Option<WlSurface>,
        seat: Seat<Self>,
        serial: Serial,
        kind: GrabType,
    ) {
        assert_eq!(kind, GrabType::Pointer);
        let pointer = seat.get_pointer().unwrap();
        let start = pointer.grab_start_data().unwrap();
        let grab = DnDGrab::new_pointer(&self.display, start, source, seat);
        pointer.set_grab(self, grab, serial, Focus::Keep);
    }
}
impl DndGrabHandler for Server {
    fn dropped(
        &mut self,
        target: Option<DndTarget<'_, Self>>,
        valid: bool,
        _: Seat<Self>,
        _: Point<f64, Logical>,
    ) {
        assert!(target.is_none());
        self.dropped = Some(valid);
    }
}

#[derive(Default)]
struct Guest {
    compositor: Option<wl_compositor::WlCompositor>,
    seat: Option<wl_seat::WlSeat>,
    ime: Option<ZwpTextInputManagerV3>,
    devices: Option<wl_data_device_manager::WlDataDeviceManager>,
    enters: Vec<u8>,
    commits: Vec<String>,
    done: Vec<u32>,
    cancelled: bool,
}

impl Dispatch<wl_registry::WlRegistry, ()> for Guest {
    fn event(
        state: &mut Self,
        registry: &wl_registry::WlRegistry,
        event: wl_registry::Event,
        _: &(),
        _: &Connection,
        q: &QueueHandle<Self>,
    ) {
        if let wl_registry::Event::Global {
            name, interface, ..
        } = event
        {
            match interface.as_str() {
                "wl_compositor" => state.compositor = Some(registry.bind(name, 1, q, ())),
                "wl_seat" => state.seat = Some(registry.bind(name, 1, q, ())),
                "wl_data_device_manager" => state.devices = Some(registry.bind(name, 3, q, ())),
                "zwp_text_input_manager_v3" => state.ime = Some(registry.bind(name, 1, q, ())),
                _ => {}
            }
        }
    }
}
delegate_noop!(Guest: ignore wl_callback::WlCallback);
delegate_noop!(Guest: ignore wl_seat::WlSeat);
delegate_noop!(Guest: ignore wl_compositor::WlCompositor);
delegate_noop!(Guest: ignore wl_surface::WlSurface);
delegate_noop!(Guest: ignore wl_data_device_manager::WlDataDeviceManager);
delegate_noop!(Guest: ignore wl_data_device::WlDataDevice);
delegate_noop!(Guest: ignore ZwpTextInputManagerV3);

impl Dispatch<ZwpTextInputV3, u8> for Guest {
    fn event(
        state: &mut Self,
        _: &ZwpTextInputV3,
        event: Event,
        id: &u8,
        _: &Connection,
        _: &QueueHandle<Self>,
    ) {
        match event {
            Event::Enter { .. } => state.enters.push(*id),
            Event::CommitString { text } => state.commits.push(text.unwrap()),
            Event::Done { serial } => state.done.push(serial),
            _ => {}
        }
    }
}
impl Dispatch<wl_data_source::WlDataSource, ()> for Guest {
    fn event(
        state: &mut Self,
        _: &wl_data_source::WlDataSource,
        event: wl_data_source::Event,
        _: &(),
        _: &Connection,
        _: &QueueHandle<Self>,
    ) {
        match event {
            wl_data_source::Event::Send { mime_type, fd } => {
                assert_eq!(mime_type, "text/plain");
                UnixStream::from(fd).write_all(b"guest copy").unwrap();
            }
            wl_data_source::Event::Cancelled => state.cancelled = true,
            _ => {}
        }
    }
}

struct Session {
    display: Display<Server>,
    server: Server,
    seat: Seat<Server>,
    client: Connection,
    queue: wayland_client::EventQueue<Guest>,
    guest: Guest,
    surface: wl_surface::WlSurface,
}
impl Session {
    fn new() -> Self {
        let mut display = Display::new().unwrap();
        let mut dh = display.handle();
        let (a, b) = UnixStream::pair().unwrap();
        dh.insert_client(a, Arc::new(GuestData::default())).unwrap();
        let mut seats = SeatState::new();
        let mut seat = seats.new_wl_seat(&dh, "test");
        seat.add_pointer();
        let keyboard = seat.add_keyboard(Default::default(), 200, 25).unwrap();
        seat.text_input().set_compositor_input_method(true);
        TextInputManagerState::new::<Server>(&dh);
        let mut server = Server {
            compositor: CompositorState::new::<Server>(&dh),
            devices: DataDeviceState::new::<Server>(&dh),
            seats,
            display: dh,
            surface: None,
            selection: None,
            dropped: None,
        };
        let client = Connection::from_socket(b).unwrap();
        let mut queue = client.new_event_queue();
        let q = queue.handle();
        client.display().get_registry(&q, ());
        let mut guest = Guest::default();
        client.flush().unwrap();
        display.dispatch_clients(&mut server).unwrap();
        display.flush_clients().unwrap();
        client.prepare_read().unwrap().read().unwrap();
        queue.dispatch_pending(&mut guest).unwrap();
        let surface = guest.compositor.as_ref().unwrap().create_surface(&q, ());
        surface.commit();
        let mut session = Self {
            display,
            server,
            seat,
            client,
            queue,
            guest,
            surface,
        };
        session.exchange();
        let focus = session.server.surface.clone().unwrap();
        keyboard.set_focus(&mut session.server, Some(focus), 1.into());
        session
    }

    fn exchange(&mut self) {
        // Ensure every batch yields a reply, including requests discarded by Smithay.
        self.client.display().sync(&self.queue.handle(), ());
        self.client.flush().unwrap();
        self.display.dispatch_clients(&mut self.server).unwrap();
        self.display.flush_clients().unwrap();
        self.client.prepare_read().unwrap().read().unwrap();
        self.queue.dispatch_pending(&mut self.guest).unwrap();
    }
}

#[test]
fn late_text_input_binding_and_committed_editor_lifetime() {
    let mut s = Session::new();
    let q = s.queue.handle();
    let seat = s.guest.seat.clone().unwrap();
    let manager = s.guest.ime.clone().unwrap();
    let handle = s.seat.text_input().clone();
    let first = manager.get_text_input(&seat, &q, 1);
    let second = manager.get_text_input(&seat, &q, 2);
    s.exchange();
    assert_eq!(s.guest.enters, [1, 2]);
    first.enable();
    first.set_content_type(ContentHint::SensitiveData, ContentPurpose::Password);
    first.set_cursor_rectangle(21, 9, 0, 16);
    s.exchange();
    assert_eq!(handle.ime_state(), (false, 0, 0));
    first.commit();
    s.exchange();
    let password = (
        true,
        ContentPurpose::Password as u32,
        ContentHint::SensitiveData.bits(),
    );
    assert_eq!(handle.ime_state(), password);
    assert_eq!(handle.ime_cursor_rectangle().unwrap().size.h, 16);
    first.set_cursor_rectangle(35, 10, 2, 17);
    s.exchange();
    assert_eq!(handle.ime_cursor_rectangle().unwrap().loc.x, 21);
    first.commit();
    s.exchange();
    assert_eq!(handle.ime_cursor_rectangle().unwrap().loc.x, 35);
    assert_eq!(handle.ime_state(), password);
    handle.with_active_text_input(|input, _| input.commit_string(Some("输入".into())));
    handle.done(false);
    s.exchange();
    assert_eq!(s.guest.commits, ["输入"]);
    assert_eq!(s.guest.done, [2]);
    first.enable();
    first.commit();
    s.exchange();
    assert_eq!(handle.ime_state(), (true, 0, 0));
    assert!(handle.ime_cursor_rectangle().is_none());
    first.destroy();
    s.exchange();
    assert_eq!(handle.ime_state(), (false, 0, 0));
    second.enable();
    second.commit();
    s.exchange();
    assert_eq!(handle.ime_state(), (true, 0, 0));
    assert!(handle.ime_cursor_rectangle().is_none());
    s.seat
        .get_keyboard()
        .unwrap()
        .set_focus(&mut s.server, None, 2.into());
    assert_eq!(handle.ime_state(), (false, 0, 0));
}

#[test]
fn guest_selection_transfers_fd_and_expires_with_source() {
    let mut s = Session::new();
    let manager = s.guest.devices.as_ref().unwrap();
    let q = s.queue.handle();
    let device = manager.get_data_device(s.guest.seat.as_ref().unwrap(), &q, ());
    let source = manager.create_data_source(&q, ());
    source.offer("text/plain".into());
    device.set_selection(Some(&source), 1);
    s.exchange();
    let selection = s.server.selection.clone().unwrap();
    assert!(selection.alive());
    let (mut rx, tx) = UnixStream::pair().unwrap();
    rx.set_nonblocking(true).unwrap();
    selection.send("text/plain".into(), tx.into());
    s.exchange();
    let mut bytes = Vec::new();
    rx.read_to_end(&mut bytes).unwrap();
    assert_eq!(bytes, b"guest copy");
    source.destroy();
    s.exchange();
    assert!(!selection.alive());
}

#[test]
fn releasing_without_drop_target_cancels_the_client_source() {
    let mut s = Session::new();
    let q = s.queue.handle();
    let manager = s.guest.devices.as_ref().unwrap();
    let device = manager.get_data_device(s.guest.seat.as_ref().unwrap(), &q, ());
    let source = manager.create_data_source(&q, ());
    let pointer = s.seat.get_pointer().unwrap();
    let time = InputTime::from_millis(123);
    let focus = (s.server.surface.clone().unwrap(), (0., 0.).into());
    pointer.motion(
        &mut s.server,
        Some(focus),
        &MotionEvent {
            location: (10., 10.).into(),
            serial: 2.into(),
            time,
        },
    );
    let mut event = ButtonEvent {
        button: 0x110,
        state: ButtonState::Pressed,
        serial: 3.into(),
        time,
    };
    pointer.button(&mut s.server, &event);
    device.start_drag(Some(&source), &s.surface, None, 3);
    s.exchange();
    event.state = ButtonState::Released;
    event.serial = 4.into();
    pointer.button(&mut s.server, &event);
    s.exchange();
    assert_eq!(s.server.dropped, Some(false));
    assert!(s.guest.cancelled);
    assert!(!pointer.is_grabbed());
}
