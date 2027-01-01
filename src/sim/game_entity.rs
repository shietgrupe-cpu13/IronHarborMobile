//! Identity, spatial state and sparse attachments of a live actor.
//!
//! The entity store pairs each actor with its per-frame component columns.
//! Construction produces both parts together. The wire view owns save order
//! independently of the in-memory layout.

#[cfg(test)]
use crate::sim::ammo::TechnoAmmo;
#[cfg(test)]
use crate::sim::cloak_disguise::CloakRuntime;
#[cfg(test)]
use crate::sim::combat::Health;
#[cfg(test)]
use crate::sim::entity_store::HotStatus;
use crate::sim::intern::InternedId;

#[cfg(any(test, feature = "test-support"))]
pub(crate) use vera20k_sim_world::sim::authority_tokens::NameNote;
pub(in crate::sim) use vera20k_sim_world::sim::game_entity_state::ActorInit;
pub(crate) use vera20k_sim_world::sim::game_entity_state::DistributedFireCandidate;
pub use vera20k_sim_world::sim::game_entity_state::SlaveSlot;
pub use vera20k_sim_world::sim::game_entity_state::TetherSlot;
pub use vera20k_sim_world::sim::game_entity_state::{
    BARREL_LEVEL, BuildingPart, GameEntity, GameEntityWire, GameEntityWireRef, GeneratedTechnoInit,
    Seldom, clear_legacy_bomb_decode, clear_legacy_miner_decode, clear_legacy_slave_manager_decode,
    clear_legacy_spawn_manager_decode, read_early_columns, unlimbo_barrel_target,
};
pub(crate) use vera20k_sim_world::sim::game_entity_state::{
    take_legacy_bombs, take_legacy_miners, take_legacy_slave_managers, take_legacy_spawn_managers,
};
// The recoil state type, owned by the `EntityStore` column in
// `sim-world`: re-exported so `world_spawn`'s construction staging and
// the store's closed API share one path in this crate too.
pub use vera20k_sim_world::sim::game_entity::voxel_recoil_state;

mod attach_effect;
mod emp;
mod foot_air;
mod pip_fill;
mod type_conversion;
#[cfg(all(test, tests_sim_c_g))]
mod wire_world_tests;

pub use pip_fill::rounded_pip_quantity;

pub(crate) use crate::sim::gate_runtime::BuildingGateRuntime;
pub(crate) use attach_effect::apply_ares_attach_effect_detonation;
pub(crate) use attach_effect::destroy_ares_attach_effects;
pub(crate) use attach_effect::limbo_ares_attach_effects;
pub(crate) use attach_effect::update_ares_attach_effects;
pub(crate) use attach_effect::validate_attached_stats_after_restore;
pub(crate) use emp::ares_cell_spread_items;
pub(crate) use emp::ares_cell_spread_technos;
pub(crate) use emp::copy_ares_emp_to_undeployed;
pub(crate) use emp::finish_ares_emp_recovery;
pub(crate) use emp::update_ares_emp_operability;
pub(crate) use type_conversion::ares_surface_conversion;
pub(crate) use type_conversion::store_techno_type;

/// Constructor state captured while a generated-map Techno still owns the
/// launch-time Scenario cursor. Projection validates all identity fields
/// before installing the already-consumed word.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct GeneratedTechnoInit {
    pub entity_index: usize,
    pub techno_type: String,
    pub cell: (u16, u16),
    pub techno_ctor_random_word: u16,
    pub native_unique_id: i32,
}

/// The two evidence-backed ways a live Techno obtains its persistent
/// constructor word. Only `FreshScenario` is allowed to advance Scenario RNG.
#[derive(Debug, Clone, PartialEq, Eq)]
pub(crate) enum TechnoConstructorInit {
    FreshScenario,
    PreconsumedGenerated(GeneratedTechnoInit),
}

/// One object's +214 and network-game local group slot, read together when a
/// conversion copies them to its new object.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub(crate) struct ObjectGroupCopy {
    object_group: i32,
    local_control_group: Option<i32>,
}

/// Every game object (unit, infantry, building, aircraft) is one `GameEntity`.
/// Core fields are always present; optional subsystems use `Option<T>`. A
/// mechanism's own state is a record its module defines and alone writes
/// (for example `building_art`, `veterancy`); other code reads it through
/// getters and changes it through that module's functions.
///
/// Every object's turn walks this record, so it holds only what a turn reads
/// each step. State read less often is the [`Seldom`] part, stored apart and
/// reached as `entity.seldom.field`. State that few objects hold sits behind
/// a pointer: a [`Sparse`] for a Building's own state ([`BuildingPart`]), its
/// art and its damage fires, a `Box` for a manager only some types
/// construct. A new field goes in this record only if an object's own turn
/// reads or writes it each step; otherwise in `Seldom`. A `BuildingClass` field goes in `BuildingPart`.
#[derive(Debug, Clone, serde::Serialize, serde::Deserialize)]
pub struct GameEntity {
    // --- Always present (every entity has these) ---
    // The object's identity (stable id, native UniqueID, the constructor's
    // Scenario word, owner, type and class) is private to this module:
    // readers use the getters, construction and decoding establish it, and
    // only the owner-change path below moves the owner.
    /// Deterministic stable ID — primary key, used for cross-entity references,
    /// replay logs, state hashing, and networking. Never reused.
    stable_id: u64,
    /// Techno+504 and Ares held sparkle. One private counter owner; stock
    /// constructor remains zero and only the Ares EMP producer writes it.
    #[serde(default)]
    emp: emp::EmpState,
    /// One native Techno stage clock. Class receivers mutate through this
    /// owner; animation, miner and buildup components carry no competing copy.
    stage: crate::sim::stage::StageClass,
    /// World position in isometric cell coordinates + cached screen position.
    pub position: Position,
    /// The body heading, `TechnoClass+0x388` (PrimaryFacing), and its only
    /// copy: every class has one (the TechnoClass constructor builds it at
    /// `0x006F2EEB`), a building included — its `+0x388` is what its turret
    /// or its body aims. 16-bit DirStruct, 0 = north on screen, 0x4000 = east.
    ///
    /// Readers sample `current(frame)` (`FacingClass::Current @ 0x004C93D0`),
    /// writers turn it (`Set @ 0x004C9220`) or snap it (`Set_Current @
    /// 0x004C9300`). Its rate is written once, by the class constructor
    /// ([`Self::set_body_facing_rot`]). The image's only other `+0x39C` write
    /// is AircraftClass::AI's Carryall copy (`0x00415146..0x00415184`, the
    /// carrier's `+0x3A0` over its cargo's `+0x388` and `+0x3A0`), gated on
    /// AircraftType `+0xDFC` (`Carryall=`, read at `0x0041CCA2`). Retail sets
    /// that key only on `[HIND]`, a VehicleType, so the copy is dormant and not
    /// ported.
    pub body_facing: crate::sim::movement::FacingClass,
    /// The body-animation counter (`FootClass+0x538`), a
    /// [`BodyFrameCounter`] that `sim::animation` owns.
    ///
    /// [`BodyFrameCounter`]: crate::sim::animation::BodyFrameCounter
    #[serde(default)]
    pub body_frame_counter: crate::sim::animation::BodyFrameCounter,
    /// UnitClass+6C0, owned by sim::animation. FireAt seeds it even when
    /// LimboLaunch has removed this Unit from Logic; Unlimbo preserves it.
    #[serde(default)]
    pub unit_firing_counter: crate::sim::animation::UnitFiringCounter,
    /// UnitClass+6D8, owned by sim::animation: the art `DeathFrames=` count
    /// a lethal hit starts and Unit AI ends.
    #[serde(default)]
    pub unit_death_counter: crate::sim::animation::UnitDeathCounter,
    /// The owning house (`TechnoClass+0x21C`), interned.
    /// `TechnoClass::ChangeOwner @ 0x007014A0` moves it; here only the store's
    /// owner-change path does ([`Self::set_owner_from_store`]).
    owner: InternedId,
    /// The object's health (`ObjectClass+0x6C`), a [`Health`] that
    /// `combat::object_health` owns.
    pub health: Health,
    /// Object+70: signed damage reservations/recovery, not an actual-HP cache.
    /// Native constructors and map admission seed this from admitted health.
    pub estimated_health: crate::sim::estimated_health::EstimatedHealth,
    /// rules.ini section name (e.g., "HTNK", "E1", "GAPOWR") — interned for zero-cost clones.
    type_ref: InternedId,
    /// The concrete class (`AbstractClass::What_Am_I`): Unit, Infantry,
    /// Aircraft or Structure. Fixed at construction.
    category: EntityCategory,
    /// The object's veterancy: the running accumulator every rank is sampled
    /// from, and the rank last announced. `combat::veterancy` owns it.
    #[serde(default)]
    pub veterancy: crate::sim::combat::veterancy::Veterancy,
    /// The flash countdown (`TechnoClass+0xF0`) the elite promotion, vt+0x148
    /// Flash and team script action 50 seed. `sim::flashing` owns
    /// it.
    #[serde(default)]
    pub flashing: crate::sim::flashing::Flashing,

    // --- Render model (mutually exclusive) ---
    /// Whether this actor uses a VXL/HVA model. Construction and live type
    /// changes resolve it from the type's effective art ([`Self::is_voxel`]).
    is_voxel: bool,

