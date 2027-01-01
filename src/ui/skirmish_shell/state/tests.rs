//! Unit tests for the skirmish shell state modules.

use super::combos::apply_combo_selection as apply_combo_selection_for_test;
use super::*;
use crate::map::preview::PreviewSection;
use crate::map::scenario_menu::MapMenuEntry;
use crate::map::skirmish_scenarios::{SkirmishScenarioRecord, SkirmishScenarioSource};
use crate::map::waypoints::Waypoint;
use crate::rules::ini_parser::IniFile;
use crate::skirmish_launch::{LaunchCountry, LaunchStartPosition};
use crate::skirmish_modes::stock_skirmish_modes;
use crate::ui::shell::page::PageCue;
use crate::ui::skirmish_shell::layout::compute_choose_map_modal_layout;

// The page's widgets driven as the app drives them ([`page::pointer`]): one
// shell controller per test thread, with the layout and maps of the last
// call for the reads that take neither.
thread_local! {
    static PAGE: std::cell::RefCell<(
        crate::ui::shell::controller::DialogController,
        Option<(super::super::SkirmishShellLayout, Vec<MapMenuEntry>)>,
        (i32, i32),
    )> = Default::default();
    static SOUNDS: std::cell::RefCell<Vec<PageCue>> = Default::default();
}

fn test_map_entry_with_starts(name: &str, start_count: usize) -> MapMenuEntry {
    MapMenuEntry {
        file_name: name.to_string(),
        display_name: name.to_string(),
        author: None,
        preview: PreviewSection::default(),
        multiplayer_start_waypoints: (0..start_count)
            .map(|idx| Waypoint {
                index: idx as u32,
                rx: idx as u16,
                ry: idx as u16,
            })
            .collect(),
        player_capacity: i32::try_from(start_count).expect("test capacity fits i32"),
        preview_source_bounds: None,
    }
}

fn test_scenario_record(
    source_ordinal: usize,
    name: &str,
    game_modes: &str,
) -> SkirmishScenarioRecord {
    // Loose-map headers spell the mode-filter key `GameMode`, singular.
    let ini = IniFile::from_str(&format!("[Basic]\nName={name}\nGameMode={game_modes}\n"));
    SkirmishScenarioRecord::concrete_from_ini(
        source_ordinal,
        SkirmishScenarioSource::LooseMap(format!("{name}.yrm")),
        &format!("{name}.yrm"),
        &ini,
    )
}

fn controlled_country_shell() -> SkirmishShellState {
    let ids = [
        "Americans",
        "Alliance",
        "French",
        "Germans",
        "British",
        "Africans",
        "Arabs",
        "Confederation",
        "Russians",
        "YuriCountry",
    ];
    let mut ini = String::from("[Countries]\n");
    for (index, id) in ids.iter().enumerate() {
        ini.push_str(&format!("{index}={id}\n"));
    }
    for id in ids {
        ini.push_str(&format!("[{id}]\nMultiplay=yes\nUIName=NAME:{id}\n"));
    }
    let rules = crate::rules::ruleset::RuleSet::from_ini(&IniFile::from_str(&ini)).unwrap();
    let mut shell = SkirmishShellState::default();
    shell.refresh_country_catalog(&rules);
    shell
}

#[test]
fn country_catalog_uses_registered_identity_and_shared_native_eligibility() {
    let rules = crate::rules::ruleset::RuleSet::from_ini(&IniFile::from_str(
        "[Countries]\n0=Hidden\n1=Allocated\n2=Passive\n3=NoCaption\n[Hidden]\nMultiplay=no\nUIName=NAME:Hidden\n[Allocated]\nMultiplay=yes\nUIName=NAME:Allocated\n[Passive]\nMultiplay=yes\nMultiplayPassive=yes\nUIName=NAME:Passive\n[NoCaption]\nMultiplay=yes\n"
    )).unwrap();
    let expected = vec![
        SkirmishComboItem::Country(SkirmishCountryChoice::Random),
        SkirmishComboItem::Country(SkirmishCountryChoice::Country(
            LaunchCountry::from_country_index(1),
        )),
        SkirmishComboItem::Country(SkirmishCountryChoice::Country(
            LaunchCountry::from_country_index(2),
        )),
    ];
    assert_eq!(country_choices(&rules), expected);
    let mut shell = SkirmishShellState::default();
    shell.refresh_country_catalog(&rules);
    assert_eq!(combo_items(&shell, &[], SkirmishComboId::Side(1)), expected);
    // VERA: the player's own list ends with Observer.
    let mut player = expected;
    player.push(SkirmishComboItem::Country(SkirmishCountryChoice::Observer));
    assert_eq!(combo_items(&shell, &[], SkirmishComboId::Side(0)), player);
}

#[test]
fn choose_map_modal_cancel_restores_saved_selection_accept_uses_highlight() {
    let modes = stock_skirmish_modes();
    let records = vec![
        test_scenario_record(0, "first", "standard"),
        test_scenario_record(1, "second", "standard"),
    ];
    let layout = compute_choose_map_modal_layout(800, 600);
    let mut modal = ChooseMapModalState::open(
        crate::ui::skirmish_shell::ChooseMapContext::Skirmish,
        1,
        Some(0),
        &modes,
        &records,
        &layout,
    );

    modal.highlighted_filtered_index = Some(1);

    assert_eq!(
        modal.accept_selection(),
        Some(ChooseMapSelection {
            mode: 1.into(),
            record_index: Some(1),
        })
    );
    assert_eq!(
        modal.cancel_selection(),
        ChooseMapSelection {
            mode: 1.into(),
            record_index: Some(0),
        }
    );
}

#[test]
fn a_random_map_that_could_not_be_saved_says_so_over_the_hidden_chooser() {
    let layout = compute_choose_map_modal_layout(800, 600);
    let mut chooser = ChooseMapModalState::open(
        crate::ui::skirmish_shell::ChooseMapContext::Skirmish,
        1,
        None,
        &[],
        &[],
        &layout,
    );
    chooser.hide(); // The random-map run hid it.
    chooser.show_random_map_failure();
    // VERA: OK never goes on with Use Map, as no random map is selected.
    let prompt = chooser.message_box.expect("the failure box");
    assert_eq!(prompt.answer(true), ChooseMapPromptAnswer::Close);
    assert!(chooser.is_hidden());
    assert!(chooser.close_prompt());
    assert!(!chooser.is_hidden());
}

#[test]
fn status_help_keys_use_verified_stt_mappings() {
    assert_eq!(
        status_help_key_for_hover(SkirmishHoverTarget::OwnerDrawButton(
            OwnerDrawButton::StartGame0x617
        )),
        Some("STT:SkirmishButtonStartGame")
    );
    assert_eq!(
        status_help_key_for_hover(SkirmishHoverTarget::PlayerName0x6a0),
        Some("STT:SkirmishEditPlayer")
    );
    assert_eq!(
        status_help_key_for_hover(SkirmishHoverTarget::StatusHelp0x695),
        None
    );
    assert_eq!(
        status_help_key_for_hover(SkirmishHoverTarget::Checkbox(
            SkirmishCheckboxId::ShortGame0x54e
        )),
        Some("STT:SkirmishCBoxShortGame")
    );
    assert_eq!(
        status_help_key_for_hover(SkirmishHoverTarget::Trackbar(
            SkirmishTrackbarId::Credits0x511
        )),
        Some("STT:SkirmishSliderCredits")
    );
    assert_eq!(
        status_help_key_for_hover(SkirmishHoverTarget::MapPreview0x468),
        Some("STT:SkirmishMapThumbnail")
    );
    assert_eq!(
        status_help_key_for_hover(SkirmishHoverTarget::ComboFace(SkirmishComboId::Side(0))),
        Some("STT:SkirmishComboCountry")
    );
    assert_eq!(
        status_help_key_for_hover(SkirmishHoverTarget::ComboFace(SkirmishComboId::Start(0))),
        Some("STT:HostComboStart")
    );
    assert_eq!(
        status_help_key_for_hover(SkirmishHoverTarget::ComboFace(SkirmishComboId::Team(0))),
        Some("STT:HostComboTeam")
    );
}

#[test]
fn status_help_color_row_uses_item_specific_stt_with_generic_miss_fallback() {
    for (item, key) in [
        (
            SkirmishComboItem::ColorSentinel(-2),
            "STT:PlayerColorRandom",
        ),
        (SkirmishComboItem::Color(0), "STT:PlayerColorGold"),
        (SkirmishComboItem::Color(5), "STT:PlayerColorSkyBlue"),
        (SkirmishComboItem::Color(7), "STT:PlayerColorPink"),
        (SkirmishComboItem::Color(8), "STT:PlayerColorObserver"),
    ] {
        assert_eq!(
            status_help_key_for_hover(SkirmishHoverTarget::ComboItem {
                id: SkirmishComboId::Color(0),
                item,
            }),
            Some(key)
        );
    }

    assert_eq!(
        status_help_key_for_hover(SkirmishHoverTarget::ComboItem {
            id: SkirmishComboId::Color(0),
            item: SkirmishComboItem::Color(9),
        }),
        Some("STT:SkirmishComboColor")
    );
    assert_eq!(
        status_help_key_for_hover(SkirmishHoverTarget::ComboFace(SkirmishComboId::Color(0))),
        Some("STT:SkirmishComboColor")
    );
}

/// The chooser control the pointer at `x`, `y` hovers on its widgets.
fn hovered_choose_map_modal_control(
    layout: &super::super::ChooseMapModalLayout,
    modal: &ChooseMapModalState,
    x: i32,
    y: i32,
) -> Option<ChooseMapHoverTarget> {
    use crate::ui::skirmish_shell::choose_map_page;
    let mut ui = crate::ui::shell::controller::DialogController::default();
    choose_map_page::sync_page(&mut ui, modal, layout);
    ui.on_pointer_move(x, y);
    choose_map_page::hover_target(ui.gui(), modal, x, y)
}

#[test]
fn hovered_choose_map_modal_control_resolves_0x6b_status_targets() {
    let layout = compute_choose_map_modal_layout(800, 600);
    let modes = stock_skirmish_modes();
    let records = vec![test_scenario_record(0, "arena", "standard")];
    let modal = ChooseMapModalState::open(
        crate::ui::skirmish_shell::ChooseMapContext::Skirmish,
        1,
        Some(0),
        &modes,
        &records,
        &layout,
    );

    assert_eq!(
        hovered_choose_map_modal_control(
            &layout,
            &modal,
            layout.rect(0x6C5).x,
            layout.rect(0x6C5).y
        ),
        Some(ChooseMapHoverTarget::Button(
            ChooseMapModalButton::UseMap0x6c5
        ))
    );
    assert_eq!(
        hovered_choose_map_modal_control(&layout, &modal, layout.preview.x, layout.preview.y),
        Some(ChooseMapHoverTarget::Preview0x468)
    );
    assert_eq!(
        hovered_choose_map_modal_control(
            &layout,
            &modal,
            layout.status_help.x,
            layout.status_help.y
        ),
        Some(ChooseMapHoverTarget::StatusHelp0x695)
    );
    assert_eq!(
        hovered_choose_map_modal_control(
            &layout,
            &modal,
            layout.mode_list.x + 1,
            layout.mode_list.y + 1
        ),
        Some(ChooseMapHoverTarget::ModeListRow0x6eb { mode: 1.into() })
    );
    assert_eq!(
        hovered_choose_map_modal_control(
            &layout,
            &modal,
            layout.map_list.x + 1,
            layout.map_list.y + 1
        ),
        Some(ChooseMapHoverTarget::MapList0x553)
    );
}

#[test]
fn checkbox_icon_click_toggles_but_label_click_does_not() {
    let layout = compute_layout(800, 600);
    let mut shell = controlled_country_shell();
    let checkbox = layout.static_rect(0x54E);
    let initial = shell.short_game;

    assert_eq!(
        handle_option_mouse_down(&mut shell, &layout, &[], checkbox.x, checkbox.y),
        SkirmishShellAction::None
    );
    assert_eq!(shell.short_game, !initial);
    assert_eq!(drain_sounds(), vec![PageCue::Checkbox]);

    let label = checkbox_text_rect(checkbox, crate::ui::shell::geom::RETAIL_SCALE);
    handle_option_mouse_down(&mut shell, &layout, &[], label.x, label.y + 1);
    assert_eq!(shell.short_game, !initial);
    assert!(drain_sounds().is_empty());
}

#[test]
fn a_press_above_the_admitted_strip_only_holds_the_mouse() {
    let layout = compute_layout(800, 600);
    let rect = layout.static_rect(0x511);
    for y in [rect.y, first_admitted_row(rect) - 1] {
        let mut shell = controlled_country_shell();
        handle_option_mouse_down(&mut shell, &layout, &[], rect.x + 39, y);
        handle_option_mouse_move(&mut shell, &layout, &[], rect.x, first_admitted_row(rect));
        assert_eq!(shell.starting_credits, CREDITS_MAX, "y={y}");
        assert_eq!(
            trackbar_hold(&shell),
            Some((SkirmishTrackbarId::Credits0x511, false))
        );
        assert!(drain_sounds().is_empty());
    }
}

