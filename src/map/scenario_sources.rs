//! Retail scenario discovery, retained archive registration and chooser metadata.
//!
//! Map source resolution and consumed-byte identity are owned by `map::source`.

use std::collections::{HashMap, HashSet};
use std::path::{Path, PathBuf};

use anyhow::Result;

use crate::assets::asset_manager::{AssetManager, retail_enumerated_file};
use crate::assets::csf_file::CsfFile;
use crate::map::preview::PreviewSection;
use crate::map::scenario_menu::MapMenuEntry;
use crate::map::scenario_menu::read_map_menu_entry_from_ini;
use crate::map::skirmish_scenarios::{
    PKT_DEFAULT_MAX_PLAYERS, PKT_DEFAULT_MIN_PLAYERS, PKT_GAME_MODE_CAPACITY, PktEntryFields,
    SkirmishScenarioRecord, SkirmishScenarioSource, read_game_modes,
};
use crate::map::source::{
    LoadedMapSource, game_folder_file_in, game_folders_in, read_map_ini_for_metadata,
};
use crate::map::waypoints::DEFAULT_SKIRMISH_PLAYER_CAPACITY;
use crate::rules::ini_parser::IniFile;
use crate::util::case_insensitive_path::{native_listing, native_listing_over};
use crate::util::config::GameConfig;
use crate::util::native_string::decode_widened_utf8;

/// Names the loose wildcard scans skip. Both are exclusions, not prerequisites:
/// the archived `MISSIONSMD.PKT` is already consumed as the first source, and
/// `MISSIONS.YRO` holds campaign missions that never belong in the multiplayer
/// chooser.
const MISSIONS_MD_PKT_FILE_NAME: &str = "MISSIONSMD.PKT";
const MISSIONS_YRO_FILE_NAME: &str = "MISSIONS.YRO";

/// List the maps in the RA2 directory: the Skirmish scenario records' fallback
/// when the asset-backed scan finds none.
///
/// Reads metadata from the five supported map extensions. Loose `.mpr` files
/// follow the same multiplayer eligibility rules as the main catalog.
pub fn list_available_maps(assets: Option<&AssetManager>) -> Result<Vec<MapMenuEntry>> {
    let config: GameConfig = GameConfig::load()?;
    list_available_maps_in(&config.paths.ra2_dir, assets)
}

fn list_available_maps_in(
    ra2_dir: &Path,
    assets: Option<&AssetManager>,
) -> Result<Vec<MapMenuEntry>> {
    let mut maps: Vec<MapMenuEntry> = Vec::new();
    for entry in crate::util::file_system::read_dir(ra2_dir)? {
        let entry = match entry {
            Ok(e) => e,
            Err(_) => continue,
        };
        let path = entry.path();
        if !retail_enumerated_file(&path) {
            continue;
        }
        let Some(ext) = path.extension().and_then(|e| e.to_str()) else {
            continue;
        };
        let ext = ext.to_ascii_lowercase();
        if matches!(ext.as_str(), "mmx" | "yro" | "map" | "mpr" | "yrm")
            && let Some(name) = path.file_name().and_then(|n| n.to_str())
        {
            if ext == "mpr" {
                if let Some(record) = loose_map_record(&path, name.into(), maps.len(), assets) {
                    maps.push(record.to_map_menu_entry());
                }
            } else {
                maps.push(read_map_menu_entry(&path, name));
            }
        }
    }
    // No sort: the original game displays maps in source-enumeration order and
    // never alphabetizes. read_dir order is filesystem-dependent, but matching
    // the no-sort behavior is what parity requires here.
    Ok(maps)
}

/// Populate the native Choose Map sources through the retained process VFS.
///
/// Loose YRO archives become registered while this scan runs and therefore
/// remain available when the selected scenario is loaded later.
pub fn list_skirmish_scenario_records_with_assets(
    ra2_dir: &Path,
    assets: &mut AssetManager,
    csf: Option<&CsfFile>,
) -> Result<Vec<SkirmishScenarioRecord>> {
    skirmish_scenario_records_in(
        ra2_dir,
        assets,
        csf,
        crate::map::source::downloaded_maps_dir(),
    )
}

