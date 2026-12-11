//! The writable per-app directory a platform entry hands the engine before
//! start-up.
//!
//! Android has no `HOME` and starts every process in `/`, which is read-only.
//! Its cdylib therefore passes `AndroidApp::internal_data_path` here before
//! anything opens a file. Desktop launches leave it unset and keep resolving
//! the settings folder and the log directory the way they always have, so an
//! unset value is not an error: it means "ask the platform the old way".
//!
//! The working directory is a separate matter. `app::app_bundle` moves
//! into the data folder on macOS bundles and Linux AppImages and does the same
//! on Android, so relative paths in the engine keep meaning the same thing on
//! every platform.
//!
//! ## Dependency rules
//! - Part of util/: no dependencies on game modules.

use std::path::{Path, PathBuf};
use std::sync::OnceLock;

static DATA_DIR: OnceLock<PathBuf> = OnceLock::new();

/// Record the platform's data directory.
///
/// The first call wins: an Android activity that is recreated calls this again
/// with the same path, and resetting it would invalidate paths already handed
/// out.
pub fn set(path: PathBuf) -> bool {
    DATA_DIR.set(path).is_ok()
}

/// The platform-provided data directory, when this launch has one.
pub fn get() -> Option<&'static Path> {
    DATA_DIR.get().map(PathBuf::as_path)
}

static DIAGNOSTICS_SESSION_DIR: OnceLock<PathBuf> = OnceLock::new();

static APP_FILES_DIR: OnceLock<PathBuf> = OnceLock::new();

/// Record the app's private files directory, which supports file locks on
/// Android while the shared `/sdcard` data root does not. Both the game and its
/// helper processes set the same path. The first call wins.
pub fn set_app_files_dir(path: PathBuf) -> bool {
    APP_FILES_DIR.set(path).is_ok()
}

/// The app's private files directory, when this process was given one.
pub fn app_files_dir() -> Option<&'static Path> {
    APP_FILES_DIR.get().map(PathBuf::as_path)
}

/// Record this process's diagnostics session folder, where its logs, startup
/// trace, performance CSV segments and crash reports are kept. The first call
/// wins. Desktop launches never set one and keep their own convention.
pub fn set_diagnostics_session_dir(path: PathBuf) -> bool {
    DIAGNOSTICS_SESSION_DIR.set(path).is_ok()
}

/// The diagnostics session folder, when the platform chose one for this run.
pub fn diagnostics_session_dir() -> Option<&'static Path> {
    DIAGNOSTICS_SESSION_DIR.get().map(PathBuf::as_path)
}

/// The `session_dir=` value of an `active-diagnostic-session.txt` pointer
/// (`key=value` lines), when it names an absolute path.
pub fn parse_session_pointer(text: &str) -> Option<PathBuf> {
    text.lines()
        .find_map(|line| line.trim().strip_prefix("session_dir="))
        .map(|value| PathBuf::from(value.trim()))
        .filter(|path| path.is_absolute())
}

/// A resource folder installed beside the Windows executable, in macOS bundle
/// Resources, or in the Linux game or launcher's AppImage resource directory.
pub fn packaged_resource_dir(program_dir: &Path, name: &str) -> Option<PathBuf> {
    ["", "../Resources", "../share/vera20k", "../lib/VERA20K"]
        .into_iter()
        .map(|parent| program_dir.join(parent).join(name))
        .find(|dir| dir.is_dir())
}

#[cfg(all(test, tests_util))]
mod session_pointer_tests {
    use super::parse_session_pointer;

    #[test]
    fn the_pointer_names_an_absolute_session_folder() {
        let dir = std::env::temp_dir().join("vera20k-diagnostics-session");
        let text = format!("session_id=a1\nsession_dir={}\npid=3\n", dir.display());
        assert_eq!(parse_session_pointer(&text), Some(dir));
        assert_eq!(parse_session_pointer("session_dir=relative/x\n"), None);
        assert_eq!(parse_session_pointer("pid=3\n"), None);
    }
}
