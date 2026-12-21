//! Explicit conversions between audited player-save layouts.

use super::{
    GameSnapshot, GameSnapshotHeader, GameSnapshotPreamble, SNAPSHOT_ENVELOPE_VERSION,
    SNAPSHOT_PRODUCT_MAGIC, SnapshotError, save_codec, snapshot_layout,
};

const MIGRATION_ENVELOPE_VERSION: u32 = 2;
// Both desktop writers used this layout for v0.3.8 and v0.3.9.
const V0_3_8_AND_0_3_9: u32 = 0xFD30_A463;
const V0_4_0: u32 = 0x9BB2_0D64;
// This Android fork has selectively integrated later engine state. Keep the
// migration target pinned so an unreviewed serialized-field change disables
// conversion instead of silently admitting an unknown layout.
const IRON_HARBOR_LAYOUT: u32 = 0x8FA7_A65A;

#[derive(Debug, thiserror::Error)]
pub enum MigrationError {
    #[error("this build cannot write the audited migration target (layout {0:#010x})")]
    UnsupportedTarget(u32),
    #[error("the save uses unsupported layout {0:#010x}")]
    UnsupportedSource(u32),
    #[error("the save is already in the v0.4.0 layout")]
    AlreadyCurrent,
    #[error("unexpected bytes after the saved world")]
    TrailingBytes,
    #[error("entity {0} was saved in a map tunnel; finish transit in v0.3.9 and save again")]
    TunnelTransit(u64),
    #[error(transparent)]
    HeaderOrState(#[from] SnapshotError),
    #[error(transparent)]
    Decode(#[from] save_codec::Error),
}

/// Whether the header names a supported source for this build. Eligibility
/// only uses metadata. Conversion must still validate the saved world.
pub fn supports(header: &GameSnapshotHeader) -> bool {
    header.product_magic == SNAPSHOT_PRODUCT_MAGIC
        && header.envelope_version == MIGRATION_ENVELOPE_VERSION
        && previous_layout(header.layout).is_some()
        && header.compatibility().matches_build()
        && SNAPSHOT_ENVELOPE_VERSION == MIGRATION_ENVELOPE_VERSION
        && snapshot_layout() == IRON_HARBOR_LAYOUT
}

fn previous_layout(source: u32) -> Option<save_codec::PreviousLayout> {
    const IMAGE_FLAGS: (&str, &[&str]) = ("ObjectImageState", &["alternate_theater_art"]);
    const ALPHA_LISTENER: (&str, &[&str]) = ("AlphaShape", &["anim_listener"]);
    const DECK: (&str, &[&str]) = ("BridgeCellFacts", &["fixed_deck_level"]);
    const PENDING_DECK: (&str, &[&str]) = ("PendingBridgeCell", &["corrected_deck_level"]);
    const SPIN: (&str, &[&str]) = ("FlyRuntime", &["spinning", "spin_rate"]);
    const DEGRADES: (&str, &[&str]) = ("HouseState", &["ares_degrades"]);
    const ICE_TIMER: (&str, &[&str]) = ("ScenarioSession", &["ice_growth_timer"]);
    const ICE_CRACKS: (&str, &[&str]) = ("Simulation", &["ice_cracks"]);
    const ICE_SINK: (&str, &[&str]) = ("SinkingState", &["ice"]);
    const DENT: (&str, &[&str]) = ("Simulation", &["terrain_dent"]);
    const LIMPETS: (&str, &[&str]) = ("Seldom", &["limpets"]);
    const LIMPETED: (&str, &[&str]) = ("FootSpeedState", &["limpeted"]);
    const ANIM_SOUNDS: (&str, &[&str]) = ("AnimTypeReferences", &["bounce_sound", "expire_sound"]);
    const KRATOS_INPUTS: (&str, &[&str]) = ("ProcessedRulesLayers", &["kratos_inputs"]);
    const KRATOS_OFFSETS: (&str, &[&str]) = ("WeaponOffsets", &["crawling", "elite_crawling"]);
    const WEB: (&str, &[&str]) = ("InfantryRuntime", &["webbed"]);
    const WEB_TIMER: (&str, &[&str]) = ("Seldom", &["web"]);
    const WARHEAD_WEB: (&str, &[&str]) = ("WarheadAnimReadState", &["web"]);
    const STRUGGLE: (&str, &[&str]) = ("InfantrySequenceBank", &["struggle"]);
    const EXT_MODULES: (&str, &[&str]) = ("Simulation", &["ext_modules"]);
    const MODULE_TRIGGERS: (&str, &[&str]) = ("TriggerRuntime", &["module"]);
    const IMAGE_SWAP: (&str, &[&str]) = ("ObjectImageState", &["image_swap"]);
    const NPATCH_KEYS: (&str, &[&str]) = ("ProcessedRulesLayers", &["npatch_inputs"]);
    let absent_fields: &'static [_] = match source {
        V0_3_8_AND_0_3_9 | V0_4_0 => &[
            IMAGE_FLAGS,
            ALPHA_LISTENER,
            DECK,
            PENDING_DECK,
            SPIN,
            DEGRADES,
            ICE_TIMER,
            ICE_CRACKS,
            ICE_SINK,
            DENT,
            LIMPETS,
            LIMPETED,
            ANIM_SOUNDS,
            KRATOS_INPUTS,
            KRATOS_OFFSETS,
            WEB,
            WEB_TIMER,
            WARHEAD_WEB,
            STRUGGLE,
            EXT_MODULES,
            MODULE_TRIGGERS,
            IMAGE_SWAP,
            NPATCH_KEYS,
        ],
        _ => return None,
    };
    Some(save_codec::PreviousLayout {
        absent_fields,
        absent_variant: (source == V0_3_8_AND_0_3_9).then_some(("LocomotorKind", "Mech")),
    })
}

/// Convert an audited older player-save layout to this Iron Harbor layout.
/// Missing fields are restored as their original all-zero defaults. The save
/// is fully decoded and validated before any bytes are changed.
pub fn migrate(bytes: &mut Vec<u8>) -> Result<(), MigrationError> {
    let target = snapshot_layout();
    if SNAPSHOT_ENVELOPE_VERSION != MIGRATION_ENVELOPE_VERSION || target != IRON_HARBOR_LAYOUT {
        return Err(MigrationError::UnsupportedTarget(target));
    }

    let preamble = GameSnapshot::read_preamble(bytes)?;
    GameSnapshot::validate_version(preamble.envelope_version)?;
    if preamble.layout == target {
        return Err(MigrationError::AlreadyCurrent);
    }
    let previous = previous_layout(preamble.layout)
        .ok_or(MigrationError::UnsupportedSource(preamble.layout))?;
    GameSnapshot::read_compatible_header(bytes)?;

    let mut missing_fields = Vec::new();
    {
        let (mut snapshot, remainder): (GameSnapshot, _) =
            save_codec::deserialize_previous(bytes, previous, &mut missing_fields)?;
        if !remainder.is_empty() {
            return Err(MigrationError::TrailingBytes);
        }
        GameSnapshot::validate_admitted(&mut snapshot)?;
        snapshot.require_player_resources()?;
        // Tunnel traversal changed in v0.4.0. Refuse a save in transit rather
        // than interpreting old movement state under the newer rules.
        if let Some((id, _)) = snapshot
            .sim
            .substrate
            .entities
            .iter_sorted()
            .find(|(_, entity)| entity.low_bridge_tube_state.is_some())
        {
            return Err(MigrationError::TunnelTransit(id));
        }
    }

    let target_preamble = save_codec::serialize(&GameSnapshotPreamble {
        layout: target,
        ..preamble
    })?;
    let added = missing_fields
        .iter()
        .try_fold(0usize, |sum, &(_, width)| sum.checked_add(width))
        .ok_or(save_codec::Error::LengthOverflow(u64::MAX))?;
    let final_len = bytes
        .len()
        .checked_add(added)
        .ok_or(save_codec::Error::LengthOverflow(u64::MAX))?;
    bytes
        .try_reserve_exact(added)
        .map_err(|error| save_codec::Error::Custom(error.to_string()))?;
    let mut end = bytes.len();
    bytes.resize(final_len, 0);
    let mut shift = added;
    for &(offset, width) in missing_fields.iter().rev() {
        let destination = offset
            .checked_add(shift)
            .ok_or(save_codec::Error::LengthOverflow(u64::MAX))?;
        bytes.copy_within(offset..end, destination);
        shift -= width;
        bytes[offset + shift..offset + shift + width].fill(0);
        end = offset;
    }
    bytes
        .get_mut(..target_preamble.len())
        .ok_or(save_codec::Error::UnexpectedEnd)?
        .copy_from_slice(&target_preamble);
    Ok(())
}

#[cfg(all(test, tests_sim_p_s))]
mod tests {
    use super::*;