fn skirmish_scenario_records_in(
    ra2_dir: &Path,
    assets: &mut AssetManager,
    csf: Option<&CsfFile>,
    maps_dir: Option<&Path>,
) -> Result<Vec<SkirmishScenarioRecord>> {
    let mut records = Vec::new();

    let selected_catalog = selected_map_catalog(assets);
    let mental_omega_catalog = selected_catalog
        .as_ref()
        .is_some_and(|(_, source)| matches!(source, SkirmishScenarioSource::LoosePkt(_)))
        && (assets.ini_roots().profile() == crate::util::ini_roots::IniProfile::Mo
            || assets
                .ini_roots()
                .rules()
                .eq_ignore_ascii_case("rulesmo.ini"));
    if mental_omega_catalog {
        log::info!("Using Mental Omega's native multiplayer map catalog for Skirmish scenarios");
    }

    if !mental_omega_catalog
        && let (Some(client), Some(root)) = (assets.client_install(), assets.mod_dir())
    {
        // A client catalog owns this folder's scenarios. The retail PKT is
        // unrelated and can list maps with the wrong rules for this game.
        let modes = crate::skirmish_modes::skirmish_modes_from_assets(assets)?;
        for map in &client.maps {
            if !modes.iter().any(|mode| {
                map.game_modes
                    .iter()
                    .any(|name| name.eq_ignore_ascii_case(&mode.map_filter))
            }) {
                continue;
            }
            let Some(ini) = read_map_ini_for_metadata(&root.join(&map.file_name)) else {
                continue;
            };
            let mut record = SkirmishScenarioRecord::concrete_from_ini(
                records.len(),
                SkirmishScenarioSource::ClientCatalog,
                &map.file_name,
                &ini,
            );
            if let Some(name) = &map.display_name {
                record.display_name.clone_from(name);
            }
            record.game_modes.clone_from(&map.game_modes);
            record.min_players = map.min_players;
            record.max_players = map.max_players;
            if let Some(max_players) = map.max_players {
                record.player_capacity = record.player_capacity.min(i32::from(max_players));
            }
            records.push(record);
        }
        // The launcher stages selected-mod maps into VERA's shared Maps
        // directory, which a client catalog does not enumerate.
        let staged_start = records.len();
        append_loose_map_records(&mut records, &[], maps_dir, assets)?;
        log::info!(
            "Discovered {} launcher-staged mod maps",
            records.len() - staged_start
        );
        return Ok(records);
    }

    if let Some((pkt, source)) = selected_catalog {
        let catalog_start = records.len();
        append_pkt_records(
            &mut records,
            &pkt,
            source,
            csf,
            |file_name| installed_map_ini(assets, file_name),
        );
        log::info!(
            "Discovered {} map records from the selected multiplayer catalog",
            records.len() - catalog_start
        );
    }

    append_loose_pkt_records(&mut records, ra2_dir, assets, csf)?;
    // `.yro` (official YR skirmish maps) is a Yuri's Revenge format. An
    // original-RA2 launch must not surface it in the Skirmish chooser — RA2
    // maps come from MAPS01/02 and missions.pkt. Loose-map scanning also reads
    // RA2's own `.mpr` maps, so it stays available in both modes.
    if !crate::util::ra2_launch::enabled() {
        append_loose_yro_records(&mut records, ra2_dir, assets, csf)?;
    }
    append_loose_map_records(
        &mut records,
        &game_folders_in(ra2_dir, assets.mod_dir()),
        maps_dir,
        assets,
    )?;

    // The stock YR catalog also looks up its release maps by name. The loose
    // scan above already handles files installed in the player's Maps folder.
    if assets.mod_dir().is_none()
        && assets.ini_roots().is_stock()
        && !crate::util::ra2_launch::enabled()
    {
        // A fresh profile contains Arctic Circle before the first scan. If it
        // is the only loose row, keep it for the release-map pass so the
        // game-folder fallback still lists maps from uncatalogued installs.
        let mut installed_arctic = match records.as_slice() {
            [row]
                if row
                    .file_name
                    .eq_ignore_ascii_case(crate::map::installed::ARCTIC_MAP)
                    && matches!(row.source, SkirmishScenarioSource::LooseMap(_)) =>
            {
                records.pop()
            }
            _ => None,
        };
        if records.is_empty() {
            // Keep the normal shell fallback for installs without a PKT/YRO
            // catalog, before Ice Lake makes this list nonempty.
            records.extend(
                list_available_maps_in(ra2_dir, Some(assets))?
                    .iter()
                    .enumerate()
                    .map(|(index, map)| SkirmishScenarioRecord::from_map_menu_entry(index, map)),
            );
        }
        for name in [
            crate::map::source::ICE_LAKE,
            crate::map::installed::ARCTIC_MAP,
        ] {
            if records
                .iter()
                .any(|record| record.file_name.eq_ignore_ascii_case(name))
            {
                continue;
            }
            if let Some(mut row) =
                installed_arctic.take_if(|row| row.file_name.eq_ignore_ascii_case(name))
            {
                row.source_ordinal = records.len();
                records.push(row);
                continue;
            }
            let Ok(loaded) =
                crate::map::source::load_map_ini_by_name_or_path_with_assets(ra2_dir, name, assets)
            else {
                continue;
            };
            // A same-name file in the YR root or in a MIX may have no PKT
            // row. Describe and preview the physical map the match will use.
            let source = match loaded.source {
                LoadedMapSource::Loose { .. } => SkirmishScenarioSource::LooseMap(name.to_owned()),
                LoadedMapSource::Mix { .. } => SkirmishScenarioSource::ArchiveMap,
                LoadedMapSource::Bundled { .. } => SkirmishScenarioSource::Bundled,
                LoadedMapSource::Generated { .. } | LoadedMapSource::LegacyFallback { .. } => {
                    continue;
                }
            };
            records.push(SkirmishScenarioRecord::concrete_from_ini(
                records.len(),
                source,
                name,
                &loaded.ini,
            ));
        }
    }

    Ok(records)
}

