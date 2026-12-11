//! The optional per-frame CSV recorder.
//!
//! It writes one row per rendered
//! frame to `perf/perf-<unix_nanos>-<pid>.csv` under the process data folder
//! (or the working directory), with every SIM phase, render phase, path batch
//! counter, process counter and the GPU mean. All of these are derived timing
//! owned outside the simulation; nothing here is hashed or affects gameplay.
//!
//! This is a tool, not a game feature: desktop `perf` builds record by default;
//! Android builds require the launcher's explicit opt-in, including standard
//! builds. A disabled
//! Android recorder returns before sampling or formatting a frame, and the
//! simulation profiling clock remains off until recording or another diagnostic
//! requests it.

use std::fs::File;
use std::io::{BufWriter, Write as _};
use std::path::PathBuf;

use vera20k_core::sim::frame_profile::{FramePhases, PHASE_KEYS};
use vera20k_core::sim::movement::PathBatchStats;

use crate::app::presentation::render::RENDER_PHASE_KEYS;
use crate::app::presentation::render::RenderPhases;
use crate::app::process_stats::ProcessStatsSampler;
use crate::util::time::Duration;

/// Per-frame particle and render-pass counters recorded by the `perf` build.
#[derive(Debug, Clone, Copy, Default, PartialEq, Eq)]
pub(crate) struct RenderPerfStats {
    pub render_particles: Duration,
    pub particles_drawn: usize,
    pub translucent_particles_drawn: usize,
    pub render_passes: usize,
    pub render_submissions: usize,
    pub packed_stages: usize,
    pub packed_waves: usize,
    pub packed_passes: usize,
    pub packed_pieces: usize,
}

/// Flush the buffered CSV every this many frames, besides `Drop`.
const FLUSH_EVERY: u64 = 30;

/// A CSV segment is closed before a row would take it past this size.
const MAX_SEGMENT_BYTES: u64 = 10 * 1024 * 1024;

/// The SIM-side part of one perf row, captured at the tick's tail where the
/// live runtime is guaranteed home. Kept by the [`PerfRecorder`] so the
/// present — which may run beside a lent tick, when `home_runtime()` is
/// `None` — can read the most recently committed tick instead of seeing an
/// empty snapshot. This is what keeps the CSV from being ~99% blank under
/// load.
#[derive(Clone, Copy)]
struct PerfTickSnapshot {
    tick: u64,
    binary_frame: u32,
    objects: usize,
    houses: usize,
    particle_systems: usize,
    particles: usize,
    sim_particles: Option<Duration>,
    sim: Option<(FramePhases, Duration)>,
    path: Option<PathBatchStats>,
}

/// One frame's worth of recorded values, gathered by
/// [`PerfRecorder::record_frame`] from snapshots and derived ledgers only.
struct PerfRow {
    pub tick: u64,
    pub binary_frame: u32,
    pub wall_ms: f64,
    pub objects: usize,
    pub houses: usize,
    pub particle_systems: usize,
    pub particles: usize,
    pub sim_particles: Option<Duration>,
    /// The most recent completed SIM frame and its whole span.
    pub sim: Option<(FramePhases, Duration)>,
    pub render: Option<RenderPhases>,
    pub render_stats: RenderPerfStats,
    pub path: Option<PathBatchStats>,
    /// GPU mean from the destructive readback (windowed, lags a few frames).
    pub gpu_ms: Option<f32>,
}

pub(crate) struct PerfRecorder {
    enabled: bool,
    writer: Option<BufWriter<File>>,
    /// The CSV is created at the first recorded frame, not at construction, so
    /// a state that never presents a match frame (a unit test, a menu-only
    /// session) leaves no empty file behind.
    opened: bool,
    frames: u64,
    /// Own sampler so recording never competes with the dashboard's sampler.
    process: ProcessStatsSampler,
    /// The latest committed tick's SIM snapshot, written at the tick tail
    /// (runtime home) and read at present time (runtime may be lent). Keeps
    /// the CSV's SIM columns populated while a tick is on the SIM thread.
    last_tick: Option<PerfTickSnapshot>,
    /// The CSV segment being written (1-based) and the bytes it holds, header
    /// included.
    segment_index: u32,
    segment_bytes: u64,
    /// The header's length, which every segment starts with.
    header_bytes: u64,
    /// A segment is closed before a row would take it past this size.
    max_segment_bytes: u64,
    /// Where segments go, instead of the session or desktop folders (tests).
    output_dir: Option<PathBuf>,
    /// The desktop file stem shared by all of a run's segments.
    desktop_stem: String,
}

