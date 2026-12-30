//! One signal table's virtual SIGSYS action. The kernel and SRT must agree on
//! the stack policy. Writers serialize that transition, not handler execution.
use core::sync::atomic::{AtomicU32, AtomicU64, Ordering};

#[repr(C)]
#[derive(Clone, Copy, Debug, Default, PartialEq, Eq)]
pub(crate) struct Action {
    pub(crate) handler: u64,
    pub(crate) flags: u64,
    pub(crate) restorer: u64,
    pub(crate) mask: u64,
}

impl Action {
    pub(crate) fn inherited(self, clear: bool) -> Self {
        if clear {
            // Linux flush_signal_handlers(..., false) retains only SIG_IGN,
            // not the ignored action's mask, restorer or stack flags.
            Self {
                handler: u64::from(self.handler == 1),
                ..Self::default()
            }
        } else {
            self
        }
    }
}

struct Bank {
    handler: AtomicU64,
    flags: AtomicU64,
    restorer: AtomicU64,
    mask: AtomicU64,
}

impl Bank {
    const fn new() -> Self {
        Self {
            handler: AtomicU64::new(0),
            flags: AtomicU64::new(0),
            restorer: AtomicU64::new(0),
            mask: AtomicU64::new(0),
        }
    }
}

// Readers never wait for a writer: a fork or a nested signal can interrupt
// the publication. A reader spanning two swaps can race reuse of its bank,
// so the fields themselves are atomic and the full generation is checked.
#[repr(align(128))]
pub(crate) struct GuestAction {
    pub(crate) writer: AtomicU32,
    generation: AtomicU64,
    banks: [Bank; 2],
}

impl GuestAction {
    pub(crate) const fn new() -> Self {
        Self {
            writer: AtomicU32::new(0),
            generation: AtomicU64::new(0),
            banks: [Bank::new(), Bank::new()],
        }
    }

    pub(crate) fn load(&self) -> Action {
        loop {
            let before = self.generation.load(Ordering::SeqCst);
            let bank = &self.banks[before as usize & 1];
            let action = Action {
                handler: bank.handler.load(Ordering::SeqCst),
                flags: bank.flags.load(Ordering::SeqCst),
                restorer: bank.restorer.load(Ordering::SeqCst),
                mask: bank.mask.load(Ordering::SeqCst),
            };
            if before == self.generation.load(Ordering::SeqCst) {
                return action;
            }
        }
    }

    // Single writer: before first use, in a private fork child, or with the
    // writer word held. Keep both banks on one page so fork sees one commit.
    pub(crate) fn publish(&self, action: Action) {
        let next = self.generation.load(Ordering::Relaxed).wrapping_add(1);
        let bank = &self.banks[next as usize & 1];
        bank.handler.store(action.handler, Ordering::SeqCst);
        bank.flags.store(action.flags, Ordering::SeqCst);
        bank.restorer.store(action.restorer, Ordering::SeqCst);
        bank.mask.store(action.mask, Ordering::SeqCst);
        self.generation.store(next, Ordering::SeqCst);
    }
}
