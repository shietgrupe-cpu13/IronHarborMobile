//! Match runtime owner (F12): the per-frame simulation advance transaction,
//! the local frame pacer, and the scenario exit cascade.

pub(crate) use vera20k_app_match::app::match_runtime::audio_pump::movie_owns_the_audio_pump;
pub(crate) use vera20k_app_match::app::match_runtime::{
    beacons, deferred_effects, hud_message, narrative_sync, network_match, network_quality,
    scenario_exit, scenario_pause, session, sim_host, sim_tick, sound_dispatch, startup,
    tactical_queries, teammate_cursors,
};

mod frame_effects;
pub(crate) mod frame_pacer;
pub(crate) mod narrative_sync;
pub(crate) mod network_failure;
pub(crate) mod network_match;
pub(crate) mod network_quality;
pub(crate) mod redraw_gate;
pub(crate) mod scenario_exit;
pub(crate) mod scenario_pause;
pub(crate) mod session;
pub(crate) mod sim_host;
pub(crate) mod sim_tick;
pub(crate) mod sound_dispatch;
pub(crate) mod state;
pub(crate) use vera20k_app_input::app::match_runtime::{super_selection, watching};

pub(crate) mod restore;
pub(crate) mod stage_result;
pub(crate) mod startup;
pub(crate) mod watching;

#[cfg(feature = "telemetry-dashboard")]
pub use vera20k_app_leaf::app::match_runtime::telemetry;

#[cfg(all(test, tests_app_match_host))]
#[path = "selection_voice_tests.rs"]
mod selection_voice_tests;

#[cfg(all(test, tests_app_match_host))]
#[path = "sound_boundary_tests.rs"]
mod sound_boundary_tests;

#[cfg(all(test, tests_app_match_host))]
#[path = "building_death_sound_tests.rs"]
mod building_death_sound_tests;