impl Default for PerfRecorder {
    fn default() -> Self {
        Self::new()
    }
}

impl PerfRecorder {
    pub(crate) fn is_enabled(&self) -> bool {
        self.enabled
    }

    pub(crate) fn new() -> Self {
        #[cfg(target_os = "android")]
        let enabled = android_recording_requested(crate::util::platform_dir::get());
        #[cfg(not(target_os = "android"))]
        let enabled = cfg!(feature = "perf");
        #[cfg(target_os = "android")]
        clear_current_session_marker();
        Self {
            enabled,
            writer: None,
            opened: false,
            frames: 0,
            process: ProcessStatsSampler::default(),
            last_tick: None,
            segment_index: 1,
            segment_bytes: 0,
            header_bytes: 0,
            max_segment_bytes: MAX_SEGMENT_BYTES,
            output_dir: None,
            desktop_stem: String::new(),
        }
    }

    /// Capture the committed tick's SIM snapshot. Called at the tick's tail,
    /// where the runtime is home; the rows of the draws that follow read it.
    pub(crate) fn note_committed_tick(&mut self, simulation: &crate::sim::world::Simulation) {
        if !self.enabled {
            return;
        }
        let particle_counts = simulation.particle_systems().counts();
        self.last_tick = Some(PerfTickSnapshot {
            tick: simulation.session().tick(),
            binary_frame: simulation.session().binary_frame(),
            objects: simulation.entities().len(),
            houses: simulation.houses().len(),
            particle_systems: particle_counts.systems,
            particles: particle_counts.particles,
            sim_particles: simulation.frame_profile().last_particles(),
            sim: simulation.frame_profile().last_frame(),
            path: simulation.path_batch_stats(),
        });
    }

    /// Record one presented in-game frame: its wall time, render phases and
    /// GPU mean (from the destructive, windowed readback).
    ///
    /// The SIM fields come from the snapshot captured at the last committed
    /// tick's tail, not from `home_runtime()` — while a tick is lent to the
    /// SIM thread the runtime is away, and reading it here left ~99% of rows
    /// blank under load. The snapshot persists across all draws of that tick
    /// instead. It is the most recent tick, not a sum of the ticks this
    /// picture spans: a "where the frame went" diagnostic, not a billing
    /// ledger.
    pub(crate) fn record_frame(
        &mut self,
        wall_ms: f64,
        render: RenderPhases,
        render_stats: RenderPerfStats,
        gpu_ms: Option<f32>,
    ) {
        if !self.enabled {
            return;
        }
        let (
            tick,
            binary_frame,
            objects,
            houses,
            particle_systems,
            particles,
            sim_particles,
            sim,
            path,
        ) = match self.last_tick {
            Some(snap) => (
                snap.tick,
                snap.binary_frame,
                snap.objects,
                snap.houses,
                snap.particle_systems,
                snap.particles,
                snap.sim_particles,
                snap.sim,
                snap.path,
            ),
            None => (0, 0, 0, 0, 0, 0, None, None, None),
        };
        self.record(PerfRow {
            tick,
            binary_frame,
            wall_ms,
            objects,
            houses,
            particle_systems,
            particles,
            sim_particles,
            sim,
            render: Some(render),
            render_stats,
            path,
            gpu_ms,
        });
    }