    // Authored synthetic v0.3.9 save from upstream's save-compatibility
    // fixtures; it contains no retail game data.
    const V0_3_9_FIXTURE: &[u8] = include_bytes!("fixtures/v0.3.9.sav");
    const V0_4_0_FIXTURE: &[u8] = include_bytes!("fixtures/v0.4.0.sav");

    #[test]
    fn upstream_v0_3_9_save_converts_to_the_current_android_layout() {
        let mut bytes = V0_3_9_FIXTURE.to_vec();
        let header = GameSnapshot::read_metadata(&bytes).unwrap();
        assert_eq!(header.layout, V0_3_8_AND_0_3_9);
        assert!(supports(&header));

        migrate(&mut bytes).unwrap();
        assert_eq!(
            GameSnapshot::read_preamble(&bytes).unwrap().layout,
            IRON_HARBOR_LAYOUT
        );
        let (mut snapshot, remainder): (GameSnapshot, _) =
            save_codec::deserialize_with_remainder(&bytes).unwrap();
        assert!(remainder.is_empty());
        GameSnapshot::validate_admitted(&mut snapshot).unwrap();
    }

    #[test]
    fn upstream_v0_4_0_save_converts_to_the_current_android_layout() {
        let mut bytes = V0_4_0_FIXTURE.to_vec();
        let header = GameSnapshot::read_metadata(&bytes).unwrap();
        assert_eq!(header.layout, V0_4_0);
        assert!(supports(&header));

        migrate(&mut bytes).unwrap();
        assert_eq!(
            GameSnapshot::read_preamble(&bytes).unwrap().layout,
            IRON_HARBOR_LAYOUT
        );
        let (mut snapshot, remainder): (GameSnapshot, _) =
            save_codec::deserialize_with_remainder(&bytes).unwrap();
        assert!(remainder.is_empty());
        GameSnapshot::validate_admitted(&mut snapshot).unwrap();
    }

    #[test]
    fn migration_leaves_unsupported_and_invalid_snapshots_byte_exact() {
        let wrong_layout = V0_3_8_AND_0_3_9 ^ 1;
        let mut bytes = save_codec::serialize(&GameSnapshotPreamble {
            product_magic: SNAPSHOT_PRODUCT_MAGIC,
            envelope_version: SNAPSHOT_ENVELOPE_VERSION,
            layout: wrong_layout,
        })
        .unwrap();
        let original = bytes.clone();
        let error = migrate(&mut bytes).unwrap_err();
        assert_eq!(bytes, original);
        assert_eq!(snapshot_layout(), IRON_HARBOR_LAYOUT);
        assert!(
            matches!(error, MigrationError::UnsupportedSource(layout) if layout == wrong_layout)
        );

        let mut bytes = V0_3_9_FIXTURE.to_vec();
        bytes.push(0);
        let before = bytes.clone();
        assert!(matches!(
            migrate(&mut bytes),
            Err(MigrationError::TrailingBytes)
        ));
        assert_eq!(bytes, before);
    }
}