    /// Offline for want of a powering building (`TechnoClass+0x1C8`), a
    /// [`Deactivation`] that `sim::powered_unit` owns.
    ///
    /// [`Deactivation`]: crate::sim::powered_unit::Deactivation
    #[serde(default)]
    pub deactivated: crate::sim::powered_unit::Deactivation,
    /// Independent, serialized ObjectClass lifecycle facts, an
    /// [`ObjectLifecycle`] that `world::lifecycle` owns.
    #[serde(default)]
    pub lifecycle: ObjectLifecycle,
    /// The playfield membership (`TechnoClass+0x3D5`), a
    /// [`PlayfieldMembership`] that `world::playfield_membership` owns.
    ///
    /// [`PlayfieldMembership`]: crate::sim::world::PlayfieldMembership
    #[serde(default)]
    pub(crate) in_playfield: crate::sim::world::PlayfieldMembership,
    /// Foot's independent tracker Cell, slot-notification Cell and retained
    /// airborne-vector membership. Only the shared Foot air owner writes them.
    #[serde(default)]
    foot_air: foot_air::FootAirState,
    // --- Optional subsystem components ---
    /// Locomotor state — present on every Foot whose type the rules resolve
    /// (Infantry, Unit and Aircraft, whatever its `Speed=`), never on a
    /// Structure.
    pub locomotor: Option<LocomotorState>,
    /// FootClass-style owner navigation destination state.
    ///
    /// Native `NavCom` is distinct from the active execution path, so this can
    /// remain visible after a DriveTrack segment has cleared.
    #[serde(default)]
    pub navigation: NavigationState,
    /// Live Foot-owned applied speed; survives active locomotor replacement.
    #[serde(default)]
    pub foot_speed: crate::sim::components::FootSpeedState,
    /// Techno+2E8, ctor6F2E00 zero, saved70C354. Fly approach writes it;
    /// landing and Aircraft unload consume it. Independent of body rocking
    /// and of the active/suspended locomotor. Deterministic fixed radians.
    #[serde(default)]
    pub(crate) flight_attitude: crate::sim::movement::fly_height::FlightAttitude,
    /// Foot+6B4, ctor4D343E zero; IonBlast53CF7F writes a signed pixel
    /// lift. FootAI4DAECA clears it; Foot save4DBD7C retains it.
    #[serde(default)]
    ion_blast_lift: i8,
    /// The Foot occupation enable (`Foot+0x6B6`), an [`OccupationEnable`]
    /// that `movement::foot_mark` owns. Unit's constructor (`0x007353CE`)
    /// runs the Foot one that sets it.
    ///
    /// [`OccupationEnable`]: crate::sim::movement::foot_mark::OccupationEnable
    pub(crate) foot_occupation_enabled: crate::sim::movement::foot_mark::OccupationEnable,
    /// The Magnetron lift's latches and links (Foot `+0x6AD`/`+0x6AE`,
    /// Techno `+0x2AC`/`+0x2B0`), a [`LocomotorLift`] that `locomotor_lift`
    /// owns.
    ///
    /// [`LocomotorLift`]: crate::sim::locomotor_lift::LocomotorLift
    #[serde(default)]
    pub lift: crate::sim::locomotor_lift::LocomotorLift,
    /// The object's target (`TechnoClass+0x2B4`), a [`TarCom`] that the class
    /// target setter (`mission::concrete_effects`) writes.
    pub attack_target: TarCom,
    /// The turret heading, `TechnoClass+0x3A0` (SecondaryFacing), a
    /// [`FacingClass`] that moves only through its own methods. VERA keeps
    /// one for a `Turret=yes` unit and every aircraft: construction installs
    /// it (`world_spawn::construction`) and a Fly order installs it on an
    /// aircraft built without one ([`Self::ensure_fly_secondary_facing`]).
    /// A building aims its [`Self::body_facing`] instead.
    ///
    /// [`FacingClass`]: crate::sim::movement::FacingClass
    pub barrel_facing: Option<crate::sim::movement::FacingClass>,
    /// The turret rotation latch (`UnitClass+0x6AF`), a
    /// [`TurretRotationLatch`] that `world::unit_post` owns.
    ///
    /// [`TurretRotationLatch`]: crate::sim::world::unit_post::TurretRotationLatch
    #[serde(default)]
    pub(crate) turret_rotation_latch: crate::sim::world::unit_post::TurretRotationLatch,
    /// The frame of the object's own last shot (`TechnoClass+0x120`), a
    /// [`LastFireFrame`] that FireAt (`combat::world_fire`) writes.
    ///
    /// [`LastFireFrame`]: crate::sim::combat::world_fire::LastFireFrame
    #[serde(default)]
    pub last_fire_frame: crate::sim::combat::world_fire::LastFireFrame,
    /// The turret rotation-sound latch (`TechnoClass+0x49C`), a
    /// [`TurretRotateLatch`] that `world::turret_rotate_sound` owns.
    ///
    /// [`TurretRotateLatch`]: crate::sim::world::TurretRotateLatch
    #[serde(default)]
    pub(crate) turret_rotate_latch: crate::sim::world::TurretRotateLatch,
    /// Gattling stage, value and report latch (`TechnoClass+0x140`,
    /// `+0x144`, `+0x4B8`), owned by `combat::gattling`.
    #[serde(default)]
    pub gattling: crate::sim::combat::gattling::GattlingState,
    /// Optional presentation-only native recoil, owned by voxel_recoil.
    voxel_recoil: Option<Box<voxel_recoil::VoxelRecoil>>,
    /// The state only a Building has, a [`BuildingPart`] kept out of line
    /// and only once written: by a Building, or by an Ares spotlight carrier.
    #[serde(default)]
    pub building: Sparse<BuildingPart>,
    /// The Building's animation art: its AnimClass slots, their replay
    /// marks, the damaged-art flag, its StorageClass art, the Stuff flag and
    /// the Grand_Opening guard. `sim::building_art` owns it. Out of line,
    /// and kept only once written, which only a Building does.
    #[serde(default)]
    pub building_art: Sparse<crate::sim::building_art::BuildingArt>,
    /// Per-instance Deliver.BaseNormal override, not a mutation of its type.
    #[serde(default)]
    unit_delivery_no_base: bool,
    /// Ares TechnoExt::SuperWeapon (+0xA0), the Super attached to this
    /// Techno: SW_HunterSeeker::Activate's launch source on its seeker and
    /// SW_EMPulse::Activate's firing Super on each cannon. The entity owns
    /// its lifetime and save state.
    #[serde(default)]
    ares_super_weapon: Option<crate::sim::hunter_seeker::AttachedSuper>,
    /// Ares TechnoExt::SuperTarget (+0xA4): the cell SW_EMPulse::Activate
    /// (10071200) aims its cannon at, `TryGetCellAt`'s null for a cell off
    /// the grid. Only written with [`Self::ares_super_weapon`].
    #[serde(default)]
    ares_super_target: Option<(u16, u16)>,
    /// The damage-fire transition cache and its eight AnimClass slots
    /// (`BuildingClass+0x5E8`, `+0x5C8..+0x5E4`), a [`DamageFires`] that
    /// `sim::anim_class` owns. Out of line, and kept only once written,
    /// which only a Building does.
    ///
    /// [`DamageFires`]: crate::sim::anim_class::DamageFires
    #[serde(default)]
    pub(crate) damage_fires: Sparse<crate::sim::anim_class::DamageFires>,
    /// ObjectClass::OnBridge (`Object+0x8C`), an [`OnBridge`] that
    /// `movement::movement_bridge` owns.
    ///
    /// [`OnBridge`]: crate::sim::movement::movement_bridge::OnBridge
    #[serde(default)]
    pub(crate) on_bridge: crate::sim::movement::movement_bridge::OnBridge,
    /// Infantry sprite animation state (sequence + frame + timing).
    pub animation: Option<Animation>,
    /// The harvester's hold, unload and harvest latches, a [`Miner`] that
    /// `sim::miner` owns; construction installs it for a harvester type.
    pub miner: Option<Box<Miner>>,
    /// `SlaveManagerClass` of an `Enslaves=` master (`TechnoClass+0x2D8`).
    #[serde(default)]
    pub slave_manager: Option<Box<crate::sim::slave_manager::SlaveManager>>,
    /// The cloak state, progress and timers, a [`CloakRuntime`] that
    /// `sim::cloak_disguise` owns; the cloak AI installs it for a cloakable
    /// object.
    #[serde(default)]
    pub cloak: Option<Box<CloakRuntime>>,
    /// Instance stealth grant; sim::cloak_disguise owns its mutations.
    #[serde(default)]
    pub(crate) stealth_ability: StealthAbility,
    /// Foot's retained map tunnel byte, cursor and target. DrawIt and radio
    /// test presence. [`Self::active_tube`] applies the signed movement gate.
    /// `movement::tube_movement` owns the payload.
    #[serde(default)]
    pub low_bridge_tube_state: Option<LowBridgeTubeMovementState>,
    /// Controller-owned reversible mind-control manager (`TechnoClass+0x2BC`),
    /// owned by `capture_manager`. Capacity and ordered victim links are
    /// authoritative runtime state; they cannot be reconstructed from the
    /// victims' back-links.
    #[serde(default)]
    pub capture_manager: Option<Box<crate::sim::capture_manager::CaptureManagerState>>,
    /// Spawn-manager pool carried by a `Spawns=` parent (V3 Launcher,
    /// Dreadnought, Boomer, Aircraft Carrier, Destroyer). Mirrors the native
    /// `TechnoClass+0x2D0` manager pointer: present iff `Spawns=` resolved.
    #[serde(default)]
    pub spawn_manager: Option<Box<crate::sim::spawn_manager::SpawnManagerState>>,
    /// Object-level fall state, shared by Paradrop and DropAsBomb.
    #[serde(default)]
    fall: ObjectFallState,
    /// The IronCurtain or ForceShield state: the curtain's timer and its tint
    /// stage. `None` until the first curtain; `Some` after it, nullifying all
    /// damage (except healing) while the timer runs ([`is_invulnerable`]).
    /// Applied by superweapon launch handlers; `superweapon::invulnerability`
    /// owns it.
    ///
    /// [`is_invulnerable`]: crate::sim::superweapon::invulnerability::is_invulnerable
    #[serde(default)]
    pub invulnerability: Option<InvulnerabilityState>,
    /// Techno+1A8/+1B4/+1C0: outer timer and independent tint phase.
    #[serde(default)]
    pub airstrike_tint: crate::sim::superweapon::airstrike_tint::AirstrikeTintState,
    /// TemporalClass state (`TechnoClass+0x274` TemporalImUsing and `+0x278`
    /// TemporalTargetingMe), written only by `temporal`.
    #[serde(default)]
    pub temporal: crate::sim::temporal::TemporalState,
    /// The Crazy Ivan bomb it carries (`ObjectClass+0x38` and its
    /// `BombClass`), written only by `bomb`.
    #[serde(default)]
    pub bomb: Option<Box<crate::sim::bomb::Bomb>>,
    /// Psychedelic/chaos runtime, separate from reversible mind control: a
    /// [`BerserkState`] that `combat::receiver_health` owns.
    ///
    /// [`BerserkState`]: crate::sim::combat::BerserkState
    #[serde(default)]
    pub berserk: crate::sim::combat::BerserkState,
    /// The pending entry (`Unit+0x500`), a [`PendingEntry`] that
    /// `docking::building_dock` owns.
    ///
    /// [`PendingEntry`]: crate::sim::docking::building_dock::PendingEntry
    pub(crate) pending_entry: crate::sim::docking::building_dock::PendingEntry,
    /// `OmniCrusher=`, `Crusher=`, `Accelerates=`, `OmniCrushResistant=` and
    /// `ImmuneToRadiation=`, a [`MoverFacts`] that construction stamps.
    ///
    /// [`MoverFacts`]: crate::sim::world::MoverFacts
    pub(crate) mover_facts: crate::sim::world::MoverFacts,
    /// The dying mark, a [`TerminalLifetime`] that `world::lifecycle` owns.
    /// Products derived from the entities (the movement pass's blocker plane
    /// and block sets) follow it through the store's touch log, like any
    /// other field.
    ///
    /// [`TerminalLifetime`]: crate::sim::world::TerminalLifetime
    pub death: crate::sim::world::TerminalLifetime,
    /// Foot+53C/+540 latch and countdown. The shared Foot sound owner alone
    /// writes these; the process-local audio handle is not simulation state.
    #[serde(default)]
    pub move_sound: crate::sim::world::MoveSoundState,
    /// The crash latch (`FootClass+0x425`/`+0x426`), a [`CrashLatch`] that
    /// `world::crash` owns.
    #[serde(default)]
    pub crash: crate::sim::world::CrashLatch,
    /// Techno+3CD/+3CE retained sinking lifetime and prior Foot AI sound edge.
    /// `world::sinking` owns mutations; this is independent of crash +425/+426.
    #[serde(default)]
    pub sinking: crate::sim::world::SinkingState,

