//! Launcher settings that are consumed by the Android engine at next startup.

use std::path::Path;

/// The renderer preference in the same VERA.INI profile the game loads.
pub fn renderer_preference(settings_dir: &Path) -> String {
    crate::app::persistence::options_profile::launcher_graphics_api(settings_dir)
        .ini_value()
        .to_owned()
}

/// Persist a launcher-supported renderer through the engine's VERA.INI owner.
/// The value becomes active on the next game startup.
pub fn set_renderer_preference(settings_dir: &Path, value: &str) -> Result<String, String> {
    crate::app::persistence::options_profile::set_launcher_graphics_api(settings_dir, value)
        .map(|api| api.ini_value().to_owned())
}

/// Tactical raster scale in percent; 100 preserves native-size rendering.
pub fn tactical_render_scale_preference(settings_dir: &Path) -> u8 {
    crate::app::persistence::options_profile::launcher_tactical_render_scale(settings_dir)
}

/// Persist a fixed tactical raster scale for the next game launch.
pub fn set_tactical_render_scale_preference(
    settings_dir: &Path,
    value: &str,
) -> Result<u8, String> {
    crate::app::persistence::options_profile::set_launcher_tactical_render_scale(
        settings_dir,
        value,
    )
}

/// The tactical upscaler selected in the same profile used by the game.
pub fn tactical_upscaler_preference(settings_dir: &Path) -> String {
    crate::app::persistence::options_profile::launcher_tactical_upscaler(settings_dir).to_owned()
}

/// Persist a supported tactical upscaler for the next game launch.
pub fn set_tactical_upscaler_preference(
    settings_dir: &Path,
    value: &str,
) -> Result<String, String> {
    crate::app::persistence::options_profile::set_launcher_tactical_upscaler(settings_dir, value)
        .map(str::to_owned)
}