    /// Open the next CSV segment and write the header to it. With a
    /// diagnostics session the segments are `performance-001.csv`,
    /// `performance-002.csv`, ... in the session folder; otherwise the
    /// desktop convention `perf/perf-<unix_nanos>-<pid>.csv` (a later
    /// segment adds `-<index>`).
    fn open_segment(&mut self) -> Option<File> {
        let session = self
            .output_dir
            .clone()
            .or_else(|| crate::util::platform_dir::diagnostics_session_dir().map(PathBuf::from));
        let (dir, name) = if let Some(session) = session {
            // Never overwrite a segment an earlier recorder in this session wrote.
            let mut index = self.segment_index.max(1);
            loop {
                let candidate = format!("performance-{index:03}.csv");
                if !session.join(&candidate).exists() {
                    break;
                }
                index += 1;
            }
            self.segment_index = index;
            (session, format!("performance-{index:03}.csv"))
        } else {
            let mut dir = crate::util::platform_dir::get()
                .map(PathBuf::from)
                .unwrap_or_else(|| std::env::current_dir().unwrap_or_default());
            dir.push("perf");
            if self.desktop_stem.is_empty() {
                self.desktop_stem = format!(
                    "perf-{}-{}",
                    std::time::SystemTime::now()
                        .duration_since(std::time::UNIX_EPOCH)
                        .map_or(0, |d| d.as_nanos()),
                    std::process::id()
                );
            }
            let name = if self.segment_index <= 1 {
                format!("{}.csv", self.desktop_stem)
            } else {
                format!("{}-{:03}.csv", self.desktop_stem, self.segment_index)
            };
            (dir, name)
        };
        if let Err(error) = std::fs::create_dir_all(&dir) {
            log::warn!("perf: cannot create {}: {error}", dir.display());
            return None;
        }
        let path = dir.join(name);
        match File::create(&path) {
            Ok(mut file) => {
                let header = Self::header();
                if let Err(error) = file.write_all(header.as_bytes()) {
                    log::warn!("perf: cannot write header to {}: {error}", path.display());
                    return None;
                }
                self.header_bytes = header.len() as u64;
                self.segment_bytes = self.header_bytes;
                if let Err(error) = publish_current_session_marker(&path) {
                    log::warn!("perf: cannot publish current-session marker: {error}");
                }
                log::info!("perf: recording to {}", path.display());
                Some(file)
            }
            Err(error) => {
                log::warn!("perf: cannot create {}: {error}", path.display());
                None
            }
        }
    }

    /// The CSV header: base columns, then 30 SIM phases + total, 14 render
    /// phases, 12 particle/pass counters, 11 path-batch counters, 5 process
    /// counters, and the GPU mean.
    fn header() -> String {
        let mut columns = vec![
            "tick".to_owned(),
            "binary_frame".to_owned(),
            "wall_ms".to_owned(),
            "objects".to_owned(),
            "houses".to_owned(),
        ];
        columns.extend(PHASE_KEYS.iter().map(|key| format!("sim_{key}")));
        columns.push("sim_total_ms".to_owned());
        columns.extend(RENDER_PHASE_KEYS.iter().map(|key| format!("render_{key}")));
        columns.extend([
            "particle_systems".to_owned(),
            "particles".to_owned(),
            "sim_particles_ms".to_owned(),
            "render_particles_ms".to_owned(),
            "particles_drawn".to_owned(),
            "translucent_particles_drawn".to_owned(),
            "render_passes".to_owned(),
            "render_submissions".to_owned(),
            "packed_stages".to_owned(),
            "packed_waves".to_owned(),
            "packed_passes".to_owned(),
            "packed_pieces".to_owned(),
        ]);
        columns.extend([
            "path_waiting".to_owned(),
            "path_searched".to_owned(),
            "path_answered".to_owned(),
            "path_left_out".to_owned(),
            "path_steps".to_owned(),
            "path_urgency2_steps".to_owned(),
            "path_urgency1_steps".to_owned(),
            "path_last_ms".to_owned(),
            "path_mean_ms".to_owned(),
            "path_peak_ms".to_owned(),
            "path_samples".to_owned(),
        ]);
        columns.extend([
            "cpu_percent".to_owned(),
            "cpu_cores".to_owned(),
            "threads".to_owned(),
            "working_set_mb".to_owned(),
            "peak_working_set_mb".to_owned(),
            "gpu_ms".to_owned(),
        ]);
        format!("{}\n", columns.join(","))
    }

