//! Bounded Android startup-stage and GPU-adapter trace (`logs/android-startup-stages.txt`).
//!
//! Each startup phase records `STAGE_BEGIN` before running and `STAGE_END` once
//! it finishes or fails, flushing immediately so a native crash before the main
//! menu still leaves the last completed stage and the interrupted stage on disk
//! for the launcher's session diagnostics. Nothing here runs during simulation
//! ticks or rendered frames.

#[cfg(any(target_os = "android", all(test, tests_app)))]
use std::fs::{self, File, OpenOptions};
#[cfg(any(target_os = "android", all(test, tests_app)))]
use std::io::{self, Write as _};
#[cfg(any(target_os = "android", all(test, tests_app)))]
use std::path::Path;
#[cfg(target_os = "android")]
use std::sync::{Mutex, OnceLock};
#[cfg(target_os = "android")]
use std::time::{Instant, SystemTime, UNIX_EPOCH};

#[cfg(any(target_os = "android", all(test, tests_app)))]
const TRACE_FILE_NAME: &str = "android-startup-stages.txt";

#[cfg(any(target_os = "android", all(test, tests_app)))]
pub(crate) struct StartupStageTrace {
    file: File,
}

#[cfg(any(target_os = "android", all(test, tests_app)))]
impl StartupStageTrace {
    pub(crate) fn open(root: &Path, pid: u32, started_utc_ms: u128) -> io::Result<Self> {
        let log_dir = crate::util::platform_dir::diagnostics_session_dir()
            .map_or_else(|| root.join("logs"), Path::to_path_buf);
        fs::create_dir_all(&log_dir)?;
        let path = log_dir.join(TRACE_FILE_NAME);
        let mut file = OpenOptions::new()
            .create(true)
            .write(true)
            .truncate(true)
            .open(path)?;
        let clean_root = sanitize_field(&root.display().to_string());
        writeln!(
            file,
            "SESSION|pid={pid}|started_utc_ms={started_utc_ms}|root={clean_root}"
        )?;
        file.flush()?;
        Ok(Self { file })
    }

    pub(crate) fn begin_stage(&mut self, stage: &str, elapsed_ms: u128, detail: &str) {
        let _ = writeln!(
            self.file,
            "STAGE_BEGIN|{}|+{}ms|{}",
            sanitize_field(stage),
            elapsed_ms,
            sanitize_field(detail),
        );
        let _ = self.file.flush();
    }

    pub(crate) fn end_stage(
        &mut self,
        stage: &str,
        ok: bool,
        duration_ms: u128,
        total_ms: u128,
        detail: &str,
    ) {
        let status = if ok { "ok" } else { "failed" };
        let _ = writeln!(
            self.file,
            "STAGE_END|{}|{status}|{}ms|+{}ms|{}",
            sanitize_field(stage),
            duration_ms,
            total_ms,
            sanitize_field(detail),
        );
        let _ = self.file.flush();
    }

    pub(crate) fn record_gpu_adapter(
        &mut self,
        name: &str,
        backend: &str,
        device_type: &str,
        driver: &str,
        driver_info: &str,
    ) {
        let _ = writeln!(
            self.file,
            "GPU_ADAPTER|{}|{}|{}|{}|{}",
            sanitize_field(name),
            sanitize_field(backend),
            sanitize_field(device_type),
            sanitize_field(driver),
            sanitize_field(driver_info),
        );
        let _ = self.file.flush();
    }

    pub(crate) fn record_renderer_selection(
        &mut self,
        requested: &str,
        initialized: &str,
        fallback_reason: &str,
    ) {
        let _ = writeln!(
            self.file,
            "RENDERER_SELECTION|requested={}|initialized={}|fallback={}",
            sanitize_field(requested),
            sanitize_field(initialized),
            sanitize_field(fallback_reason),
        );
        let _ = self.file.flush();
    }

    pub(crate) fn record_clean_exit(&mut self, status: i32, total_ms: u128) {
        let _ = writeln!(
            self.file,
            "SESSION_CLEAN_EXIT|status={status}|+{total_ms}ms"
        );
        let _ = self.file.flush();
    }
}

