pub const PREV_OK: u32 = 1;
pub const NEXT_OK: u32 = 2;
pub const TOGGLE_OK: u32 = 4;
pub const SEEK_OK: u32 = 8;
pub const PLAYING: u32 = 16;

pub const LIST: u32 = 0;
pub const TRACK: u32 = 1;
pub const PLAYLIST: u32 = 2;
pub const SHUFFLE: u32 = 3;

#[derive(Default)]
pub struct Modes {
    pub repeat: u32,
    pub shuffle: bool,
    pub writable_repeat: bool,
    pub writable_shuffle: bool,
}

impl Modes {
    pub fn available(&self) -> u32 {
        let mut mask = 0;
        if !self.shuffle || self.writable_shuffle {
            if self.writable_repeat {
                mask = (1 << LIST) | (1 << TRACK) | (1 << PLAYLIST);
            } else if self.writable_shuffle {
                mask = 1 << self.repeat;
            }
        }
        if self.writable_shuffle && (self.repeat == LIST || self.writable_repeat) {
            mask |= 1 << SHUFFLE;
        }
        mask
    }
}

// An absent menu command and an ambiguous, disabled or unreadable command
// differ: only the former can be replaced by a bus-issued process handle.
#[derive(Clone, Copy, Default, PartialEq, Eq, Debug)]
pub enum Action {
    #[default]
    Missing,
    Blocked,
    Click(i32),
}

#[derive(Default)]
pub struct Menu {
    pub show: Action,
    pub quit: Action,
}

impl Menu {
    pub fn row(&mut self, id: i32, title: &str, label: &str, exit_icon: bool, enabled: bool) {
        let label = label.strip_prefix('_').unwrap_or(label);
        let matches = |word: &str| {
            label.eq_ignore_ascii_case(word)
                || (!title.is_empty()
                    && label.split_once(' ').is_some_and(|(verb, suffix)| {
                        verb.eq_ignore_ascii_case(word) && suffix.eq_ignore_ascii_case(title)
                    }))
        };
        if exit_icon || ["Quit", "Exit", "退出"].into_iter().any(matches) {
            self.quit = if enabled && self.quit == Action::Missing {
                Action::Click(id)
            } else {
                Action::Blocked
            };
        } else if enabled && ["Show", "Open", "显示", "打开"].into_iter().any(matches) {
            self.show = if self.show == Action::Missing {
                Action::Click(id)
            } else {
                Action::Blocked
            };
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn readonly_repeat_only_allows_returning_to_its_observed_mode() {
        let mut modes = Modes {
            repeat: TRACK,
            shuffle: true,
            writable_shuffle: true,
            writable_repeat: false,
        };
        assert_eq!(modes.available(), 1 << TRACK);
        modes.writable_shuffle = false;
        modes.writable_repeat = true;
        assert_eq!(modes.available(), 0);
        modes.shuffle = false;
        assert_eq!(modes.available(), 7);
    }

    #[test]
    fn menu_requires_an_unambiguous_command_for_this_application() {
        let mut menu = Menu::default();
        menu.row(1, "Audio", "_Open Audio", false, true);
        menu.row(2, "Audio", "Exit Another", false, true);
        menu.row(3, "Audio", "Close", false, true);
        assert_eq!(menu.show, Action::Click(1));
        assert_eq!(menu.quit, Action::Missing);
        menu.row(4, "Audio", "退出", false, false);
        menu.row(5, "Audio", "Quit", false, true);
        menu.row(6, "Audio", "显示", false, true);
        assert_eq!(menu.quit, Action::Blocked);
        assert_eq!(menu.show, Action::Blocked);
    }
}
