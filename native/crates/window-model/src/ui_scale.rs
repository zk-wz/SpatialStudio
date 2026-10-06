//! Uniform Linux presentation scale. Wayland geometry stays logical; Host dimensions are pixels.

#[derive(Clone, Copy, Debug, Default, PartialEq, Eq)]
pub enum UiScale {
    #[default]
    Small,
    Medium,
    Large,
}

impl UiScale {
    pub fn from_environment(bytes: &[u8]) -> Self {
        Self::requested_from_environment(bytes).unwrap_or_default()
    }

    pub fn requested_from_environment(bytes: &[u8]) -> Option<Self> {
        match bytes
            .split(|b| *b == 0)
            .find_map(|value| value.strip_prefix(b"SPATIAL_UI_SCALE_PERCENT="))
        {
            Some(b"100") => Some(Self::Small),
            Some(b"125") => Some(Self::Medium),
            Some(b"150") => Some(Self::Large),
            _ => None,
        }
    }

    pub fn factor(self) -> f64 {
        match self {
            Self::Small => 1.0,
            Self::Medium => 1.25,
            Self::Large => 1.5,
        }
    }

    pub fn pixels(self, logical: i32) -> i32 {
        (logical as f64 * self.factor()).round() as i32
    }
    pub fn logical(self, pixels: i32) -> i32 {
        (pixels as f64 / self.factor()).round().max(1.0) as i32
    }
    pub fn coordinate(self, pixels: f64) -> f64 {
        pixels / self.factor()
    }

    /// Scale the small-font outer budget, then subtract the fixed Host frame.
    pub fn initial_content_limit(
        self,
        small_content_limit: (i32, i32),
        transparent_edge_px: i32,
    ) -> (i32, i32) {
        let frame = transparent_edge_px.max(0).saturating_mul(2);
        let dimension = |value: i32| {
            self.pixels(value.saturating_add(frame))
                .saturating_sub(frame)
                .max(1)
        };
        (
            dimension(small_content_limit.0),
            dimension(small_content_limit.1),
        )
    }

    /// Startup suggestion only. Never replaces the client's permanent min/max.
    pub fn initial_size(
        self,
        natural: (i32, i32),
        min: (i32, i32),
        max: (i32, i32),
        small_content_limit: (i32, i32),
        transparent_edge_px: i32,
    ) -> (i32, i32) {
        if small_content_limit.0 <= 0
            || small_content_limit.1 <= 0
            || (min.0 > 0 && min.1 > 0 && min == max)
        {
            return natural;
        }
        let content_limit = self.initial_content_limit(small_content_limit, transparent_edge_px);
        let limit_w = (content_limit.0 as f64 / self.factor()).floor() as i32;
        let limit_h = (content_limit.1 as f64 / self.factor()).floor() as i32;
        let ratio = (limit_w as f64 / natural.0.max(1) as f64)
            .min(limit_h as f64 / natural.1.max(1) as f64)
            .min(1.0);
        let dimension = |value: i32, floor: i32, ceiling: i32| {
            let ceiling = if ceiling > 0 {
                ceiling.max(floor.max(1))
            } else {
                i32::MAX
            };
            ((value.max(1) as f64 * ratio).floor() as i32).clamp(floor.max(1), ceiling)
        };
        (
            dimension(natural.0, min.0, max.0),
            dimension(natural.1, min.1, max.1),
        )
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn metadata_is_bounded_to_the_three_supported_values() {
        assert_eq!(
            UiScale::from_environment(b"A=secret\0SPATIAL_UI_SCALE_PERCENT=125\0B=ignored"),
            UiScale::Medium
        );
        for value in [b"NaN".as_slice(), b"-1", b"1000", b"200", b"200x", b"1.5"] {
            let mut data = b"SPATIAL_UI_SCALE_PERCENT=".to_vec();
            data.extend(value);
            assert_eq!(UiScale::from_environment(&data), UiScale::Small);
        }
    }

    #[test]
    fn layout_and_pointer_inverse_use_the_same_factor() {
        for scale in [UiScale::Small, UiScale::Medium, UiScale::Large] {
            assert_eq!(scale.logical(scale.pixels(240)), 240);
            assert_eq!(scale.coordinate(scale.pixels(240) as f64), 240.0);
        }
    }

    #[test]
    fn initial_cap_preserves_aspect_and_small_natural_windows() {
        let content_limit = (1712, 1152);
        assert_eq!(
            UiScale::Large.initial_size((2400, 1600), (0, 0), (0, 0), (0, 0), 24),
            (2400, 1600)
        );
        for scale in [UiScale::Small, UiScale::Medium, UiScale::Large] {
            let (w, h) = scale.initial_size((2400, 1600), (0, 0), (0, 0), content_limit, 24);
            let scaled_limit = scale.initial_content_limit(content_limit, 24);
            assert!(scale.pixels(w) <= scaled_limit.0);
            assert!(scale.pixels(h) <= scaled_limit.1);
            assert!((w as f64 / h as f64 - 1.5).abs() < 0.005);
            assert_eq!(
                scale.initial_size((320, 180), (0, 0), (0, 0), content_limit, 24),
                (320, 180)
            );
        }
    }

    #[test]
    fn outer_startup_budget_scales_without_scaling_the_transparent_frame() {
        for (scale, content, outer) in [
            (UiScale::Small, (1712, 1152), (1760, 1200)),
            (UiScale::Medium, (2152, 1452), (2200, 1500)),
            (UiScale::Large, (2592, 1752), (2640, 1800)),
        ] {
            assert_eq!(scale.initial_content_limit((1712, 1152), 24), content);
            assert_eq!((content.0 + 48, content.1 + 48), outer);
            // Both disabled frame and a different Host density retain the policy.
            assert_eq!(scale.initial_content_limit((1760, 1200), 0), outer);
            assert_eq!(
                scale.initial_content_limit((856, 576), 12),
                (outer.0 / 2 - 24, outer.1 / 2 - 24)
            );
        }
    }

    #[test]
    fn capped_windows_keep_the_small_font_layout_space_at_larger_scales() {
        let natural = (2400, 1600);
        let small = UiScale::Small.initial_size(natural, (0, 0), (0, 0), (1712, 1152), 24);
        for scale in [UiScale::Medium, UiScale::Large] {
            let target = scale.initial_size(natural, (0, 0), (0, 0), (1712, 1152), 24);
            assert!(target.0 >= small.0 && target.1 >= small.1);
            assert!(scale.pixels(target.0) >= scale.pixels(small.0));
            assert!(scale.pixels(target.1) >= scale.pixels(small.1));
        }
    }

    #[test]
    fn fixed_windows_and_client_minimum_are_not_illegally_shrunk() {
        assert_eq!(
            UiScale::Large.initial_size((1600, 1000), (1600, 1000), (1600, 1000), (1712, 1152), 24),
            (1600, 1000)
        );
        assert_eq!(
            UiScale::Large.initial_size((2400, 1600), (1900, 1300), (0, 0), (1712, 1152), 24),
            (1900, 1300)
        );
    }
}
