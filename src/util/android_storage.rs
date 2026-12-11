// Copyright (c) 2026 Halvor Nikolai Rusten and VERA20K contributors.
// SPDX-License-Identifier: GPL-3.0-only
// Additional GPLv3 Section 7 terms apply where applicable; see LEGAL.md.

//! Android installation discovery and the one config.toml location.
//!
//! The engine reads `Config/config.toml` first, then a root-level
//! `config.toml`, under the data directory the platform adopted. Shells and
//! the importer must write the first path, not their own `filesDir`, or the
//! engine and the UI disagree about which installation is configured.
//!
//! Discovery never demands a particular shared folder. It migrates an older
//! config, then looks for an installation in the directories this process can
//! actually read. An inaccessible folder is simply not a candidate.

use std::path::{Path, PathBuf};

/// The config.toml the engine reads first under `data_dir`.
pub fn config_path(data_dir: &Path) -> PathBuf {
    data_dir.join("Config").join("config.toml")
}

/// Whether `dir` names a retail installation: a folder with ra2.mix or
/// ra2md.mix, in any letter case.
pub fn names_game_archives(dir: &Path) -> bool {
    crate::util::case_insensitive_path::find(dir, "ra2.mix").is_some()
        || crate::util::case_insensitive_path::find(dir, "ra2md.mix").is_some()
}

/// The retail archives a profile still needs, in native order. A Yuri's
/// Revenge install needs both; a Red Alert 2 install needs ra2.mix, and base
/// RA2 detection may infer it from ra2.mix without ra2md.mix.
pub fn missing_archives(dir: &Path, profile: &str, allow_base_ra2: bool) -> Vec<&'static str> {
    let has = |name: &str| crate::util::case_insensitive_path::find(dir, name)
        .is_some_and(|path| path.is_file() && std::fs::File::open(path).is_ok());
    let is_base_ra2 = profile.eq_ignore_ascii_case("ra2")
        || (allow_base_ra2 && has("ra2.mix")
            && crate::util::case_insensitive_path::find(dir, "ra2md.mix").is_none());
    let required: &[&'static str] = if is_base_ra2 {
        &["ra2.mix"]
    } else {
        &["ra2.mix", "ra2md.mix"]
    };
    required.iter().copied().filter(|name| !has(name)).collect()
}

/// The installation is complete for `profile`.
pub fn installation_ready(dir: &Path, profile: &str, allow_base_ra2: bool) -> bool {
    missing_archives(dir, profile, allow_base_ra2).is_empty()
}

/// Every place a previous installation may live, most recent import first.
/// `ra2-import-*` folders are complete imports AssetImportJob renamed into
/// place; a later selection must reuse them rather than copying again.
pub fn installation_candidates(data_dir: &Path, internal_dir: &Path) -> Vec<PathBuf> {
    let mut imports: Vec<PathBuf> = std::fs::read_dir(internal_dir)
        .into_iter()
        .flatten()
        .flatten()
        .filter_map(|entry| {
            let name = entry.file_name();
            let name = name.to_string_lossy();
            name.starts_with("ra2-import-").then(|| entry.path())
        })
        .collect();
    imports.sort();
    imports.reverse();
    let mut candidates = vec![internal_dir.join("ra2"), data_dir.join("ra2")];
    candidates.extend(imports);
    candidates
}

/// The text of the engine config, migrating a legacy file first.
pub fn read_config(data_dir: &Path, internal_dir: &Path) -> Option<(PathBuf, String)> {
    let path = migrate_config(data_dir, internal_dir)?;
    let text = std::fs::read_to_string(&path).ok()?;
    Some((path, text))
}

/// Write the engine config atomically at [`config_path`].
pub fn publish_config(data_dir: &Path, contents: &str) -> std::io::Result<PathBuf> {
    let path = config_path(data_dir);
    let parent = path.parent().expect("config path has a parent");
    std::fs::create_dir_all(parent)?;
    let temporary = parent.join(format!(".config-{}.tmp", std::process::id()));
    std::fs::write(&temporary, contents)?;
    match std::fs::rename(&temporary, &path) {
        Ok(()) => Ok(path),
        Err(error) => {
            let _ = std::fs::remove_file(&temporary);
            Err(error)
        }
    }
}

/// Move a config an older build wrote beside the data root, or in the
/// package's files directory, into [`config_path`]. An existing canonical
/// config is never overwritten. Returns the canonical path when it now exists.
pub fn migrate_config(data_dir: &Path, internal_dir: &Path) -> Option<PathBuf> {
    let canonical = config_path(data_dir);
    if canonical.is_file() {
        return Some(canonical);
    }
    for legacy in [data_dir.join("config.toml"), internal_dir.join("config.toml")] {
        if !legacy.is_file() {
            continue;
        }
        if let Some(parent) = canonical.parent() {
            let _ = std::fs::create_dir_all(parent);
        }
        if std::fs::copy(&legacy, &canonical).is_ok() {
            return Some(canonical);
        }
        return None;
    }
    None
}