#[cfg(any(target_os = "android", all(test, tests_app)))]
fn sanitize_field(value: &str) -> String {
    value
        .chars()
        .map(|ch| match ch {
            '|' | '\r' | '\n' => ' ',
            other => other,
        })
        .collect::<String>()
        .trim()
        .to_owned()
}

#[cfg(target_os = "android")]
struct ProcessTraceState {
    started: Instant,
    trace: StartupStageTrace,
}

#[cfg(target_os = "android")]
static PROCESS_TRACE: OnceLock<Mutex<ProcessTraceState>> = OnceLock::new();

#[cfg(target_os = "android")]
pub(crate) fn init_process_trace(
    root: &Path,
    filesystem_ok: bool,
    filesystem_ms: u128,
    filesystem_detail: &str,
) {
    let started = Instant::now();
    let started_utc_ms = SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|d| d.as_millis())
        .unwrap_or(0);
    if let Ok(mut trace) = StartupStageTrace::open(root, std::process::id(), started_utc_ms) {
        trace.end_stage(
            "filesystem_and_data_root_discovery",
            filesystem_ok,
            filesystem_ms,
            filesystem_ms,
            filesystem_detail,
        );
        let _ = PROCESS_TRACE.set(Mutex::new(ProcessTraceState { started, trace }));
    }
}

#[cfg(target_os = "android")]
pub(crate) fn process_begin_stage(stage: &str, detail: &str) {
    if let Some(lock) = PROCESS_TRACE.get()
        && let Ok(mut guard) = lock.lock()
    {
        let elapsed_ms = guard.started.elapsed().as_millis();
        guard.trace.begin_stage(stage, elapsed_ms, detail);
    }
}

#[cfg(target_os = "android")]
pub(crate) fn process_end_stage(stage: &str, ok: bool, duration_ms: u128, detail: &str) {
    if let Some(lock) = PROCESS_TRACE.get()
        && let Ok(mut guard) = lock.lock()
    {
        let total_ms = guard.started.elapsed().as_millis();
        guard
            .trace
            .end_stage(stage, ok, duration_ms, total_ms, detail);
    }
}

#[cfg(target_os = "android")]
pub(crate) fn process_clean_exit(status: i32) {
    if let Some(lock) = PROCESS_TRACE.get()
        && let Ok(mut guard) = lock.lock()
    {
        let total_ms = guard.started.elapsed().as_millis();
        guard.trace.record_clean_exit(status, total_ms);
    }
}

#[cfg(target_os = "android")]
#[derive(Clone, Copy)]
pub(crate) struct AndroidStartupTimer {
    overall: Instant,
    stage_started: Instant,
}

#[cfg(target_os = "android")]
impl AndroidStartupTimer {
    pub(crate) fn start() -> Self {
        let now = Instant::now();
        Self {
            overall: now,
            stage_started: now,
        }
    }

    pub(crate) fn begin(&mut self, stage: &str, detail: &str) {
        self.stage_started = Instant::now();
        process_begin_stage(stage, detail);
    }

    pub(crate) fn finish(&mut self, stage: &str, ok: bool, detail: std::fmt::Arguments<'_>) {
        let now = Instant::now();
        let duration_ms = now.duration_since(self.stage_started).as_millis();
        let total_ms = now.duration_since(self.overall).as_millis();
        self.stage_started = now;
        let detail_text = detail.to_string();
        if ok {
            if detail_text.is_empty() {
                log::info!("Android startup stage {stage}: {duration_ms} ms ({total_ms} ms total)");
            } else {
                log::info!(
                    "Android startup stage {stage}: {duration_ms} ms ({total_ms} ms total; {detail_text})"
                );
            }
        } else {
            log::warn!(
                "Android startup stage {stage} failed after {duration_ms} ms ({total_ms} ms total): {detail_text}"
            );
        }
        process_end_stage(stage, ok, duration_ms, &detail_text);
    }

    pub(crate) fn record_gpu(&self, gpu: &crate::render::gpu::GpuContext) {
        let obs = gpu.capture_adapter_observation();
        if let Some(lock) = PROCESS_TRACE.get()
            && let Ok(mut guard) = lock.lock()
        {
            guard.trace.record_gpu_adapter(
                obs.name,
                &format!("{:?}", obs.backend),
                &format!("{:?}", obs.device_type),
                obs.driver,
                obs.driver_info,
            );
        }
    }

