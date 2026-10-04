use std::collections::{HashMap, HashSet};
use std::hash::Hash;
use std::time::{Duration, Instant};

/// Leading update plus a bounded trailing update for each live window.
pub(crate) struct MetadataUpdates<K> {
    last: HashMap<K, Instant>,
    pending: HashSet<K>,
}

impl<K> Default for MetadataUpdates<K> {
    fn default() -> Self {
        Self {
            last: HashMap::new(),
            pending: HashSet::new(),
        }
    }
}

impl<K: Eq + Hash + Clone> MetadataUpdates<K> {
    pub(crate) fn changed(&mut self, window: K, now: Instant) -> bool {
        if self
            .last
            .get(&window)
            .is_none_or(|last| now.duration_since(*last) >= Duration::from_millis(250))
        {
            self.last.insert(window.clone(), now);
            self.pending.remove(&window);
            true
        } else {
            self.pending.insert(window);
            false
        }
    }

    pub(crate) fn due(&mut self, now: Instant) -> Vec<K> {
        let ready: Vec<_> = self
            .pending
            .iter()
            .filter(|window| {
                self.last
                    .get(*window)
                    .is_none_or(|last| now.duration_since(*last) >= Duration::from_millis(250))
            })
            .cloned()
            .collect();
        for window in &ready {
            self.pending.remove(window);
            self.last.insert(window.clone(), now);
        }
        ready
    }

    pub(crate) fn forget(&mut self, window: &K) {
        self.last.remove(window);
        self.pending.remove(window);
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn final_update_is_delivered_without_another_client_event() {
        let mut updates = MetadataUpdates::default();
        let start = Instant::now();
        assert!(updates.changed("a", start));
        assert!(!updates.changed("a", start + Duration::from_millis(10)));
        assert!(!updates.changed("a", start + Duration::from_millis(30)));
        assert!(updates.due(start + Duration::from_millis(249)).is_empty());
        assert_eq!(updates.due(start + Duration::from_millis(250)), vec!["a"]);
        assert!(updates.due(start + Duration::from_millis(500)).is_empty());
    }

    #[test]
    fn windows_are_independent_and_closed_windows_do_not_reappear() {
        let mut updates = MetadataUpdates::default();
        let start = Instant::now();
        assert!(updates.changed("a", start));
        assert!(updates.changed("b", start));
        assert!(!updates.changed("a", start + Duration::from_millis(10)));
        updates.forget(&"a");
        assert!(updates.due(start + Duration::from_millis(250)).is_empty());
        assert!(updates.changed("a", start + Duration::from_millis(260)));
    }
}
