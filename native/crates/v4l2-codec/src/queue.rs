use super::{Dimensions, Result, PACKET_MAX};
use libc::{EAGAIN, EBUSY, EINVAL, EPIPE};

pub const INPUT_SLOTS: usize = 16;
const CAPTURE_SLOTS: usize = 8;

#[derive(Clone, Copy, Default, PartialEq)]
pub enum Owner {
    #[default]
    Client,
    Queued,
    Done,
}

#[derive(Clone, Copy, Default)]
pub struct Slot {
    pub owner: Owner,
    pub bytes: usize,
    pub pts: i64,
    pub sequence: u32,
    pub last: bool,
    // A queued packet cannot change while waiting for SPS or host backpressure.
    pub sps: Option<Option<Dimensions>>,
}

#[derive(Default)]
pub struct Queue {
    pub size: Option<Dimensions>,
    slots: [Slot; INPUT_SLOTS],
    pub count: usize,
    pub streaming: bool,
    next: u32,
}

impl Queue {
    pub fn slots(&self) -> &[Slot] {
        &self.slots[..self.count]
    }

    pub fn oldest(&self, owner: Owner) -> Option<usize> {
        self.slots()
            .iter()
            .enumerate()
            .filter(|(_, s)| s.owner == owner)
            .min_by_key(|(_, s)| s.sequence)
            .map(|(index, _)| index)
    }

    fn sequence(&mut self) -> u32 {
        let current = self.next;
        self.next = self.next.wrapping_add(1);
        current
    }

    pub fn request(&mut self, capture: bool, count: usize) -> Result<usize> {
        if self.streaming || (self.count != 0 && count != 0) {
            return Err(EBUSY);
        }
        if count != 0
            && (self.size.is_none() || (capture && self.size == Some(Dimensions::UNKNOWN)))
        {
            return Err(EINVAL);
        }
        self.count = count.min(if capture { CAPTURE_SLOTS } else { INPUT_SLOTS });
        self.slots.fill(Slot::default());
        Ok(self.count)
    }

    pub fn stop(&mut self) {
        self.streaming = false;
        self.slots.fill(Slot::default());
    }

    pub fn reset_sequence(&mut self) {
        self.next = 0;
    }

    pub fn slot(&mut self, index: usize) -> Result<&mut Slot> {
        self.slots[..self.count].get_mut(index).ok_or(EINVAL)
    }

    pub fn enqueue(
        &mut self,
        index: usize,
        capture: bool,
        draining: bool,
        data: Packet,
    ) -> Result<()> {
        if self.slot(index)?.owner != Owner::Client {
            return Err(EBUSY);
        }
        if capture {
            self.slots[index].bytes = 0;
            self.slots[index].owner = Owner::Queued;
            return Ok(());
        }
        if data.bytes as usize > PACKET_MAX || data.offset != 0 {
            return Err(EINVAL);
        }
        if draining {
            return Err(EPIPE);
        }
        if !(-999_999..=999_999).contains(&data.micros) {
            return Err(EINVAL);
        }
        let pts = data
            .seconds
            .checked_mul(1_000_000)
            .and_then(|s| s.checked_add(data.micros))
            .ok_or(EINVAL)?;
        self.slots[index] = Slot {
            owner: Owner::Queued,
            bytes: data.bytes as usize,
            pts,
            sequence: self.sequence(),
            ..Slot::default()
        };
        Ok(())
    }

    pub fn complete(&mut self, index: usize, pts: Option<i64>) {
        self.slots[index] = Slot {
            owner: Owner::Done,
            bytes: pts.map_or(0, |_| self.size.unwrap().bytes()),
            pts: pts.unwrap_or_default(),
            sequence: self.sequence(),
            last: pts.is_none(),
            sps: None,
        };
    }
}

#[repr(C)]
pub struct Packet {
    pub seconds: i64,
    pub micros: i64,
    pub bytes: u32,
    pub offset: u32,
}