/// Prefer Mental Omega's nested multiplayer catalog when its rows name paths
/// below the mod root (`MapsMO/...`). Otherwise use the selected game catalog
/// from the mounted asset stack. The named-root check also covers launcher
/// profiles that preserve MO's files under the `Custom` profile.
fn selected_map_catalog(assets: &AssetManager) -> Option<(IniFile, SkirmishScenarioSource)> {
    let mental_omega_roots = assets.ini_roots().profile()
        == crate::util::ini_roots::IniProfile::Mo
        || assets
            .ini_roots()
            .rules()
            .eq_ignore_ascii_case("rulesmo.ini");
    if mental_omega_roots
        && let Some(mod_dir) = assets.mod_dir()
        && let Some(ini_dir) = crate::util::case_insensitive_path::find(mod_dir, "ini")
        && let Ok(paths) = native_listing(&ini_dir)
    {
        for path in paths {
            if !crate::util::file_system::is_file(&path)
                || !path
                    .extension()
                    .is_some_and(|extension| extension.eq_ignore_ascii_case("ini"))
                || crate::util::file_system::metadata(&path)
                    .is_ok_and(|metadata| metadata.len() > 1024 * 1024)
            {
                continue;
            }
            let Some(catalog) = read_ini_file(&path) else {
                continue;
            };
            let has_nested_map = catalog.section("MultiMaps").is_some_and(|section| {
                section.keys().any(|key| {
                    section.read_name(key, 0x40).is_some_and(|name| {
                        normalize_catalog_map_stem(&name)
                            .is_some_and(|relative| relative.contains('/'))
                    })
                })
            });
            if has_nested_map {
                log::info!("Selected mod map catalog from {}", path.display());
                let source_name = path
                    .strip_prefix(mod_dir)
                    .unwrap_or(&path)
                    .to_string_lossy()
                    .replace('\\', "/");
                return Some((catalog, SkirmishScenarioSource::LoosePkt(source_name)));
            }
        }
    }

    assets
        .get_ref(assets.ini_roots().map_catalog())
        .and_then(|bytes| IniFile::from_bytes(bytes).ok())
        .map(|catalog| (catalog, SkirmishScenarioSource::MissionsMdPkt))
}

/// Normalize a mod catalog path and reject absolute or traversal components
/// before it is joined to the selected mod's root.
fn normalize_catalog_map_stem(value: &str) -> Option<String> {
    let normalized = value.replace('\\', "/");
    if normalized.is_empty()
        || normalized.starts_with('/')
        || normalized.bytes().any(|byte| byte < 32 || byte == b':')
        || normalized
            .split('/')
            .any(|component| component.is_empty() || matches!(component, "." | ".."))
    {
        return None;
    }
    Some(normalized)
}

fn installed_map_ini(assets: &AssetManager, file_name: &str) -> Option<IniFile> {
    let stem = file_name
        .strip_suffix(".MAP")
        .or_else(|| file_name.strip_suffix(".map"))?;
    let relative = format!("{}.MAP", normalize_catalog_map_stem(stem)?);
    assets
        .read_install_file(&relative)
        .and_then(|bytes| IniFile::from_bytes(&bytes).ok())
        .or_else(|| {
            assets
                .get_ref(file_name)
                .and_then(|bytes| IniFile::from_bytes(bytes).ok())
        })
}

fn append_loose_pkt_records(
    records: &mut Vec<SkirmishScenarioRecord>,
    ra2_dir: &Path,
    assets: &AssetManager,
    csf: Option<&CsfFile>,
) -> Result<()> {
    let paths = native_listing_over(&game_folders_in(ra2_dir, assets.mod_dir()))?;
    for (path, file_name) in loose_files_with_extensions(paths, &["pkt"]) {
        // The wildcard scan would otherwise re-list every archived row a second
        // time from an extracted copy sitting beside the executable.
        if file_name.eq_ignore_ascii_case(MISSIONS_MD_PKT_FILE_NAME)
            || file_name.eq_ignore_ascii_case(assets.ini_roots().map_catalog())
        {
            continue;
        }
        let Some(pkt) = read_ini_file(&path) else {
            continue;
        };
        append_pkt_records(
            records,
            &pkt,
            SkirmishScenarioSource::LoosePkt(file_name),
            csf,
            |map_file| {
                read_map_ini_for_metadata(&game_folder_file_in(ra2_dir, assets.mod_dir(), map_file))
                    .or_else(|| archived_map_ini(assets, map_file))
            },
        );
    }
    Ok(())
}

fn append_loose_yro_records(
    records: &mut Vec<SkirmishScenarioRecord>,
    ra2_dir: &Path,
    manager: &mut AssetManager,
    csf: Option<&CsfFile>,
) -> Result<()> {
    let paths = native_listing_over(&game_folders_in(ra2_dir, manager.mod_dir()))?;
    for (path, file_name) in loose_files_with_extensions(paths, &["yro"]) {
        // The campaign archive is skipped by name so its missions never reach
        // the skirmish chooser.
        if file_name.eq_ignore_ascii_case(MISSIONS_YRO_FILE_NAME) {
            continue;
        }
        let Some(pkt_name) = Path::new(&file_name)
            .with_extension("PKT")
            .file_name()
            .and_then(|name| name.to_str())
            .map(str::to_string)
        else {
            continue;
        };

        if manager.register_loose_yro_archive(&path).is_err() {
            continue;
        }

        // Retail provenance: global YRO-derived PKT/map resolution —
        // `SessionClass::ScanMultiplayerMapFiles` @ `0x00699980`.
        let Some(pkt) = manager
            .get_ref(&pkt_name)
            .and_then(|bytes| IniFile::from_bytes(bytes).ok())
        else {
            continue;
        };
        append_pkt_records(
            records,
            &pkt,
            SkirmishScenarioSource::LooseYro(file_name),
            csf,
            |map_file| archived_map_ini(manager, map_file),
        );
    }
    Ok(())
}

