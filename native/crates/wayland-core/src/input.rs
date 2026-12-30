//! A control message owns one target and timestamp. Dispatch only borrows them,
//! including when one motion sample expands to two separate Wayland frames.
#![forbid(unsafe_code)]

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum PointerAxisSource {
    Wheel,
    Finger,
}

#[derive(Debug, Clone, Copy, PartialEq)]
pub enum InputEvent {
    PointerMotion {
        x: f64,
        y: f64,
    },
    PointerButton {
        button: u32,
        pressed: bool,
    },
    PointerAxis {
        vertical: f64,
        horizontal: f64,
        source: PointerAxisSource,
    },
    PointerFrame,
    Key {
        scan_code: i32,
        pressed: bool,
    },
}

/// GTK 3 consumes only motion if the axis shares its frame. An active Android
/// drag suppresses motion but still completes the pending frame as before.
pub(crate) fn pointer_at(
    motion: Option<(f64, f64)>,
    axis: Option<(f64, f64, PointerAxisSource)>,
    mut emit: impl FnMut(InputEvent),
) {
    if let Some((x, y)) = motion {
        emit(InputEvent::PointerMotion { x, y });
    }
    emit(InputEvent::PointerFrame);
    if let Some((vertical, horizontal, source)) = axis {
        emit(InputEvent::PointerAxis {
            vertical,
            horizontal,
            source,
        });
        emit(InputEvent::PointerFrame);
    }
}

#[cfg(test)]
mod tests {
    use super::{pointer_at, InputEvent::*, PointerAxisSource::*};

    #[test]
    fn resolve_hit_before_a_dedicated_scroll_frame() {
        let mut events = Vec::new();
        pointer_at(Some((848.0, 385.0)), Some((8.0, -16.0, Wheel)), |e| {
            events.push(e)
        });
        assert_eq!(
            events,
            [
                PointerMotion { x: 848.0, y: 385.0 },
                PointerFrame,
                PointerAxis {
                    vertical: 8.0,
                    horizontal: -16.0,
                    source: Wheel
                },
                PointerFrame
            ]
        );
        events.clear();
        pointer_at(None, Some((0.0, 0.0, Finger)), |e| events.push(e));
        assert_eq!(
            events,
            [
                PointerFrame,
                PointerAxis {
                    vertical: 0.0,
                    horizontal: 0.0,
                    source: Finger
                },
                PointerFrame
            ]
        );
        events.clear();
        pointer_at(Some((1.0, 2.0)), None, |e| events.push(e));
        assert_eq!(events, [PointerMotion { x: 1.0, y: 2.0 }, PointerFrame]);
    }
}