    // --- Passenger/transport system ---
    /// The passenger relation and cargo hold (`TechnoClass+0x114` CargoClass,
    /// `+0x11C` Transporter, `+0x82` InOpenToppedTransport), a
    /// [`PassengerRole`] that `sim::passenger` owns.
    passenger_role: PassengerRole,
    /// Both ends of the tank-bunker reciprocal link, a [`BunkerLinks`] that
    /// `docking::bunker_link` owns.
    ///
    /// [`BunkerLinks`]: crate::sim::docking::bunker_link::BunkerLinks
    #[serde(default)]
    pub bunker: crate::sim::docking::bunker_link::BunkerLinks,
    /// Shared Techno+350 door. Gate/factory/Unit consumers mutate it only
    /// through this entity's DoorClass operations.
    #[serde(default)]
    door: crate::sim::door::DoorClass,
    /// The Behind indicator Anim (`TechnoClass+0x12C`) that
    /// `game_entity::behind_indicator` owns.
    behind_anim: Option<crate::sim::anim_class::AnimId>,
    /// Infantry fear/prone runtime. `None` for non-infantry entities.
    #[serde(default)]
    pub(crate) infantry: Option<crate::sim::infantry::InfantryRuntime>,
    /// Optional body-rocking state only. Drive/Ship slope transitions belong
    /// to their typed locomotor payloads. This defaults to `None` and becomes
    /// present only when an explicit body-rocking producer activates it.
    #[serde(default)]
    pub rocking: Option<crate::sim::rocking::RockingState>,
    /// Exact native-width Mission state, owned by `sim::mission`: all writes
    /// pass through a named legacy compatibility adapter or the dormant
    /// exact-authority surface.
    pub mission: MissionCom,
    /// The passive target scan's timer, last frame and acquisition mark
    /// (`TechnoClass+0x180`/`+0x188`, `+0x4FC`, `+0x50C`), a [`PassiveScan`]
    /// that `techno_ai::target_scan` owns.
    ///
    /// [`PassiveScan`]: crate::sim::world::PassiveScan
    #[serde(default)]
    pub passive_scan: crate::sim::world::PassiveScan,
    /// Category-specific bytes read by Mission readiness and Aircraft policy.
    pub mission_leaf: MissionLeafState,
    /// Oil derricks' ProduceCash timer ([`credit_income`](crate::sim::credit_income)).
    #[serde(default)]
    pub(crate) produce_cash: crate::sim::credit_income::ProduceCash,
    /// The Floating Disc drain link pair ([`credit_income`](crate::sim::credit_income)).
    #[serde(default)]
    pub drain: crate::sim::credit_income::Drain,
    /// The parasite fields: the ParasiteClass a dog or drone owns, the eater
    /// attached to a victim, paralysis ([`parasite`](crate::sim::combat::parasite)).
    #[serde(default)]
    pub parasite: crate::sim::combat::parasite::FootParasite,
    /// The voxel turret's animation counter (`TechnoClass+0x148`), a
    /// [`TurretAnimCounter`] that `combat::gattling` owns.
    ///
    /// [`TurretAnimCounter`]: crate::sim::combat::gattling::TurretAnimCounter
    #[serde(default)]
    pub turret_anim_frame: crate::sim::combat::gattling::TurretAnimCounter,
    /// Techno `+0x508`, a [`SpatialThreat`] that `sim::house_threat` owns.
    ///
    /// [`SpatialThreat`]: crate::sim::house_threat::SpatialThreat
    #[serde(default)]
    pub(crate) cached_spatial_threat: crate::sim::house_threat::SpatialThreat,
    /// The state this object's turn does not read each step, stored apart.
    pub seldom: Box<Seldom>,
}

/// The `BuildingClass` state. A [`Sparse`] in [`GameEntity::building`] holds
/// it, so a unit's record carries one empty pointer and a Building reaches its
/// own state through that pointer. An unwritten part reads as its default,
/// which is what a unit holds; the one exception is the light an Ares
/// spotlight carrier keeps in `building_light`. Each field keeps its owning
/// module and visibility. Write a field only when its value changes, so a
/// unit's part stays unwritten.
#[derive(Debug, Clone, Default, PartialEq, serde::Serialize, serde::Deserialize)]
pub struct BuildingPart {
    /// Building+6F4, constructor43B9B5 null; startup68C1B5 assigns a type
    /// pointer and Load453FB0 swizzles it. Stock capture never rerolls the
    /// reward; Ares's Place roll also writes it (`sim::secret_lab`).
    secret_lab_fallback: Option<(crate::rules::object_type::ObjectCategory, InternedId)>,
    /// Building-owned upgrade count and installed type identities. Original
    /// 4409E2 consumes the temporary Building and retains only its type here.
    #[serde(default)]
    building_upgrades: crate::sim::building_upgrades::BuildingUpgrades,
    /// Building43FB20 operational edge and Techno6FB170/6FB470 deposit latch.
    pub(crate) gap_generator: crate::sim::world::GapGeneratorRuntime,
    /// A building's repair byte (`BuildingClass+0x6E8`), a [`RepairByte`]
    /// that `production::production_repair` owns.
    ///
    /// [`RepairByte`]: crate::sim::production::RepairByte
    pub repairing: crate::sim::production::RepairByte,
    /// A building's delayed fire: a delayed shot, or a Prism support beam. A
    /// [`BuildingDelayedFire`] that `techno_ai::building_missions` owns.
    ///
    /// [`BuildingDelayedFire`]: crate::sim::world::BuildingDelayedFire
    #[serde(default)]
    pub pending_building_fire: crate::sim::world::BuildingDelayedFire,
    /// The Prism master's recruited supporters (`BuildingClass+0x664`), a
    /// [`PrismSupport`] that `techno_ai::building_missions` owns.
    ///
    /// [`PrismSupport`]: crate::sim::world::PrismSupport
    #[serde(default)]
    pub prism_support_count: crate::sim::world::PrismSupport,
    /// Sole native Building+534/+538 body state; construction/sale use the
    /// existing private StageClass and MissionLeaf ready byte.
    building_body: Option<crate::sim::building_construction::BuildingBody>,
    /// Building `+0x544`, a [`PowerHealthSample`] that `sim::power_system`
    /// owns; a Building's alone is live.
    ///
    /// [`PowerHealthSample`]: crate::sim::power_system::PowerHealthSample
    building_power_health_sample: crate::sim::power_system::PowerHealthSample,
    /// Sale route metadata, never a second mission, ready byte or timer.
    building_sale: Option<crate::sim::building_construction::BuildingDown>,
    /// The wait before the building's computer factory tries its finished
    /// object again, an [`AiPlacementTimer`] that `production::factory_ai`
    /// owns.
    ///
    /// [`AiPlacementTimer`]: crate::sim::production::AiPlacementTimer
    #[serde(default)]
    pub(crate) ai_placement_timer: crate::sim::production::AiPlacementTimer,
    /// Independent Building+660, owned by sim::building_power.
    #[serde(default)]
    pub(crate) building_online: crate::sim::building_power::BuildingOnline,
    /// Building+66C charger pointers and +661 weapon latch, owned by
    /// `sim::tesla_charging` independently of House power accounting.
    #[serde(default)]
    pub(crate) tesla_charge: crate::sim::tesla_charging::BuildingCharge,
    /// The last operational sample (`BuildingClass+0x6C8`), a
    /// [`LastOperational`] that `world::gap_generator` owns.
    ///
    /// [`LastOperational`]: crate::sim::world::LastOperational
    #[serde(default)]
    pub building_last_operational: crate::sim::world::LastOperational,
    /// Building+53C, a signed index: constructor43B783 starts at zero,
    /// InitManagers442C5C installs the owner's Country index, and damage44298B
    /// records an attacker's House index. Sale44A1EF writes -1 before its
    /// live callbacks; RecordKill70304D/7033C3 then suppress BuildingsLost.
    building_loss_index: i32,
    /// A `PowersUnit=` building's share in its house's powered centers
    /// (`BuildingClass+0x662`), a [`PoweredCenter`] that `sim::powered_unit`
    /// owns.
    ///
    /// [`PoweredCenter`]: crate::sim::powered_unit::PoweredCenter
    #[serde(default)]
    pub(crate) building_powered_center: crate::sim::powered_unit::PoweredCenter,
    /// HasEngineer (`BuildingClass+0x6CC`), a [`HasEngineer`] that
    /// `sim::building_art` owns.
    ///
    /// [`HasEngineer`]: crate::sim::building_art::HasEngineer
    #[serde(default)]
    pub(crate) building_has_engineer: crate::sim::building_art::HasEngineer,
    /// The `HasSpotlight=` fact and the owned BuildingLight, a
    /// [`BuildingLight`] that `world::lifecycle` owns.
    ///
    /// [`BuildingLight`]: crate::sim::world::BuildingLight
    #[serde(default)]
    pub(crate) building_light: crate::sim::world::BuildingLight,
    /// The `NaturalParticleSystem=` link (`TechnoClass+0x30C`, written only
    /// by BuildingClass code): Unlimbo and the cloak's fade-in build it
    /// ([`Simulation::construct_natural_particle_system`]), the fade-out
    /// deletes it, and a yellow hit slows it.
    ///
    /// [`Simulation::construct_natural_particle_system`]: crate::sim::world::Simulation::construct_natural_particle_system
    #[serde(default)]
    pub(crate) natural_particle_system: crate::sim::particles::spawn::AttachedParticleSystem,
    /// The destroy-smoke link (`TechnoClass+0x320`) DestructionEffects
    /// fills once (`0x00441EF6`); nothing else reads it.
    #[serde(default)]
    pub(crate) destroy_smoke_particle_system: crate::sim::particles::spawn::AttachedParticleSystem,
    /// Shared Building C4/PostMortem detonation latch: the marker `+0x6DF`
    /// with its C4Timer (`+0x528`) and C4AppliedBy (`+0x540`). The C4 plant
    /// (`sim::c4_plant`) owns one producer; qualifying delayed-death receiver
    /// results own the other. The Building LogicVector visit consumes expiry
    /// synchronously (`Simulation::tick_pending_building_detonation`) and
    /// keeps the marker, except a bridge repair hut's, which clears it.
    /// IronCurtain/ForceShield entry cancels it. A [`C4Detonation`] that
    /// `sim::c4_plant` owns.
    ///
    /// [`C4Detonation`]: crate::sim::c4_plant::C4Detonation
    #[serde(default)]
    pub(crate) pending_c4_detonation: crate::sim::c4_plant::C4Detonation,
    /// A building's HasBeenCaptured byte (`BuildingClass+0x6E3`), a
    /// [`HasBeenCaptured`] that `crew_survival` owns.
    ///
    /// [`HasBeenCaptured`]: crate::sim::crew_survival::HasBeenCaptured
    #[serde(default)]
    pub(crate) has_been_captured: crate::sim::crew_survival::HasBeenCaptured,
    /// A building's NoSurvivor byte (`BuildingClass+0x6E0`), a
    /// [`NoSurvivor`] that `crew_survival` owns.
    ///
    /// [`NoSurvivor`]: crate::sim::crew_survival::NoSurvivor
    #[serde(default)]
    pub(crate) no_survivor: crate::sim::crew_survival::NoSurvivor,
    /// Runtime state for `Gate=yes` building passability.
    ///
    /// Native gate passability4525F0 accepts only mission `0x18` plus stable-open helper
    /// state. Opening and closing gates are still blockers for the same check.
    #[serde(default)]
    pub(crate) building_gate: Option<BuildingGateRuntime>,
    /// Tank-bunker install state machine. `Some` on `Bunker=yes` buildings from
    /// spawn (state `Idle` when empty); its presence marks the entity as a tank
    /// bunker. Drives entry admission → install.
    #[serde(default)]
    pub bunker_runtime: Option<crate::sim::docking::bunker_install::BunkerRuntime>,
}