fn append_loose_map_records(
    records: &mut Vec<SkirmishScenarioRecord>,
    game_folders: &[&Path],
    maps_folder: Option<&Path>,
    assets: &AssetManager,
) -> Result<()> {
    let installed = native_listing_over(game_folders)?;
    // Lookup tries each name literally, then with a map suffix appended, in
    // the mod folder before the game folder and both before the user's Maps.
    // A lower folder's row must never describe a different file than it loads.
    // None is the user's Maps folder, below the game and selected mod.
    let folder_rank = |path: &Path| {
        game_folders
            .iter()
            .position(|dir| Some(*dir) == path.parent())
    };
    let mut installed_names = HashMap::new();
    for path in installed
        .iter()
        .filter(|path| crate::map::source::is_loose_map_name(path))
    {
        let rank = folder_rank(path);
        for name in [path.file_name(), path.file_stem()].into_iter().flatten() {
            if let Some(name) = name.to_str() {
                let highest = installed_names
                    .entry(name.to_ascii_lowercase())
                    .or_insert(rank);
                *highest = (*highest).max(rank);
            }
        }
    }
    // Retail ScanMultiplayerMapFiles (0x00699980) lists *.YRM. VERA also
    // allows the original Red Alert 2 multiplayer extension in these folders.
    let mut files = loose_files_with_extensions(installed, &["yrm", "mpr"]);
    if let Some(downloaded) = maps_folder
        && crate::util::file_system::exists(downloaded)
    {
        let paths = native_listing(downloaded).unwrap_or_else(|error| {
            log::warn!("Could not list {}: {error}", downloaded.display());
            Vec::new()
        });
        files.extend(loose_files_with_extensions(
            paths,
            crate::map::source::CUSTOM_MAP_EXTENSIONS,
        ));
    }
    let mut listed: HashSet<_> = records
        .iter()
        .map(|record| record.file_name.to_ascii_lowercase())
        .collect();
    for (path, file_name) in files {
        let key = file_name.to_ascii_lowercase();
        if installed_names
            .get(&key)
            .is_some_and(|&rank| rank > folder_rank(&path))
            || !listed.insert(key)
        {
            continue;
        }
        if let Some(record) = loose_map_record(&path, file_name, records.len(), Some(assets)) {
            records.push(record);
        }
    }
    Ok(())
}

/// The Choose Map row of a loose multiplayer map, from its own `[Basic]`;
/// `None` when it does not read as a map.
pub fn loose_map_record(
    path: &Path,
    file_name: String,
    ordinal: usize,
    assets: Option<&AssetManager>,
) -> Option<SkirmishScenarioRecord> {
    let mpr = path
        .extension()
        .is_some_and(|ext| ext.eq_ignore_ascii_case("mpr"));
    let ini = match assets.filter(|_| mpr) {
        Some(assets) => crate::map::source::read_effective_loose_map_ini(path, assets)?,
        None => read_map_ini_for_metadata(path)?,
    };
    if mpr {
        let basic = ini.section("Basic")?;
        if ini.section("Map").is_none() || !basic.read_bool("MultiplayerOnly", true) {
            return None;
        }
    }
    Some(SkirmishScenarioRecord::concrete_from_ini(
        ordinal,
        SkirmishScenarioSource::LooseMap(file_name),
        path.file_name()
            .and_then(|name| name.to_str())
            .unwrap_or_default(),
        &ini,
    ))
}

/// Keep eligible map files in native enumeration order.
fn loose_files_with_extensions(paths: Vec<PathBuf>, extensions: &[&str]) -> Vec<(PathBuf, String)> {
    let mut files = Vec::new();

    // `SessionClass::ScanMultiplayerMapFiles` (`0x00699980`) lists with
    // FindFirstFileA (`0x00699AE6`, `0x00699C5D`, `0x0069A007`) and registers
    // each YRO as it is listed.
    for path in paths {
        if !retail_enumerated_file(&path) {
            continue;
        }
        let Some(ext) = path.extension().and_then(|e| e.to_str()) else {
            continue;
        };
        if extensions
            .iter()
            .any(|known| ext.eq_ignore_ascii_case(known))
            && let Some(name) = path.file_name().and_then(|name| name.to_str())
        {
            let name = name.to_owned();
            files.push((path, name));
        }
    }
    files
}

/// How a PKT-backed row's title is finished after the record is built.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
enum PktTitleStyle {
    /// `MISSIONSMD.PKT` and loose `*.PKT` rows show the title verbatim.
    Verbatim,
    /// Only the `*.YRO` branch appends the entry's player-count span.
    YroPlayerCountSuffix,
}

impl PktTitleStyle {
    fn of(source: &SkirmishScenarioSource) -> Self {
        match source {
            SkirmishScenarioSource::LooseYro(_) => Self::YroPlayerCountSuffix,
            _ => Self::Verbatim,
        }
    }
}