    pub(crate) fn record_renderer_selection(
        &self,
        requested: &str,
        initialized: &str,
        fallback_reason: &str,
    ) {
        if let Some(lock) = PROCESS_TRACE.get()
            && let Ok(mut guard) = lock.lock()
        {
            guard
                .trace
                .record_renderer_selection(requested, initialized, fallback_reason);
        }
    }
}

#[cfg(not(target_os = "android"))]
#[derive(Clone, Copy)]
pub(crate) struct AndroidStartupTimer;

#[cfg(not(target_os = "android"))]
impl AndroidStartupTimer {
    pub(crate) fn start() -> Self {
        Self
    }

    pub(crate) fn begin(&mut self, stage: &str, detail: &str) {
        let _ = (stage, detail);
    }

    pub(crate) fn finish(&mut self, stage: &str, ok: bool, detail: std::fmt::Arguments<'_>) {
        let _ = (stage, ok, detail);
    }

    pub(crate) fn record_gpu(&self, gpu: &crate::render::gpu::GpuContext) {
        let _ = gpu;
    }

    pub(crate) fn record_renderer_selection(
        &self,
        requested: &str,
        initialized: &str,
        fallback_reason: &str,
    ) {
        let _ = (requested, initialized, fallback_reason);
    }
}

#[cfg(all(test, tests_app))]
mod tests {
    use super::*;

    #[test]
    fn startup_stage_trace_flushes_stages_gpu_and_clean_exit_with_sanitized_fields() {
        let temp = std::env::temp_dir().join(format!(
            "vera20k-startup-trace-test-{}-{}",
            std::process::id(),
            std::time::SystemTime::now()
                .duration_since(std::time::UNIX_EPOCH)
                .map(|d| d.as_nanos())
                .unwrap_or(0)
        ));
        let mut trace = StartupStageTrace::open(&temp, 4242, 1_796_617_800_000)
            .expect("open startup trace in temp dir");
        trace.begin_stage(
            "rendering_and_gpu_initialization",
            12,
            "Vulkan|GLES\nprobing",
        );
        trace.record_gpu_adapter(
            "Adreno (TM) 750",
            "Vulkan",
            "IntegratedGpu",
            "Qualcomm",
            "512.762\n0",
        );
        trace.record_renderer_selection("auto", "Vulkan", "");
        trace.end_stage(
            "rendering_and_gpu_initialization",
            true,
            48,
            60,
            "Vulkan ready",
        );
        trace.begin_stage("game_asset_discovery", 60, "mounting archives");
        trace.end_stage("game_asset_discovery", false, 9, 69, "missing|ra2md.mix");
        trace.record_clean_exit(0, 120);
        drop(trace);

        let contents =
            fs::read_to_string(temp.join("logs").join(TRACE_FILE_NAME)).expect("read trace");
        let lines: Vec<&str> = contents.lines().collect();
        assert_eq!(lines.len(), 8, "{contents}");
        assert!(lines[0].starts_with("SESSION|pid=4242|started_utc_ms=1796617800000|root="));
        assert_eq!(
            lines[1],
            "STAGE_BEGIN|rendering_and_gpu_initialization|+12ms|Vulkan GLES probing"
        );
        assert_eq!(
            lines[2],
            "GPU_ADAPTER|Adreno (TM) 750|Vulkan|IntegratedGpu|Qualcomm|512.762 0"
        );
        assert_eq!(
            lines[3],
            "RENDERER_SELECTION|requested=auto|initialized=Vulkan|fallback="
        );
        assert_eq!(
            lines[4],
            "STAGE_END|rendering_and_gpu_initialization|ok|48ms|+60ms|Vulkan ready"
        );
        assert_eq!(
            lines[5],
            "STAGE_BEGIN|game_asset_discovery|+60ms|mounting archives"
        );
        assert_eq!(
            lines[6],
            "STAGE_END|game_asset_discovery|failed|9ms|+69ms|missing ra2md.mix"
        );
        assert_eq!(lines[7], "SESSION_CLEAN_EXIT|status=0|+120ms");

        let _ = fs::remove_dir_all(&temp);
    }
}