#[test]
fn a_zero_money_increment_slides_credits_in_ones() {
    // Every message turns a zero step into 1 (`0x0061DB94..0x0061DBAD`).
    let ini = IniFile::from_str("[MultiplayerDialogSettings]\nMoneyIncrement=0\n");
    let mut shell = SkirmishShellState {
        trackbar_bounds: SkirmishTrackbarBounds::from_multiplayer_dialog_settings(&ini),
        ..Default::default()
    };
    let layout = compute_layout(800, 600);
    let rect = layout.static_rect(0x511);
    handle_option_mouse_down(
        &mut shell,
        &layout,
        &[],
        rect.x + 39,
        first_admitted_row(rect),
    );
    let range = shell
        .trackbar_bounds
        .range(SkirmishTrackbarId::Credits0x511);
    assert_eq!(range.step, 1);
    assert_eq!(
        shell.starting_credits,
        shell.trackbar_bounds.credits_from_visual_position(
            shell
                .trackbar_bounds
                .visual_range(SkirmishTrackbarId::Credits0x511)
                .value_at(39, rect.w)
        )
    );
    assert_eq!(shell.credits(), shell.starting_credits);
}

#[test]
fn the_game_starts_with_the_credits_the_slider_reads_back() {
    // `TBM_GETPOS` (`0x0061E4AD`) rounds down to MoneyIncrement; the thumb
    // keeps the saved value.
    let Some(mut shell) = retail_ranges_shell() else {
        return;
    };
    shell.starting_credits = 7549;
    assert_eq!(shell.credits(), 7500);
    let maps = [test_map_entry("first.mmx")];
    let session = launch_session(&shell, &maps, &stock_skirmish_modes(), false).expect("session");
    assert_eq!(session.options.starting_credits, 7500);
}

#[test]
fn trackbar_mouse_move_updates_while_capture_active() {
    let layout = compute_layout(800, 600);
    let Some(mut shell) = retail_ranges_shell() else {
        return;
    };
    let rect = layout.static_rect(0x511);
    let thumb_x = credits_thumb_x(&shell, rect);
    let y = first_admitted_row(rect);

    handle_option_mouse_down(&mut shell, &layout, &[], thumb_x, y);
    handle_option_mouse_move(&mut shell, &layout, &[], rect.x - 100, y);
    assert_eq!(shell.starting_credits, 5000);
    assert_eq!(drain_sounds(), vec![PageCue::ListClick]);

    handle_option_mouse_up(&mut shell);
    handle_option_mouse_move(&mut shell, &layout, &[], rect.x + 1000, y);
    assert_eq!(shell.starting_credits, 5000);
    assert_eq!(trackbar_hold(&shell), None);
    assert!(drain_sounds().is_empty());
}

#[test]
fn trackbar_rail_click_jumps_once_and_does_not_track_cursor() {
    let layout = compute_layout(800, 600);
    let Some(mut shell) = retail_ranges_shell() else {
        return;
    };
    let rect = layout.static_rect(0x511);

    handle_option_mouse_down(&mut shell, &layout, &[], 443, 319);
    // A rail click captures the pointer but is NOT a thumb grab, so the
    // following move must not retrack the value to the cursor.
    handle_option_mouse_move(&mut shell, &layout, &[], 470, 319);

    let selected = shell.starting_credits;
    assert!((5000..10000).contains(&selected));
    assert_eq!(
        trackbar_hold(&shell),
        Some((SkirmishTrackbarId::Credits0x511, false))
    );
    assert_eq!(drain_sounds(), vec![PageCue::ListClick]);

    handle_option_mouse_up(&mut shell);
    handle_option_mouse_move(&mut shell, &layout, &[], rect.x - 100, 319);
    assert_eq!(shell.starting_credits, selected);
    assert_eq!(trackbar_hold(&shell), None);
    assert!(drain_sounds().is_empty());
}

#[test]
fn trackbar_repeated_drag_same_value_is_silent() {
    let layout = compute_layout(800, 600);
    let mut shell = controlled_country_shell();
    let rect = layout.static_rect(0x511);
    let thumb_x = credits_thumb_x(&shell, rect);
    let y = first_admitted_row(rect);

    handle_option_mouse_down(&mut shell, &layout, &[], thumb_x + THUMB_W / 2, y);
    handle_option_mouse_move(&mut shell, &layout, &[], rect.x + 66, y);
    assert_eq!(shell.credits(), 30_000);
    assert_eq!(drain_sounds(), vec![PageCue::ListClick]);
    handle_option_mouse_move(&mut shell, &layout, &[], rect.x + 66, y);
    assert_eq!(shell.credits(), 30_000);
    assert!(drain_sounds().is_empty());
}

#[test]
fn launch_session_packs_selected_map_and_enabled_slots() {
    let mut shell = SkirmishShellState {
        selected_map_idx: 1,
        ..Default::default()
    };
    shell.player_name = "Commander".to_string();
    shell.player_country = LaunchCountry::Korea;
    shell.player_color_index = 3;
    shell.player_start_position = LaunchStartPosition::Position(2);
    shell.player_team = 0;
    shell.starting_credits = 7400;
    shell.unit_count = 4;
    shell.game_speed = crate::ui::shell::game_speed::SpeedContext::Offline.stored_speed(3);
    shell.short_game = false;
    shell.super_weapons = false;
    shell.build_off_ally = false;
    shell.crates = false;
    shell.mcv_redeploy = false;
    shell.opponents[0].country = LaunchCountry::Yuri;
    shell.opponents[0].color_index = 6;
    shell.opponents[0].start_position = LaunchStartPosition::Position(4);
    shell.opponents[0].team = 1;
    shell.opponents[0].row_type = SkirmishAiRowType::Hard;

    let maps = [test_map_entry("first.mmx"), test_map_entry("second.mmx")];
    let modes = stock_skirmish_modes();
    let session = launch_session(&shell, &maps, &modes, false).expect("session");

    assert_eq!(session.mode.id, 1);
    assert_eq!(session.selected_map_file.as_deref(), Some("second.mmx"));
    assert_eq!(session.local_player().name, "Commander");
    assert_eq!(session.local_slot().country, LaunchCountry::Korea);
    assert_eq!(session.local_slot().color_index, 3);
    assert_eq!(
        session.local_slot().start_position,
        LaunchStartPosition::Position(2)
    );
    assert_eq!(session.local_slot().team, LaunchTeam::Team(0));
    assert_eq!(session.opponents.len(), 1);
    assert_eq!(session.opponents[0].country, LaunchCountry::Yuri);
    assert_eq!(session.opponents[0].color_index, 6);
    assert_eq!(session.opponents[0].difficulty, AiDifficulty::Hard);
    assert_eq!(session.options.starting_credits, shell.starting_credits);
    assert_eq!(session.options.unit_count, shell.unit_count);
    assert_eq!(session.options.game_speed, shell.game_speed);
    assert_eq!(session.options.short_game, shell.short_game);
    assert_eq!(session.options.super_weapons, shell.super_weapons);
    assert_eq!(session.options.build_off_ally, shell.build_off_ally);
    assert_eq!(session.options.crates, shell.crates);
    assert_eq!(session.options.mcv_redeploy, shell.mcv_redeploy);
}

/// A map declaring one hundred twenty starts fills every offline Skirmish row: one
/// human plus the one hundred nineteen computer rows, then Neutral and Special.
#[test]
fn a_one_hundred_twenty_start_map_packs_every_offline_row() {
    let mut shell = SkirmishShellState::default();
    shell.player_name = "Commander".to_string();
    for opponent in &mut shell.opponents {
        opponent.row_type = SkirmishAiRowType::Easy;
    }
    let maps = [test_map_entry_with_starts("wide.map", 120)];
    let modes = stock_skirmish_modes();
    let session = launch_session(&shell, &maps, &modes, false).expect("session");
    assert_eq!(session.opponents.len(), 119);
    assert_eq!(session.pre_fill_house_roster().created_house_count(), 122);
}

/// SkirmishDialog's packing forces Fog of War off, Bridge Destruction on,
/// Harvester Truce off and MultiEngineer off (`0x006AD88F..0x006AD8A4`),
/// whatever `[MultiplayerDialogSettings]` set.
#[test]
fn launch_session_forces_the_dialogs_fixed_session_options() {
    let mut shell = SkirmishShellState::default();
    shell.player_name = "Commander".to_string();
    shell.launch_options_base.fog_of_war = true;
    shell.launch_options_base.bridges_destroyable = false;
    shell.launch_options_base.harvester_truce = true;
    shell.launch_options_base.multi_engineer = true;
    let maps = [test_map_entry("first.mmx")];
    let modes = stock_skirmish_modes();
    let options = launch_session(&shell, &maps, &modes, false)
        .expect("session")
        .options;
    assert_eq!(
        (
            options.fog_of_war,
            options.bridges_destroyable,
            options.harvester_truce,
            options.multi_engineer
        ),
        (false, true, false, false)
    );
}

#[test]
fn launch_session_preserves_selected_team_game_mode_id() {
    let mut shell = SkirmishShellState {
        selected_mode: 9.into(),
        ..Default::default()
    };
    let maps = [test_map_entry("team.yrm")];
    let modes = stock_skirmish_modes();
    repair_teams_for_selected_mode(&mut shell, &modes);

    let session = launch_session(&shell, &maps, &modes, false).expect("session");

    assert_eq!(session.mode.id, 9);
    assert_eq!(session.mode.ui_name_key, "GUI:TeamGame");
    assert!(session.mode.must_ally);
}

#[test]
fn launch_session_does_not_synthesize_unknown_mode() {
    let shell = SkirmishShellState {
        selected_mode: 99.into(),
        ..Default::default()
    };
    let maps = [test_map_entry("map.mmx")];

    assert_eq!(
        launch_session(&shell, &maps, &stock_skirmish_modes(), false).unwrap_err(),
        LaunchValidationError::NoSelectedMode { mode_id: 99 }
    );
}

#[test]
fn colour_combo_lists_the_rules_extra_colours_after_the_eight() {
    use crate::rules::skirmish_colors::SkirmishColorMode;
    use SkirmishComboItem::{Color, ColorSentinel};

    let mut shell = controlled_country_shell();
    shell.lobby_colors = SkirmishColorMode::with_extra_entries(&[21, 22]);
    let maps = [test_map_entry("map.mmx")];
    // The first computer row holds red (1); 8 is the observer's, never listed.
    assert_eq!(
        combo_items(&shell, &maps, SkirmishComboId::Color(0)),
        [
            ColorSentinel(-2),
            Color(0),
            Color(2),
            Color(3),
            Color(4),
            Color(5),
            Color(6),
            Color(7),
            Color(9),
            Color(10),
        ]
    );

    // An extra colour is claimed like any other and reaches the launch.
    apply_combo_selection_for_test(&mut shell, SkirmishComboId::Color(1), Color(10));
    assert!(!combo_items(&shell, &maps, SkirmishComboId::Color(0)).contains(&Color(10)));
    shell.player_color_index = 9;
    let session = launch_session(&shell, &maps, &stock_skirmish_modes(), false).expect("session");
    assert_eq!(session.local_slot().color_index, 9);
    assert_eq!(session.opponents[0].color_index, 10);

    // Rules that list one extra fewer refuse the colour they dropped.
    shell.lobby_colors = SkirmishColorMode::with_extra_entries(&[21]);
    assert_eq!(
        launch_session(&shell, &maps, &stock_skirmish_modes(), false).unwrap_err(),
        LaunchValidationError::InvalidColorIndex {
            slot: 1,
            color_index: 10,
        }
    );
}

#[test]
fn launch_session_rejects_missing_map_and_bad_color() {
    let mut shell = controlled_country_shell();
    assert_eq!(
        launch_session(&shell, &[], &stock_skirmish_modes(), false).unwrap_err(),
        LaunchValidationError::NoSelectedMap
    );

    shell.player_color_index = HOUSE_COLOR_COUNT;
    let maps = [test_map_entry("map.mmx")];
    assert_eq!(
        launch_session(&shell, &maps, &stock_skirmish_modes(), false).unwrap_err(),
        LaunchValidationError::InvalidColorIndex {
            slot: 0,
            color_index: HOUSE_COLOR_COUNT,
        }
    );
}

#[test]
fn skirmish_launch_random_country_succeeds_and_flags_slot_for_resolution() {
    let mut shell = SkirmishShellState {
        player_country_random: true,
        ..Default::default()
    };
    let maps = [test_map_entry("map.mmx")];

    // A Random local country no longer blocks Start; the session is built with
    // the slot flagged so the concrete country is drawn during resolution.
    let session = launch_session(&shell, &maps, &stock_skirmish_modes(), false)
        .expect("random local country must not block Start");
    assert!(session.local_slot().country_random);

    shell.player_country_random = false;
    shell.opponents[0].country_random = true;

    let session = launch_session(&shell, &maps, &stock_skirmish_modes(), false)
        .expect("random AI country must not block Start");
    assert!(!session.local_slot().country_random);
    assert!(session.opponents[0].country_random);
}

#[test]
fn launch_session_rejects_map_capacity_overflow() {
    let mut shell = controlled_country_shell();
    shell.opponents[1].row_type = SkirmishAiRowType::Normal;
    let maps = [test_map_entry_with_starts("tiny.mmx", 2)];

    assert_eq!(
        launch_session(&shell, &maps, &stock_skirmish_modes(), false).unwrap_err(),
        LaunchValidationError::MapCapacityExceeded {
            capacity: 2,
            requested_players: 3,
        }
    );
}

#[test]
fn raw_pack_skips_start_only_validation_for_back_transaction() {
    let mut shell = controlled_country_shell();
    for opponent in &mut shell.opponents {
        opponent.row_type = SkirmishAiRowType::None;
    }
    let maps = [test_map_entry_with_starts("one-player.mmx", 1)];
    let modes = stock_skirmish_modes();

    assert_eq!(
        launch_session(&shell, &maps, &modes, false).unwrap_err(),
        LaunchValidationError::NoEnabledOpponent
    );
    let packed = pack_launch_session_without_start_validation(&shell, &maps, &modes)
        .expect("Back must pack controls without Start-only gates");
    assert!(packed.opponents.is_empty());
    assert_eq!(packed.selected_map_file.as_deref(), Some("one-player.mmx"));
}