/// Longest title the record's title slot holds, in characters.
///
/// The native slot is 0x2C wide chars, but after the copy-and-append the
/// terminator is forced into the last one, so the visible title caps one short
/// of the slot. An over-long custom title is cut, not wrapped.
const PKT_TITLE_MAX_CHARS: usize = 0x2C - 1;

/// Native formats the span as `(n)` when min equals max, else `(min-max)`, and
/// joins it to the title with a single space.
fn yro_player_count_suffix(min_players: u8, max_players: u8) -> String {
    if min_players == max_players {
        format!(" ({min_players})")
    } else {
        format!(" ({min_players}-{max_players})")
    }
}

fn truncate_pkt_title(title: &str) -> String {
    title.chars().take(PKT_TITLE_MAX_CHARS).collect()
}

/// Sets `record`'s title from `title`, its PKT entry's own text, finished in
/// the style of the record's source.
fn finish_pkt_title(record: &mut SkirmishScenarioRecord, title: String) {
    let style = PktTitleStyle::of(&record.source);
    record.display_name = match (style, record.min_players, record.max_players) {
        (PktTitleStyle::YroPlayerCountSuffix, Some(min), Some(max)) => {
            truncate_pkt_title(&format!("{title}{}", yro_player_count_suffix(min, max)))
        }
        _ => title,
    };
}

/// VERA: reads each title the string table names again from `csf`. The scan
/// read them in the language then in use, and a language picked since gives
/// the table other texts.
pub fn relabel_records(records: &mut [SkirmishScenarioRecord], csf: &CsfFile) {
    for record in records {
        if let Some(label) = record.title_label.clone() {
            finish_pkt_title(record, csf.text(&label).into_owned());
        }
    }
}

/// The INI of a map a PKT lists, read once for its Choose Map row. The
/// browser build reads it as a share its archive does not keep: the retail
/// archives list hundreds of maps, and wasm memory never shrinks.
fn archived_map_ini(assets: &AssetManager, name: &str) -> Option<IniFile> {
    #[cfg(not(all(feature = "wasm", target_arch = "wasm32", target_os = "unknown")))]
    {
        assets
            .get_ref(name)
            .and_then(|bytes| IniFile::from_bytes(bytes).ok())
    }
    #[cfg(all(feature = "wasm", target_arch = "wasm32", target_os = "unknown"))]
    {
        assets
            .get_shared(name)
            .and_then(|bytes| IniFile::from_bytes(&bytes).ok())
    }
}

fn append_pkt_records<F>(
    records: &mut Vec<SkirmishScenarioRecord>,
    pkt: &IniFile,
    source: SkirmishScenarioSource,
    csf: Option<&CsfFile>,
    mut map_ini: F,
) where
    F: FnMut(&str) -> Option<IniFile>,
{
    let Some(multimaps) = pkt.section("MultiMaps") else {
        return;
    };
    // `ScanMultiplayerMapFiles` 0x00699980: each entry through ReadString(0x40).
    for key in multimaps.keys() {
        let Some(map_stem) = multimaps.read_name(key, 0x40) else {
            continue;
        };
        let Some(normalized_stem) = normalize_catalog_map_stem(map_stem) else {
            log::warn!("Skipping unsafe multiplayer map path in catalog: {map_stem:?}");
            continue;
        };
        let file_name = format!("{normalized_stem}.MAP");
        let Some(map_ini) = map_ini(&file_name) else {
            continue;
        };
        let entry_section = pkt.section_or_empty(map_stem);
        let (display_name, title_label) = pkt_display_name(pkt, map_stem, csf)
            .unwrap_or_else(|| (display_name_from_basic_or_file(&map_ini, &file_name), None));
        let fields = PktEntryFields {
            display_name,
            // The mode filter, like the title and the player bounds, is a
            // property of the PKT entry; the map payload never carries it.
            game_modes: read_game_modes(entry_section, PKT_GAME_MODE_CAPACITY),
            min_players: pkt_player_count(
                entry_section.read_int("MinPlayers", PKT_DEFAULT_MIN_PLAYERS.into()),
            ),
            max_players: pkt_player_count(
                entry_section.read_int("MaxPlayers", PKT_DEFAULT_MAX_PLAYERS.into()),
            ),
        };
        let mut record = SkirmishScenarioRecord::pkt_from_ini(
            records.len(),
            source.clone(),
            &file_name,
            &map_ini,
            fields,
        );
        record.title_label = title_label;
        let title = std::mem::take(&mut record.display_name);
        finish_pkt_title(&mut record, title);
        records.push(record);
    }
}

fn pkt_player_count(value: i32) -> Option<u8> {
    u8::try_from(value).ok()
}

/// `MPGameFileEntry__Constructor`: `DescriptionText` is read into 0x2C bytes;
/// otherwise `Description` is a string-table label (`0x00529160`, 0x3FF
/// bytes). Native branches on `DescriptionText` being present and fetches
/// even an empty label, and caps the fetched text at 0x2B units; Rust falls
/// through to the next source instead. A label's text comes with the label,
/// which [`relabel_records`] reads again.
fn pkt_display_name(
    pkt: &IniFile,
    map_stem: &str,
    csf: Option<&CsfFile>,
) -> Option<(String, Option<String>)> {
    let section = pkt.section(map_stem)?;
    if let Some(value) = section.read_name("DescriptionText", 0x2C) {
        return Some((decode_widened_utf8(value).into_owned(), None));
    }
    section.read_name("Description", 0x400).map(|label| {
        let text = csf.map_or_else(|| label.to_string(), |csf| csf.text(label).into_owned());
        (text, Some(label.to_string()))
    })
}