impl crate::util::sparse::SparseDefault for BuildingPart {
    fn sparse_default() -> &'static Self {
        static DEFAULT: std::sync::LazyLock<BuildingPart> =
            std::sync::LazyLock::new(BuildingPart::default);
        &DEFAULT
    }
}

/// The part of an object's record its own turn does not read each step:
/// state read on orders, on events, by other objects or when drawing. It is
/// stored apart from [`GameEntity`], so a turn's walk of the main part stays
/// small. Code reaches a field here through the named part, as
/// `entity.seldom.field`.
#[derive(Debug, Clone, serde::Serialize, serde::Deserialize)]
pub struct Seldom {
    /// Bounded optional observations; absent from saves and normal builds.
    #[cfg(feature = "debug-tools")]
    #[serde(skip)]
    pub(crate) debug_log: Option<crate::sim::debug_event_log::DebugEventLog>,
    /// AbstractClass+10, assigned by the concrete constructor after the base
    /// Techno Scenario word (Unit735454 / Building43BA15). May wrap or duplicate;
    /// stable handles remain the reference and storage authority.
    native_unique_id: i32,
    /// Techno+3D0: TechnoClass::Constructor `0x006F2B40` clears it at
    /// `0x006F2F3D`; UnitClass::Mission_Harvest `0x0073E5E0` sets/clears it at
    /// `0x0073E8FA`/`0x0073E925`, and the repair depot reads it at
    /// `0x0044C4BC`. This belongs to common Techno state, not the optional
    /// `Miner`, because owner changes retain it and the depot consumes it.
    #[serde(default)]
    useless: bool,
    /// Techno+300: constructor6F2EA4 initializes zero. Factory StartProduction
    /// 4C9DED retains its owner's Cost_Of quote; Grand_Opening446AF2 consumes
    /// it independently of remaining debt and later House discounts (gamemd).
    production_start_price: i32,
    /// Phobos AttachEffect instances, owned by `sim::attach_effect`.
    #[cfg(feature = "phobos")]
    #[serde(default)]
    phobos_attach_effects: crate::sim::attach_effect::AttachEffectList,
    /// Derived from those instances each AI frame; never hashed.
    #[cfg(feature = "phobos")]
    #[serde(default)]
    phobos_stat_multipliers: crate::sim::attach_effect::PhobosStatMultipliers,
    /// Phobos ShieldClass state: shield points and their recovery timers.
    #[cfg(feature = "phobos")]
    #[serde(default)]
    pub(super) shield: Option<crate::sim::shield::ShieldState>,
    /// Low word of the one raw Scenario RNG draw performed by the active-retail
    /// `TechnoClass` constructor (`0x006F3254`, stored at native `+0x3C8`).
    /// Later report-selection consumers read this persistent value; placement
    /// failure never refunds the draw.
    techno_ctor_random_word: u16,
    /// gamemd.exe TechnoClass::Constructor @0x006F2B40 stores -1 at6F2D0F.
    /// One signed +214 owner for scenario recruitment and, outside network
    /// games, local control groups (`local_control_group` holds a network
    /// game's). Team removal, Limbo and ChangeOwner preserve it; raw Save70C250 and
    /// Load70BF50 retain it with the rest of the concrete object body.
    object_group: i32,
    /// VERA network adaptation: a network game's group key (TeamAssign731060)
    /// writes the local player's slot here, not +214. Natively that store is
    /// local to one client, so +214 would split Recruit6EAA90,
    /// WakeupGroup6E03B0 and the state hash between peers. Every +214 write
    /// replaces it. Not saved: a network match refuses saved-game loads.
    #[serde(skip)]
    local_control_group: Option<i32>,
    /// The client-relative discovery bytes (`+0x41A..+0x41C`), a
    /// [`TechnoDiscoveryHistory`] that `world::lifecycle` owns.
    ///
    /// [`TechnoDiscoveryHistory`]: crate::sim::world::TechnoDiscoveryHistory
    pub discovery: crate::sim::world::TechnoDiscoveryHistory,
    /// The barrel elevation, `TechnoClass+0x370`, the first of the three
    /// FacingClasses (the body is `+0x388`, the turret `+0x3A0`,
    /// [`Self::barrel_facing`]). The TechnoClass constructor builds it at 0
    /// turning at rate 3 (`0x006F2EDE..0x006F2EE6`, `0x004C91E0`), and
    /// [`Self::unlimbo_barrel_elevation`] levels and aims it. `UnitClass::DrawVoxelBody`
    /// pitches the barrel voxel by it (`0x0073BB77..0x0073BBAC`); nothing in
    /// a unit's simulation reads it.
    ///
    /// Mission_Missile's EMP cannon `Set`s (`0x0044CE1D`, `0x0044CEE2`,
    /// `0x0044CF7A`) and their reader are [`Self::set_barrel_elevation`]'s.
    /// The other building writers (the constructor's `Set`s at `0x0043BA5E`
    /// and `0x0043BACB`, Sell's `Set_Current` at `0x0044A08C`, an MCV
    /// deploy's `Set_Current` at `0x00739827`) are not ported.
    barrel_elevation: crate::sim::movement::FacingClass,
    /// UnitClass+6C8. The constructor clears this next-Unit reference at
    /// 7353EC; the map reader74368C, ChangeOwner7463A0 and Find_Path4D3920
    /// share it with the accelerating Drive/Ship speed hand-off (4B1218 /
    /// 6A08E0) and IsTrain Stop_Moving (4AFE4D / 69F55D).
    unit_follower: Option<u64>,
    /// UnitClass+6D0, constructed false at7353F8. This retained byte is
    /// independent of incoming links: PointerExpired7446E0 clears only the
    /// reference, and ChangeOwner7463A0 writes the byte separately (gamemd).
    is_unit_follower: bool,
    /// The Techno constructor's House argument, retained at +0x14C
    /// (`0x006F322B..0x006F3241`). ChangeOwner never replaces it; Building's
    /// capture-sale tail compares it with the current owner (4492EF).
    /// Houses remain registered for the scenario's lifetime.
    initial_owner: InternedId,
    /// Facts the object's type fixes (its foundation and a building's base
    /// and cell-list inputs), a [`TypeFacts`] that construction stamps.
    ///
    /// [`TypeFacts`]: crate::sim::world::TypeFacts
    pub type_facts: crate::sim::world::TypeFacts,
    /// The armor and firepower crate multipliers (`Techno+0x158`, `+0x160`),
    /// a [`CrateMultipliers`] that the crate arms own.
    ///
    /// [`CrateMultipliers`]: crate::sim::crates::CrateMultipliers
    #[serde(default)]
    pub(crate) crate_multipliers: crate::sim::crates::CrateMultipliers,
    /// The type facts the house counts and the score test (`DontScore=` and
    /// the rest), a [`TrackingFacts`](crate::sim::house_tracking::TrackingFacts)
    /// that construction stamps.
    #[serde(default)]
    tracking_facts: crate::sim::house_tracking::TrackingFacts,
    /// Native infantry total-count latches (`Techno+0x438/+0x439`), owned by
    /// `sim::house_tracking`. The constructor starts both clear; Add_Tracking
    /// sets the once-counted latch when it adds House+0x2F4.
    #[serde(default)]
    house_tracking_latches: crate::sim::house_tracking::InfantryTrackingLatches,
    /// Phobos placement history, written only by the house-tracking owner.
    #[cfg(feature = "phobos")]
    #[serde(default)]
    pub(crate) phobos_placement: crate::sim::house_tracking::PhobosPlacement,
    /// Phobos `TechnoExt::WHAnimRemainingCreationInterval`: shared by every
    /// interval-bearing warhead this Techno fires.
    #[cfg(feature = "phobos")]
    #[serde(default)]
    pub(crate) wh_anim_remaining_creation_interval:
        crate::sim::warhead_anim::TechnoWarheadAnimInterval,
    /// The raw signed type `Sight=`, a [`SightFacts`] that
    /// `sim::vision` owns.
    ///
    /// [`SightFacts`]: crate::sim::vision::SightFacts
    pub(crate) sight: crate::sim::vision::SightFacts,
    /// Foot65C/664 high-flying sight refresh timer, virtualized per viewer.
    /// Independent of the retained sight-admission latch and stored footprint.
    pub(crate) sight_refresh_timers: crate::sim::vision::SightRefreshTimers,
    // --- Bool markers (were zero-size ECS components) ---
    /// IsSelected (`ObjectClass+0x83`), a [`Selection`] that the Select and
    /// Deselect owners (`world::world_commands`) write.
    ///
    /// [`Selection`]: crate::sim::world::Selection
    pub selection: crate::sim::world::Selection,
    /// IsInLogic (`ObjectClass+0x98`), a [`LogicMembership`] that
    /// `world::logic_vector` owns. Not saved: a load rebuilds it from the saved
    /// vector order.
    ///
    /// [`LogicMembership`]: crate::sim::world::LogicMembership
    #[serde(skip)]
    pub in_logic_vector: crate::sim::world::LogicMembership,
    /// Techno `+0x3D4`, a [`MissionOnly`] that `sim::aircraft` owns.
    ///
    /// [`MissionOnly`]: crate::sim::aircraft::MissionOnly
    #[serde(default)]
    pub mission_only: crate::sim::aircraft::MissionOnly,
    /// Foot `+0x424` IsOnCarryall, an [`OnCarryall`] that
    /// `sim::aircraft::carryall` owns.
    ///
    /// [`OnCarryall`]: crate::sim::aircraft::carryall::OnCarryall
    #[serde(default)]
    pub(crate) on_carryall: crate::sim::aircraft::carryall::OnCarryall,
    /// The type facts the removal paths read (Limbo's dirty-rect branch and
    /// `Occupier=`), a [`RemovalFacts`] that `world::lifecycle` owns.
    ///
    /// [`RemovalFacts`]: crate::sim::world::RemovalFacts
    #[serde(default)]
    pub(crate) removal_facts: crate::sim::world::RemovalFacts,
    /// The kill credit and the closed-record guard, a [`KillRecord`] that
    /// `combat::record_kill` owns.
    ///
    /// [`KillRecord`]: crate::sim::combat::KillRecord
    #[serde(default)]
    pub(crate) kill_record: crate::sim::combat::KillRecord,
    /// Techno's runtime accepted candidate/score pairs and fired history.
    /// The private owner writes them; normal native-like Load clears them.
    #[serde(default)]
    distributed_fire: distributed_fire::DistributedFireState,

