//! Build capability recorded by the retained Rules owner and save metadata.
//!
//! This is a VERA compatibility boundary, not a field from gamemd, Ares,
//! Phobos or NPatch. Keeping one wire variant per compiled capability
//! combination lets a binary explicitly refuse any other mode. Extension
//! catalogs added later belong to the retained Rules registry, not a second
//! mutable policy on RuleSet or Simulation.
//!
//! The build capabilities are orthogonal: Phobos, VeraX and the NPBUG bug-fix
//! extension compile independently and combine freely, so every combination
//! needs its own wire variant. Ares and NPatch are per-game switches, not build
//! capabilities.
//!
//! Ares and NPatch are per-game switches (`RuleSet::ares`, `RuleSet::npatch`).
//! Their old variants stay so saves from builds that compiled them as
//! capabilities still read and are refused; new builds record neither.

#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, serde::Serialize, serde::Deserialize)]
pub enum RulesCompatibility {
    Retail,
    Ares,
    Phobos,
    Npatch,
    AresPhobos,
    AresNpatch,
    PhobosNpatch,
    AresPhobosNpatch,
    // Append capability variants to retain existing discriminants and hashes.
    VeraX,
    AresVeraX,
    PhobosVeraX,
    NpatchVeraX,
    AresPhobosVeraX,
    AresNpatchVeraX,
    PhobosNpatchVeraX,
    AresPhobosNpatchVeraX,
}

impl Default for RulesCompatibility {
    fn default() -> Self {
        Self::from_capabilities(
            false,
            super::PHOBOS_ENABLED,
            false,
            super::VERAX_ENABLED,
            super::NPBUG_ENABLED,
        )
    }
}

impl RulesCompatibility {
    pub const fn from_capabilities(ares: bool, phobos: bool, npatch: bool, verax: bool) -> Self {
        match (ares, phobos, npatch, verax) {
            (true, true, true, true) => Self::AresPhobosNpatchVeraX,
            (true, true, true, false) => Self::AresPhobosNpatch,
            (true, true, false, true) => Self::AresPhobosVeraX,
            (true, true, false, false) => Self::AresPhobos,
            (true, false, true, true) => Self::AresNpatchVeraX,
            (true, false, true, false) => Self::AresNpatch,
            (true, false, false, true) => Self::AresVeraX,
            (true, false, false, false) => Self::Ares,
            (false, true, true, true) => Self::PhobosNpatchVeraX,
            (false, true, true, false) => Self::PhobosNpatch,
            (false, true, false, true) => Self::PhobosVeraX,
            (false, true, false, false) => Self::Phobos,
            (false, false, true, true) => Self::NpatchVeraX,
            (false, false, true, false) => Self::Npatch,
            (false, false, false, true) => Self::VeraX,
            (false, false, false, false) => Self::Retail,
        }
    }

    pub fn matches_build(self) -> bool {
        self == Self::default()
    }

    /// Whether this recorded mode includes the Ares capability.
    pub const fn has_ares(self) -> bool {
        matches!(
            self,
            Self::Ares
                | Self::AresPhobos
                | Self::AresNpatch
                | Self::AresVeraX
                | Self::AresPhobosNpatch
                | Self::AresPhobosVeraX
                | Self::AresNpatchVeraX
                | Self::AresPhobosNpatchVeraX
        )
    }

    /// Whether this recorded mode includes the Phobos capability.
    pub const fn has_phobos(self) -> bool {
        matches!(
            self,
            Self::Phobos
                | Self::AresPhobos
                | Self::PhobosNpatch
                | Self::PhobosVeraX
                | Self::AresPhobosNpatch
                | Self::AresPhobosVeraX
                | Self::PhobosNpatchVeraX
                | Self::AresPhobosNpatchVeraX
        )
    }

    /// Whether this recorded mode includes the NPatch capability (only a
    /// build from before NPatch became a per-game switch records it).
    pub const fn has_npatch(self) -> bool {
        matches!(
            self,
            Self::Npatch
                | Self::AresNpatch
                | Self::PhobosNpatch
                | Self::NpatchVeraX
                | Self::AresPhobosNpatch
                | Self::AresNpatchVeraX
                | Self::PhobosNpatchVeraX
                | Self::AresPhobosNpatchVeraX
        )
    }

    /// Whether this recorded mode includes the retired VeraX capability (only a
    /// build from before VeraX was folded into the engine records it).
    pub const fn has_verax(self) -> bool {
        matches!(
            self,
            Self::VeraX
                | Self::AresVeraX
                | Self::PhobosVeraX
                | Self::NpatchVeraX
                | Self::AresPhobosVeraX
                | Self::AresNpatchVeraX
                | Self::PhobosNpatchVeraX
                | Self::AresPhobosNpatchVeraX
        )
    }
}

#[cfg(all(test, tests_rules_a_n))]
#[path = "compatibility_tests.rs"]
mod tests;