    /// Format one row. `process` is sampled here so the recorder owns it.
    fn row(&mut self, sample: PerfRow) -> String {
        let ms = |duration: Duration| format!("{:.3}", duration.as_secs_f64() * 1000.0);
        let mut values = vec![
            sample.tick.to_string(),
            sample.binary_frame.to_string(),
            format!("{:.3}", sample.wall_ms),
            sample.objects.to_string(),
            sample.houses.to_string(),
        ];
        match sample.sim {
            Some((phases, total)) => {
                for slot in 0..PHASE_KEYS.len() {
                    values.push(ms(phases.get(slot)));
                }
                values.push(ms(total));
            }
            None => values.extend(std::iter::repeat_n(String::new(), PHASE_KEYS.len() + 1)),
        }
        match sample.render {
            Some(phases) => values.extend(
                phases
                    .spans()
                    .into_iter()
                    .map(|span| format!("{:.3}", span.as_secs_f64() * 1000.0)),
            ),
            None => values.extend(std::iter::repeat_n(String::new(), RENDER_PHASE_KEYS.len())),
        }
        values.extend([
            sample.particle_systems.to_string(),
            sample.particles.to_string(),
            sample.sim_particles.map_or_else(String::new, ms),
            ms(sample.render_stats.render_particles),
            sample.render_stats.particles_drawn.to_string(),
            sample.render_stats.translucent_particles_drawn.to_string(),
            sample.render_stats.render_passes.to_string(),
            sample.render_stats.render_submissions.to_string(),
            sample.render_stats.packed_stages.to_string(),
            sample.render_stats.packed_waves.to_string(),
            sample.render_stats.packed_passes.to_string(),
            sample.render_stats.packed_pieces.to_string(),
        ]);
        match sample.path {
            Some(path) => values.extend([
                path.waiting.to_string(),
                path.searched.to_string(),
                path.answered.to_string(),
                path.left_out.to_string(),
                path.steps.to_string(),
                path.urgency2_steps.to_string(),
                path.urgency1_steps.to_string(),
                format!("{:.3}", path.last_ms),
                format!("{:.3}", path.mean_ms),
                format!("{:.3}", path.peak_ms),
                path.samples.to_string(),
            ]),
            None => values.extend(std::iter::repeat_n(String::new(), 11)),
        }
        let process = self.process.sample();
        values.extend([
            format!("{:.2}", process.cpu_percent),
            process.cpu_cores.to_string(),
            process.threads.to_string(),
            format!("{:.1}", process.working_set_mb),
            format!("{:.1}", process.peak_working_set_mb),
        ]);
        values.push(
            sample
                .gpu_ms
                .map_or_else(String::new, |ms| format!("{ms:.3}")),
        );
        format!("{}\n", values.join(","))
    }

    fn record(&mut self, sample: PerfRow) {
        // Build the row first: it mutably borrows self (process sampler). Only
        // then take the writer, so the two mutable borrows do not overlap.
        let row = self.row(sample);
        if !self.opened {
            self.opened = true;
            self.writer = self.open_segment().map(BufWriter::new);
        } else if self.writer.is_some()
            && self.segment_bytes > self.header_bytes
            && self.segment_bytes + row.len() as u64 > self.max_segment_bytes
        {
            // The segment is full: close it whole and continue in the next,
            // header first, so no row is cut and none is lost.
            self.flush();
            self.writer = None;
            self.segment_index += 1;
            self.writer = self.open_segment().map(BufWriter::new);
            if self.writer.is_none() {
                // Retry the same segment on a later frame instead of dropping rows.
                self.opened = false;
            }
        }
        let failed = match self.writer.as_mut() {
            Some(writer) => writer.write_all(row.as_bytes()).is_err(),
            None => return,
        };
        if failed {
            log::warn!("perf: write failed; disabling recorder");
            self.writer = None;
            return;
        }
        self.segment_bytes += row.len() as u64;
        self.frames += 1;
        if self.frames % FLUSH_EVERY == 0 {
            self.flush();
        }
    }