#[test]
fn solo_skirmish_option_accepts_no_opponent_and_no_team_split() {
    let mut shell = controlled_country_shell();
    for opponent in &mut shell.opponents {
        opponent.row_type = SkirmishAiRowType::None;
    }
    // An explicit team with no opponents is not a same-team conflict.
    shell.player_team = 0;
    let maps = [test_map_entry_with_starts("solo.mmx", 1)];

    let session = launch_session(&shell, &maps, &stock_skirmish_modes(), true)
        .expect("one player starts without opponents");
    assert!(session.opponents.is_empty());
    assert_eq!(session.ai_player_count, 0);
    assert_eq!(session.humans.len(), 1);
}

#[test]
fn an_ares_front_end_skips_skirmish_side_gates() {
    let ini = IniFile::from_str("[General]\nTogglePowerAllowed=yes\n");
    let stock = crate::rules::ruleset::RuleSet::from_ini(&IniFile::empty()).unwrap();
    let ares = {
        let _way = crate::rules::ares_switch::read_ares_way(true);
        crate::rules::ruleset::RuleSet::from_ini(&ini).unwrap()
    };
    assert!(!stock.ares());
    assert!(ares.ares());
    assert!(start_skips_side_gates(true, Some(&stock)));

    let maps = [test_map_entry_with_starts("solo.mmx", 2)];
    let modes = stock_skirmish_modes();
    let mut shell = controlled_country_shell();
    for opponent in &mut shell.opponents {
        opponent.row_type = SkirmishAiRowType::None;
    }
    let start = |shell: &SkirmishShellState, rules| {
        launch_session(
            shell,
            &maps,
            &modes,
            start_skips_side_gates(false, Some(rules)),
        )
    };
    assert_eq!(
        start(&shell, &stock).unwrap_err(),
        LaunchValidationError::NoEnabledOpponent
    );
    assert!(
        start(&shell, &ares)
            .expect("Ares starts a solo skirmish")
            .opponents
            .is_empty()
    );

    shell.player_team = 0;
    shell.opponents[0].row_type = SkirmishAiRowType::Normal;
    shell.opponents[0].team = 0;
    assert_eq!(
        start(&shell, &stock).unwrap_err(),
        LaunchValidationError::SameExplicitTeam { team: 0 }
    );
    assert_eq!(
        start(&shell, &ares)
            .expect("Ares skips the same-team gate")
            .opponents
            .len(),
        1
    );
}

#[test]
fn solo_skirmish_option_accepts_every_opponent_on_the_local_team() {
    let mut shell = controlled_country_shell();
    shell.player_team = 0;
    shell.opponents[0].team = 0;

    let session = launch_session(
        &shell,
        &[test_map_entry("allied.mmx")],
        &stock_skirmish_modes(),
        true,
    )
    .expect("one team starts the game when SoloSkirmish= is on");
    assert_eq!(session.humans.len(), 1);
    assert_eq!(session.opponents.len(), 1);
    assert_eq!(session.opponents[0].team, LaunchTeam::Team(0));
}

#[test]
fn raw_pack_retains_sparse_ai_house_slots_before_compaction() {
    let mut shell = controlled_country_shell();
    for opponent in &mut shell.opponents {
        opponent.row_type = SkirmishAiRowType::None;
    }
    shell.opponents[1].row_type = SkirmishAiRowType::Normal;
    shell.opponents[4].row_type = SkirmishAiRowType::Hard;
    let maps = [test_map_entry("map.mmx")];
    let packed =
        pack_launch_session_without_start_validation(&shell, &maps, &stock_skirmish_modes())
            .expect("sparse raw AI slots pack before gameplay compaction");

    assert_eq!(
        packed
            .opponents
            .iter()
            .map(|slot| slot.raw_slot_index)
            .collect::<Vec<_>>(),
        vec![2, 5]
    );
    assert_eq!(
        packed
            .pre_fill_house_roster()
            .ai_slots()
            .iter()
            .map(|slot| (slot.slot_index, slot.valid))
            .collect::<Vec<_>>(),
        vec![
            (0, false),
            (1, false),
            (2, true),
            (3, false),
            (4, false),
            (5, true),
            (6, false),
            (7, false),
        ]
    );
    assert_eq!(packed.required_start_count(), 3);
    assert_eq!(packed.pre_fill_house_roster().created_house_count(), 5);
}

#[test]
fn launch_session_rejects_same_explicit_team() {
    let mut shell = SkirmishShellState {
        player_team: 0,
        ..Default::default()
    };
    shell.opponents[0].team = 0;
    let maps = [test_map_entry("map.mmx")];

    assert_eq!(
        launch_session(&shell, &maps, &stock_skirmish_modes(), false).unwrap_err(),
        LaunchValidationError::SameExplicitTeam { team: 0 }
    );
}

#[test]
fn team_game_must_ally_omits_team_none_combo_item() {
    let mut shell = SkirmishShellState {
        selected_mode: 9.into(),
        ..Default::default()
    };
    repair_teams_for_selected_mode(&mut shell, &stock_skirmish_modes());
    let maps = [test_map_entry("map.mmx")];

    assert_eq!(
        combo_items(&shell, &maps, SkirmishComboId::Team(0)),
        vec![
            SkirmishComboItem::Team(0),
            SkirmishComboItem::Team(1),
            SkirmishComboItem::Team(2),
            SkirmishComboItem::Team(3),
        ]
    );
}

#[test]
fn ffa_combo_keeps_explicit_teams_despite_allies_disabled() {
    let mut shell = SkirmishShellState {
        selected_mode: 2.into(),
        ..Default::default()
    };
    repair_teams_for_selected_mode(&mut shell, &stock_skirmish_modes());
    let maps = [test_map_entry("map.mmx")];

    assert_eq!(
        combo_items(&shell, &maps, SkirmishComboId::Team(0)),
        vec![
            SkirmishComboItem::Team(-2),
            SkirmishComboItem::Team(0),
            SkirmishComboItem::Team(1),
            SkirmishComboItem::Team(2),
            SkirmishComboItem::Team(3),
        ]
    );
}

#[test]
fn shrinking_selected_random_map_removes_slot_eight_from_launch() {
    let modes = stock_skirmish_modes();
    let layout = compute_choose_map_modal_layout(800, 600);
    let mut records = vec![SkirmishScenarioRecord::random_map_sentinel(
        0,
        "Random Map",
        8,
    )];
    let mut shell = SkirmishShellState::default();
    let maps = [records[0].to_map_menu_entry()];
    assert!(accept_selected_map(&mut shell, &maps, 0));
    // Slot 2 already has an AI. Enable slot 8 so both would fit by count alone.
    apply_combo_selection_for_test(
        &mut shell,
        SkirmishComboId::AiType(6),
        SkirmishComboItem::AiType(SkirmishAiRowType::Hard),
    );

    let mut chooser = ChooseMapModalState::open(
        ChooseMapContext::Skirmish,
        1,
        Some(shell.selected_map_idx),
        &modes,
        &records,
        &layout,
    );
    let chosen = chooser
        .create_random_map(&mut records, &modes, "Random Map", 3, &layout)
        .unwrap();
    let maps: Vec<_> = records
        .iter()
        .map(SkirmishScenarioRecord::to_map_menu_entry)
        .collect();
    assert!(ai_rows_beyond_limit_occupied(
        &shell.opponents,
        maps[chosen].player_capacity
    ));
    assert!(accept_selected_map(&mut shell, &maps, chosen));

    let launch = launch_session(&shell, &maps, &modes, false).unwrap();
    let ai_slots: Vec<_> = launch
        .opponents
        .iter()
        .map(|ai| ai.raw_slot_index + 1)
        .collect();
    assert_eq!(ai_slots, [2]);
}

#[test]
fn accepted_map_shrink_resets_and_hides_complete_opponent_rows_atomically() {
    let maps = [
        test_map_entry_with_starts("eight.mmx", 8),
        test_map_entry_with_starts("two.mmx", 2),
    ];
    let mut shell = SkirmishShellState {
        selected_map_idx: 0,
        ..Default::default()
    };
    for opponent in shell.opponents.iter_mut().take(4) {
        opponent.row_type = SkirmishAiRowType::Hard;
        opponent.enabled = true;
        opponent.country_random = false;
        opponent.color_claimed = true;
        opponent.start_position = LaunchStartPosition::Position(4);
        opponent.team = 1;
    }
    open_list(
        &mut shell,
        &compute_layout(800, 600),
        &maps,
        SkirmishComboId::Team(3),
    );

    assert!(accept_selected_map(&mut shell, &maps, 1));

    assert_eq!(shell.selected_map_idx, 1);
    assert!(player_row_visible(&shell, &maps, 1));
    assert!(!player_row_visible(&shell, &maps, 2));
    assert!(shell.opponents[0].is_active());
    for opponent in shell.opponents.iter().skip(1) {
        assert_eq!(opponent.row_type, SkirmishAiRowType::None);
        assert!(!opponent.enabled);
        assert!(opponent.country_random);
        assert!(!opponent.color_claimed);
        assert_eq!(opponent.start_position, LaunchStartPosition::Auto);
        assert_eq!(opponent.team, 3);
    }
    assert!(open_combo_dropdown(&shell).is_none());
}

#[test]
fn thirty_start_map_scrolls_its_computer_rows_through_to_player_thirty() {
    let maps = [test_map_entry_with_starts("thirty.mmx", 30)];
    let mut shell = SkirmishShellState::default();
    initialize_rows_for_selected_map(&mut shell, &maps);
    // The page shows thirteen rows; the scrollbar stands right of Team from
    // the player's row to the last, short of the right panel.
    let layout = compute_layout_for_rows(800, 600, 30);
    let scrollbar = |shell: &SkirmishShellState| {
        opponent_scroll_geometry(&layout, shell, &maps).expect("thirty starts scroll")
    };
    let bar = scrollbar(&shell).scrollbar.expect("the rows overflow");
    let team = layout.rows.team_combos;
    assert!(team[0].y < bar.y && bar.y < team[0].y + COMBO_FACE_H);
    assert!(team[12].y < bar.y + bar.h && bar.y + bar.h <= team[12].y + COMBO_FACE_H);
    assert!(team[12].x + team[12].w < bar.x && bar.x + bar.w < layout.right_panel.top.x);

    // The player's row and computer rows 1-12; a notch down shows row 13
    // under the player's, and the down arrow row 14.
    assert!(player_row_visible(&shell, &maps, 12));
    assert!(!player_row_visible(&shell, &maps, 13));
    assert!(handle_option_mouse_wheel(&mut shell, &maps, -1.0));
    assert!(!player_row_visible(&shell, &maps, 1));
    assert!(player_row_visible(&shell, &maps, 13));
    let x = bar.x + bar.w / 2;
    handle_option_mouse_down(&mut shell, &layout, &maps, x, bar.y + bar.h - 5);
    handle_option_mouse_up(&mut shell);
    assert!(player_row_visible(&shell, &maps, 14));
    assert!(!player_row_visible(&shell, &maps, 2));

    // The thumb dragged to the bottom shows the last twelve, player thirty in
    // the twelfth computer row's controls; the wheel goes no further.
    let thumb = scrollbar(&shell).thumb.expect("thumb");
    handle_option_mouse_down(&mut shell, &layout, &maps, x, thumb.y + thumb.h / 2);
    handle_option_mouse_move(&mut shell, &layout, &maps, x, bar.y + bar.h);
    handle_option_mouse_up(&mut shell);
    assert!(player_row_visible(&shell, &maps, 0));
    assert!(!player_row_visible(&shell, &maps, 17));
    assert!(player_row_visible(&shell, &maps, 18));
    assert!(!handle_option_mouse_wheel(&mut shell, &maps, -1.0));
    assert_eq!(
        combo_rect(&layout, &shell, SkirmishComboId::AiType(28)),
        Some(layout.rows.ai_type_combos[11])
    );
    assert_eq!(
        combo_rect(&layout, &shell, SkirmishComboId::Start(29)),
        Some(layout.rows.start_combos[12])
    );

    // Player thirty can take the thirtieth start into the match.
    apply_combo_selection_for_test(
        &mut shell,
        SkirmishComboId::AiType(28),
        SkirmishComboItem::AiType(SkirmishAiRowType::Hard),
    );
    let last_start = SkirmishComboItem::Start(LaunchStartPosition::Position(29));
    assert!(combo_items(&shell, &maps, SkirmishComboId::Start(29)).contains(&last_start));
    apply_combo_selection_for_test(&mut shell, SkirmishComboId::Start(29), last_start);
    let session = launch_session(&shell, &maps, &stock_skirmish_modes(), false).expect("session");
    let ai = session
        .opponents
        .iter()
        .find(|ai| ai.raw_slot_index == 29)
        .expect("player thirty launches");
    assert_eq!(ai.start_position, LaunchStartPosition::Position(29));
}

#[test]
fn an_eight_start_map_ejects_rows_past_the_eighth_and_drops_the_scrollbar() {
    let maps = [
        test_map_entry_with_starts("thirty.mmx", 30),
        test_map_entry_with_starts("eight.mmx", 8),
    ];
    let mut shell = SkirmishShellState::default();
    initialize_rows_for_selected_map(&mut shell, &maps);
    assert!(handle_option_mouse_wheel(&mut shell, &maps, -3.0));
    shell.opponents[9].row_type = SkirmishAiRowType::Normal;

    // Native ejects nothing at eight players; VERA's rows past them count.
    assert!(ai_rows_beyond_limit_occupied(&shell.opponents, 8));
    assert!(accept_selected_map(&mut shell, &maps, 1));
    assert_eq!(shell.opponents[9].row_type, SkirmishAiRowType::None);
    assert!(player_row_visible(&shell, &maps, 1));
    assert!(player_row_visible(&shell, &maps, 7));
    let layout = compute_layout(800, 600);
    assert!(opponent_scroll_geometry(&layout, &shell, &maps).is_none());
}

