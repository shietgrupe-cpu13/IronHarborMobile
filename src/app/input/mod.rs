//! Input owner (F12): tactical/menu input dispatch, hotkeys, context orders,
//! command scheduling, camera, cursor, entity picking, sidebar gadget input,
//! in-game options input, tooltips, and messages.
//!
//! `Layer::Messages` and `Layer::Input` modules live in `vera20k-app-input`
//! and are re-exported here; `Presentation`, `Menus`, `Pages` and `Entry`
//! input modules stay in the root crate until their layers extract.

#[cfg(target_os = "android")]
pub(crate) mod android_control_mode;
pub(crate) mod auto_repair;
pub(crate) mod autoload;
pub(crate) mod beacon;
pub(crate) mod briefing_diplomacy;
pub(crate) mod build_repeat;
pub(crate) mod camera;
pub(crate) mod chat;
pub(crate) mod commands;
pub(crate) mod connection;
pub(crate) mod context_order;
pub(crate) mod coop_score;
pub(crate) mod cursor;
pub(crate) mod dialog_page;
pub(crate) mod diplomacy;
pub(crate) mod dispatch;
pub(crate) mod entity_pick;
pub(crate) mod ferry;
pub(crate) mod formation_line;
pub(crate) mod formation_lock;
pub(crate) mod gadget_input;
pub(crate) mod hardware_cursor;
pub(crate) mod hotkeys;
pub(crate) mod ime;
pub(crate) mod in_game_options;
pub(crate) mod layout_edit;
pub(crate) mod messages;
pub(crate) mod page_user;
pub(crate) mod pause_menu;
pub(crate) mod planning_mode;
pub(crate) mod precedence;
pub(crate) mod primary_rotation;
pub(crate) mod radar;
pub(crate) mod restate;
pub(crate) mod sidebar_eva;
pub(crate) mod smart_command;
pub(crate) mod state;
pub(crate) mod superweapon_cameo;
#[cfg(feature = "phobos")]
pub(crate) mod sw_sidebar;
pub(crate) mod taunt;
pub(crate) mod power_mode;
pub(crate) mod tooltips;
pub(crate) mod transport_orders;

pub(crate) mod abort;
pub(crate) mod ares_cursor;
#[cfg(all(test, tests_app_input_a_c))]
mod bridge_click_tests;
pub(crate) mod surrender;

#[cfg(all(test, tests_app_input_a_c))]
#[path = "dispatch/control_group_tests.rs"]
mod control_group_tests;

pub(crate) mod campaign_input;
pub(crate) mod keyboard;
#[cfg(target_os = "macos")]
pub(crate) mod mac_pointer;
pub(crate) mod multiplayer_setup;
pub(crate) mod touch;