    /// Foot+5DC, retained across mission changes and swizzled by native Load.
    #[serde(default)]
    pub(crate) patrol_post: crate::sim::world::PatrolPost,
    /// The drop's and the Chrono Warp's kill credit (Techno `+0x427`,
    /// `+0x428`, `+0x42C`), a [`DropCredit`] that `locomotor_lift` owns.
    ///
    /// [`DropCredit`]: crate::sim::locomotor_lift::DropCredit
    #[serde(default)]
    pub(crate) drop_credit: crate::sim::locomotor_lift::DropCredit,
    /// Techno+0x1F8, a [`SetterForceReassign`] that `movement::track_path`
    /// owns.
    ///
    /// [`SetterForceReassign`]: crate::sim::movement::SetterForceReassign
    #[serde(default)]
    pub(crate) setter_force_reassign: crate::sim::movement::SetterForceReassign,
    /// Techno+0x284, a [`ChronoWarpDelay`] that `movement::teleport_movement`
    /// owns.
    ///
    /// [`ChronoWarpDelay`]: crate::sim::movement::teleport_movement::ChronoWarpDelay
    #[serde(default)]
    pub(crate) chrono_warp_delay: crate::sim::movement::teleport_movement::ChronoWarpDelay,
    /// The current weapon and turret (`TechnoClass+0x138`, `+0x124`) and the
    /// charge turret's saved rearm (`+0x2F8`), a [`TurretSelection`] that
    /// `game_entity::gunner` owns.
    ///
    /// [`TurretSelection`]: gunner::TurretSelection
    turret_selection: gunner::TurretSelection,
    /// RadioClass-style live contacts for this entity, stored as stable IDs.
    /// Used by runtime building-entry/pathing exceptions such as contacted
    /// war factory exits and refinery dock entry. Kept per mover; a building
    /// being contacted does not globally relax passability for unrelated units.
    /// `sim::radio` owns the slots (`RadioClass+0xE4`/`+0xE8`).
    #[serde(default)]
    pub radio_contacts: Contacts,
    /// The tether latch (`TechnoClass+0x418`), a [`Tether`] that `sim::radio`
    /// owns.
    ///
    /// [`Tether`]: crate::sim::radio::Tether
    #[serde(default)]
    pub tether: crate::sim::radio::Tether,
    /// The computer's sale and repair inputs (`TechnoClass+0x3D1`,
    /// `BuildingClass+0x6DC`, `+0x6CB`), an [`AiSellRepair`] that
    /// `production::production_repair` owns.
    ///
    /// [`AiSellRepair`]: crate::sim::production::AiSellRepair
    #[serde(default)]
    pub(crate) ai_sell_repair: crate::sim::production::AiSellRepair,
    /// Techno `+0x4F8`, a [`DeployVoiceSuppression`] that
    /// `world::selection_voice` owns.
    ///
    /// [`DeployVoiceSuppression`]: crate::sim::world::DeployVoiceSuppression
    #[serde(default)]
    pub suppress_deploy_voice: crate::sim::world::DeployVoiceSuppression,
    /// The rearm countdown (`TechnoClass+0x2EC`), a [`RearmTimer`] whose
    /// writers `combat::rof` documents.
    ///
    /// [`RearmTimer`]: crate::sim::combat::rof::RearmTimer
    #[serde(default)]
    pub rearm_timer: crate::sim::combat::rof::RearmTimer,
    /// The radar combat flash countdown (`TechnoClass+0x174`). The
    /// constructor starts it at the current frame with no duration
    /// (`0x006F2C1C..0x006F2C28`); ReceiveDamage restarts it with
    /// `[General] RadarCombatFlashTime=` (`0x00701FA6..0x00701FC8`). Only the
    /// radar reads it, so the world hash leaves it out.
    #[serde(default)]
    pub radar_combat_flash: crate::sim::timer::CdTimer,
    /// Techno+3B8 burst and +43C radial launch indices, owned by
    /// `combat::burst`. Only the burst index resets on a null target.
    #[serde(default)]
    pub(crate) weapon_burst: crate::sim::combat::burst::WeaponBurst,
    /// Foot+68E automatic charging-target intent, owned by `sim::tesla_charging`.
    #[serde(default)]
    pub(crate) tesla_charger: crate::sim::tesla_charging::TeslaCharger,
    /// Runtime-only Foot bridge mismatch latch (`FootClass+0x68b` in YR).
    #[serde(default)]
    pub(crate) runtime_bridge_transition:
        crate::sim::movement::movement_bridge::RuntimeBridgeTransitionState,
    /// The slave side of `SlaveManagerClass`: the master whose manager holds
    /// this slave (`TechnoClass+0x2DC`), and the Storage (`+0x33C`) of any
    /// object without a `miner`, written only by `sim::slave_manager`.
    #[serde(default)]
    pub slave: crate::sim::slave_manager::SlaveLink,
    /// The Foot's MegaMission order, the attack-move (`FootClass +0x5C4..+0x5D1`),
    /// owned by `sim::mission::mega_mission`.
    #[serde(default)]
    pub(crate) mega_mission: crate::sim::mission::mega_mission::MegaMission,
    /// Core disguise identity, timestamp, and reveal tuple, owned by
    /// `cloak_disguise`.
    #[serde(default)]
    pub disguise: Option<DisguiseRuntime>,
    /// A spawned child's SpawnOwner (`TechnoClass+0x2D4`), a [`SpawnOwner`]
    /// that `spawn_manager` owns.
    ///
    /// [`SpawnOwner`]: crate::sim::spawn_manager::SpawnOwner
    #[serde(default)]
    pub spawn_owner_id: crate::sim::spawn_manager::SpawnOwner,
    /// Techno+294 owned manager or borrowed plane/building link; Airstrike
    /// owns both the relationship and its cancellation/removal lifecycle.
    #[serde(default)]
    pub airstrike: crate::sim::airstrike::AirstrikeState,
    /// The victim side of mind control (`TechnoClass+0x2C0` MindControlledBy,
    /// `+0x2C8` the ring anim), written only by `capture_manager`.
    #[serde(default)]
    pub mind_control: crate::sim::capture_manager::MindControlLink,
    /// Foot `+0x68F..+0x691`, cleared by the Foot constructor
    /// (`0x004D33D2..0x004D33DE`) and written only by `sim::building_entry`.
    #[serde(default)]
    pub(crate) building_entry: crate::sim::building_entry::BuildingEntryLatches,
    /// Shared signed Techno+0x2FC, with aircraft release/dock state where
    /// applicable. The `ammo` owner exposes the count's native mutations.
    ammo: Option<TechnoAmmo>,
    /// Techno+1FC/+204, constructed running at (binary frame,0) by
    /// TechnoClass6F2CE7..6F2CF3. Independent of the weapon rearm clock.
    ammo_reload_timer: crate::sim::timer::CdTimer,
    /// The spot an infantryman holds in its cell, an [`InfantrySpot`] cache
    /// that `movement::foot_mark` owns.
    ///
    /// [`InfantrySpot`]: crate::sim::movement::foot_mark::InfantrySpot
    pub(crate) sub_cell: crate::sim::movement::foot_mark::InfantrySpot,
    /// `Crushable=` and `DeployedCrushable=`, a [`CrushableFacts`] that
    /// construction stamps.
    ///
    /// [`CrushableFacts`]: crate::sim::world::CrushableFacts
    pub(crate) crushable_facts: crate::sim::world::CrushableFacts,
    /// Techno `+0x2A4`, a [`CrushImmunity`] that `sim::deploy` owns.
    ///
    /// [`CrushImmunity`]: crate::sim::deploy::CrushImmunity
    #[serde(default)]
    pub(crate) native_crush_immunity: crate::sim::deploy::CrushImmunity,
    /// The image a harvester shows while it unloads, an [`UnloadImage`] that
    /// `miner::refinery_dock` owns.
    ///
    /// [`UnloadImage`]: crate::sim::miner::UnloadImage
    pub display_type_override: crate::sim::miner::UnloadImage,
    /// Techno `+0x338`, a [`CapturedInfantryType`] that `world::world_orders`
    /// owns.
    ///
    /// [`CapturedInfantryType`]: crate::sim::world::CapturedInfantryType
    pub(crate) capture_infantry_type_index: crate::sim::world::CapturedInfantryType,
    /// A Unit's `IdleWanderDirection` (`+0x6D4`), an [`IdleWander`] that
    /// `sim::visceroid` owns.
    ///
    /// [`IdleWander`]: crate::sim::visceroid::IdleWander
    #[serde(default)]
    pub(crate) idle_wander: crate::sim::visceroid::IdleWander,
    /// Infantry+6D9, initialized clear at517A98. Building crew producers
    /// mark it before death Unlimbo443127 or after sale Unlimbo44A747;
    /// placement, ownership transfer and removal never clear it.
    #[serde(default)]
    nominal_survivor: bool,
    /// The deploy animation (`TechnoClass+0x130`) and Jumpjet landing request
    /// (`+0x134`), a [`DeployAttachment`] that `game_entity::simple_deploy`
    /// owns.
    ///
    /// [`DeployAttachment`]: simple_deploy::DeployAttachment
    deploy_attachment: simple_deploy::DeployAttachment,
    /// Unit+0x68C: runtime Deploy continuation, not the type's DeployToFire;
    /// a [`DeployContinuation`] that `mcv_deploy` owns.
    ///
    /// [`DeployContinuation`]: crate::sim::mcv_deploy::DeployContinuation
    #[serde(default)]
    pub(crate) mcv_deploy_pending: crate::sim::mcv_deploy::DeployContinuation,
    /// Foot `+0x688`, a [`RetargetAfterStop`] that `combat::greatest_threat`
    /// owns.
    ///
    /// [`RetargetAfterStop`]: crate::sim::combat::greatest_threat::RetargetAfterStop
    #[serde(default)]
    pub(crate) foot_retarget_after_stop: crate::sim::combat::greatest_threat::RetargetAfterStop,
    /// SuspendedTarCom (`TechnoClass+0x2B8`), a [`SuspendedTarget`] that
    /// `mission::authority` owns.
    ///
    /// [`SuspendedTarget`]: crate::sim::mission::authority::SuspendedTarget
    pub suspended_attack_target: crate::sim::mission::authority::SuspendedTarget,
    /// Active House/base-defence recruitment, archive and attacker-cooldown
    /// bytes. Snapshot migration defaults reproduce Techno construction.
    #[serde(default)]
    pub(crate) base_defense_response: BaseDefenseResponseState,
    /// The actual Spark system link (`TechnoClass+0x308`), shared by
    /// FireAt and Cyborg AI; particles::spawn owns its mutations.
    #[serde(default)]
    pub(crate) spark_particle_system: crate::sim::particles::spawn::AttachedParticleSystem,
    /// The Fire system link (`TechnoClass+0x304`) FireAt's
    /// `UseFireParticles` arm creates (`0x006FF1A7`). It is released by
    /// [`Self::release_fire_particle_system`].
    #[serde(default)]
    pub(crate) fire_particle_system: crate::sim::particles::spawn::AttachedParticleSystem,
    /// The Railgun system link (`TechnoClass+0x314`) FireAt's `IsRailgun`
    /// arm creates; it gates the next railgun shot until the system expires.
    #[serde(default)]
    pub(crate) railgun_particle_system: crate::sim::particles::spawn::AttachedParticleSystem,
    /// The damage-Smoke system handle (`TechnoClass+0x310`), a
    /// [`DamageSmoke`] that `particles::spawn` owns.
    ///
    /// [`DamageSmoke`]: crate::sim::particles::spawn::DamageSmoke
    #[serde(default)]
    pub damage_smoke_system_id: crate::sim::particles::spawn::DamageSmoke,
    /// The passengers a transport's Unload keeps aboard (`UnitClass+0x6E4`),
    /// an [`UnloadKeep`] that `transport_unload` owns.
    ///
    /// [`UnloadKeep`]: crate::sim::transport_unload::UnloadKeep
    #[serde(default)]
    pub(crate) transport_unload_keep_count: crate::sim::transport_unload::UnloadKeep,
    /// The Ares 3.0 TechnoExt and BuildingExt state, an [`AresPart`] kept out
    /// of line and only once Ares code writes it.
    #[serde(default)]
    pub(crate) ares: Sparse<AresPart>,
}