fn display_name_from_basic_or_file(ini: &IniFile, file_name: &str) -> String {
    crate::map::basic::parse_basic_section(ini)
        .name
        .filter(|name| !name.trim().is_empty())
        .unwrap_or_else(|| file_name.to_string())
}

fn read_ini_file(path: &Path) -> Option<IniFile> {
    crate::util::file_system::read(path)
        .ok()
        .and_then(|bytes| IniFile::from_bytes(&bytes).ok())
}

pub(crate) fn read_map_menu_entry(path: &Path, file_name: &str) -> MapMenuEntry {
    let fallback = || MapMenuEntry {
        file_name: file_name.to_string(),
        display_name: file_name.to_string(),
        author: None,
        preview: PreviewSection::default(),
        multiplayer_start_waypoints: Vec::new(),
        player_capacity: DEFAULT_SKIRMISH_PLAYER_CAPACITY,
        preview_source_bounds: None,
    };

    let ini = match read_map_ini_for_metadata(path) {
        Some(ini) => ini,
        None => return fallback(),
    };

    read_map_menu_entry_from_ini(&ini, file_name)
}

#[cfg(all(test, tests_map))]
mod tests {
    use super::*;
    use crate::map::preview::{PreviewSourceBounds, PreviewStartPoint};
    use crate::map::source::test_support::TestDirectory;

    #[test]
    fn skirmish_mpr_discovery_uses_the_games_active_include_rules() {
        let dir = TestDirectory::new("mpr-include");
        dir.write("Coast.MPR", b"[#include]\n0=CoastData.ini\n");
        dir.write(
            "CoastData.ini",
            b"[Map]\nSize=0,0,16,16\n[Basic]\nName=Included coast\n",
        );
        let mut assets = AssetManager::from_loose_root_for_test(dir.path());
        for enabled in [false, true] {
            let _ares = crate::rules::ares_switch::read_ares_way(enabled);
            let records =
                list_skirmish_scenario_records_with_assets(dir.path(), &mut assets, None).unwrap();
            assert_eq!(
                records
                    .iter()
                    .find(|r| r.file_name.eq_ignore_ascii_case("Coast.MPR"))
                    .map(|r| r.display_name.as_str()),
                enabled.then_some("Included coast")
            );
        }
    }

    #[test]
    fn menu_entry_exposes_sorted_multiplayer_start_waypoints() {
        let ini = IniFile::from_str(
            "[Basic]\nName=Waypoint Test\nNewINIFormat=5\n[Waypoints]\n7=120034\n0=100011\n99=55098\n3=110022\n",
        );
        let entry = read_map_menu_entry_from_ini(&ini, "test.map");
        let indices: Vec<u32> = entry
            .multiplayer_start_waypoints
            .iter()
            .map(|wp| wp.index)
            .collect();
        assert_eq!(indices, vec![0, 3, 7]);
        assert_eq!(entry.multiplayer_start_waypoints[0].rx, 11);
        assert_eq!(entry.multiplayer_start_waypoints[0].ry, 100);
        assert_eq!(entry.player_capacity, 3);
        assert_eq!(entry.preview_source_bounds, None);
    }

    #[test]
    fn map_text_saved_as_utf8_reads_as_its_characters() {
        let directory = TestDirectory::new("utf8-map-text");
        let path = directory.path().join("Daxian.yrm");
        std::fs::write(&path, "[Basic]\nName=大仙防守\nAuthor=小明\n").unwrap();
        let entry = read_map_menu_entry(&path, "Daxian.yrm");
        assert_eq!(entry.display_name, "大仙防守");
        assert_eq!(entry.author.as_deref(), Some("小明"));

        // gamemd's 64-byte buffer ends this name inside a character.
        std::fs::write(&path, format!("[Basic]\nName=A{}\n", "大".repeat(30))).unwrap();
        let entry = read_map_menu_entry(&path, "Daxian.yrm");
        assert_eq!(entry.display_name, format!("A{}", "大".repeat(20)));

        let pkt = "[MultiMaps]\n1=Arena\n[Arena]\nDescriptionText=大仙防守\n";
        let pkt = IniFile::from_bytes(pkt.as_bytes()).unwrap();
        let mut records = Vec::new();
        append_pkt_records(
            &mut records,
            &pkt,
            SkirmishScenarioSource::MissionsMdPkt,
            None,
            bare_map_payload,
        );
        assert_eq!(records[0].display_name, "大仙防守");

        assert_eq!(
            crate::map::basic::briefing_text("[Basic]\nBriefing=守住@大桥\n".as_bytes()).as_deref(),
            Some("守住\n大桥")
        );
    }

    #[test]
    fn menu_entry_carries_random_map_capacity_fallback() {
        let ini = IniFile::from_str("[RandomMap]\nNumPlayers=4\n");
        let entry = read_map_menu_entry_from_ini(&ini, "RandMap.Sed");

        assert!(entry.multiplayer_start_waypoints.is_empty());
        assert_eq!(entry.player_capacity, 4);
    }