#[test]
fn accepted_map_growth_reveals_rows_without_reactivating_hidden_state() {
    let maps = [
        test_map_entry_with_starts("two.mmx", 2),
        test_map_entry_with_starts("eight.mmx", 8),
    ];
    let mut shell = SkirmishShellState {
        selected_map_idx: 0,
        ..Default::default()
    };
    initialize_rows_for_selected_map(&mut shell, &maps);

    assert!(accept_selected_map(&mut shell, &maps, 1));

    assert!(player_row_visible(&shell, &maps, 7));
    assert!(
        shell
            .opponents
            .iter()
            .skip(1)
            .all(|opponent| opponent.row_type == SkirmishAiRowType::None)
    );
}

#[test]
fn accepted_equal_capacity_map_does_not_rewrite_rows() {
    let maps = [
        test_map_entry_with_starts("first.mmx", 4),
        test_map_entry_with_starts("second.mmx", 4),
    ];
    let mut shell = controlled_country_shell();
    shell.opponents[2].row_type = SkirmishAiRowType::Normal;
    shell.opponents[2].enabled = true;
    shell.opponents[2].team = 2;

    assert!(accept_selected_map(&mut shell, &maps, 1));

    assert_eq!(shell.opponents[2].row_type, SkirmishAiRowType::Normal);
    assert_eq!(shell.opponents[2].team, 2);
}

#[test]
fn hidden_rows_are_excluded_from_combo_and_hover_input() {
    let maps = [test_map_entry_with_starts("two.mmx", 2)];
    let mut shell = controlled_country_shell();
    initialize_rows_for_selected_map(&mut shell, &maps);
    let layout = compute_layout(800, 600);
    let hidden_ai_type = layout.rows.ai_type_combos[1];

    assert!(!combo_enabled(&shell, &maps, SkirmishComboId::AiType(1)));
    assert_eq!(
        hovered_shell_control(&layout, &shell, &maps, hidden_ai_type.x, hidden_ai_type.y),
        None
    );
}

#[test]
fn negative_native_capacity_hides_every_ai_row_without_eight_player_fallback() {
    let mut map = test_map_entry_with_starts("negative.mmx", 0);
    map.player_capacity = -2;
    let maps = [map];
    let mut shell = controlled_country_shell();

    initialize_rows_for_selected_map(&mut shell, &maps);

    assert!(player_row_visible(&shell, &maps, 0));
    assert!(!player_row_visible(&shell, &maps, 1));
    assert!(
        shell
            .opponents
            .iter()
            .all(|opponent| opponent.row_type == SkirmishAiRowType::None)
    );
}

#[test]
fn ai_type_none_applies_inactive_combo_defaults() {
    let mut shell = controlled_country_shell();
    shell.opponents[0].row_type = SkirmishAiRowType::Hard;
    shell.opponents[0].enabled = true;
    shell.opponents[0].country_random = false;
    shell.opponents[0].country = LaunchCountry::Yuri;
    shell.opponents[0].color_index = 4;
    shell.opponents[0].color_claimed = true;
    shell.opponents[0].start_position = LaunchStartPosition::Position(5);
    shell.opponents[0].team = 1;

    apply_combo_selection_for_test(
        &mut shell,
        SkirmishComboId::AiType(0),
        SkirmishComboItem::AiType(SkirmishAiRowType::None),
    );

    assert_eq!(shell.opponents[0].row_type, SkirmishAiRowType::None);
    assert!(!shell.opponents[0].enabled);
    assert!(shell.opponents[0].country_random);
    assert_eq!(shell.opponents[0].country, LaunchCountry::Yuri);
    assert_eq!(shell.opponents[0].color_index, 4);
    assert!(!shell.opponents[0].color_claimed);
    assert_eq!(shell.opponents[0].start_position, LaunchStartPosition::Auto);
    assert_eq!(shell.opponents[0].team, 3);
}

#[test]
fn ai_type_none_uses_ffa_inactive_team_default() {
    let mut shell = SkirmishShellState {
        selected_mode: 2.into(),
        ..Default::default()
    };
    repair_teams_for_selected_mode(&mut shell, &stock_skirmish_modes());
    shell.opponents[0].row_type = SkirmishAiRowType::Hard;
    shell.opponents[0].enabled = true;
    shell.opponents[0].team = 1;

    apply_combo_selection_for_test(
        &mut shell,
        SkirmishComboId::AiType(0),
        SkirmishComboItem::AiType(SkirmishAiRowType::None),
    );

    assert_eq!(shell.opponents[0].team, -2);
}

#[test]
fn mode_refresh_reselects_native_local_and_ai_team_defaults() {
    let mut shell = SkirmishShellState {
        selected_mode: 9.into(),
        player_team: 1,
        ..Default::default()
    };
    shell.opponents[0].team = 2;

    repair_teams_for_selected_mode(&mut shell, &stock_skirmish_modes());

    assert_eq!(shell.player_team, 0);
    assert_eq!(shell.opponents[0].team, 3);

    shell.selected_mode = 2.into();
    shell.player_team = 2;
    repair_teams_for_selected_mode(&mut shell, &stock_skirmish_modes());

    assert_eq!(shell.player_team, -2);
    assert_eq!(shell.opponents[0].team, -2);
}

#[test]
fn ffa_mode_refresh_defaults_every_ai_team_to_none_and_disables_the_team_column() {
    let mut shell = SkirmishShellState {
        selected_mode: 2.into(),
        ..Default::default()
    };
    for opponent in &mut shell.opponents {
        opponent.row_type = SkirmishAiRowType::Easy;
        opponent.team = 1;
    }
    repair_teams_for_selected_mode(&mut shell, &stock_skirmish_modes());
    let maps = [test_map_entry("ffa.yrm")];

    assert!(shell.opponents.iter().all(|opponent| opponent.team == -2));
    // Free For All is AlliesAllowed=no, so the native refresh greys every team
    // control including the local row's, even though the rows are all active.
    assert!(!combo_enabled(&shell, &maps, SkirmishComboId::Team(0)));
    for row in 1..=shell.opponents.len() {
        assert!(
            !combo_enabled(&shell, &maps, SkirmishComboId::Team(row)),
            "team combo for row {row} must be disabled in Free For All"
        );
    }
    // Only the team column is gated on the mode; the sibling combos still track
    // row-active state.
    assert!(combo_enabled(&shell, &maps, SkirmishComboId::Side(0)));
    assert!(combo_enabled(&shell, &maps, SkirmishComboId::Side(1)));
    assert!(combo_enabled(&shell, &maps, SkirmishComboId::AiType(0)));
}

#[test]
fn battle_mode_enables_the_team_column_for_local_and_active_rows_only() {
    let mut shell = SkirmishShellState {
        selected_mode: 1.into(),
        ..Default::default()
    };
    shell.opponents[0].row_type = SkirmishAiRowType::Easy;
    shell.opponents[0].enabled = true;
    shell.opponents[1].row_type = SkirmishAiRowType::None;
    shell.opponents[1].enabled = false;
    repair_teams_for_selected_mode(&mut shell, &stock_skirmish_modes());
    let maps = [test_map_entry("battle.yrm")];

    // Battle is AlliesAllowed=yes: the local combo is live, and an AI row's
    // combo follows only whether that row is open.
    assert!(combo_enabled(&shell, &maps, SkirmishComboId::Team(0)));
    assert!(combo_enabled(&shell, &maps, SkirmishComboId::Team(1)));
    assert!(!combo_enabled(&shell, &maps, SkirmishComboId::Team(2)));
}

#[test]
fn disabled_team_combo_cannot_be_opened_or_reselected_in_free_for_all() {
    let layout = compute_layout(800, 600);
    let mut shell = SkirmishShellState {
        selected_mode: 2.into(),
        ..Default::default()
    };
    shell.opponents[0].row_type = SkirmishAiRowType::Easy;
    shell.opponents[0].enabled = true;
    repair_teams_for_selected_mode(&mut shell, &stock_skirmish_modes());
    let maps = [test_map_entry("ffa.yrm")];

    for row in [0usize, 1] {
        let rect = layout.rows.team_combos[row];
        assert!(
            combo_dropdown_rect(&shell, &layout, &maps, SkirmishComboId::Team(row)).is_none(),
            "disabled team combo for row {row} must not offer a dropdown"
        );
        // A click on the arrow zone of a greyed combo neither opens the
        // dropdown nor plays the open sound.
        assert_eq!(
            handle_option_mouse_down(&mut shell, &layout, &maps, rect.x + rect.w - 1, rect.y + 1),
            SkirmishShellAction::None
        );
        assert!(open_combo_dropdown(&shell).is_none());
        assert!(drain_sounds().is_empty());
    }

    // Both rows stay on None, so nothing can ally in a mode that forbids it.
    assert_eq!(shell.player_team, -2);
    assert_eq!(shell.opponents[0].team, -2);
}

#[test]
fn side_combo_exposes_random_country_and_verified_dropdown_cap() {
    let layout = compute_layout(800, 600);
    let shell = controlled_country_shell();
    let maps = [test_map_entry("map.mmx")];
    let items = combo_items(&shell, &maps, SkirmishComboId::Side(0));

    assert_eq!(
        items.first().copied(),
        Some(SkirmishComboItem::Country(SkirmishCountryChoice::Random))
    );
    assert_eq!(items.len(), LaunchCountry::ALL.len() + 1);

    let dropdown = combo_dropdown_rect(&shell, &layout, &maps, SkirmishComboId::Side(0)).unwrap();
    assert_eq!(dropdown.y, layout.rows.side_combos[0].y + COMBO_FACE_H + 1);
    assert_eq!(dropdown.h, 7 * COMBO_DROPDOWN_ROW_H);
    assert_eq!(
        combo_dropdown_visible_row_count(&shell, &maps, SkirmishComboId::Side(0)),
        7
    );
    let content =
        combo_dropdown_content_rect(&shell, &layout, &maps, SkirmishComboId::Side(0)).unwrap();
    let scrollbar =
        combo_dropdown_scrollbar_rect(&shell, &layout, &maps, SkirmishComboId::Side(0)).unwrap();
    assert_eq!(content.w, dropdown.w - COMBO_DROPDOWN_SCROLLBAR_W);
    assert_eq!(scrollbar.x, dropdown.x + content.w);
    assert_eq!(scrollbar.h, dropdown.h);
}

#[test]
fn dropdown_hover_uses_scrolled_rows_and_only_click_commits_the_choice() {
    let layout = compute_layout(800, 600);
    let mut shell = controlled_country_shell();
    let maps = [test_map_entry("map.mmx")];
    let id = SkirmishComboId::Side(0);
    let rect = combo_rect(&layout, &shell, id).unwrap();
    let saved = selected_combo_item(&shell, id);

    handle_option_mouse_down(&mut shell, &layout, &maps, rect.x + rect.w - 1, rect.y + 1);
    let scrollbar = combo_dropdown_scrollbar_rect(&shell, &layout, &maps, id).unwrap();
    handle_option_mouse_down(
        &mut shell,
        &layout,
        &maps,
        scrollbar.x + 1,
        scrollbar.y + scrollbar.h - 1,
    );
    handle_option_mouse_up(&mut shell);
    drain_sounds();
    assert_eq!(open_combo_dropdown(&shell).unwrap().top_index, 1);

    let content = combo_dropdown_content_rect(&shell, &layout, &maps, id).unwrap();
    let x = content.x + 1;
    let y = content.y + 2 * COMBO_DROPDOWN_ROW_H + 1;
    handle_option_mouse_move(&mut shell, &layout, &maps, x, y);
    assert_eq!(open_combo_dropdown(&shell).unwrap().hot_row, Some(3));
    assert_eq!(selected_combo_item(&shell, id), saved);
    assert!(drain_sounds().is_empty());

    // The scrollbar is popup chrome, not another selectable row.
    handle_option_mouse_move(&mut shell, &layout, &maps, scrollbar.x + 1, scrollbar.y + 1);
    assert_eq!(open_combo_dropdown(&shell).unwrap().hot_row, Some(3));
    assert_eq!(selected_combo_item(&shell, id), saved);

    let picked = combo_items(&shell, &maps, id)[3];
    handle_option_mouse_down(&mut shell, &layout, &maps, x, y);
    assert_eq!(selected_combo_item(&shell, id), Some(picked));
    assert!(open_combo_dropdown(&shell).is_none());
    assert_eq!(drain_sounds(), vec![PageCue::ComboClose],);
}

#[test]
fn dropdown_wheel_is_inert_and_content_click_uses_top_index() {
    let layout = compute_layout(800, 600);
    let mut shell = controlled_country_shell();
    let maps = [test_map_entry("map.mmx")];
    let rect = layout.rows.side_combos[0];

    handle_option_mouse_down(&mut shell, &layout, &maps, rect.x + rect.w - 1, rect.y + 1);
    assert_eq!(drain_sounds(), vec![PageCue::ComboOpen]);
    // No verified retail wheel-scroll: the wheel neither consumes the event
    // nor moves the open dropdown's top index.
    assert!(!handle_option_mouse_wheel(&mut shell, &maps, -1.0));
    assert_eq!(open_combo_dropdown(&shell).unwrap().top_index, 0);
    assert!(drain_sounds().is_empty());

    let content =
        combo_dropdown_content_rect(&shell, &layout, &maps, SkirmishComboId::Side(0)).unwrap();
    handle_option_mouse_down(&mut shell, &layout, &maps, content.x + 2, content.y + 1);

    assert_eq!(
        selected_combo_item(&shell, SkirmishComboId::Side(0)),
        combo_items(&shell, &maps, SkirmishComboId::Side(0))
            .first()
            .copied()
    );
    assert_eq!(open_combo_dropdown(&shell), None);
    assert_eq!(drain_sounds(), vec![PageCue::ComboClose]);
}