    pub(crate) fn flush(&mut self) {
        if let Some(writer) = self.writer.as_mut()
            && let Err(error) = writer.flush()
        {
            log::warn!("perf: flush failed: {error}");
        }
    }
}

impl Drop for PerfRecorder {
    fn drop(&mut self) {
        self.flush();
    }
}

const ENABLED_MARKER: &str = "perf-csv.enabled";
const CURRENT_SESSION_MARKER: &str = "current-session.txt";

#[cfg(any(target_os = "android", test))]
fn android_recording_enabled(data_dir: &std::path::Path) -> bool {
    std::fs::read_to_string(data_dir.join(ENABLED_MARKER))
        .is_ok_and(|value| value.trim() == "enabled")
}

#[cfg(any(target_os = "android", test))]
fn android_recording_requested(data_dir: Option<&std::path::Path>) -> bool {
    data_dir.is_some_and(android_recording_enabled)
}

fn publish_current_session_marker(csv_path: &std::path::Path) -> std::io::Result<()> {
    let Some(directory) = csv_path.parent() else {
        return Err(std::io::Error::other("performance CSV has no parent directory"));
    };
    let marker = directory.join(CURRENT_SESSION_MARKER);
    let temporary = directory.join(".current-session.tmp");
    let file_name = csv_path.file_name().unwrap_or_default().to_string_lossy();
    std::fs::write(&temporary, format!("{file_name}\n"))?;
    std::fs::rename(temporary, marker)
}

#[cfg(target_os = "android")]
fn clear_current_session_marker() {
    if let Some(directory) = crate::util::platform_dir::get() {
        let _ = std::fs::remove_file(directory.join("perf").join(CURRENT_SESSION_MARKER));
    }
    if let Some(session) = crate::util::platform_dir::diagnostics_session_dir() {
        let _ = std::fs::remove_file(session.join(CURRENT_SESSION_MARKER));
    }
}

#[cfg(all(test, tests_app))]
mod tests {
    use super::*;

    #[test]
    fn phase_key_tables_are_consistent() {
        // The recorder zips these tables with the ledgers' span arrays; a
        // mismatch would silently misalign every CSV column.
        assert_eq!(
            PHASE_KEYS.len(),
            vera20k_core::sim::frame_profile::PHASE_COUNT
        );
        assert_eq!(RENDER_PHASE_KEYS.len(), RenderPhases::COUNT);
    }

    #[test]
    fn header_has_all_columns_in_order() {
        let header = PerfRecorder::header();
        let columns: Vec<&str> = header.trim_end().split(',').collect();
        assert_eq!(
            columns.len(),
            5 + PHASE_KEYS.len() + 1 + RENDER_PHASE_KEYS.len() + 12 + 11 + 5 + 1
        );
        assert_eq!(
            &columns[..5],
            &["tick", "binary_frame", "wall_ms", "objects", "houses"]
        );
        assert_eq!(columns[5], "sim_commands_ingress");
        assert_eq!(columns[5 + PHASE_KEYS.len()], "sim_total_ms");
        assert_eq!(columns[6 + PHASE_KEYS.len()], "render_snapshot");
        let particle_start = 6 + PHASE_KEYS.len() + RENDER_PHASE_KEYS.len();
        assert_eq!(
            &columns[particle_start..particle_start + 12],
            &[
                "particle_systems",
                "particles",
                "sim_particles_ms",
                "render_particles_ms",
                "particles_drawn",
                "translucent_particles_drawn",
                "render_passes",
                "render_submissions",
                "packed_stages",
                "packed_waves",
                "packed_passes",
                "packed_pieces",
            ]
        );
        assert_eq!(columns.last().copied(), Some("gpu_ms"));
    }

    #[test]
    fn a_new_recorder_creates_no_file_until_a_frame_is_recorded() {
        let recorder = PerfRecorder::new();
        assert!(!recorder.opened);
        assert!(recorder.writer.is_none());
    }