/// The Ares 3.0 extension state of an object (its TechnoExt and BuildingExt
/// fields). A [`Sparse`] in [`Seldom::ares`] holds it, and only code that
/// runs while Ares plays ([`RuleSet::ares`]) writes it, so a stock game's
/// objects read the shared default and store nothing. Each field keeps its
/// owning module and visibility.
///
/// [`RuleSet::ares`]: crate::rules::ruleset::RuleSet::ares
#[derive(Debug, Clone, Default, PartialEq, serde::Serialize, serde::Deserialize)]
pub(crate) struct AresPart {
    /// Ares builtin attachments: ordered instance vector, owned by attach_effect.
    #[serde(default)]
    attach_effects: attach_effect::AttachEffects,
    /// Ares100460A0's derived `Techno+0x160` and `+0x158`, while the
    /// attachments make them differ from the permanent crate baselines
    /// (Ext+80 and Ext+88, [`CrateMultipliers`]); `None` reads the baseline.
    /// Owned by attach_effect.
    ///
    /// [`CrateMultipliers`]: crate::sim::crates::CrateMultipliers
    #[serde(default)]
    attached_firepower: Option<crate::util::native_x87::NativeF64Bits>,
    #[serde(default)]
    attached_armor: Option<crate::util::native_x87::NativeF64Bits>,
    /// Ares100460A0's derived Foot `+0x580`, likewise against the Ext+90
    /// baseline; set together with `FootSpeedState`'s `attached` byte.
    #[serde(default)]
    attached_speed: Option<crate::util::native_x87::NativeF64Bits>,
    /// Ares RecalculateStats1004617D/1004613B ORs descriptor+38 into the
    /// raw cloak capability, leaving the permanent crate Ext+98 alone
    /// ([`StealthAbility`](crate::sim::cloak_disguise::StealthAbility)).
    #[serde(default)]
    attached_cloak: bool,
    /// Ares BuildingExt+0x50 `SecretLab_Placed` (constructor false): the
    /// lab's UpdateSecretLab (10013700) has rolled its boon
    /// (`sim::secret_lab`).
    #[serde(default)]
    ares_secret_lab_placed: bool,
    /// Ares3.0 TechnoExt+40, initialized by1004A776..1004A791 and
    /// transferred by10045B54. Capture preserves this Country identity.
    original_factory_country: Option<crate::rules::ruleset::CountryIdx>,
    /// Ares3.0 TechnoExt+8 `idxSlot_Wave`: the weapon index (a BYTE) of the
    /// last wave this object fired. CreateWave 10055160 writes it before the
    /// WaveClass constructor; WaveClass_Update_Beam 10057290 reads it for the
    /// owner's range test and GetFLH.
    #[serde(default)]
    ares_wave_weapon_slot: u8,
    /// A building's Ares Prism network (BuildingExt `+0x10`), an
    /// [`AresPrismForwarding`] that `techno_ai::building_missions` owns.
    ///
    /// [`AresPrismForwarding`]: crate::sim::world::AresPrismForwarding
    #[serde(default)]
    pub(crate) ares_prism: crate::sim::world::AresPrismForwarding,
    /// An Ares chronoshifted building (BeingWarpedOut `+0x270` with
    /// BuildingExt `AboutToChronoshift`), from the ChronoWarp's arm until
    /// ChronoWarpStateMachine puts it back (`superweapon::chronosphere`).
    #[serde(default)]
    ares_chronoshifting: bool,
    /// The DropPod locomotor an Ares DropPod launch gives a Foot
    /// (TechnoExt::CreateWithDroppod `10044030`), piggybacking the Foot's
    /// own locomotor until it lands (`superweapon::drop_pod`).
    #[serde(default)]
    ares_drop_pod: Option<crate::sim::superweapon::drop_pod::DropPodFlight>,
    /// Ares 3.0 TechnoExt `AltOccupation` (`+0x99`, set at `+0x9A`): whether
    /// a Unit's last raw mark (vt+0xF0) chose the deck plane, which its next
    /// unmark also clears. Only `Simulation::track_raw_mark_at` writes it.
    #[serde(default)]
    ares_alt_occupation: Option<bool>,
    /// Ares TechnoExt+1C PoweredUnitClass of a `PoweredBy=` type, owned by
    /// `sim::powered_by`.
    #[serde(default)]
    pub(crate) powered_by: Option<crate::sim::powered_by::PoweredBySource>,
    /// Ares TechnoExt+18 JammerClass and BuildingExt+40 RegisteredJammers,
    /// owned by `sim::radar_jammer`.
    #[serde(default)]
    pub(crate) radar_jam: crate::sim::radar_jammer::RadarJamState,
    /// Ares BuildingExt+4C SensorArrayActiveCounter, owned by
    /// `sim::sensor_lifecycle`.
    #[serde(default)]
    pub(crate) sensor_array_counter: crate::sim::sensor_lifecycle::SensorArrayCounter,
    /// Ares BuildingExt DockReloadTimers, owned by
    /// `sim::docking::airfield_reload`.
    #[serde(default)]
    pub(crate) ares_dock_reload_timers: crate::sim::docking::airfield_reload::DockReloadTimers,
    /// A firestorm wall section's FirestormWallFrame (Building+0x61C),
    /// owned by `sim::ares_firestorm`.
    #[serde(default)]
    pub(crate) ares_firestorm_wall: crate::sim::ares_firestorm::FirestormWallFrame,
    /// Ares TechnoExt+0x44 SonarTimer (constructor stopped): while it runs,
    /// CloakDisallowed (10043A40) keeps the object from cloaking.
    /// SW_SonarPulse::Activate100753A0 and the warhead `Sonar.Duration`
    /// aftermath (1004AB50, `vehicle_theft::driver_kill`) extend it.
    #[serde(default)]
    pub(crate) sonar_timer: crate::sim::timer::CdTimer,
    #[serde(default)]
    pub(crate) vehicle_driver: crate::sim::vehicle_theft::VehicleDriverState,
    /// Ares TechnoExt+A8/AC, owned by sim::bounty; presentation only.
    #[serde(default)]
    pub(crate) bounty_display: crate::sim::bounty::BountyDisplayState,
    /// Ares TechnoExt+50 DisableWeaponTimer (allocator 10042CA0: StartTime
    /// -1, TimeLeft 0). The ReceiveDamage aftermath starts it with
    /// `DisableWeapons.Duration` (`vehicle_theft::driver_kill`); GetFireError
    /// answers Rearm while it runs (`combat::fire_error_world`).
    #[serde(default)]
    pub(crate) ares_disable_weapons: crate::sim::timer::CdTimer,
    /// Ares TechnoExt+0x5C SelfHealingCombatTimer (StartTime -1, TimeLeft
    /// 0). The ReceiveDamage aftermath starts it with the type's
    /// `SelfHealing.CombatDelay` (`vehicle_theft::driver_kill`); while it
    /// runs, GetSelfHealAmount (10044E80, `combat::veterancy`) heals nothing.
    #[serde(default)]
    pub(crate) ares_self_heal_combat: crate::sim::timer::CdTimer,
    /// A building's DisplayProductionTo (`BuildingClass+0x210`), which only
    /// Ares writes: a [`DisplayProductionTo`] that `sim::spy_infiltration`
    /// owns.
    ///
    /// [`DisplayProductionTo`]: crate::sim::spy_infiltration::DisplayProductionTo
    #[serde(default)]
    pub(crate) display_production_to: crate::sim::spy_infiltration::DisplayProductionTo,
    /// A building's Ares `OwnerBeforeRaid` (BuildingExt `+0x8`), a
    /// [`RaidState`] that `sim::ares_garrison` owns.
    ///
    /// [`RaidState`]: crate::sim::ares_garrison::RaidState
    #[serde(default)]
    pub(crate) ares_raid: crate::sim::ares_garrison::RaidState,
    /// The Ares TechnoExt `PayloadCreated` (`+0x9E`), an
    /// [`InitialPayloadState`] that `sim::ares_transports` owns.
    ///
    /// [`InitialPayloadState`]: crate::sim::ares_transports::InitialPayloadState
    #[serde(default)]
    pub(crate) ares_initial_payload: crate::sim::ares_transports::InitialPayloadState,
    /// Ares BuildingExt CashUpgradeTimers (`+0x54`, `+0x60`, `+0x6C`): one
    /// per upgrade slot, at TimerStruct's default (no anchor, nothing left)
    /// until Ares' ProduceCash hooks start them (`sim::credit_income`).
    /// Hashed while started.
    #[serde(default)]
    pub(crate) cash_upgrade_timers: [crate::sim::timer::CdTimer; 3],
    /// The type's Ares `FactoryPlant.Multiplier` when it is not 1.0, retained
    /// beside the object's tracking facts, whose `Cost_Of` reads it
    /// (`sim::house_tracking::retained_plant_multiplier`). Hashed while set.
    #[serde(default)]
    pub(crate) factory_plant_multiplier: Option<crate::util::native_x87::NativeF64Bits>,
}

