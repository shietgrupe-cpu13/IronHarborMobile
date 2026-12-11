//! Gameplay actions submitted by Android's floating HUD.

use std::sync::Mutex;
use std::sync::atomic::{AtomicBool, Ordering};

static QUEUE: Mutex<Vec<(i32, bool)>> = Mutex::new(Vec::new());
static EXTERNAL_HUD: AtomicBool = AtomicBool::new(false);
static EXTERNAL_HUD_VISIBLE: AtomicBool = AtomicBool::new(false);

pub fn set_external_hud(enabled: bool) {
    EXTERNAL_HUD.store(enabled, Ordering::Release);
    if !enabled {
        EXTERNAL_HUD_VISIBLE.store(false, Ordering::Release);
    }
}

pub fn set_external_hud_visible(visible: bool) {
    EXTERNAL_HUD_VISIBLE.store(visible, Ordering::Release);
}

pub fn external_hud_visible() -> bool {
    EXTERNAL_HUD_VISIBLE.load(Ordering::Acquire)
}

pub(crate) fn external_hud_active() -> bool {
    EXTERNAL_HUD.load(Ordering::Acquire)
}

pub(crate) fn gestures(state: &crate::app::AppState) -> bool {
    external_hud_active()
        && state.frontend.screen == crate::ui::game_screen::GameScreen::InGame
        && !state
            .match_state
            .match_presentation
            .in_game_menu
            .is_open()
}

/// Queue a C1..C10 tap/hold. Returns `None` if the queue cannot accept it.
pub fn push_control_group(group: i32, held: bool) -> Option<bool> {
    let mut queue = QUEUE.lock().ok()?;
    if queue.len() >= 64 {
        return None;
    }
    let wake = queue.is_empty();
    queue.push((group, held));
    Some(wake)
}

pub(crate) fn take_control_groups() -> Vec<(i32, bool)> {
    QUEUE
        .lock()
        .map(|mut queue| std::mem::take(&mut *queue))
        .unwrap_or_default()
}