    #[test]
    fn menu_entry_exposes_header_preview_start_bounds() {
        let ini = IniFile::from_str(
            "[Basic]\nName=Header Starts\nNewINIFormat=5\n\
             [Header]\nStartX=10\nStartY=20\nWidth=100\nHeight=80\n\
             NumberStartingPoints=2\nWaypoint1=25,30\nWaypoint2=90,70\n",
        );
        let entry = read_map_menu_entry_from_ini(&ini, "test.map");
        assert_eq!(
            entry.preview_source_bounds,
            Some(PreviewSourceBounds {
                origin_x: 10,
                origin_y: 20,
                width: 100,
                height: 80,
                start_points: vec![
                    PreviewStartPoint { x: 25, y: 30 },
                    PreviewStartPoint { x: 90, y: 70 },
                ],
            })
        );
    }

    /// Shaped after the real `MISSIONSMD.PKT`: the entry section carries the
    /// filter list and bounds, the map payload carries neither.
    fn retail_shaped_pkt() -> IniFile {
        IniFile::from_str(
            "[MultiMaps]\n1=XMP02T2\n2=XMP21\n\
             [XMP02T2]\nDescriptionText=Dustbowl\nCD=2\nMinPlayers=2\nMaxPlayers=2\n\
             GameMode=standard, meatgrind\n\
             [XMP21]\nDescriptionText=Circuit Board\nMinPlayers=2\nMaxPlayers=4\n\
             GameMode=teamgame\n",
        )
    }

    fn bare_map_payload(_file_name: &str) -> Option<IniFile> {
        Some(IniFile::from_str("[Basic]\nOfficial=yes\n"))
    }

    #[test]
    fn pkt_rows_carry_the_entry_game_mode_list_so_non_standard_modes_list_maps() {
        let mut records = Vec::new();
        append_pkt_records(
            &mut records,
            &retail_shaped_pkt(),
            SkirmishScenarioSource::MissionsMdPkt,
            None,
            bare_map_payload,
        );

        assert_eq!(records.len(), 2);
        assert_eq!(records[0].game_modes, vec!["standard", "meatgrind"]);
        assert_eq!(records[0].min_players, Some(2));
        assert_eq!(records[0].max_players, Some(2));
        assert_eq!(records[1].game_modes, vec!["teamgame"]);
        assert_eq!(records[1].max_players, Some(4));
    }

    #[test]
    fn selected_mod_catalog_discovers_and_loads_nested_map_files() {
        use crate::assets::asset_manager::MediaArchiveMode;
        use crate::map::source::load_map_by_name_or_path_with_assets;
        use crate::util::ini_roots::{IniProfile, IniRootConfig};
        use crate::util::mod_definition::ResourceConfig;
        use crate::util::mod_package::ModFolder;

        let base = crate::assets::asset_manager::test_support::audio_test_install(
            "nested-mod-map-base",
        );
        let selected_mod = TestDirectory::new("nested-mod-map-mod");
        std::fs::create_dir_all(selected_mod.path().join("ini")).unwrap();
        std::fs::create_dir_all(selected_mod.path().join("MapsMO/Standard")).unwrap();
        std::fs::create_dir_all(selected_mod.path().join("Resources")).unwrap();
        std::fs::write(
            base.path().join("MPModesMD.ini"),
            b"[Battle]\n1=GUI:Battle, STT:ModeBattle, MPBattleMD.ini, standard, true\n",
        )
        .unwrap();
        selected_mod.write(
            "Resources/ClientDefinitions.ini",
            b"[Settings]\nMPMapsPath=ini/mentalomegamaps.ini\n",
        );
        selected_mod.write(
            "ini/mentalomegamaps.ini",
            b"[GameModes]\n0=MO-Standard\n[MO-Standard]\nDescription=Standard\n[MultiMaps]\n0=MapsMO\\Standard\\arena\n[MapsMO\\Standard\\arena]\nDescriptionText=Mental Omega Arena\nGameModes=MO-Standard\nGameMode=standard\nMinPlayers=2\nMaxPlayers=4\n",
        );
        selected_mod.write(
            "MapsMO/Standard/arena.MAP",
            b"[Basic]\nName=Arena from selected mod\nGameMode=standard\n[Map]\nTheater=TEMPERATE\nSize=0,0,2,1\nLocalSize=0,0,2,1\n[Waypoints]\n0=100010\n1=120012\n[IsoMapPack5]\n1=DwALABwBAAIA/////wAAABEAAA==\n",
        );
        selected_mod.write("rulesmo.ini", b"[General]\nName=MO\n");
        selected_mod.write("artmo.ini", b"[Art]\n");
        selected_mod.write("aimo.ini", b"[AI]\n");

        // The Android launcher stores the selected MO INI names as a custom
        // profile, so discovery must use the selected mod catalog, not assume
        // the profile enum is `Mo`.
        let client = crate::assets::client_install::ClientInstall::read(selected_mod.path())
            .unwrap()
            .unwrap();
        let resource_config = ResourceConfig {
            ini: IniRootConfig {
                profile: IniProfile::Custom,
                rules: Some("rulesmo.ini".into()),
                art: Some("artmo.ini".into()),
                ai: Some("aimo.ini".into()),
                ..Default::default()
            },
            client_install: Some(std::sync::Arc::new(client)),
            mod_folder: Some(ModFolder::loose(selected_mod.path().to_owned())),
            ..Default::default()
        };
        let mut assets = AssetManager::with_mod(
            base.path(),
            Some(selected_mod.path()),
            MediaArchiveMode::STOCK_DIGITAL,
        )
        .unwrap()
        .with_resource_config(&resource_config)
        .unwrap();

        let modes = crate::skirmish_modes::skirmish_modes_from_assets(&assets).unwrap();
        assert!(modes.iter().any(|mode| mode.map_filter == "standard"));

        let records = skirmish_scenario_records_in(base.path(), &mut assets, None, None).unwrap();
        let row = records
            .iter()
            .find(|record| record.file_name == "MapsMO/Standard/arena.MAP")
            .expect("nested mod map appears in Choose Map");
        assert_eq!(row.display_name, "Mental Omega Arena");
        assert_eq!(row.game_modes, ["standard"]);
        assert_eq!(
            row.source,
            SkirmishScenarioSource::LoosePkt("ini/mentalomegamaps.ini".into())
        );

        let loaded = load_map_by_name_or_path_with_assets(base.path(), &row.file_name, &assets)
            .unwrap();
        assert_eq!(loaded.map.basic.name.as_deref(), Some("Arena from selected mod"));
    }

