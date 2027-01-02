//! Hook for opening the Android-native IronHarbor Settings dialog from
//! `Experimental -> IronHarbor Settings` and the in-game Options screen.
//!
//! Desktop and Wasm builds leave this uninstalled (no-op).

use std::sync::OnceLock;

static OPEN_HOOK: OnceLock<fn()> = OnceLock::new();

/// Install the platform callback that opens the IronHarbor Settings UI.
pub fn install(open: fn()) {
    let _ = OPEN_HOOK.set(open);
}

/// Request opening the IronHarbor Settings UI on the host platform.
pub fn open() {
    if let Some(hook) = OPEN_HOOK.get() {
        hook();
    }
}