#[derive(Default, PartialEq)]
pub enum Event {
    #[default]
    Off,
    Armed,
    Pending,
}

impl Event {
    pub fn signal(&mut self) {
        if *self == Self::Armed {
            *self = Self::Pending;
        }
    }

    pub fn clear(&mut self) {
        if *self == Self::Pending {
            *self = Self::Armed;
        }
    }
}

#[derive(Default, PartialEq)]
pub enum Drain {
    #[default]
    Open,
    Requested,
    Sent,
}

#[derive(Default)]
pub struct State {
    pub input: Queue,
    pub capture: Queue,
    pub dynamic: bool,
    pub known: bool,
    pub pending_pts: Option<i64>,
    pub source_event: Event,
    pub eos_event: Event,
    pub drain: Drain,
    pub eos: bool,
    pub last_dequeued: bool,
    pub error: Option<i32>,
}

impl State {
    pub fn queue(&self, capture: bool) -> &Queue {
        if capture {
            &self.capture
        } else {
            &self.input
        }
    }

    pub fn queue_mut(&mut self, capture: bool) -> &mut Queue {
        if capture {
            &mut self.capture
        } else {
            &mut self.input
        }
    }

    pub fn configure(
        &mut self,
        capture: bool,
        mut size: Dimensions,
        save: bool,
        connected: bool,
    ) -> Result<Dimensions> {
        let input = self.input.size.unwrap_or(Dimensions::UNKNOWN);
        if capture {
            if size.width == 0 {
                size.width = input.width;
            }
            if size.height == 0 {
                size.height = input.height;
            }
            if !save {
                if size.width == 0 {
                    size.width = 64;
                }
                if size.height == 0 {
                    size.height = 64;
                }
            }
        }
        let unknown = !capture && size == Dimensions::UNKNOWN;
        if !unknown {
            Dimensions::visible(size.width.into(), size.height.into())?;
        }
        if !save {
            return Ok(size);
        }
        if self.queue(capture).count != 0
            || (unknown && self.capture.count != 0)
            || (connected && !(capture && self.dynamic && self.known))
        {
            return Err(EBUSY);
        }
        if !unknown
            && self
                .queue(!capture)
                .size
                .is_some_and(|s| s != Dimensions::UNKNOWN && s != size)
        {
            return Err(EINVAL);
        }
        if capture {
            self.capture.size = Some(size);
        } else {
            self.input.size = Some(size);
            self.dynamic = unknown;
            self.known = false;
            self.pending_pts = None;
            self.source_event.clear();
            if self.capture.count == 0 {
                self.capture.size = (!unknown).then_some(size);
            }
        }
        Ok(size)
    }

    pub fn publish_format(&mut self) {
        if !self.known {
            self.known = true;
            self.source_event.signal();
        }
    }

    pub fn next_event(&mut self) -> Result<bool> {
        if self.source_event == Event::Pending {
            self.source_event.clear();
            Ok(true)
        } else if self.eos_event == Event::Pending {
            self.eos_event.clear();
            Ok(false)
        } else {
            Err(EAGAIN)
        }
    }

    pub fn reset_drain(&mut self) {
        self.eos = false;
        self.drain = Drain::Open;
        self.last_dequeued = false;
        self.eos_event.clear();
    }

    pub fn ready(&self) -> i32 {
        if self.error.is_some() {
            return libc::POLLERR.into();
        }
        let mut mask = 0;
        if self.input.slots().iter().any(|s| s.owner == Owner::Done) {
            mask |= libc::POLLOUT | libc::POLLWRNORM;
        }
        if self.capture.slots().iter().any(|s| s.owner == Owner::Done) {
            mask |= libc::POLLIN | libc::POLLRDNORM;
        }
        if self.source_event == Event::Pending || self.eos_event == Event::Pending {
            mask |= libc::POLLPRI;
        }
        if self.eos {
            mask |= libc::POLLHUP;
        }
        mask.into()
    }
}
