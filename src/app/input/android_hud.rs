//! Gameplay actions submitted by Android's floating HUD.

use std::sync::Mutex;
use std::sync::atomic::{AtomicBool, Ordering};

static QUEUE: Mutex<Vec<(i32, bool)>> = Mutex::new(Vec::new());
static COMMANDS: Mutex<Vec<String>> = Mutex::new(Vec::new());
static EXTERNAL_HUD: AtomicBool = AtomicBool::new(false);
static EXTERNAL_HUD_VISIBLE: AtomicBool = AtomicBool::new(false);

pub fn set_external_hud(enabled: bool) {
    EXTERNAL_HUD.store(enabled, Ordering::Release);
    if let Ok(mut commands) = COMMANDS.lock() {
        commands.clear();
    }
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

pub fn external_hud_active() -> bool {
    EXTERNAL_HUD.load(Ordering::Acquire)
}

/// Queue one command from the embedding app's HUD. The game loop owns all
/// gameplay state changes; this queue only crosses the Android UI boundary.
pub fn push_hud_command(command: String) -> Option<bool> {
    if !external_hud_active() {
        return None;
    }
    let mut commands = COMMANDS.lock().ok()?;
    if commands.len() >= 64 {
        return None;
    }
    let wake = commands.is_empty();
    commands.push(command);
    Some(wake)
}

pub(crate) fn take_hud_command() -> Option<String> {
    let mut commands = COMMANDS.lock().ok()?;
    if commands.is_empty() {
        None
    } else {
        Some(commands.remove(0))
    }
}

#[cfg(all(test, tests_app_input_a_c))]
mod external_hud_queue_tests {
    use super::{push_hud_command, set_external_hud, take_hud_command};

    #[test]
    fn external_command_queue_is_bounded_to_the_external_hud_lifecycle() {
        set_external_hud(false);
        assert_eq!(push_hud_command("ignored".into()), None);

        set_external_hud(true);
        assert_eq!(push_hud_command("{\"c\":\"base\"}".into()), Some(true));
        assert_eq!(push_hud_command("{\"c\":\"event\"}".into()), Some(false));
        assert_eq!(take_hud_command().as_deref(), Some("{\"c\":\"base\"}"));
        assert_eq!(take_hud_command().as_deref(), Some("{\"c\":\"event\"}"));
        assert_eq!(take_hud_command(), None);

        set_external_hud(true);
        assert_eq!(push_hud_command("queued".into()), Some(true));
        set_external_hud(false);
        assert_eq!(take_hud_command(), None);
    }
}

pub(crate) fn gestures(state: &crate::app::AppState) -> bool {
    external_hud_active()
        && *state.frontend.chrome.screen() == crate::ui::game_screen::GameScreen::InGame
        && !state.match_state.menus.in_game_menu().is_open()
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
