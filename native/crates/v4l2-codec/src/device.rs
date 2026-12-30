use super::protocol::{Endpoint, Link, Output, Wire};
use super::queue::{Drain, Owner, State};
use super::storage::{self, Dma, Storage};
use super::{h264, Dimensions, Hooks, Result};
use libc::{EBUSY, EINVAL, ENODATA, ENOMEM, ENOTSUP, EPIPE, EPROTO};
use std::cell::{Cell, Ref, RefCell};
use std::time::{Duration, Instant};

// The explicit API has one owner. In the libc adapter the worker and callers
// share its mutex. Never retain a mutable queue borrow across Hooks::unlocked:
// the caller may enqueue/dequeue other slots while a transfer is in flight.
// Only controls (which wait for the pump) replace storage, scratch or the link.
pub struct Device {
    endpoint: Endpoint,
    dma: Dma,
    pub hooks: Cell<Hooks>,
    pub state: RefCell<State>,
    pub link: RefCell<Option<Link>>,
    pub input: RefCell<Option<Storage>>,
    capture: RefCell<Option<Storage>>,
    // The first dynamic frame stays here until a CAPTURE slot accepts it. No
    // second full-frame allocation or copy is needed on CAPTURE setup.
    frame: RefCell<Vec<u8>>,
}

impl Device {
    pub fn new(endpoint: Endpoint, dma: Dma) -> Self {
        Self {
            endpoint,
            dma,
            hooks: Cell::default(),
            state: RefCell::default(),
            link: RefCell::default(),
            input: RefCell::default(),
            capture: RefCell::default(),
            frame: RefCell::default(),
        }
    }

    pub fn child_detach(&self) {
        if let Some(link) = self.link.take() {
            storage::detach(link.fd);
        }
        for memory in [&self.input, &self.capture] {
            if let Some(store) = memory.borrow_mut().as_mut() {
                store.child_detach();
            }
        }
    }

    fn backing(&self, capture: bool) -> &RefCell<Option<Storage>> {
        if capture {
            &self.capture
        } else {
            &self.input
        }
    }

    pub fn request(&self, capture: bool, count: usize) -> Result<usize> {
        let mut s = self.state.borrow_mut();
        let count = s.queue_mut(capture).request(capture, count)?;
        if count == 0 {
            self.backing(capture).take();
            if capture && s.pending_pts.is_none() {
                self.frame.take();
            }
        }
        Ok(count)
    }