/// The `ra2_dir` of a config text, unescaped. A malformed line is ignored.
pub fn configured_game_dir(text: &str) -> Option<PathBuf> {
    text.lines().find_map(|line| {
        let rest = line.trim().strip_prefix("ra2_dir")?.trim_start();
        let value = rest.strip_prefix('=')?.trim();
        let value = value.trim_matches('"').replace("\\\\", "\\");
        (!value.is_empty()).then(|| PathBuf::from(value))
    })
}

/// The config the engine should use: an existing one (after migration), or one
/// written for an installation already present under the app's own folders.
/// Returns `None` when nothing valid is configured and no readable installation
/// was found, which is when the shell shows its importer.
pub fn discover_installation(data_dir: &Path, internal_dir: &Path) -> Option<PathBuf> {
    if let Some((path, text)) = read_config(data_dir, internal_dir)
        && crate::util::config::GameConfig::parse_from(&text, &path)
            .is_ok_and(|config| installation_ready(&config.paths.ra2_dir, "yr", true))
    {
        return Some(path);
    }
    for candidate in installation_candidates(data_dir, internal_dir) {
        if !installation_ready(&candidate, "yr", true) {
            continue;
        }
        let canonical = config_path(data_dir);
        let previous = std::fs::read_to_string(&canonical).unwrap_or_default();
        let contents =
            crate::util::config::set_paths_key(&previous, "ra2_dir", &candidate.to_string_lossy());
        if publish_config(data_dir, &contents).is_ok() {
            return Some(canonical);
        }
    }
    None
}

#[cfg(all(test, tests_util))]
mod tests {
    use super::*;

    struct Temp(PathBuf);

    impl Temp {
        fn new(name: &str) -> Self {
            let path = std::env::temp_dir().join(format!(
                "vera20k-android-storage-{name}-{}-{}",
                std::process::id(),
                std::time::SystemTime::now()
                    .duration_since(std::time::UNIX_EPOCH)
                    .unwrap()
                    .as_nanos()
            ));
            std::fs::create_dir_all(&path).unwrap();
            Self(path)
        }
        fn path(&self) -> &Path {
            &self.0
        }
    }

    impl Drop for Temp {
        fn drop(&mut self) {
            let _ = std::fs::remove_dir_all(&self.0);
        }
    }

    #[test]
    fn an_installation_is_a_folder_with_a_retail_archive() {
        let temp = Temp::new("archives");
        assert!(!names_game_archives(temp.path()));
        std::fs::write(temp.path().join("RA2.MD.MIX"), []).unwrap();
        assert!(!names_game_archives(temp.path()));
        std::fs::write(temp.path().join("Ra2MD.MIX"), []).unwrap();
        assert!(names_game_archives(temp.path()));
    }

    #[test]
    fn a_legacy_root_config_moves_to_the_engine_path_without_overwriting() {
        let temp = Temp::new("migrate");
        let data = temp.path().join("data");
        let internal = temp.path().join("internal");
        std::fs::create_dir_all(&data).unwrap();
        std::fs::create_dir_all(&internal).unwrap();
        std::fs::write(data.join("config.toml"), "ra2_dir = \"old\"").unwrap();

        assert_eq!(migrate_config(&data, &internal), Some(config_path(&data)));
        assert_eq!(
            std::fs::read_to_string(config_path(&data)).unwrap(),
            "ra2_dir = \"old\""
        );

        std::fs::write(data.join("config.toml"), "ra2_dir = \"newer\"").unwrap();
        assert_eq!(migrate_config(&data, &internal), Some(config_path(&data)));
        assert_eq!(
            std::fs::read_to_string(config_path(&data)).unwrap(),
            "ra2_dir = \"old\"",
            "the canonical config wins"
        );
    }

    #[test]
    fn the_package_files_config_is_a_legacy_source_too() {
        let temp = Temp::new("internal");
        let data = temp.path().join("data");
        let internal = temp.path().join("internal");
        std::fs::create_dir_all(&data).unwrap();
        std::fs::create_dir_all(&internal).unwrap();
        std::fs::write(internal.join("config.toml"), "ra2_dir = \"private\"").unwrap();

        assert_eq!(migrate_config(&data, &internal), Some(config_path(&data)));
        assert!(config_path(&data).is_file());
    }

    #[test]
    fn discovery_uses_an_existing_installation_in_the_app_folder() {
        let temp = Temp::new("discover");
        let data = temp.path().join("data");
        let internal = temp.path().join("internal");
        let game = internal.join("ra2");
        std::fs::create_dir_all(&game).unwrap();
        std::fs::create_dir_all(&data).unwrap();
        std::fs::write(game.join("ra2.mix"), []).unwrap();

        let config = discover_installation(&data, &internal).expect("found the installation");
        let text = std::fs::read_to_string(config).unwrap();
        let unescaped = text.replace("\\\\", "\\");
        assert!(
            unescaped.contains(game.to_string_lossy().as_ref()),
            "{text}"
        );
    }

