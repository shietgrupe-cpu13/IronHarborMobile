//! Validated, presentation-only tactical raster scaling.
//!
//! The output surface remains at the device's size. This value only chooses
//! the raster dimensions for the tactical composition; it never changes game
//! resolution, simulation timing, input coordinates, or gameplay state.

/// The user's fixed tactical render-scale preference.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub(crate) struct TacticalRenderScale(u8);

/// Filter used only when the tactical raster is smaller than its display rect.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Default)]
pub(crate) enum TacticalUpscaler {
    /// Keep the current full-resolution tactical rendering path.
    #[default]
    Original,
    /// Select the nearest source texel for each output pixel.
    Nearest,
    /// Bilinearly reconstruct the reduced tactical color image.
    Bilinear,
}

impl TacticalUpscaler {
    pub(crate) fn from_ini_value(value: &str) -> Self {
        if value.eq_ignore_ascii_case("nearest") {
            Self::Nearest
        } else if value.eq_ignore_ascii_case("bilinear") {
            Self::Bilinear
        } else {
            Self::Original
        }
    }

    pub(crate) const fn ini_value(self) -> &'static str {
        match self {
            Self::Original => "original",
            Self::Nearest => "nearest",
            Self::Bilinear => "bilinear",
        }
    }

    pub(crate) const fn reduces_tactical_raster(self) -> bool {
        !matches!(self, Self::Original)
    }
}

impl Default for TacticalRenderScale {
    fn default() -> Self {
        Self(Self::MAX_PERCENT)
    }
}

impl TacticalRenderScale {
    pub(crate) const MIN_PERCENT: u8 = 50;
    pub(crate) const MAX_PERCENT: u8 = 100;
    pub(crate) const STEP_PERCENT: u8 = 5;

    pub(crate) const fn try_from_percent(value: u8) -> Option<Self> {
        if value >= Self::MIN_PERCENT
            && value <= Self::MAX_PERCENT
            && (value - Self::MIN_PERCENT) % Self::STEP_PERCENT == 0
        {
            Some(Self(value))
        } else {
            None
        }
    }

    /// Read only supported 5% steps. Unknown values preserve the native-size
    /// path so hand-edited or older configuration cannot create a bad target.
    pub(crate) const fn from_ini_value(value: i32) -> Self {
        if value >= Self::MIN_PERCENT as i32
            && value <= Self::MAX_PERCENT as i32
            && (value - Self::MIN_PERCENT as i32) % Self::STEP_PERCENT as i32 == 0
        {
            Self(value as u8)
        } else {
            Self(Self::MAX_PERCENT)
        }
    }

    pub(crate) const fn percent(self) -> u8 {
        self.0
    }

    pub(crate) const fn active_for(self, upscaler: TacticalUpscaler) -> Self {
        if upscaler.reduces_tactical_raster() {
            self
        } else {
            Self::default()
        }
    }

    /// Return a low-resolution raster with the same aspect ratio, clamped so
    /// neither dimension falls below `minimum` and neither exceeds the
    /// adapter's 2D texture limit. `None` means this geometry is invalid or
    /// cannot be represented safely; callers must retain the original target.
    pub(crate) fn target_size(
        self,
        source: (u32, u32),
        minimum: (u32, u32),
        maximum_dimension: u32,
    ) -> Option<(u32, u32)> {
        let (source_width, source_height) = source;
        if source_width == 0
            || source_height == 0
            || minimum.0 == 0
            || minimum.1 == 0
            || maximum_dimension == 0
            || source_width > maximum_dimension
            || source_height > maximum_dimension
            || minimum.0 > maximum_dimension
            || minimum.1 > maximum_dimension
        {
            return None;
        }

        // Keep aspect ratio while honoring both minimum axes. On small
        // surfaces this can raise the effective percentage, up to native size.
        let mut scale = (u64::from(self.0), 100_u64);
        for (minimum, source) in [(minimum.0, source_width), (minimum.1, source_height)] {
            let candidate = (u64::from(minimum), u64::from(source));
            if candidate.0 * scale.1 > scale.0 * candidate.1 {
                scale = candidate;
            }
        }
        if scale.0 > scale.1 {
            scale = (1, 1);
        }
        let scaled = |dimension: u32| -> Option<u32> {
            let numerator = u64::from(dimension).checked_mul(scale.0)?;
            let rounded = numerator.checked_add(scale.1.checked_sub(1)?)? / scale.1;
            u32::try_from(rounded).ok()
        };
        let width = scaled(source_width)?;
        let height = scaled(source_height)?;
        if width < minimum.0.min(source_width)
            || height < minimum.1.min(source_height)
            || width > maximum_dimension
            || height > maximum_dimension
        {
            return None;
        }
        Some((width, height))
    }
}

#[cfg(all(test, tests_render_s_z))]
mod tests {
    use super::*;

    #[test]
    fn native_scale_is_an_exact_geometry_bypass() {
        assert_eq!(
            TacticalRenderScale::from_ini_value(100).target_size((2340, 1080), (800, 600), 8192),
            Some((2340, 1080))
        );
    }

    #[test]
    fn reduced_scale_preserves_aspect_ratio_with_rounded_up_edges() {
        assert_eq!(
            TacticalRenderScale::from_ini_value(75).target_size((1280, 720), (1, 1), 8192),
            Some((960, 540))
        );
        assert_eq!(
            TacticalRenderScale::from_ini_value(75).target_size((1281, 721), (1, 1), 8192),
            Some((961, 541))
        );
    }

    #[test]
    fn minimum_target_raises_effective_scale_without_distorting_aspect() {
        assert_eq!(
            TacticalRenderScale::from_ini_value(50).target_size((2340, 1080), (800, 600), 8192),
            Some((1300, 600))
        );
    }

    #[test]
    fn small_surface_is_not_reduced_below_the_minimum() {
        assert_eq!(
            TacticalRenderScale::from_ini_value(50).target_size((800, 600), (800, 600), 8192),
            Some((800, 600))
        );
        // A source narrower than the preferred minimum stays at native size
        // rather than being distorted or rejected.
        assert_eq!(
            TacticalRenderScale::from_ini_value(50).target_size((720, 1280), (800, 600), 8192),
            Some((720, 1280))
        );
    }

    #[test]
    fn invalid_or_over_limit_geometry_fails_closed() {
        assert_eq!(TacticalRenderScale::from_ini_value(73).percent(), 100);
        assert_eq!(
            TacticalRenderScale::from_ini_value(50).target_size((0, 720), (1, 1), 8192),
            None
        );
        assert_eq!(
            TacticalRenderScale::from_ini_value(50).target_size((9000, 720), (1, 1), 8192),
            None
        );
    }

    #[test]
    fn upscaler_ini_values_are_case_insensitive_and_unknown_values_disable_scaling() {
        assert_eq!(
            TacticalUpscaler::from_ini_value("NEAREST"),
            TacticalUpscaler::Nearest
        );
        assert_eq!(
            TacticalUpscaler::from_ini_value("Bilinear"),
            TacticalUpscaler::Bilinear
        );
        assert_eq!(
            TacticalUpscaler::from_ini_value("fsr"),
            TacticalUpscaler::Original
        );
        assert!(!TacticalUpscaler::Original.reduces_tactical_raster());
    }

    #[test]
    fn original_upscaler_preserves_native_raster_even_with_a_saved_scale() {
        let requested = TacticalRenderScale::from_ini_value(60);
        assert_eq!(
            requested.active_for(TacticalUpscaler::Original).percent(),
            100
        );
        assert_eq!(
            requested.active_for(TacticalUpscaler::Nearest).percent(),
            60
        );
    }
}