    #[test]
    fn disabled_recording_skips_frame_sampling_and_file_creation() {
        let mut recorder = PerfRecorder {
            enabled: false,
            writer: None,
            opened: false,
            frames: 0,
            process: ProcessStatsSampler::default(),
            last_tick: None,
            segment_index: 1,
            segment_bytes: 0,
            header_bytes: 0,
            max_segment_bytes: MAX_SEGMENT_BYTES,
            output_dir: None,
            desktop_stem: String::new(),
        };

        recorder.record_frame(16.0, RenderPhases::default(), RenderPerfStats::default(), None);

        assert!(!recorder.opened);
        assert!(recorder.writer.is_none());
        assert_eq!(recorder.frames, 0);
    }

    #[test]
    fn simulation_profiling_stays_off_until_a_diagnostic_is_requested() {
        use crate::app::diagnostics::state::should_profile_simulation_frame;
        assert!(!should_profile_simulation_frame(false, false, false));
        assert!(should_profile_simulation_frame(false, true, false));
        assert!(should_profile_simulation_frame(true, false, false));
        assert!(should_profile_simulation_frame(false, false, true));
    }

    #[test]
    fn android_csv_recording_is_off_until_the_setting_is_enabled() {
        let root = std::env::temp_dir().join(format!(
            "vera20k-perf-setting-{}-{}",
            std::process::id(),
            std::time::SystemTime::now()
                .duration_since(std::time::UNIX_EPOCH)
                .unwrap_or_default()
                .as_nanos()
        ));
        std::fs::create_dir_all(&root).unwrap();
        assert!(!android_recording_enabled(&root));
        std::fs::write(root.join(ENABLED_MARKER), "disabled\n").unwrap();
        assert!(!android_recording_enabled(&root));
        std::fs::write(root.join(ENABLED_MARKER), "enabled\n").unwrap();
        assert!(android_recording_enabled(&root));
        std::fs::remove_dir_all(root).unwrap();
    }

    #[test]
    fn android_csv_opt_in_is_available_to_standard_builds() {
        let root = std::env::temp_dir().join(format!(
            "vera20k-standard-perf-setting-{}-{}",
            std::process::id(),
            std::time::SystemTime::now()
                .duration_since(std::time::UNIX_EPOCH)
                .unwrap_or_default()
                .as_nanos()
        ));
        std::fs::create_dir_all(&root).unwrap();
        assert!(!android_recording_requested(None));
        assert!(!android_recording_requested(Some(&root)));
        std::fs::write(root.join(ENABLED_MARKER), "enabled\n").unwrap();
        assert!(android_recording_requested(Some(&root)));
        std::fs::remove_dir_all(root).unwrap();
    }

    #[test]
    fn session_marker_names_only_the_csv_opened_by_this_recorder() {
        let root = std::env::temp_dir().join(format!(
            "vera20k-perf-session-{}-{}",
            std::process::id(),
            std::time::SystemTime::now()
                .duration_since(std::time::UNIX_EPOCH)
                .unwrap_or_default()
                .as_nanos()
        ));
        std::fs::create_dir_all(&root).unwrap();
        let csv = root.join("perf-123-456.csv");

        publish_current_session_marker(&csv).unwrap();

        assert_eq!(
            std::fs::read_to_string(root.join(CURRENT_SESSION_MARKER)).unwrap(),
            "perf-123-456.csv\n"
        );
        std::fs::remove_dir_all(root).unwrap();
    }

    fn perf_row(with_sim: bool) -> PerfRow {
        let sim = if with_sim {
            let mut phases = FramePhases::default();
            phases.set(0, Duration::from_millis(2));
            Some((phases, Duration::from_millis(40)))
        } else {
            None
        };
        PerfRow {
            tick: 7,
            binary_frame: 7,
            wall_ms: 16.5,
            objects: 100,
            houses: 30,
            particle_systems: if with_sim { 12 } else { 0 },
            particles: if with_sim { 340 } else { 0 },
            sim_particles: with_sim.then_some(Duration::from_micros(500)),
            sim,
            render: None,
            render_stats: RenderPerfStats {
                render_particles: Duration::from_micros(750),
                particles_drawn: 340,
                translucent_particles_drawn: 320,
                render_passes: 14,
                render_submissions: 1,
                packed_stages: 1,
                packed_waves: 3,
                packed_passes: 6,
                packed_pieces: 320,
            },
            path: None,
            gpu_ms: Some(3.25),
        }
    }