    #[test]
    fn nothing_readable_means_the_importer() {
        let temp = Temp::new("nothing");
        let data = temp.path().join("data");
        let internal = temp.path().join("internal");
        std::fs::create_dir_all(&data).unwrap();
        std::fs::create_dir_all(&internal).unwrap();
        assert_eq!(discover_installation(&data, &internal), None);
    }

    #[test]
    fn a_base_ra2_install_needs_only_ra2_mix() {
        let temp = Temp::new("profile");
        std::fs::write(temp.path().join("ra2.mix"), []).unwrap();
        assert!(missing_archives(temp.path(), "yr", true).is_empty());
        assert_eq!(
            missing_archives(temp.path(), "yr", false),
            vec!["ra2md.mix"]
        );
        assert!(missing_archives(temp.path(), "ra2", false).is_empty());
        assert!(installation_ready(temp.path(), "yr", true));
        std::fs::write(temp.path().join("ra2md.mix"), []).unwrap();
        assert!(installation_ready(temp.path(), "yr", false));
    }

    #[test]
    fn a_completed_import_is_reused_instead_of_copied_again() {
        let temp = Temp::new("import");
        let data = temp.path().join("data");
        let internal = temp.path().join("internal");
        let imported = internal.join("ra2-import-100");
        std::fs::create_dir_all(&imported).unwrap();
        std::fs::create_dir_all(&data).unwrap();
        std::fs::write(imported.join("ra2.mix"), []).unwrap();
        std::fs::write(imported.join("ra2md.mix"), []).unwrap();

        let config = discover_installation(&data, &internal).expect("reused import");
        let text = std::fs::read_to_string(config).unwrap();
        assert_eq!(configured_game_dir(&text), Some(imported));
    }

    #[test]
    fn an_invalid_config_does_not_hide_a_valid_installation() {
        let temp = Temp::new("invalid");
        let data = temp.path().join("data");
        let internal = temp.path().join("internal");
        let imported = internal.join("ra2-import-200");
        std::fs::create_dir_all(&imported).unwrap();
        std::fs::create_dir_all(config_path(&data).parent().unwrap()).unwrap();
        std::fs::write(imported.join("ra2.mix"), []).unwrap();
        std::fs::write(
            config_path(&data),
            "[paths]\nra2_dir = \"C:\\\\gone\"\n",
        )
        .unwrap();

        let config = discover_installation(&data, &internal).expect("found the import");
        let text = std::fs::read_to_string(config).unwrap();
        assert_eq!(configured_game_dir(&text), Some(imported));
    }

    #[test]
    fn publishing_writes_the_engine_path() {
        let temp = Temp::new("publish");
        let data = temp.path().join("data");
        let path = publish_config(&data, "[paths]\nra2_dir = \"game\"\n").unwrap();
        assert_eq!(path, config_path(&data));
        assert_eq!(
            std::fs::read_to_string(path).unwrap(),
            "[paths]\nra2_dir = \"game\"\n"
        );
    }

    #[test]
    fn an_archive_directory_is_not_a_readable_archive() {
        let temp = Temp::new("not-file");
        std::fs::write(temp.path().join("ra2.mix"), []).unwrap();
        std::fs::create_dir(temp.path().join("ra2md.mix")).unwrap();
        assert!(!installation_ready(temp.path(), "yr", true));
    }

    #[test]
    fn relaunch_keeps_the_existing_external_game_and_config() {
        let temp = Temp::new("relaunch");
        let data = temp.path().join("data");
        let internal = temp.path().join("internal");
        let game = temp.path().join("external-game");
        std::fs::create_dir_all(&game).unwrap();
        std::fs::create_dir_all(&internal).unwrap();
        std::fs::create_dir_all(config_path(&data).parent().unwrap()).unwrap();
        std::fs::write(game.join("ra2.mix"), [1, 2, 3]).unwrap();
        let text = crate::util::config::set_paths_key("", "ra2_dir", &game.to_string_lossy());
        let text = format!("{text}\n[profile]\nname = \"Keep me\"\n");
        let path = config_path(&data);
        std::fs::write(&path, &text).unwrap();
        for _ in 0..2 {
            assert_eq!(discover_installation(&data, &internal), Some(path.clone()));
            assert_eq!(std::fs::read_to_string(&path).unwrap(), text);
            assert_eq!(std::fs::read_dir(&game).unwrap().count(), 1);
            assert_eq!(std::fs::read_dir(&internal).unwrap().count(), 0);
        }
    }
}
