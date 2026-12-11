//! Diagnostics owner (F12): process debug overlays plus the hidden
//! shell/tactical capture harnesses. Match-lifetime diagnostic replay lives
//! in `app::match_diagnostics`.

pub(crate) use vera20k_app_presentation::app::diagnostics::debug_overlays;
pub(crate) mod android_startup_trace;
#[cfg(feature = "video")]
pub(crate) mod replay_video;
pub(crate) mod shell_capture;
pub(crate) mod tactical_capture;
#[cfg(feature = "telemetry-dashboard")]
pub(crate) use vera20k_app_leaf::app::diagnostics::map_view;
#[cfg(feature = "perf")]
pub(crate) use vera20k_app_leaf::app::diagnostics::perf_recorder;
pub(crate) use vera20k_app_leaf::app::diagnostics::state;
pub(crate) mod performance_overlay;
