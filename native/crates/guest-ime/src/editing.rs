#[derive(Debug, Eq, PartialEq)]
pub enum Mode {
    Engine(u32),
    Qt(u32),
    Bus(u32),
}

impl Mode {
    pub fn parse(mut args: impl Iterator<Item = String>) -> Option<Self> {
        let first = args.next()?;
        Some(match first.as_str() {
            "--qt" => Self::Qt(args.next()?.parse().ok()?),
            "--bus" => Self::Bus(args.next()?.parse().ok()?),
            _ => Self::Engine(first.parse().ok()?),
        })
    }
}

pub fn display_number(display: &str) -> &str {
    let host = display.rsplit_once(':').map_or(display, |(_, host)| host);
    host.split_once('.').map_or(host, |(number, _)| number)
}

pub fn environment_display(environ: &[u8]) -> String {
    environ
        .split(|byte| *byte == 0)
        .find_map(|field| field.strip_prefix(b"DISPLAY="))
        .unwrap_or_default()
        .iter()
        .copied()
        .filter(u8::is_ascii)
        .map(char::from)
        .collect()
}

#[derive(Default)]
pub struct Focus {
    pub current: Option<String>,
    pub epoch: u64,
}

impl Focus {
    pub fn enter(&mut self, path: &str, reset: bool) -> bool {
        let active = self.current.as_deref() == Some(path);
        if active != reset {
            return false;
        }
        if !active {
            self.current = Some(path.to_owned());
        }
        self.epoch += 1;
        true
    }

    pub fn leave(&mut self, path: &str) -> bool {
        if self.current.as_deref() != Some(path) {
            return false;
        }
        self.current = None;
        self.epoch += 1;
        true
    }

    pub fn target(&self, epoch: u64) -> Option<&str> {
        self.current.as_deref().filter(|_| self.epoch == epoch)
    }
}

#[derive(Default)]
pub struct Surrounding {
    // Only the UTF-16 widths outlive SetSurroundingText, never the editor's text.
    widths: Vec<u8>,
    pub cursor: u32,
    pub anchor: u32,
}

#[derive(Debug, Eq, PartialEq)]
pub enum Delete {
    Key(u32),
    Range(i32, u32),
}

impl Surrounding {
    pub fn update(&mut self, text: &str, cursor: u32, anchor: u32) {
        self.widths.clear();
        self.widths
            .extend(text.chars().map(|c| c.len_utf16() as u8));
        self.cursor = cursor;
        self.anchor = anchor;
    }

    pub fn delete(&self, before: i32, after: i32) -> Option<Delete> {
        // Let the editor handle a single BackSpace/Delete, including selections.
        match (before, after) {
            (1, 0) => return Some(Delete::Key(0xff08)),
            (0, 1) => return Some(Delete::Key(0xffff)),
            _ => {}
        }
        let left = self.cursor.min(self.anchor);
        let right = self.cursor.max(self.anchor);
        let prefix = &self.widths[..self.widths.len().min(left as usize)];
        let suffix = self.widths.get(right as usize..).unwrap_or_default();
        let back = codepoints(prefix.iter().rev(), before);
        let ahead = codepoints(suffix.iter(), after);
        if back == 0 && ahead == 0 {
            return None;
        }
        let start = left - back;
        Some(Delete::Range(
            -((self.cursor - start) as i64) as i32,
            right + ahead - start,
        ))
    }
}

fn codepoints<'a>(widths: impl Iterator<Item = &'a u8>, mut units: i32) -> u32 {
    let mut count = 0;
    for width in widths {
        if units <= 0 {
            break;
        }
        units -= i32::from(*width);
        count += 1;
    }
    count
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn only_qt_mode_uses_the_gui_service() {
        let parse = |args: &str| Mode::parse(args.split_whitespace().map(str::to_owned));
        assert_eq!(parse("10421"), Some(Mode::Engine(10421)));
        assert_eq!(parse("--qt 10421"), Some(Mode::Qt(10421)));
        assert_eq!(parse("--bus 2048"), Some(Mode::Bus(2048)));
        assert_eq!(parse("--qt"), None);
        assert_eq!(parse("--qt -1"), None);
        assert_eq!(parse(""), None);
    }

    #[test]
    fn x11_screen_and_legacy_plugin_display() {
        assert_eq!(display_number("x11:desktop:31.2"), "31");
        let value = environment_display(b"WAYLAND_DISPLAY=w\0DISPLAY=:42.0\0USER=u\0");
        assert_eq!(display_number(&value), "42");
        assert!(environment_display(b"NO_DISPLAY=:8\0").is_empty());
    }

    #[test]
    fn stale_focus_events_cannot_redirect_composition() {
        let mut focus = Focus::default();
        assert!(focus.enter("a", false));
        assert!(!focus.enter("a", false));
        assert_eq!(focus.target(1), Some("a"));
        assert!(focus.enter("b", false));
        assert!(!focus.leave("a"));
        assert!(!focus.enter("a", true));
        assert_eq!(focus.target(1), None);
        assert_eq!(focus.target(2), Some("b"));
        assert!(focus.enter("b", true));
        assert_eq!(focus.target(2), None);
        assert_eq!(focus.target(3), Some("b"));
        assert!(focus.leave("b"));
        assert_eq!(focus.target(4), None);
    }

    #[test]
    fn single_delete_preserves_editor_behavior_without_snapshot() {
        let mut surrounding = Surrounding::default();
        assert_eq!(surrounding.delete(1, 0), Some(Delete::Key(0xff08)));
        assert_eq!(surrounding.delete(0, 1), Some(Delete::Key(0xffff)));
        surrounding.cursor = 20;
        assert_eq!(surrounding.delete(2, 2), None);
    }

    #[test]
    fn utf16_deletion_covers_whole_scalars_and_both_selection_directions() {
        let mut surrounding = Surrounding::default();
        surrounding.update("a𠀋中𠀋b", 3, 2);
        assert_eq!(surrounding.delete(2, 1), Some(Delete::Range(-2, 3)));
        assert_eq!(surrounding.delete(0, 0), None);
        surrounding.cursor = 2;
        surrounding.anchor = 3;
        assert_eq!(surrounding.delete(1, 2), Some(Delete::Range(-1, 3)));
        assert_eq!(surrounding.delete(300, 300), Some(Delete::Range(-2, 5)));
        surrounding.update("a", 1, 1);
        assert_eq!(surrounding.delete(5, 5), Some(Delete::Range(-1, 1)));
    }
}