impl crate::util::sparse::SparseDefault for AresPart {
    fn sparse_default() -> &'static Self {
        static DEFAULT: std::sync::LazyLock<AresPart> = std::sync::LazyLock::new(AresPart::default);
        &DEFAULT
    }
}

mod behind_indicator;
mod construction_stage;
mod gunner;
mod simple_deploy;
mod voxel_recoil;

#[cfg(test)]
#[test]
fn a_stock_game_rejects_saved_delivery_base_override_and_keeps_base_space() {
    let mut entity = GameEntity::test_default_of_category(
        1,
        "YARD",
        "Americans",
        20,
        20,
        EntityCategory::Structure,
    );

    fn finish_building_construction_for_test(
        &mut self,
        stage: &mut crate::sim::stage::StageClass,
        mission: &mut crate::sim::mission::MissionCom,
    );

    fn install_teleport_state_for_test(
        &mut self,
        state: Option<vera20k_sim_world::sim::movement::teleport_state::TeleportState>,
    );
}

#[cfg(any(test, feature = "test-support"))]
impl GameEntityFixtures for GameEntity {
    fn install_building_up(
        &mut self,
        stage: &mut crate::sim::stage::StageClass,
        mission: &mut crate::sim::mission::MissionCom,
        entry: crate::sim::building_construction::BuildingUp,
        now: i32,
    ) {
        use crate::sim::building_construction::ConstructionEntry;
        let (control, mode) = entry.into_parts();
        self.bind_building_construction_control(control);
        self.begin_building_body(
            stage,
            *mission,
            crate::sim::building_construction::BuildingBodyMode::Construction,
            now,
        );
        crate::sim::mission::authority::queue_entity_mission_deferred(
            self,
            mission,
            crate::sim::mission::MissionId::from_known(
                crate::sim::mission::MissionType::Construction,
            ),
        );
        match mode {
            ConstructionEntry::Queued => {}
            ConstructionEntry::Commenced => {
                crate::sim::mission::authority::commence_entity_mission(self, mission, now as u32);
            }
            ConstructionEntry::DeployReady => self.mission_leaf.set_building_ready_latch(1),
            ConstructionEntry::WatchingReady => {
                crate::sim::mission::authority::commence_entity_mission(self, mission, now as u32);
                mission.set_handler_state(1);
                self.mission_leaf.set_building_ready_latch(1);
            }
        }
    }

    fn finish_building_construction_for_test(
        &mut self,
        stage: &mut crate::sim::stage::StageClass,
        mission: &mut crate::sim::mission::MissionCom,
    ) {
        crate::sim::mission::authority::queue_entity_mission_deferred(
            self,
            mission,
            crate::sim::mission::MissionId::from_known(crate::sim::mission::MissionType::Guard),
        );
        crate::sim::mission::authority::commence_entity_mission(self, mission, 0);
        self.initialize_building_idle_body(stage, 0);
        self.mission_leaf.set_building_ready_latch(0);
    }

    fn install_teleport_state_for_test(
        &mut self,
        state: Option<vera20k_sim_world::sim::movement::teleport_state::TeleportState>,
    ) {
        if self
            .locomotor
            .as_ref()
            .is_none_or(|l| !l.has_teleport_instance())
        {
            if state.is_none() {
                return;
            }
            let teleport = crate::sim::movement::locomotor::LocomotorState::for_test_kind(
                crate::rules::locomotor_type::LocomotorKind::Teleport,
            );
            if let Some(active) = self.locomotor.take() {
                // Supplied Foot warp flags must not reclassify an already
                // active Walk/Drive fixture or discard its paid state. Keep
                // the effect in the same suspended-instance view used above.
                self.locomotor = Some(
                    crate::sim::movement::locomotion::piggyback::suspend_effect_for_test(
                        active, teleport,
                    ),
                );
            } else {
                self.locomotor = Some(teleport);
            }
        }
        let runtime = self
            .locomotor
            .as_mut()
            .unwrap()
            .teleport_instance_for_test_mut()
            .unwrap();
        runtime.install_state_for_test(state);

    }
}

/// [`GameEntityFixtures`] run through the store: the entity's stage and
/// mission come from its hot row.
#[cfg(any(test, feature = "test-support"))]
pub trait EntityStoreFixtures {
    fn install_building_up_for_test(
        &mut self,
        stable_id: u64,
        entry: crate::sim::building_construction::BuildingUp,
        now: i32,
    );

    fn finish_building_construction_for_test(&mut self, stable_id: u64);
}

#[cfg(any(test, feature = "test-support"))]
impl EntityStoreFixtures for crate::sim::entity_store::EntityStore {
    fn install_building_up_for_test(
        &mut self,
        stable_id: u64,
        entry: crate::sim::building_construction::BuildingUp,
        now: i32,
    ) {
        if let Some((entity, mut hot)) = self.hot_slot_mut(stable_id) {
            let (stage, mission) = hot.stage_and_mission_mut();
            entity.install_building_up(stage, mission, entry, now);
        }
    }

    fn finish_building_construction_for_test(&mut self, stable_id: u64) {
        if let Some((entity, mut hot)) = self.hot_slot_mut(stable_id) {
            let (stage, mission) = hot.stage_and_mission_mut();
            entity.finish_building_construction_for_test(stage, mission);
        }
    }
}

/// The GameEntity queries that read world state the runtime owns: the fog
/// and house alliances a disguise asks about.
pub trait GameEntityRuntime {
    /// vtable `+0xC8` `IsDisguisedTo(observer)` for a represented object: the
    /// inputs of [`is_disguised_to`](crate::sim::cloak_disguise::is_disguised_to) read from live state. `HouseClass::IsAlliedWith
    /// @ 0x004F9A90` is one-way (the asker's ally bits): the object's owner asks
    /// about the observer, then the observer about the house it wears (`+0x51C`).
    /// Unit746750/Infantry5227F0; DrawExtras6F5357 also consumes this query.
    /// Callers: `Evaluate_Candidate` (`0x006F84B1`), `ShouldRetaliate`
    /// (`0x00708899`) and `UnitClass::Should_Crush_It` (`0x00743A26`).
    fn is_disguised_to(
        &self,
        observer: InternedId,
        fog: Option<&crate::sim::vision::FogState>,
        alliances: Option<&crate::sim::house_diplomacy::HouseAlliances>,
        interner: &crate::sim::intern::StringInterner,
    ) -> bool;

    /// Whether `player` sees this object disguised with no house behind it:
    /// `+0xC8` ([`Self::is_disguised_to`]) with `+0xD0(1)`
    /// ([`GameEntity::disguise_house`]) NULL, as for a Mirage worn as terrain to an
    /// enemy that cannot see through it. DrawExtras then skips the hover
    /// health bar (`0x006F5E4B..0x006F5E70`), Flash skips its write and
    /// `ObjectClass::Is_Selectable` (`+0x138`, `0x005F6C30`) refuses.
    fn disguise_hides_house_from(
        &self,
        player: InternedId,
        fog: Option<&crate::sim::vision::FogState>,
        alliances: Option<&crate::sim::house_diplomacy::HouseAlliances>,
        interner: &crate::sim::intern::StringInterner,
    ) -> bool;
}

impl GameEntityRuntime for GameEntity {
    fn is_disguised_to(
        &self,
        observer: InternedId,
        fog: Option<&crate::sim::vision::FogState>,
        alliances: Option<&crate::sim::house_diplomacy::HouseAlliances>,
        interner: &crate::sim::intern::StringInterner,
    ) -> bool {
        let Some(disguise) = self.active_disguise() else {
            return false;
        };
        // Building and Aircraft keep the Techno base (`0x0041C020`): the raw
        // `+0x1D8` flag, whoever asks.
        if matches!(
            self.category(),
            crate::map::entities::EntityCategory::Structure
                | crate::map::entities::EntityCategory::Aircraft
        ) {
            return disguise.disguised();
        }
        let allied = |asker: InternedId, other: InternedId| {
            crate::sim::combat::combat_weapon::is_ally_by_object(alliances, interner, asker, other)
        };
        crate::sim::cloak_disguise::is_disguised_to(
            disguise.disguised(),
            allied(self.owner(), observer),
            fog.is_some_and(|fog| {
                fog.detects_disguise_for_house(observer, self.position.rx(), self.position.ry())
            }),
            disguise
                .disguised_as_house()
                .is_some_and(|fake| allied(observer, fake)),
            disguise.disguised_as_house().is_some(),
        )
    }

    fn disguise_hides_house_from(
        &self,
        player: InternedId,
        fog: Option<&crate::sim::vision::FogState>,
        alliances: Option<&crate::sim::house_diplomacy::HouseAlliances>,
        interner: &crate::sim::intern::StringInterner,
    ) -> bool {
        self.disguise_house(true, Some(player), false).is_none()
            && self.is_disguised_to(player, fog, alliances, interner)
    }
}