    #[test]
    fn a_snapshot_row_has_populated_sim_cells_and_one_without_does_not() {
        let mut recorder = PerfRecorder {
            enabled: true,
            writer: None,
            opened: true,
            frames: 0,
            process: ProcessStatsSampler::default(),
            last_tick: None,
            segment_index: 1,
            segment_bytes: 0,
            header_bytes: 0,
            max_segment_bytes: MAX_SEGMENT_BYTES,
            output_dir: None,
            desktop_stem: String::new(),
        };
        let with = recorder.row(perf_row(true));
        let cells: Vec<&str> = with.trim_end().split(',').collect();
        // Base 5, then 30 sim phases + total all present when snapshot exists.
        assert_eq!(cells[5], "2.000", "first SIM phase from the snapshot");
        assert_eq!(
            cells[5 + PHASE_KEYS.len()],
            "40.000",
            "SIM total from the snapshot"
        );
        let particle_base = 5 + PHASE_KEYS.len() + 1 + RENDER_PHASE_KEYS.len();
        assert_eq!(
            &cells[particle_base..particle_base + 12],
            [
                "12", "340", "0.500", "0.750", "340", "320", "14", "1", "1", "3", "6", "320"
            ],
            "particle and packed-pass cells match recorded counters"
        );
        let without = recorder.row(perf_row(false));
        let cells: Vec<&str> = without.trim_end().split(',').collect();
        assert_eq!(cells[5], "", "no snapshot leaves SIM cells blank");
        assert_eq!(cells[5 + PHASE_KEYS.len()], "", "and no SIM total");
        assert_eq!(cells[particle_base], "0", "no SIM particle systems");
        assert_eq!(cells[particle_base + 1], "0", "no SIM particles");
        assert_eq!(cells[particle_base + 2], "", "blank sim_particles_ms");
        // Both rows keep the base columns and the GPU value.
        assert_eq!(cells[0], "7");
        assert_eq!(cells[3], "100", "objects");
        assert_eq!(cells[4], "30", "houses");
        assert_eq!(cells.last().copied(), Some("3.250"));
    }

    #[test]
    fn rows_rotate_into_numbered_segments_that_each_keep_the_header() {
        let dir = std::env::temp_dir().join(format!(
            "vera20k-perf-rotate-{}-{}",
            std::process::id(),
            std::time::SystemTime::now()
                .duration_since(std::time::UNIX_EPOCH)
                .unwrap_or_default()
                .as_nanos()
        ));
        let mut recorder = PerfRecorder::new();
        recorder.enabled = true;
        recorder.output_dir = Some(dir.clone());
        let header_len = PerfRecorder::header().len() as u64;
        let row_len = PerfRecorder::new().row(perf_row(true)).len() as u64;
        // Room for the header and two rows per segment.
        recorder.max_segment_bytes = header_len + row_len * 2 + row_len / 2;
        for _ in 0..5 {
            recorder.record(perf_row(true));
        }
        recorder.flush();
        drop(recorder);

        let header = PerfRecorder::header();
        let mut rows = 0;
        for index in 1..=3 {
            let path = dir.join(format!("performance-{index:03}.csv"));
            let text = std::fs::read_to_string(&path).unwrap_or_else(|_| panic!("{path:?}"));
            assert!(text.starts_with(&header), "segment {index} keeps the header");
            rows += text.lines().count() - 1;
        }
        assert_eq!(rows, 5, "no row is lost across segments");
        assert!(!dir.join("performance-004.csv").exists());
        std::fs::remove_dir_all(dir).unwrap();
    }
}