#[test]
fn dropdown_scrollbar_arrows_step_and_drag_clamp_top_index() {
    let layout = compute_layout(800, 600);
    let mut shell = controlled_country_shell();
    let maps = [test_map_entry("map.mmx")];
    let rect = layout.rows.side_combos[0];

    handle_option_mouse_down(&mut shell, &layout, &maps, rect.x + rect.w - 1, rect.y + 1);
    assert_eq!(drain_sounds(), vec![PageCue::ComboOpen]);
    let scrollbar =
        combo_dropdown_scrollbar_rect(&shell, &layout, &maps, SkirmishComboId::Side(0)).unwrap();
    handle_option_mouse_down(
        &mut shell,
        &layout,
        &maps,
        scrollbar.x + 1,
        scrollbar.y + scrollbar.h - 1,
    );
    assert_eq!(open_combo_dropdown(&shell).unwrap().top_index, 1);
    assert_eq!(
        dropdown_scroll_press(&shell),
        Some(DropdownScrollbarPressState {
            id: SkirmishComboId::Side(0),
            part: DropdownScrollbarPart::DownArrow,
        })
    );
    assert!(drain_sounds().is_empty());

    let thumb =
        combo_dropdown_scroll_thumb_rect(&shell, &layout, &maps, SkirmishComboId::Side(0)).unwrap();
    handle_option_mouse_down(&mut shell, &layout, &maps, thumb.x + 1, thumb.y + 1);
    assert_eq!(
        dropdown_scroll_drag(&shell),
        Some(DropdownScrollDragState {
            id: SkirmishComboId::Side(0),
        })
    );
    assert_eq!(
        dropdown_scroll_press(&shell),
        Some(DropdownScrollbarPressState {
            id: SkirmishComboId::Side(0),
            part: DropdownScrollbarPart::Thumb,
        })
    );
    assert!(drain_sounds().is_empty());
    // Native61D4AD captures without moving. The next mouse move uses
    //61C8B3's pointer-centered projection, even at the original grab point.
    assert_eq!(open_combo_dropdown(&shell).unwrap().top_index, 1);
    handle_option_mouse_move(&mut shell, &layout, &maps, thumb.x + 1, thumb.y + 1);
    assert_eq!(open_combo_dropdown(&shell).unwrap().top_index, 0);
    handle_option_mouse_move(
        &mut shell,
        &layout,
        &maps,
        thumb.x + 1,
        scrollbar.y + scrollbar.h,
    );
    assert_eq!(
        open_combo_dropdown(&shell).unwrap().top_index,
        combo_dropdown_max_top_index(&shell, &maps, SkirmishComboId::Side(0))
    );
    assert!(drain_sounds().is_empty());
    handle_option_mouse_up(&mut shell);
    assert_eq!(dropdown_scroll_drag(&shell), None);
    assert_eq!(dropdown_scroll_press(&shell), None);
    assert!(drain_sounds().is_empty());
}

#[test]
fn skirmish_side_dropdown_scrollbar_track_click_jumps_to_native_top_index() {
    let layout = compute_layout(800, 600);
    let mut shell = controlled_country_shell();
    let maps = [test_map_entry("map.mmx")];
    let rect = layout.rows.side_combos[0];

    handle_option_mouse_down(&mut shell, &layout, &maps, rect.x + rect.w - 1, rect.y + 1);
    drain_sounds();
    let scrollbar =
        combo_dropdown_scrollbar_rect(&shell, &layout, &maps, SkirmishComboId::Side(0)).unwrap();
    let max_top = combo_dropdown_max_top_index(&shell, &maps, SkirmishComboId::Side(0));
    let click_y = scrollbar.y + scrollbar.h - COMBO_DROPDOWN_SCROLLBAR_BUTTON_H - 2;
    let selected_before = selected_combo_item(&shell, SkirmishComboId::Side(0));
    let expected = combo_list(&shell, &layout, &maps, SkirmishComboId::Side(0))
        .unwrap()
        .popup
        .scroll_geometry()
        .top_at_pointer(click_y);

    handle_option_mouse_down(&mut shell, &layout, &maps, scrollbar.x + 1, click_y);

    assert!(expected > 1);
    assert!(expected <= max_top);
    assert_eq!(open_combo_dropdown(&shell).unwrap().top_index, expected);
    assert_eq!(
        selected_combo_item(&shell, SkirmishComboId::Side(0)),
        selected_before
    );
    assert_eq!(
        open_combo_dropdown(&shell).unwrap().id,
        SkirmishComboId::Side(0)
    );
    assert_eq!(
        dropdown_scroll_press(&shell),
        Some(DropdownScrollbarPressState {
            id: SkirmishComboId::Side(0),
            part: DropdownScrollbarPart::Track,
        })
    );
    assert!(drain_sounds().is_empty());
}

#[test]
fn combo_arrow_opens_dropdown_and_selects_color_row() {
    let layout = compute_layout(800, 600);
    let mut shell = controlled_country_shell();
    // Deactivate all AI rows so slot 0's filter sees no other claimants and
    // the dropdown maps row N → color N-1 as the test below assumes.
    for opponent in &mut shell.opponents {
        opponent.row_type = SkirmishAiRowType::None;
        opponent.color_claimed = false;
    }
    let maps = [test_map_entry("map.mmx")];
    let rect = layout.color_combos[0];

    handle_option_mouse_down(&mut shell, &layout, &maps, rect.x + rect.w - 1, rect.y + 1);
    assert_eq!(drain_sounds(), vec![PageCue::ComboOpen]);

    assert_eq!(
        open_combo_dropdown(&shell),
        Some(OpenComboDropdown {
            id: SkirmishComboId::Color(0),
            top_index: 0,
            hot_row: Some(1),
        })
    );

    let dropdown = combo_dropdown_rect(&shell, &layout, &maps, SkirmishComboId::Color(0)).unwrap();
    handle_option_mouse_down(
        &mut shell,
        &layout,
        &maps,
        dropdown.x + 2,
        dropdown.y + COMBO_DROPDOWN_ROW_H * 4 + 1,
    );

    assert_eq!(shell.player_color_index, 3);
    assert_eq!(open_combo_dropdown(&shell), None);
    assert_eq!(drain_sounds(), vec![PageCue::ComboClose]);
}

#[test]
fn skirmish_color_dropdown_normal_population_omits_initialized_row_8() {
    let mut shell = SkirmishShellState {
        player_color_index: 8,
        ..Default::default()
    };
    // Deactivate all AI rows so the filter sees no other claimants and the
    // dropdown matches the historical unfiltered set.
    for opponent in &mut shell.opponents {
        opponent.row_type = SkirmishAiRowType::None;
        opponent.color_claimed = false;
    }
    let maps = [test_map_entry("map.mmx")];

    let items = combo_items(&shell, &maps, SkirmishComboId::Color(0));

    assert_eq!(items.first(), Some(&SkirmishComboItem::ColorSentinel(-2)));
    assert_eq!(
        &items[1..],
        &[
            SkirmishComboItem::Color(0),
            SkirmishComboItem::Color(1),
            SkirmishComboItem::Color(2),
            SkirmishComboItem::Color(3),
            SkirmishComboItem::Color(4),
            SkirmishComboItem::Color(5),
            SkirmishComboItem::Color(6),
            SkirmishComboItem::Color(7),
        ]
    );
    assert!(!items.contains(&SkirmishComboItem::Color(8)));
    assert_eq!(
        selected_combo_item(&shell, SkirmishComboId::Color(0)),
        Some(SkirmishComboItem::Color(7))
    );
    assert_eq!(
        selected_combo_item_index(&shell, &maps, SkirmishComboId::Color(0)),
        Some(8)
    );
}

#[test]
fn collapsed_combo_face_click_plays_open_sound_without_opening() {
    let layout = compute_layout(800, 600);
    let mut shell = controlled_country_shell();
    let maps = [test_map_entry("map.mmx")];
    let rect = layout.rows.side_combos[0];

    // Click the left/text portion of the collapsed face (not the arrow zone).
    handle_option_mouse_down(&mut shell, &layout, &maps, rect.x + 2, rect.y + 1);

    assert_eq!(open_combo_dropdown(&shell), None);
    assert_eq!(drain_sounds(), vec![PageCue::ComboOpen]);

    // Click the rightmost arrow zone: open sound plays AND the dropdown opens.
    handle_option_mouse_down(&mut shell, &layout, &maps, rect.x + rect.w - 1, rect.y + 1);
    assert_eq!(
        open_combo_dropdown(&shell).map(|open| open.id),
        Some(SkirmishComboId::Side(0))
    );
    assert_eq!(drain_sounds(), vec![PageCue::ComboOpen]);
}

#[test]
fn switching_combos_closes_first_without_opening_second() {
    let layout = compute_layout(800, 600);
    let mut shell = controlled_country_shell();
    let maps = [test_map_entry("map.mmx")];
    let combo_a = layout.rows.side_combos[0];
    let combo_b = layout.rows.start_combos[0];

    handle_option_mouse_down(
        &mut shell,
        &layout,
        &maps,
        combo_a.x + combo_a.w - 1,
        combo_a.y + 1,
    );
    assert_eq!(
        open_combo_dropdown(&shell).map(|open| open.id),
        Some(SkirmishComboId::Side(0))
    );
    drain_sounds();

    // With combo A open, clicking combo B's arrow only closes A (captured popup
    // consumes the click); B does not open on this click.
    handle_option_mouse_down(
        &mut shell,
        &layout,
        &maps,
        combo_b.x + combo_b.w - 1,
        combo_b.y + 1,
    );
    assert_eq!(open_combo_dropdown(&shell), None);
    assert_eq!(drain_sounds(), vec![PageCue::ComboClose]);

    // A second click on B's arrow opens B with the open sound.
    handle_option_mouse_down(
        &mut shell,
        &layout,
        &maps,
        combo_b.x + combo_b.w - 1,
        combo_b.y + 1,
    );
    assert_eq!(
        open_combo_dropdown(&shell).map(|open| open.id),
        Some(SkirmishComboId::Start(0))
    );
    assert_eq!(drain_sounds(), vec![PageCue::ComboOpen]);
}

#[test]
fn start_dropdown_omits_starts_reserved_by_other_rows() {
    let mut shell = SkirmishShellState {
        player_start_position: LaunchStartPosition::Position(0),
        ..Default::default()
    };
    shell.opponents[0].start_position = LaunchStartPosition::Position(1);
    let maps = [test_map_entry_with_starts("map.mmx", 4)];

    let items = combo_items(&shell, &maps, SkirmishComboId::Start(2));

    assert!(items.contains(&SkirmishComboItem::Start(LaunchStartPosition::Auto)));
    assert!(!items.contains(&SkirmishComboItem::Start(LaunchStartPosition::Position(0))));
    assert!(!items.contains(&SkirmishComboItem::Start(LaunchStartPosition::Position(1))));
    assert!(items.contains(&SkirmishComboItem::Start(LaunchStartPosition::Position(2))));
    assert!(items.contains(&SkirmishComboItem::Start(LaunchStartPosition::Position(3))));
}

#[test]
fn ai_type_dropdown_updates_active_row_state() {
    let layout = compute_layout(800, 600);
    let mut shell = controlled_country_shell();
    let maps = [test_map_entry("map.mmx")];
    let rect = layout.rows.ai_type_combos[1];

    handle_option_mouse_down(&mut shell, &layout, &maps, rect.x + rect.w - 1, rect.y + 1);
    assert_eq!(drain_sounds(), vec![PageCue::ComboOpen]);
    let dropdown = combo_dropdown_rect(&shell, &layout, &maps, SkirmishComboId::AiType(1)).unwrap();
    handle_option_mouse_down(
        &mut shell,
        &layout,
        &maps,
        dropdown.x + 2,
        dropdown.y + COMBO_DROPDOWN_ROW_H * 2 + 1,
    );

    assert_eq!(shell.opponents[1].row_type, SkirmishAiRowType::Normal);
    assert!(shell.opponents[1].enabled);
    assert_eq!(shell.opponents[1].difficulty, AiDifficulty::Normal);
    assert_eq!(drain_sounds(), vec![PageCue::ComboClose]);
}

#[test]
fn inactive_ai_sibling_combo_does_not_open() {
    let layout = compute_layout(800, 600);
    let mut shell = controlled_country_shell();
    let maps = [test_map_entry("map.mmx")];
    let rect = layout.rows.side_combos[2];

    handle_option_mouse_down(&mut shell, &layout, &maps, rect.x + rect.w - 1, rect.y + 1);

    assert_eq!(open_combo_dropdown(&shell), None);
}