    #[test]
    fn client_catalog_keeps_launcher_staged_mod_maps() {
        use crate::assets::asset_manager::MediaArchiveMode;
        use crate::util::{mod_definition::ModDefinition, mod_package::ModFolder};

        let base = crate::assets::asset_manager::test_support::audio_test_install(
            "client-catalog-staged-map-base",
        );
        std::fs::write(
            base.path().join("MPModesMD.ini"),
            b"[Battle]\n1=GUI:Battle, STT:ModeBattle, MPBattleMD.ini, standard, true\n",
        )
        .unwrap();
        let selected_mod = TestDirectory::new("client-catalog-staged-map-mod");
        std::fs::create_dir_all(selected_mod.path().join("Resources")).unwrap();
        std::fs::create_dir_all(selected_mod.path().join("INI")).unwrap();
        selected_mod.write(
            "Resources/ClientDefinitions.ini",
            b"[Settings]\nMPMapsPath=INI/MPMaps.ini\n",
        );
        selected_mod.write(
            "INI/MPMaps.ini",
            b"[GameModes]\n0=standard\n[standard]\nDescription=Standard mode\n[MultiMaps]\n0=ClientArena\n[ClientArena]\nGameModes=standard\n",
        );
        selected_mod.write(
            "ClientArena.map",
            b"[Basic]\nName=Client catalog map\nGameMode=custom\n[Map]\nSize=0,0,2,1\n",
        );
        let shared_maps = TestDirectory::new("client-catalog-staged-maps");
        shared_maps.write(
            "ihmod_staged.map",
            b"[Basic]\nName=Staged mod map\nGameMode=standard\n[Map]\nSize=0,0,2,1\n",
        );
        let mod_folder = ModFolder::loose(selected_mod.path().to_owned());
        let definition = ModDefinition::parse("[Mod]\nName=Client catalog regression\n").unwrap();
        let resources = crate::assets::asset_manager::mod_resources(
            &mod_folder,
            &definition,
            &crate::util::ini_roots::IniRootConfig::default(),
        )
        .unwrap();
        let mut assets = AssetManager::with_mod(
            base.path(),
            Some(selected_mod.path()),
            MediaArchiveMode::STOCK_DIGITAL,
        )
        .unwrap()
        .with_resource_config(&resources)
        .unwrap();
        assert_eq!(assets.client_install().unwrap().maps.len(), 1);

        let records = skirmish_scenario_records_in(
            base.path(),
            &mut assets,
            None,
            Some(shared_maps.path()),
        )
        .unwrap();
        assert!(records.iter().any(|record| {
            record.file_name == "ihmod_staged.map"
                && record.display_name == "Staged mod map"
                && record.source == SkirmishScenarioSource::LooseMap("ihmod_staged.map".into())
        }));
    }

    #[test]
    fn catalog_map_paths_reject_parent_and_absolute_components() {
        assert_eq!(
            normalize_catalog_map_stem("MapsMO\\Standard\\arena"),
            Some("MapsMO/Standard/arena".into())
        );
        assert_eq!(normalize_catalog_map_stem("../outside/arena"), None);
        assert_eq!(normalize_catalog_map_stem("/outside/arena"), None);
    }

    #[test]
    fn yro_title_suffix_is_bounded_to_the_native_title_slot() {
        // 0x2C wide slots less the forced terminator.
        assert_eq!(PKT_TITLE_MAX_CHARS, 43);
        let long = "M".repeat(PKT_TITLE_MAX_CHARS + 8);
        let pkt = IniFile::from_str(&format!(
            "[MultiMaps]\n1=Long\n[Long]\nDescriptionText={long}\nMinPlayers=2\nMaxPlayers=4\n"
        ));
        let mut records = Vec::new();
        append_pkt_records(
            &mut records,
            &pkt,
            SkirmishScenarioSource::LooseYro("long.yro".to_string()),
            None,
            bare_map_payload,
        );

        assert_eq!(records[0].display_name.chars().count(), 43);
    }
}