/// AircraftUnlimbo4143A8..4143F2, only after Foot placement succeeds.
/// GetWeapon(0) uses the same tier/slot authority as production combat.
/// Phobos `IsALoaner` supplies the whole +3D4 answer when authored.
pub(crate) fn retain_aircraft_unlimbo_control(
    entity: &mut GameEntity,
    rules: &crate::rules::ruleset::RuleSet,
    type_id: &str,
) {
    if !entity.category().is_aircraft() {
        return;
    }
    let Some(object) =
        rules.object_in_category(crate::rules::object_type::ObjectCategory::Aircraft, type_id)
    else {
        return;
    };
    // Phobos AircraftClass_UnLimbo_CargoPlane @ 0x4143A8: an authored
    // IsALoaner writes +0x3D4 and skips the stock branches below;
    // SkipGameCode 0x4143F2 resumes at the UnLimbo tail.
    if rules.phobos()
        && let Some(is_a_loaner) = object.phobos_is_a_loaner()
    {
        entity.seldom.mission_only.apply_is_a_loaner(is_a_loaner);
        return;
    }
    let camera =
        crate::sim::combat::combat_weapon::primary_for_tier(object, entity.veterancy.rank())
            .and_then(|id| rules.weapon(id))
            .is_some_and(|weapon| weapon.camera);
    if !object.selectable || !object.landable || camera {
        entity.seldom.mission_only.mark();
    }
}

#[cfg(all(test, tests_sim_c_g))]
mod tests {
    use super::*;

    /// Ares ReloadAmount/EmptyReloadAmount (Ares.dll 10047A70, hook
    /// 0x6FB05B): Reload adds `EmptyReloadAmount` to an empty count, else
    /// `ReloadAmount`, capped by `Ammo=`; a negative amount stops at zero.
    #[test]
    fn ares_reload_adds_the_type_amounts() {
        let _ares = crate::rules::ares_switch::read_ares_way(true);
        let rules =
            crate::rules::ruleset::RuleSet::from_ini(&crate::rules::ini_parser::IniFile::from_str(
                "[VehicleTypes]\n0=MTNK\n1=DRAIN\n[MTNK]\nAmmo=5\nReload=10\nReloadAmount=2\n\
             EmptyReloadAmount=4\n[DRAIN]\nAmmo=5\nReload=10\nReloadAmount=-3\n",
            ))
            .unwrap();
        let reload = |name: &str, from: i32| {
            let object = rules.object(name).unwrap();
            let mut entity = GameEntity::test_default(1, name, "Americans", 10, 20);
            let mut ammo = TechnoAmmo::new(5);
            ammo.set_current_for_test(from);
            entity.install_ammo_for_test(Some(ammo));
            entity.reload_techno_ammo(object, 0, rules.ares());
            entity.ammo().unwrap().current()
        };
        assert_eq!(
            (reload("MTNK", 0), reload("MTNK", 1), reload("MTNK", 4)),
            (4, 3, 5)
        );
        assert_eq!((reload("DRAIN", 4), reload("DRAIN", 2)), (1, 0));
    }

    /// StartReloading6FB080's `Reload + ReloadIncrement * q * q` with `q` the
    /// ammo count over `PipWrap=`: the overflowing pair (`i32::MIN` over -1)
    /// no longer panics, and an ordinary pair keeps IDIV's quotient.
    #[test]
    fn reload_duration_divides_by_pip_wrap_without_overflow() {
        let rules =
            crate::rules::ruleset::RuleSet::from_ini(&crate::rules::ini_parser::IniFile::from_str(
                "[VehicleTypes]\n0=ODD\n1=WRAP\n\
                 [ODD]\nAmmo=5\nReload=10\nReloadIncrement=1\nPipWrap=-1\n\
                 [WRAP]\nAmmo=9\nReload=10\nReloadIncrement=1\nPipWrap=2\n",
            ))
            .unwrap();
        let duration = |name: &str, current: i32| {
            let mut entity = GameEntity::test_default(1, name, "Americans", 10, 20);
            let mut ammo = TechnoAmmo::new(5);
            ammo.set_current_for_test(current);
            entity.install_ammo_for_test(Some(ammo));
            entity.start_reloading_ammo(rules.object(name).unwrap(), 0);
            entity.ammo_reload_timer().remaining(0)
        };
        // i32::MIN wraps; MIN * MIN wraps to 0, so the clock runs Reload.
        assert_eq!(duration("ODD", i32::MIN), 10);
        // -7 / 2 truncates toward zero to -3: 10 + 9.
        assert_eq!(duration("WRAP", -7), 19);
    }

    fn native_cloak_fixture() -> &'static serde_json::Value {
        crate::test_fixture::json("tools/procedural_drawing_oracle/translucent_blitter_a.json")
    }

    #[test]
    fn visual_character_matches_original_executed_transition_controls() {
        let native = native_cloak_fixture();
        let rows = native["cloak_transition"].as_array().unwrap();
        assert_eq!(rows.len(), 256);
        let mut entity = GameEntity::test_default(1, "MTNK", "Americans", 10, 20);
        for row in rows {
            let mut cloak = CloakRuntime::new(0);
            cloak.set_state_for_test(row["state"].as_i64().unwrap() as i32);
            cloak.set_depth_for_test(row["depth"].as_i64().unwrap() as u32);
            entity.install_cloak(Some(Box::new(cloak)));
            let owned = row["owned"].as_bool().unwrap();
            let query = if row["force"].as_bool().unwrap() {
                crate::sim::cloak_disguise::VisualCharacterQuery::sensor(false, false, false)
            } else {
                crate::sim::cloak_disguise::VisualCharacterQuery::screen(
                    true, false, false, false, false, false,
                )
            };
            assert_eq!(
                entity.visual_character(row["stage"].as_i64().unwrap() as i32, false, owned, query),
                row["character"].as_u64().unwrap() as u8,
                "native control {row}"
            );
        }
    }

    #[test]
    fn live_contacts_are_per_entity_and_idempotent() {
        let mut contacted = GameEntity::test_default(1, "MTNK", "Americans", 30, 40);
        let unrelated = GameEntity::test_default(2, "MTNK", "Americans", 31, 40);

        contacted.mark_live_contact_with(100);
        contacted.mark_live_contact_with(100);

        assert_eq!(contacted.seldom.radio_contacts.len(), 1); // idempotent — one slot used
        assert!(contacted.has_live_contact_with(100));
        assert!(!unrelated.has_live_contact_with(100));

        contacted.clear_live_contact_with(100);
        assert!(!contacted.has_live_contact_with(100));
    }
}

#[cfg(all(test, tests_sim_c_g))]
mod lifecycle_tests {
    use super::*;

    #[test]
    fn lifecycle_authority_state_axes_are_independent() {
        use crate::sim::world::ObjectLifecycle;

        let e = GameEntity::test_default(1, "E1", "Americans", 3, 3);
        let mut status = HotStatus::default();
        let mut order = crate::sim::world::LogicVector::new();
        assert_eq!(status.lifecycle(), ObjectLifecycle::default());
        assert!(!order.contains(e.stable_id()));
        assert!(!e.seldom.removal_facts.dirty_rect_eligible());
        assert!(!e.seldom.kill_record.is_recorded());

        // Exercise every combination without deriving one fact from another.
        for bits in 0u8..64 {
            status
                .lifecycle_mut_for_test()
                .set_object_alive_for_test(bits & 0b00_0001 != 0);
            status
                .lifecycle_mut_for_test()
                .set_in_limbo_for_test(bits & 0b00_0010 != 0);
            status
                .lifecycle_mut_for_test()
                .set_cell_marked_for_test(bits & 0b00_0100 != 0);
            order.set_order_for_test(if bits & 0b00_1000 != 0 {
                vec![e.stable_id()]
            } else {
                vec![]
            });
            status
                .death_mut_for_test()
                .set_dying_for_test(bits & 0b01_0000 != 0);
            let mut health = Health::new(0);
            health.set_for_test(if bits & 0b10_0000 != 0 { 1 } else { 0 });

            assert_eq!(status.is_object_alive(), bits & 0b00_0001 != 0);
            assert_eq!(status.in_limbo(), bits & 0b00_0010 != 0);
            assert_eq!(status.cell_marked(), bits & 0b00_0100 != 0);
            assert_eq!(order.contains(e.stable_id()), bits & 0b00_1000 != 0);
            assert_eq!(status.is_dying(), bits & 0b01_0000 != 0);
            assert_eq!(health.is_alive(), bits & 0b10_0000 != 0);
            assert_eq!(
                status.is_active(),
                status.lifecycle().object_alive() && !status.death().is_dying(),
            );
        }
    }
}

#[cfg(all(test, tests_sim_c_g))]
mod mission_shadow_tests {
    use super::*;
    use crate::sim::mission::state::MissionTestFixture;
    use crate::sim::mission::{MissionDispatchTimer, MissionId, MissionType};

    #[test]
    fn mission_round_trips_through_serde() {
        let e = GameEntity::test_default(1, "E1", "Americans", 3, 3);
        let mut hot = crate::sim::entity_store::HotRow::constructed(0, 100);
        hot.mission_mut_for_test()
            .apply_test_fixture(MissionTestFixture {
                current: MissionId::from_known(MissionType::Attack),
                suspended: MissionId::NONE,
                queued: MissionId::from_known(MissionType::Guard),
                movement_bypass_latch: 0,
                handler_state: 0,
                mission_start_frame: 0,
                ai_counter: 99,
                dispatch_timer: MissionDispatchTimer::at_frame(0),
            });
        let wire = GameEntityWireRef::from_parts(
            &e,
            hot,
            &crate::util::sparse::Sparse::EMPTY,
            None,
            None,
            crate::sim::combat::BerserkState::CALM,
            None,
            &crate::util::sparse::Sparse::EMPTY,
            None,
            &crate::util::sparse::Sparse::EMPTY,
            None,
            None,
            &crate::sim::combat::parasite_state::FootParasite::UNLINKED,
        );
        let json = serde_json::to_string(&wire).expect("serialize entity");
        assert!(
            json.contains("mission"),
            "mission must round-trip — present in serialized form"
        );
        let restored: GameEntityWire = serde_json::from_str(&json).expect("deserialize entity");
        let (_, restored_hot, _, _, _, _, _, _, _, _, _, _, _) = restored.into_parts();
        assert_eq!(
            restored_hot.mission().current(),
            MissionId::from_known(MissionType::Attack)
        );
        assert_eq!(
            restored_hot.mission().queued(),
            MissionId::from_known(MissionType::Guard)
        );
        assert_eq!(restored_hot.mission().ai_counter(), 99);
    }
}