#[test]
fn color_default_state_each_row_excludes_other_claimed_colors() {
    // Default state: every active row's filter excludes the other 7 default
    // colors and includes its own + sentinel.
    let mut shell = controlled_country_shell();
    // Activate the seven retail AI rows so all 8 slots hold claims.
    for opponent in shell.opponents.iter_mut().take(SKIRMISH_AI_SLOT_COUNT) {
        opponent.row_type = SkirmishAiRowType::Easy;
        opponent.color_claimed = true;
    }
    let maps = [test_map_entry("map.mmx")];

    for row in 0..SKIRMISH_AI_SLOT_COUNT + 1 {
        let items = combo_items(&shell, &maps, SkirmishComboId::Color(row));
        // Sentinel + exactly one color visible: this row's own.
        assert_eq!(items.len(), 2, "row {row} should see sentinel + self only");
        assert_eq!(items[0], SkirmishComboItem::ColorSentinel(-2));
        let expected_color = if row == 0 {
            shell.player_color_index
        } else {
            shell.opponents[row - 1].color_index
        };
        assert_eq!(items[1], SkirmishComboItem::Color(expected_color));
    }
}

#[test]
fn color_selection_evicts_prior_claimant() {
    // Player picks color 5 while AI row 1 already claimed color 5. After
    // the selection, AI row 1 must no longer claim 5, even though its
    // cached color_index can remain. The dropdown filter HIDES color 5
    // from slot 0 (since slot 1 owns it), so the test drives
    // apply_combo_selection directly — same entry point the mouse handler
    // uses, just bypassing the row-index lookup.
    let mut shell = SkirmishShellState {
        player_color_index: 0,
        player_color_claimed: true,
        ..Default::default()
    };
    shell.opponents[0].row_type = SkirmishAiRowType::Easy;
    shell.opponents[0].color_index = 5;
    shell.opponents[0].color_claimed = true;

    apply_combo_selection_for_test(
        &mut shell,
        SkirmishComboId::Color(0),
        SkirmishComboItem::Color(5),
    );

    assert_eq!(shell.player_color_index, 5);
    assert!(shell.player_color_claimed);
    assert!(
        !shell.opponents[0].color_claimed,
        "AI row 1 must have its claim evicted when the player takes its color"
    );
    // Cached color_index stays — the evicted row keeps its prior color in
    // case the user later re-picks from the dropdown.
    assert_eq!(shell.opponents[0].color_index, 5);
}

#[test]
fn sentinel_release_makes_color_available_to_other_rows() {
    // AI row 1 claims color 3; AI row 1 selects sentinel; AI row 2 can now
    // see color 3 in its dropdown.
    let mut shell = SkirmishShellState {
        player_color_index: 0,
        player_color_claimed: true,
        ..Default::default()
    };
    shell.opponents[0].row_type = SkirmishAiRowType::Easy;
    shell.opponents[0].color_index = 3;
    shell.opponents[0].color_claimed = true;
    shell.opponents[1].row_type = SkirmishAiRowType::Easy;
    shell.opponents[1].color_index = 6;
    shell.opponents[1].color_claimed = true;
    let maps = [test_map_entry("map.mmx")];

    let before = combo_items(&shell, &maps, SkirmishComboId::Color(2));
    assert!(!before.contains(&SkirmishComboItem::Color(3)));

    apply_combo_selection_for_test(
        &mut shell,
        SkirmishComboId::Color(1),
        SkirmishComboItem::ColorSentinel(-2),
    );

    assert!(!shell.opponents[0].color_claimed);
    assert_eq!(shell.opponents[0].color_index, 3, "cached color preserved");
    let after = combo_items(&shell, &maps, SkirmishComboId::Color(2));
    assert!(after.contains(&SkirmishComboItem::Color(3)));
}

#[test]
fn ai_type_none_releases_color() {
    // AI row 1 (Easy, color 4) → None. color_claimed clears and AI row 2's
    // filter regains color 4.
    let mut shell = SkirmishShellState {
        player_color_index: 0,
        player_color_claimed: true,
        ..Default::default()
    };
    shell.opponents[0].row_type = SkirmishAiRowType::Easy;
    shell.opponents[0].color_index = 4;
    shell.opponents[0].color_claimed = true;
    shell.opponents[1].row_type = SkirmishAiRowType::Easy;
    shell.opponents[1].color_index = 7;
    shell.opponents[1].color_claimed = true;
    let maps = [test_map_entry("map.mmx")];

    let before = combo_items(&shell, &maps, SkirmishComboId::Color(2));
    assert!(!before.contains(&SkirmishComboItem::Color(4)));

    apply_combo_selection_for_test(
        &mut shell,
        SkirmishComboId::AiType(0),
        SkirmishComboItem::AiType(SkirmishAiRowType::None),
    );

    assert!(!shell.opponents[0].color_claimed);
    let after = combo_items(&shell, &maps, SkirmishComboId::Color(2));
    assert!(after.contains(&SkirmishComboItem::Color(4)));
}

#[test]
fn random_color_remains_the_selected_visible_sentinel() {
    let mut shell = SkirmishShellState {
        player_color_index: 3,
        player_color_claimed: false,
        ..Default::default()
    };
    shell.opponents[0].color_index = 6;
    shell.opponents[0].color_claimed = false;
    let maps = [test_map_entry("map.mmx")];

    assert_eq!(
        selected_combo_item(&shell, SkirmishComboId::Color(0)),
        Some(SkirmishComboItem::ColorSentinel(-2))
    );
    assert_eq!(
        selected_combo_item(&shell, SkirmishComboId::Color(1)),
        Some(SkirmishComboItem::ColorSentinel(-2))
    );
    assert_eq!(
        selected_combo_item_index(&shell, &maps, SkirmishComboId::Color(0)),
        Some(0)
    );
}

#[test]
fn launch_session_carries_random_color_marker_and_cached_placeholder() {
    // The shell retains its cached concrete index behind the visible sentinel;
    // the launch copy carries both that placeholder and the raw Random marker.
    let mut shell = SkirmishShellState {
        player_color_index: 3,
        player_color_claimed: false,
        ..Default::default()
    };
    shell.opponents[0].row_type = SkirmishAiRowType::Easy;
    shell.opponents[0].color_index = 6;
    shell.opponents[0].color_claimed = false;
    let maps = [test_map_entry("map.mmx")];
    let modes = stock_skirmish_modes();

    let session = launch_session(&shell, &maps, &modes, false).expect("session");

    assert_eq!(session.local_slot().color_index, 3);
    assert!(session.local_slot().color_random);
    assert_eq!(session.opponents[0].color_index, 6);
    assert!(session.opponents[0].color_random);
}

#[test]
fn all_colors_claimed_activation_leaves_row_without_claim() {
    // Defensive Ledger #11. Claim all 8 colors across 8 active rows,
    // deactivate one, give its color to another slot, reactivate it.
    // Activating must NOT re-grab a color or steal another row's.
    let mut shell = SkirmishShellState {
        player_color_index: 0,
        player_color_claimed: true,
        ..Default::default()
    };
    for (idx, opponent) in shell.opponents.iter_mut().enumerate() {
        opponent.row_type = SkirmishAiRowType::Easy;
        opponent.color_index = idx + 1; // colors 1..7
        opponent.color_claimed = true;
    }

    // Deactivate AI row 1 (slot index 0) — its color 1 is released.
    apply_combo_selection_for_test(
        &mut shell,
        SkirmishComboId::AiType(0),
        SkirmishComboItem::AiType(SkirmishAiRowType::None),
    );
    // Another slot grabs color 1 before AI row 1 reactivates.
    apply_combo_selection_for_test(
        &mut shell,
        SkirmishComboId::Color(2),
        SkirmishComboItem::Color(1),
    );
    // Reactivate AI row 1.
    apply_combo_selection_for_test(
        &mut shell,
        SkirmishComboId::AiType(0),
        SkirmishComboItem::AiType(SkirmishAiRowType::Easy),
    );

    assert_eq!(shell.opponents[0].row_type, SkirmishAiRowType::Easy);
    assert!(
        !shell.opponents[0].color_claimed,
        "reactivation must not silently re-grab a color another row took"
    );
    assert!(
        shell.opponents[1].color_claimed && shell.opponents[1].color_index == 1,
        "the other row's claim on color 1 must be preserved"
    );
}

/// The help table lookup `0x006040B0` executed for `dialog`'s `control`
/// (`tools/storage_oracle/shell_help_keys.py`).
fn native_help_key(dialog: u64, control: u64) -> Option<String> {
    let fixture: serde_json::Value = serde_json::from_str(crate::test_fixture::text(
        "tools/storage_oracle/shell_help_keys.json",
    ))
    .unwrap();
    let case = fixture["cases"]
        .as_array()
        .unwrap()
        .iter()
        .find(|case| case["dialog_id"] == dialog && case["control_id"] == control)
        .unwrap_or_else(|| panic!("no help case for {dialog:#x}/{control:#x}"));
    case["help"].as_str().map(str::to_owned)
}

#[test]
fn choose_map_help_keys_match_the_native_table() {
    for (target, id) in [
        (ChooseMapHoverTarget::ModeList0x6eb, 0x6EB),
        (ChooseMapHoverTarget::MapList0x553, 0x553),
        (ChooseMapHoverTarget::Preview0x468, 0x468),
        (ChooseMapHoverTarget::StatusHelp0x695, 0x695),
        (
            ChooseMapHoverTarget::Button(ChooseMapModalButton::UseMap0x6c5),
            0x6C5,
        ),
        (
            ChooseMapHoverTarget::Button(ChooseMapModalButton::CreateRandomMap0x583),
            0x583,
        ),
        (
            ChooseMapHoverTarget::Button(ChooseMapModalButton::Cancel0x5c0),
            0x5C0,
        ),
    ] {
        assert_eq!(
            status_help_key_for_choose_map_hover(target).map(str::to_owned),
            native_help_key(0x6B, id),
            "{id:#x}"
        );
    }
}

#[test]
fn ares_country_catalog_sorts_hides_and_exposes_flag_and_status() {
    use crate::rules::ini_parser::IniFile;
    let _ares = crate::rules::ares_switch::read_ares_way(true);
    let ini = IniFile::from_str(
        "[Countries]\n0=Low\n1=High\n2=Hidden\n3=Custom\n\
         [Low]\nMultiplay=yes\nUIName=NAME:Low\nListIndex=10\n\
         [High]\nMultiplay=yes\nUIName=NAME:High\nListIndex=1\n\
         [Hidden]\nMultiplay=yes\nUIName=NAME:Hidden\nListIndex=-1\n\
         [Custom]\nMultiplay=yes\nUIName=NAME:Custom\nListIndex=5\n\
         File.Flag=CustomFlag.PCX\nMenuText.Status=STT:Custom\n",
    );
    let processed = crate::rules::native_processing::RulesLayerStack::new(ini)
        .process()
        .expect("country catalog rules");
    let rules =
        crate::rules::ruleset::RuleSet::from_processed_rules(&processed).expect("country catalog");
    let expected = vec![
        SkirmishComboItem::Country(SkirmishCountryChoice::Random),
        SkirmishComboItem::Country(SkirmishCountryChoice::Country(
            LaunchCountry::from_country_index(1),
        )),
        SkirmishComboItem::Country(SkirmishCountryChoice::Country(
            LaunchCountry::from_country_index(3),
        )),
        SkirmishComboItem::Country(SkirmishCountryChoice::Country(
            LaunchCountry::from_country_index(0),
        )),
    ];
    assert_eq!(country_choices(&rules), expected);
    let mut shell = SkirmishShellState::default();
    shell.refresh_country_catalog(&rules);
    assert_eq!(
        shell
            .country_catalog
            .flag_for_choice(false, LaunchCountry::from_country_index(3)),
        Some("customflag.pcx")
    );
    assert_eq!(
        shell
            .country_catalog
            .status_key_for_choice(SkirmishCountryChoice::Country(
                LaunchCountry::from_country_index(3)
            )),
        Some("STT:Custom")
    );
    assert_eq!(
        status_help_key_for_hover_with_catalog(
            SkirmishHoverTarget::ComboItem {
                id: SkirmishComboId::Side(0),
                item: SkirmishComboItem::Country(SkirmishCountryChoice::Country(
                    LaunchCountry::from_country_index(3)
                )),
            },
            Some(&shell.country_catalog),
        ),
        Some("STT:Custom")
    );
    assert_eq!(
        status_help_key_for_hover_with_catalog(
            SkirmishHoverTarget::ComboItem {
                id: SkirmishComboId::Side(0),
                item: SkirmishComboItem::Country(SkirmishCountryChoice::Random),
            },
            Some(&shell.country_catalog),
        ),
        Some("STT:PlayerSideRandom")
    );
}

#[test]
fn quick_teams_and_seat_choices_share_the_map_limit() {
    use crate::ui::team_tools::TeamPreset;

    for (starts, has_team_e) in [(8, false), (9, true)] {
        let maps = [test_map_entry_with_starts("teams.map", starts)];
        let mut shell = controlled_country_shell();
        initialize_rows_for_selected_map(&mut shell, &maps);
        for row in 0..5 {
            apply_combo_selection_for_test(
                &mut shell,
                SkirmishComboId::AiType(row),
                SkirmishComboItem::AiType(SkirmishAiRowType::Easy),
            );
        }
        assert_eq!(
            team_items(&shell, &maps).contains(&SkirmishComboItem::Team(4)),
            has_team_e
        );
        assert_eq!(
            apply_team_preset(&mut shell, &maps, TeamPreset::AiTeams(5)),
            has_team_e
        );
        if has_team_e {
            assert_eq!(shell.opponents()[4].team, 4);
        }
    }
}