    pub fn memory(&self, capture: bool) -> Result<Ref<'_, Storage>> {
        let memory = self.backing(capture);
        if memory.borrow().is_none() {
            let state = self.state.borrow();
            let queue = state.queue(capture);
            if queue.count == 0 {
                return Err(EINVAL);
            }
            let store = if capture {
                let bytes = queue.size.ok_or(EINVAL)?.bytes();
                if bytes == 0 {
                    return Err(EINVAL);
                }
                let store = Storage::capture(bytes, queue.count, self.dma)?;
                let mut frame = self.frame.borrow_mut();
                let extra = bytes.saturating_sub(frame.len());
                frame.try_reserve_exact(extra).map_err(|_| ENOMEM)?;
                store
            } else {
                Storage::input()?
            };
            memory.replace(Some(store));
        }
        Ok(Ref::map(memory.borrow(), |m| m.as_ref().unwrap()))
    }

    pub fn active(&self) -> bool {
        let s = self.state.borrow();
        s.input.streaming && (s.dynamic || (s.capture.streaming && self.link.borrow().is_some()))
    }

    fn connect(&self) -> Result<()> {
        let size = self.state.borrow().input.size.ok_or(EINVAL)?;
        let link = self.endpoint.connect(size, self.hooks.get())?;
        self.link.replace(Some(link));
        let mut s = self.state.borrow_mut();
        s.drain = Drain::Open;
        s.eos = false;
        s.capture.reset_sequence();
        Ok(())
    }

    pub fn stream(&self, capture: bool, on: bool) -> Result<()> {
        if self.state.borrow().queue(capture).count == 0 {
            return Err(EINVAL);
        }
        if !on {
            return self.stop(capture);
        }
        if self.state.borrow().queue(capture).streaming {
            return Ok(());
        }
        self.memory(capture)?;
        if self.state.borrow().queue(!capture).streaming && self.link.borrow().is_none() {
            self.connect()?;
        }
        self.state.borrow_mut().queue_mut(capture).streaming = true;
        Ok(())
    }

    fn stop(&self, capture: bool) -> Result<()> {
        if !capture {
            let result = self
                .link
                .borrow()
                .as_ref()
                .map(|link| link.wire(self.hooks.get()).flush());
            if let Some(Err(e)) = result {
                self.link.take();
                let mut s = self.state.borrow_mut();
                s.input.streaming = false;
                s.capture.streaming = false;
                s.pending_pts = None;
                return Err(e);
            }
        }
        let mut s = self.state.borrow_mut();
        if !capture {
            s.pending_pts = None;
            if self.capture.borrow().is_none() {
                self.frame.take();
            }
        }
        s.queue_mut(capture).stop();
        s.error = None;
        s.reset_drain();
        if !s.input.streaming && !s.capture.streaming {
            self.link.take();
        }
        Ok(())
    }

    pub fn decoder(&self, stop: bool) -> Result<()> {
        let link = self.link.borrow();
        let link = link.as_ref().ok_or(EPIPE)?;
        if stop {
            let mut s = self.state.borrow_mut();
            if s.drain == Drain::Open {
                s.drain = Drain::Requested;
            }
        } else {
            if !self.state.borrow().eos {
                return Err(EBUSY);
            }
            link.wire(self.hooks.get()).flush()?;
            self.state.borrow_mut().reset_drain();
        }
        Ok(())
    }

    fn inspect(&self, memory: &Storage, index: usize) -> Result<Option<Dimensions>> {
        let mut s = self.state.borrow_mut();
        let slot = s.input.slot(index)?;
        if let Some(size) = slot.sps {
            return Ok(size);
        }
        let size = h264::dimensions(memory.packet(index, slot.bytes))?;
        slot.sps = Some(size);
        Ok(size)
    }

    fn discover(&self, memory: &Storage) -> Result<bool> {
        let count = self.state.borrow().input.count;
        let mut full = true;
        for index in 0..count {
            if self.state.borrow().input.slots()[index].owner != Owner::Queued {
                full = false;
            } else if let Some(size) = self.inspect(memory, index)? {
                self.state.borrow_mut().input.size = Some(size);
                return Ok(true);
            }
        }
        if full {
            Err(ENODATA)
        } else {
            Ok(false)
        }
    }

    fn submit(&self, wire: &Wire<'_>, memory: &Storage, dynamic: bool) -> Result<()> {
        let count = self.state.borrow().input.count;
        for _ in 0..count {
            let next = self.state.borrow().input.oldest(Owner::Queued);
            let Some(index) = next else { break };
            let slot = self.state.borrow().input.slots()[index];
            if dynamic && slot.bytes != 0 {
                if let Some(size) = self.inspect(memory, index)? {
                    if self.state.borrow().input.size != Some(size) {
                        return Err(ENOTSUP);
                    }
                }
            }
            if !wire.submit(memory.packet(index, slot.bytes), slot.pts)? {
                return Ok(());
            }
            let mut s = self.state.borrow_mut();
            s.input.slot(index)?.owner = Owner::Done;
            if slot.bytes == 0 {
                s.drain = Drain::Sent;
            }
        }
        let send_eos = {
            let s = self.state.borrow();
            s.drain == Drain::Requested && s.input.oldest(Owner::Queued).is_none()
        };
        if send_eos && wire.submit(&[], 0)? {
            self.state.borrow_mut().drain = Drain::Sent;
        }
        Ok(())
    }

    fn pump(&self) -> Result<()> {
        let input = self.memory(false)?;
        let dynamic = self.state.borrow().dynamic;
        let unknown = self.state.borrow().input.size == Some(Dimensions::UNKNOWN);
        if dynamic && unknown && !self.discover(&input)? {
            return Ok(());
        }
        if self.link.borrow().is_none() {
            self.connect()?;
        }
        let link = self.link.borrow();
        let wire = link.as_ref().unwrap().wire(self.hooks.get());
        wire.keep_alive()?;
        self.submit(&wire, &input, dynamic)?;
        let mut frame = self.frame.borrow_mut();
        if dynamic && !self.state.borrow().known {
            let size = self.state.borrow().input.size.unwrap();
            match wire.output(size, &mut frame)? {
                Output::Busy => return Ok(()),
                Output::Eos => return Err(EPROTO),
                Output::Frame(pts) => {
                    let mut s = self.state.borrow_mut();
                    s.pending_pts = Some(pts);
                    s.capture.size = Some(size);
                    s.publish_format();
                    return Ok(());
                }
            }
        }
        if !self.state.borrow().capture.streaming {
            return Ok(());
        }
        let capture = self.memory(true)?;
        let count = self.state.borrow().capture.count;
        for index in 0..count {
            let (size, pending) = {
                let s = self.state.borrow();
                if s.eos {
                    break;
                }
                if s.capture.slots()[index].owner != Owner::Queued {
                    continue;
                }
                (s.capture.size.unwrap(), s.pending_pts)
            };
            let pts = if let Some(pts) = pending {
                pts
            } else {
                match wire.output(size, &mut frame)? {
                    Output::Busy => break,
                    Output::Eos => {
                        let mut s = self.state.borrow_mut();
                        s.eos = true;
                        s.eos_event.signal();
                        s.capture.complete(index, None);
                        break;
                    }
                    Output::Frame(pts) => pts,
                }
            };
            self.hooks
                .get()
                .unlocked(|| capture.copy_frame(self.dma, index, &frame))?;
            let mut s = self.state.borrow_mut();
            s.pending_pts = None;
            s.publish_format();
            s.capture.complete(index, Some(pts));
        }
        Ok(())
    }

    pub fn poll(&self, timeout_ms: i32) -> Result<i32> {
        if !(0..=2000).contains(&timeout_ms) {
            return Err(EINVAL);
        }
        if let Some(err) = self.state.borrow().error {
            return Err(err);
        }
        if !self.active() {
            return Err(EPIPE);
        }
        let until = Instant::now() + Duration::from_millis(timeout_ms as u64);
        loop {
            if let Err(err) = self.pump() {
                self.state.borrow_mut().error = Some(err);
                self.link.take();
                return Err(err);
            }
            let ready = self.state.borrow().ready();
            if ready != 0 || Instant::now() >= until {
                return Ok(ready);
            }
            std::thread::sleep(Duration::from_millis(1));
        }
    }
}