/// Quick Team Setup's Skirmish-only start action fills the working computer
/// rows in their own order, around the player's pick, and leaves the player
/// row itself alone.
#[test]
fn ordered_computer_starts_skip_the_players_start() {
    let maps = [test_map_entry_with_starts("ordered.map", 5)];
    let mut shell = controlled_country_shell();
    initialize_rows_for_selected_map(&mut shell, &maps);
    for row in 0..4 {
        apply_combo_selection_for_test(
            &mut shell,
            SkirmishComboId::AiType(row),
            SkirmishComboItem::AiType(SkirmishAiRowType::Hard),
        );
    }
    apply_combo_selection_for_test(
        &mut shell,
        SkirmishComboId::Start(0),
        SkirmishComboItem::Start(LaunchStartPosition::Position(0)),
    );

    assert!(fill_computer_starts(&mut shell, &maps));
    assert_eq!(
        shell.player_start_position(),
        LaunchStartPosition::Position(0)
    );
    assert_eq!(
        shell
            .opponents()
            .iter()
            .take(4)
            .map(|opponent| opponent.start_position)
            .collect::<Vec<_>>(),
        (1u8..=4)
            .map(LaunchStartPosition::Position)
            .collect::<Vec<_>>()
    );

    // The player's new pick is still the one left alone; the computers take
    // the free starts in order, around it.
    apply_combo_selection_for_test(
        &mut shell,
        SkirmishComboId::Start(0),
        SkirmishComboItem::Start(LaunchStartPosition::Position(2)),
    );
    assert!(fill_computer_starts(&mut shell, &maps));
    assert_eq!(
        shell.player_start_position(),
        LaunchStartPosition::Position(2)
    );
    assert_eq!(
        shell
            .opponents()
            .iter()
            .take(4)
            .map(|opponent| opponent.start_position)
            .collect::<Vec<_>>(),
        vec![
            LaunchStartPosition::Position(0),
            LaunchStartPosition::Position(1),
            LaunchStartPosition::Position(3),
            LaunchStartPosition::Position(4),
        ]
    );
}

/// A computer row that is not playing neither takes a start nor moves its
/// own.
#[test]
fn ordered_computer_starts_leave_closed_rows_alone() {
    let maps = [test_map_entry_with_starts("ordered-gap.map", 5)];
    let mut shell = controlled_country_shell();
    initialize_rows_for_selected_map(&mut shell, &maps);
    for row in 0..4 {
        apply_combo_selection_for_test(
            &mut shell,
            SkirmishComboId::AiType(row),
            SkirmishComboItem::AiType(SkirmishAiRowType::None),
        );
    }
    for row in [0, 2] {
        apply_combo_selection_for_test(
            &mut shell,
            SkirmishComboId::AiType(row),
            SkirmishComboItem::AiType(SkirmishAiRowType::Hard),
        );
    }
    apply_combo_selection_for_test(
        &mut shell,
        SkirmishComboId::Start(0),
        SkirmishComboItem::Start(LaunchStartPosition::Position(0)),
    );

    assert!(fill_computer_starts(&mut shell, &maps));
    let opponents = shell.opponents();
    assert_eq!(
        opponents[0].start_position,
        LaunchStartPosition::Position(1)
    );
    assert_eq!(opponents[1].start_position, LaunchStartPosition::Auto);
    assert_eq!(
        opponents[2].start_position,
        LaunchStartPosition::Position(2)
    );
}

#[test]
fn ordered_computer_starts_use_the_start_list_even_without_waypoint_zero() {
    use LaunchStartPosition::{Auto, Position};

    let map = SkirmishScenarioRecord::concrete_from_ini(
        0,
        SkirmishScenarioSource::Synthetic,
        "sparse.map",
        &IniFile::from_str("[Waypoints]\n1=100100\n2=120120\n"),
    );
    let maps = [map.to_map_menu_entry()];
    let mut shell = controlled_country_shell();
    initialize_rows_for_selected_map(&mut shell, &maps);
    let choices = combo_items(&shell, &maps, SkirmishComboId::Start(1));
    assert!(choices.contains(&SkirmishComboItem::Start(Position(0))));
    assert!(fill_computer_starts(&mut shell, &maps));
    assert_eq!(shell.player_start_position(), Auto);
    assert_eq!(shell.opponents()[0].start_position, Position(0));
}

#[test]
fn ordered_computer_starts_release_the_observers_saved_pick() {
    use LaunchStartPosition::{Auto, Position};

    let maps = [test_map_entry_with_starts("watch.map", 2)];
    let mut shell = controlled_country_shell();
    initialize_rows_for_selected_map(&mut shell, &maps);
    shell.set_player_start_position(Position(0));
    apply_combo_selection_for_test(
        &mut shell,
        SkirmishComboId::Side(0),
        SkirmishComboItem::Country(SkirmishCountryChoice::Observer),
    );
    apply_combo_selection_for_test(
        &mut shell,
        SkirmishComboId::AiType(1),
        SkirmishComboItem::AiType(SkirmishAiRowType::Hard),
    );
    assert!(fill_computer_starts(&mut shell, &maps));
    assert_eq!(shell.player_start_position(), Position(0));
    let session = launch_session(&shell, &maps, &stock_skirmish_modes(), false).unwrap();
    assert_eq!(session.local_slot().start_position, Auto);
    assert_eq!(session.opponents[0].start_position, Position(0));
    assert_eq!(session.opponents[1].start_position, Position(1));
}

#[test]
fn ordered_computer_starts_reach_all_119_opponents_at_launch() {
    use crate::skirmish_launch::{AiDifficulty, LaunchStartPosition::Position};
    use crate::ui::team_tools::{SeatAction, TeamPreset};

    let maps = [test_map_entry_with_starts("wide.map", 120)];
    let mut shell = controlled_country_shell();
    initialize_rows_for_selected_map(&mut shell, &maps);
    shell.set_player_start_position(Position(0));
    apply_seat_action(&mut shell, &maps, SeatAction::FillAi(None), || {
        AiDifficulty::Hard
    });
    assert!(apply_team_preset(&mut shell, &maps, TeamPreset::AiTeams(3)));
    let modes = stock_skirmish_modes();
    let before = launch_session(&shell, &maps, &modes, false).unwrap();
    assert!(fill_computer_starts(&mut shell, &maps));
    let after = launch_session(&shell, &maps, &modes, false).unwrap();
    assert_eq!(after.local_slot().start_position, Position(0));
    assert_eq!(after.opponents.len(), 119);
    for (index, ai) in after.opponents.iter().enumerate() {
        assert_eq!(ai.start_position, Position((index + 1) as u8));
        assert_eq!(ai.team, before.opponents[index].team);
    }
}

/// The new action sits next to Team Starts, and says why it cannot run when
/// there is no computer to fill.
#[test]
fn quick_team_setup_offers_ordered_computer_starts_next_to_team_starts() {
    use crate::ui::team_tools::{TeamTool, ToolRefusal};

    let maps = [test_map_entry_with_starts("ordered-menu.map", 4)];
    let mut shell = controlled_country_shell();
    initialize_rows_for_selected_map(&mut shell, &maps);
    let items = combo_items(&shell, &maps, SkirmishComboId::TeamMenu);
    let starts = items
        .iter()
        .position(|item| {
            *item
                == SkirmishComboItem::TeamTool {
                    tool: TeamTool::Starts,
                    refusal: None,
                }
        })
        .expect("Team Starts is offered");
    let ordered = items
        .iter()
        .position(|item| {
            *item
                == SkirmishComboItem::TeamTool {
                    tool: TeamTool::AiStartsInOrder,
                    refusal: None,
                }
        })
        .expect("Assign AI starts in order is offered beside Team Starts");
    assert_eq!(ordered, starts + 1);

    for row in 0..3 {
        apply_combo_selection_for_test(
            &mut shell,
            SkirmishComboId::AiType(row),
            SkirmishComboItem::AiType(SkirmishAiRowType::None),
        );
    }
    let items = combo_items(&shell, &maps, SkirmishComboId::TeamMenu);
    assert!(items.contains(&SkirmishComboItem::TeamTool {
        tool: TeamTool::AiStartsInOrder,
        refusal: Some(ToolRefusal::NoAi),
    }));
    assert!(!fill_computer_starts(&mut shell, &maps));
}

#[test]
fn vera_seat_can_share_a_team_with_brutal_and_load_back_into_skirmish() {
    use crate::skirmish_launch::AiDifficulty;
    let maps = [test_map_entry_with_starts("four.map", 4)];
    let modes = stock_skirmish_modes();
    let mut shell = controlled_country_shell();
    repair_teams_for_selected_mode(&mut shell, &modes);
    initialize_rows_for_selected_map(&mut shell, &maps);
    let kinds = [
        SkirmishAiRowType::None,
        SkirmishAiRowType::Easy,
        SkirmishAiRowType::Normal,
        SkirmishAiRowType::Hard,
        SkirmishAiRowType::Vera,
    ];
    let choices = combo_items(&shell, &maps, SkirmishComboId::AiType(0));
    assert!(choices.starts_with(&kinds.map(SkirmishComboItem::AiType)));
    assert_eq!(SkirmishAiRowType::Vera.label().1, "VERA AI");
    for (row, kind) in [SkirmishAiRowType::Hard, SkirmishAiRowType::Vera]
        .into_iter()
        .enumerate()
    {
        apply_combo_selection_for_test(
            &mut shell,
            SkirmishComboId::AiType(row),
            SkirmishComboItem::AiType(kind),
        );
        apply_combo_selection_for_test(
            &mut shell,
            SkirmishComboId::Team(row + 1),
            SkirmishComboItem::Team(1),
        );
    }
    let saved = SkirmishSavedSetup::capture(&shell, &maps);
    apply_combo_selection_for_test(
        &mut shell,
        SkirmishComboId::AiType(1),
        SkirmishComboItem::AiType(SkirmishAiRowType::Easy),
    );
    saved.apply(&mut shell, &maps);
    let session = launch_session(&shell, &maps, &modes, false).unwrap();
    assert_eq!(session.opponents[0].difficulty, AiDifficulty::Hard);
    assert_eq!(session.opponents[1].difficulty, AiDifficulty::Vera);
    assert_eq!(
        session.opponents[1].team,
        crate::skirmish_launch::LaunchTeam::Team(1)
    );
    assert_eq!(session.opponents[0].team, session.opponents[1].team);
}

/// VERA's last setup goes back on the page as it was kept, clearing the
/// page's own claims first; a saved choice the page does not offer leaves
/// Random.
#[test]
fn saved_setup_loads_back_through_the_combo_rules() {
    use SkirmishComboId as Id;
    use SkirmishComboItem as Item;
    let maps = [test_map_entry_with_starts("four.map", 4)];
    let country = |index| {
        Item::Country(SkirmishCountryChoice::Country(
            LaunchCountry::from_country_index(index),
        ))
    };
    let page = || {
        let mut shell = controlled_country_shell();
        initialize_rows_for_selected_map(&mut shell, &maps);
        shell
    };
    let mut shell = page();
    for (id, item) in [
        (Id::Side(0), country(6)),
        (Id::Color(0), Item::Color(2)),
        (Id::Start(0), Item::Start(LaunchStartPosition::Position(3))),
        (Id::Team(0), Item::Team(1)),
        (Id::AiType(0), Item::AiType(SkirmishAiRowType::Hard)),
        (Id::Side(1), country(2)),
        (Id::Color(1), Item::Color(5)),
        (Id::Start(1), Item::Start(LaunchStartPosition::Position(0))),
        (Id::Team(1), Item::Team(0)),
        (Id::AiType(1), Item::AiType(SkirmishAiRowType::Normal)),
        (Id::Side(2), country(8)),
        (Id::Team(2), Item::Team(1)),
    ] {
        apply_combo_selection_for_test(&mut shell, id, item);
    }
    shell.game_speed = 2;
    shell.starting_credits = 7500;
    shell.short_game = false;
    shell.crates = false;
    let saved = SkirmishSavedSetup::capture(&shell, &maps);
    assert_eq!(saved.computers.len(), 3, "a four-start map shows three");

    // The page to load on gives the player's saved colour and start to a
    // third computer row.
    let mut loaded = page();
    for (id, item) in [
        (Id::AiType(2), Item::AiType(SkirmishAiRowType::Easy)),
        (Id::Color(3), Item::Color(2)),
        (Id::Start(3), Item::Start(LaunchStartPosition::Position(3))),
    ] {
        apply_combo_selection_for_test(&mut loaded, id, item);
    }
    loaded.game_speed = 5;
    saved.apply(&mut loaded, &maps);
    assert_eq!(SkirmishSavedSetup::capture(&loaded, &maps), saved);

    // Row 2's list lacks the colour row 1 took and any start past the map's
    // four.
    let mut clash = saved.clone();
    clash.computers[1].seat.color = Some(5);
    clash.computers[1].seat.start = LaunchStartPosition::Position(4);
    clash.apply(&mut loaded, &maps);
    let shown = SkirmishSavedSetup::capture(&loaded, &maps);
    assert_eq!(shown.computers[0].seat.color, Some(5));
    assert_eq!(shown.computers[1].seat.color, None);
    assert_eq!(shown.computers[1].seat.start, LaunchStartPosition::Auto);
}

/// Keeping a setup and putting it back reach every computer row the map
/// seats, not only the rows VERA's scrollbar shows.
#[test]
fn saved_setup_keeps_computer_rows_scrolled_out_of_view() {
    let maps = [test_map_entry_with_starts("thirty.mmx", 30)];
    let page = || {
        let mut shell = controlled_country_shell();
        initialize_rows_for_selected_map(&mut shell, &maps);
        shell
    };
    // Player thirty takes the last start while the page shows rows 1-7.
    let mut shell = page();
    apply_combo_selection_for_test(
        &mut shell,
        SkirmishComboId::AiType(28),
        SkirmishComboItem::AiType(SkirmishAiRowType::Hard),
    );
    apply_combo_selection_for_test(
        &mut shell,
        SkirmishComboId::Start(29),
        SkirmishComboItem::Start(LaunchStartPosition::Position(29)),
    );
    assert!(!player_row_visible(&shell, &maps, 29));
    let saved = SkirmishSavedSetup::capture(&shell, &maps);
    assert_eq!(saved.computers.len(), 29);

    let mut loaded = page();
    saved.apply(&mut loaded, &maps);
    assert_eq!(loaded.opponents[28].row_type, SkirmishAiRowType::Hard);
    assert_eq!(SkirmishSavedSetup::capture(&loaded, &maps), saved);
}

/// RA2 Mode's lobby seats its computers on no team (game.exe's lobby has no
/// Team lists, VERA's adds them), where Yuri's Revenge's Battle puts them on
/// Team D (`0x005D5DD0`).
#[test]
fn ra2_mode_computers_start_on_no_team() {
    let modes = stock_skirmish_modes();
    for (ra2, team) in [(false, 3), (true, -2)] {
        crate::util::ra2_launch::set_override(ra2);
        let mut state = SkirmishShellState::default();
        let fresh = state.opponents.iter().all(|opponent| opponent.team == team);
        repair_teams_for_selected_mode(&mut state, &modes);
        crate::util::ra2_launch::clear_override();
        assert!(state.selected_mode_allies_allowed);
        assert!(fresh, "fresh rows, RA2 Mode {ra2}");
        assert!(
            state.opponents.iter().all(|opponent| opponent.team == team),
            "RA2 Mode {ra2}"
        );
    }
}

/// VERA's Observer, the last item of the player's own Side list: the player
/// watches, so a two-start map seats two computers, which leave the team the
/// mode gives them against the player. Start asks for two computer players
/// or more, not all on one team, whatever `SoloSkirmish` admits, and packs
/// the player as an observer with no start; playing again closes the
/// computer row the map has no start for.
#[test]
fn observer_watches_two_computers_on_a_two_start_map() {
    use crate::skirmish_launch::{LaunchTeam, LaunchValidationError};
    use SkirmishComboId as Id;
    use SkirmishComboItem as Item;
    let maps = [test_map_entry_with_starts("duel.map", 2)];
    let modes = stock_skirmish_modes();
    let mut shell = controlled_country_shell();
    repair_teams_for_selected_mode(&mut shell, &modes);
    initialize_rows_for_selected_map(&mut shell, &maps);
    let observer = Item::Country(SkirmishCountryChoice::Observer);
    assert!(combo_items(&shell, &maps, Id::Side(0)).contains(&observer));
    assert!(!combo_items(&shell, &maps, Id::Side(1)).contains(&observer));
    assert_eq!(selected_player_rows(&shell, &maps), 2);
    assert_eq!(
        shell.opponents[0].team, 3,
        "Battle's computers start on Team D"
    );

    apply_combo_selection_for_test(&mut shell, Id::Side(0), observer);
    assert_eq!(selected_combo_item(&shell, Id::Side(0)), Some(observer));
    assert_eq!(selected_player_rows(&shell, &maps), 3);
    assert!(player_row_visible(&shell, &maps, 2));
    assert!(!combo_open(&shell, Id::Color(0)));
    assert!(!combo_open(&shell, Id::Start(0)));
    assert!(!combo_open(&shell, Id::Team(0)));
    assert_eq!(shell.opponents[0].team, -2);
    assert!(matches!(
        launch_session(&shell, &maps, &modes, true),
        Err(LaunchValidationError::NoEnabledOpponent)
    ));

    apply_combo_selection_for_test(
        &mut shell,
        Id::AiType(1),
        Item::AiType(SkirmishAiRowType::Hard),
    );
    assert_eq!(shell.opponents[1].team, -2, "a row added while watching");
    let session = launch_session(&shell, &maps, &modes, false).expect("two computers");
    assert!(session.local_player().is_observer());
    assert_eq!(
        session.local_slot().start_position,
        LaunchStartPosition::Auto
    );
    assert_eq!(session.opponents.len(), 2);

    for row in [1, 2] {
        apply_combo_selection_for_test(&mut shell, Id::Team(row), Item::Team(0));
    }
    assert!(matches!(
        launch_session(&shell, &maps, &modes, true),
        Err(LaunchValidationError::SameExplicitTeam { team: 0 })
    ));
    assert_eq!(session.local_slot().team, LaunchTeam::None);

    // Playing again: the second computer row has no start on this map.
    apply_combo_selection_for_test(
        &mut shell,
        Id::Side(0),
        Item::Country(SkirmishCountryChoice::Random),
    );
    fit_rows_to_selected_map(&mut shell, &maps);
    assert!(!shell.player_observer);
    assert_eq!(selected_player_rows(&shell, &maps), 2);
    assert!(!shell.opponents[1].is_active());
    assert!(combo_open(&shell, Id::Color(0)));
}

/// The last setup keeps that the player watched, the extra computer row the
/// map gave them, and the colour, start and team the player plays with
/// again, though the page shows none of those three while they watch.
#[test]
fn saved_setup_brings_observer_back_with_the_players_own_picks() {
    use SkirmishComboId as Id;
    use SkirmishComboItem as Item;
    let maps = [test_map_entry_with_starts("duel.map", 2)];
    let modes = stock_skirmish_modes();
    let page = || {
        let mut shell = controlled_country_shell();
        repair_teams_for_selected_mode(&mut shell, &modes);
        initialize_rows_for_selected_map(&mut shell, &maps);
        shell
    };
    let observer = Item::Country(SkirmishCountryChoice::Observer);
    let mut shell = page();
    for (id, item) in [
        (Id::Color(0), Item::Color(2)),
        (Id::Side(0), observer),
        (Id::AiType(1), Item::AiType(SkirmishAiRowType::Hard)),
    ] {
        apply_combo_selection_for_test(&mut shell, id, item);
    }
    let saved = SkirmishSavedSetup::capture(&shell, &maps);
    assert_eq!(saved.player.country, SkirmishCountryChoice::Observer);
    assert_eq!(saved.player.color, Some(2));
    assert_eq!(saved.computers.len(), 2);

    let mut loaded = page();
    saved.apply(&mut loaded, &maps);
    assert!(loaded.player_observer);
    assert!(loaded.opponents[1].is_active());
    assert_eq!(SkirmishSavedSetup::capture(&loaded, &maps), saved);
    // Loading it again over the watching page changes nothing.
    saved.apply(&mut loaded, &maps);
    assert_eq!(SkirmishSavedSetup::capture(&loaded, &maps), saved);

    apply_combo_selection_for_test(
        &mut loaded,
        Id::Side(0),
        Item::Country(SkirmishCountryChoice::Random),
    );
    assert_eq!(
        selected_combo_item(&loaded, Id::Color(0)),
        Some(Item::Color(2))
    );
}

/// The user's colour list, through the page's own widgets: the face's
/// press opens it, and the shell wheel (`ui::shell::page::wheel_popup`,
/// which the app gives every page's open list first) moves its rows three
/// a notch within them. The computer rows under it stay, the pick stays,
/// and a closed list takes no wheel.
#[test]
fn the_wheel_scrolls_the_open_colour_list_and_leaves_a_closed_one_alone() {
    use crate::ui::shell::page::wheel_popup;
    use crate::ui::skirmish_shell::page::{self, Pointer, SkirmishLabels};
    let mut shell = SkirmishShellState::default();
    shell.lobby_colors = crate::rules::skirmish_colors::SkirmishColorMode::with_extra_entries(
        &(16..38).collect::<Vec<u8>>(),
    );
    let layout = super::super::layout::compute_layout(800, 600);
    let labels = SkirmishLabels::default();
    let mut controller = crate::ui::shell::controller::DialogController::default();
    let face = layout.color_combos[0];
    let (x, y) = (face.x + 5, face.y + 5);
    let picked = selected_combo_item(&shell, SkirmishComboId::Color(0));
    let first_opponent = shell.first_opponent();
    page::pointer(
        &mut controller,
        &mut shell,
        &layout,
        &[],
        &labels,
        Pointer::Move,
        x,
        y,
    );
    assert!(!wheel_popup(controller.gui_mut(), -1.0, x, y, 0), "closed");
    for at in [Pointer::Down, Pointer::Up] {
        page::pointer(&mut controller, &mut shell, &layout, &[], &labels, at, x, y);
    }
    let node = controller.gui().popup().expect("the colour list is open");
    let first = |controller: &crate::ui::shell::controller::DialogController| {
        controller.gui().combo_drop_down(node).expect("open").popup
    };
    let list = first(&controller);
    assert!(list.total > list.visible_rows, "the list scrolls");
    let (lx, ly) = (list.rect.x + 5, list.rect.y + 5);
    assert!(wheel_popup(controller.gui_mut(), -1.0, lx, ly, 0));
    assert_eq!(first(&controller).first, 3);
    assert!(wheel_popup(controller.gui_mut(), -100.0, lx, ly, 0));
    assert_eq!(first(&controller).first, list.total - list.visible_rows);
    assert!(!page::wheel(
        &mut controller,
        &mut shell,
        &layout,
        &[],
        &labels,
        -1.0
    ));
    assert_eq!(shell.first_opponent(), first_opponent);
    assert_eq!(controller.gui().popup(), Some(node), "still open");
    assert_eq!(
        selected_combo_item(&shell, SkirmishComboId::Color(0)),
        picked
    );
}

#[test]
fn accepted_smaller_map_resets_start_positions_past_capacity() {
    let maps = [
        test_map_entry_with_starts("eight.mmx", 8),
        test_map_entry_with_starts("four.mmx", 4),
    ];
    let mut shell = SkirmishShellState {
        selected_map_idx: 0,
        player_start_position: LaunchStartPosition::Position(7),
        ..Default::default()
    };
    shell.opponents[0].row_type = SkirmishAiRowType::Hard;
    shell.opponents[0].enabled = true;
    shell.opponents[0].start_position = LaunchStartPosition::Position(5);
    shell.opponents[1].row_type = SkirmishAiRowType::Normal;
    shell.opponents[1].enabled = true;
    shell.opponents[1].start_position = LaunchStartPosition::Position(3);

    assert!(accept_selected_map(&mut shell, &maps, 1));

    assert_eq!(shell.player_start_position, LaunchStartPosition::Auto);
    assert_eq!(shell.opponents[0].start_position, LaunchStartPosition::Auto);
    assert_eq!(
        shell.opponents[1].start_position,
        LaunchStartPosition::Position(3)
    );
}

#[test]
fn initialized_smaller_map_resets_start_positions_past_capacity() {
    let maps = [test_map_entry_with_starts("four.mmx", 4)];
    let mut shell = SkirmishShellState {
        selected_map_idx: 0,
        player_start_position: LaunchStartPosition::Position(7),
        ..Default::default()
    };
    shell.opponents[0].row_type = SkirmishAiRowType::Hard;
    shell.opponents[0].enabled = true;
    shell.opponents[0].start_position = LaunchStartPosition::Position(5);
    shell.opponents[1].row_type = SkirmishAiRowType::Normal;
    shell.opponents[1].enabled = true;
    shell.opponents[1].start_position = LaunchStartPosition::Position(3);

    initialize_rows_for_selected_map(&mut shell, &maps);

    assert_eq!(shell.player_start_position, LaunchStartPosition::Auto);
    assert_eq!(shell.opponents[0].start_position, LaunchStartPosition::Auto);
    assert_eq!(
        shell.opponents[1].start_position,
        LaunchStartPosition::Position(3)
    );
}

#[test]
fn client_free_for_all_resets_teams_and_locks_only_the_selected_mode() {
    use crate::skirmish_launch::LaunchTeam;

    let maps = [test_map_entry_with_starts("duel.map", 2)];
    let mut modes = stock_skirmish_modes();
    let ffa = modes.iter_mut().find(|m| m.id == 2).unwrap();
    ffa.client_teams.force_no_teams = true;
    ffa.client_teams.disable_build_off_ally = true;
    ffa.client_teams.disable_ingame_allying = true;
    let mut shell = controlled_country_shell();
    shell.set_build_off_ally(true);
    shell.launch_options_base.ally_change_allowed = true;
    repair_teams_for_selected_mode(&mut shell, &modes);
    initialize_rows_for_selected_map(&mut shell, &maps);
    apply_combo_selection_for_test(
        &mut shell,
        SkirmishComboId::AiType(0),
        SkirmishComboItem::AiType(SkirmishAiRowType::Hard),
    );
    assert_eq!(shell.opponents[0].team, 3);
    let saved = SkirmishSavedSetup::capture(&shell, &maps);
    shell.set_selected_mode(2.into());
    repair_teams_for_selected_mode(&mut shell, &modes);
    saved.apply(&mut shell, &maps);
    for id in [
        SkirmishComboId::Team(0),
        SkirmishComboId::Team(1),
        SkirmishComboId::TeamMenu,
    ] {
        assert!(!combo_open(&shell, id));
    }
    let build = SkirmishCheckboxId::BuildOffAlly0x69d;
    shell.set_checkbox(build, true);
    assert!(!shell.checkbox(build));
    let session = launch_session(&shell, &maps, &modes, false).unwrap();
    assert_eq!(session.local_slot().team, LaunchTeam::None);
    assert_eq!(session.opponents[0].team, LaunchTeam::None);
    assert!(!session.options.build_off_ally && !session.options.ally_change_allowed);
    shell.set_selected_mode(1.into());
    repair_teams_for_selected_mode(&mut shell, &modes);
    assert!(combo_open(&shell, SkirmishComboId::Team(1)));
    assert!(shell.checkbox(build));
    assert_eq!(shell.opponents[0].team, 3);
}
