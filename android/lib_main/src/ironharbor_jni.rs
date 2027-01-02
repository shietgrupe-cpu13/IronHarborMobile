use jni::objects::{JClass, JString};
use jni::sys::jstring;
use std::path::{Path, PathBuf};

pub(crate) fn android_user_data_root(
    internal_dir: &Path,
) -> anyhow::Result<Option<PathBuf>> {
    let pointer = internal_dir.join("launcher-data-root.txt");
    let value = match std::fs::read_to_string(&pointer) {
        Ok(value) => value,
        Err(error) if error.kind() == std::io::ErrorKind::NotFound => return Ok(None),
        Err(error) => return Err(error.into()),
    };
    let path = PathBuf::from(value.trim());
    anyhow::ensure!(path.is_absolute(), "saved shared data path is not absolute");
    anyhow::ensure!(path.is_dir(), "saved shared data directory is unavailable");
    let canonical = std::fs::canonicalize(path)?;
    if let Ok(internal_canon) = std::fs::canonicalize(internal_dir)
        && canonical == internal_canon
    {
        return Ok(None);
    }
    Ok(Some(canonical))
}

/// Adopt the diagnostics session the Java side opened for this process
/// (`<internal_dir>/active-diagnostic-session.txt`), so every engine log, the
/// startup trace, performance CSV segments and crash reports land in its
/// folder. Without a usable pointer the engine keeps its `logs/` folder.
pub(crate) fn adopt_diagnostics_session(internal_dir: &Path) {
    let Ok(text) = std::fs::read_to_string(internal_dir.join("active-diagnostic-session.txt"))
    else {
        return;
    };
    let Some(dir) = vera20k::util::platform_dir::parse_session_pointer(&text) else {
        return;
    };
    if std::fs::create_dir_all(&dir).is_ok() {
        vera20k::util::platform_dir::set_diagnostics_session_dir(dir);
    }
}

fn read_config_text(data_dir: &Path) -> (PathBuf, String) {
    let shared_cfg = data_dir.join("Config").join("config.toml");
    let legacy_cfg = data_dir.join("config.toml");
    let path = if shared_cfg.is_file() {
        shared_cfg
    } else if legacy_cfg.is_file() {
        legacy_cfg
    } else {
        shared_cfg
    };
    let text = std::fs::read_to_string(&path).unwrap_or_default();
    (path, text)
}

fn return_jstring(mut env: jni::JNIEnv, value: String) -> jstring {
    env.new_string(value)
        .map(|s| s.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_org_vera20k_IronHarborBridge_nativeSetGameRoot(
    mut env: jni::JNIEnv,
    _class: JClass,
    game_root: JString,
    data_directory: JString,
) -> jstring {
    let out = (|| -> anyhow::Result<String> {
        let game_root: String = env.get_string(&game_root)?.into();
        let data_directory: String = env.get_string(&data_directory)?.into();
        prepare_game_config(&game_root, &data_directory)
    })()
    .unwrap_or_else(|e| format!("ERROR: {e:#}"));
    return_jstring(env, out)
}

/// Both the native first-launch picker and Settings use this config editor.
pub(crate) fn prepare_game_config(game_root: &str, data_directory: &str) -> anyhow::Result<String> {
    let data_dir = Path::new(data_directory);
    let (config_path, _) = read_config_text(data_dir);
    let previous = match std::fs::read_to_string(&config_path) {
        Ok(text) => text,
        Err(error) if error.kind() == std::io::ErrorKind::NotFound => String::new(),
        Err(error) => return Err(error.into()),
    };
    let game_dir = Path::new(game_root);
    anyhow::ensure!(
        vera20k::util::android_storage::installation_ready(game_dir, "yr", true),
        "The game folder must have readable ra2.mix (and ra2md.mix for YR)"
    );
    let mut contents = vera20k::util::config::set_paths_key(&previous, "ra2_dir", game_root);
    contents = vera20k::util::config::set_paths_key(&contents, "settings_dir", data_directory);
    let is_base_ra2 = vera20k::util::case_insensitive_path::find(game_dir, "ra2.mix").is_some()
        && vera20k::util::case_insensitive_path::find(game_dir, "ra2md.mix").is_none();
    if is_base_ra2 {
        contents = vera20k::util::config::set_ini_profile(
            &contents,
            vera20k::util::ini_roots::IniProfile::Ra2,
        );
    } else if vera20k::util::case_insensitive_path::find(game_dir, "rulesmo.ini").is_none() {
        let parsed = vera20k::util::config::GameConfig::parse_from(&contents, &config_path)?;
        if matches!(
            parsed.ini.profile,
            vera20k::util::ini_roots::IniProfile::Mo | vera20k::util::ini_roots::IniProfile::Ra2
        ) {
            contents = vera20k::util::config::set_ini_profile(
                &contents,
                vera20k::util::ini_roots::IniProfile::Yr,
            );
        }
    }
    let _ = vera20k::util::config::GameConfig::parse_from(&contents, &config_path)?;
    Ok(contents)
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_org_vera20k_IronHarborBridge_nativeGetRenderer(
    mut env: jni::JNIEnv,
    _class: JClass,
    data_directory: JString,
) -> jstring {
    let out = (|| -> anyhow::Result<String> {
        let data_directory: String = env.get_string(&data_directory)?.into();
        Ok(vera20k::app::android_launcher_settings::renderer_preference(
            Path::new(&data_directory),
        ))
    })()
    .unwrap_or_else(|_| "auto".to_owned());
    return_jstring(env, out)
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_org_vera20k_IronHarborBridge_nativeSetRenderer(
    mut env: jni::JNIEnv,
    _class: JClass,
    renderer: JString,
    data_directory: JString,
) -> jstring {
    let out = (|| -> anyhow::Result<String> {
        let renderer: String = env.get_string(&renderer)?.into();
        let data_directory: String = env.get_string(&data_directory)?.into();
        vera20k::app::android_launcher_settings::set_renderer_preference(
            Path::new(&data_directory),
            &renderer,
        )
        .map_err(anyhow::Error::msg)
    })()
    .unwrap_or_else(|_| "auto".to_owned());
    return_jstring(env, out)
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_org_vera20k_IronHarborBridge_nativeGetAresSetting(
    mut env: jni::JNIEnv,
    _class: JClass,
    data_directory: JString,
) -> jstring {
    let out = (|| -> anyhow::Result<String> {
        let data_directory: String = env.get_string(&data_directory)?.into();
        let path = Path::new(&data_directory).join("VERA.INI");
        let text = std::fs::read_to_string(&path).unwrap_or_default();
        for line in text.lines() {
            let trimmed = line.trim();
            if let Some((k, v)) = trimmed.split_once('=')
                && k.trim().eq_ignore_ascii_case("Ares")
            {
                return Ok(v.trim().to_owned());
            }
        }
        Ok("Auto".to_owned())
    })()
    .unwrap_or_else(|_| "Auto".to_owned());
    return_jstring(env, out)
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_org_vera20k_IronHarborBridge_nativeSetAresSetting(
    mut env: jni::JNIEnv,
    _class: JClass,
    value: JString,
    data_directory: JString,
) -> jstring {
    let out = (|| -> anyhow::Result<String> {
        let value: String = env.get_string(&value)?.into();
        let data_directory: String = env.get_string(&data_directory)?.into();
        let normalized = match value.trim().to_ascii_lowercase().as_str() {
            "on" | "yes" | "true" | "1" => "On",
            "off" | "no" | "false" | "0" => "Off",
            _ => "Auto",
        };
        let path = Path::new(&data_directory).join("VERA.INI");
        let existing = std::fs::read_to_string(&path).unwrap_or_default();
        let mut lines: Vec<String> = existing.lines().map(str::to_owned).collect();
        let mut updated = false;
        let mut in_vera = false;
        for line in &mut lines {
            let t = line.trim();
            if t.starts_with('[') && t.ends_with(']') {
                in_vera = t[1..t.len() - 1].trim().eq_ignore_ascii_case("VERA");
                continue;
            }
            if in_vera
                && t.split_once('=')
                    .is_some_and(|(k, _)| k.trim().eq_ignore_ascii_case("Ares"))
            {
                *line = format!("Ares={normalized}");
                updated = true;
                break;
            }
        }
        if !updated {
            if !lines.iter().any(|l| l.trim().eq_ignore_ascii_case("[VERA]")) {
                if !lines.is_empty() {
                    lines.push(String::new());
                }
                lines.push("[VERA]".to_owned());
            }
            lines.push(format!("Ares={normalized}"));
        }
        if let Some(parent) = path.parent() {
            let _ = std::fs::create_dir_all(parent);
        }
        std::fs::write(&path, lines.join("\n") + "\n")?;
        Ok(normalized.to_owned())
    })()
    .unwrap_or_else(|_| "Auto".to_owned());
    return_jstring(env, out)
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_org_vera20k_IronHarborBridge_nativeGetIniProfile(
    mut env: jni::JNIEnv,
    _class: JClass,
    data_directory: JString,
) -> jstring {
    let out = (|| -> anyhow::Result<String> {
        let data_directory: String = env.get_string(&data_directory)?.into();
        let (config_path, text) = read_config_text(Path::new(&data_directory));
        if text.is_empty() {
            return Ok("yr".to_owned());
        }
        let cfg = vera20k::util::config::GameConfig::parse_from(&text, &config_path)?;
        Ok(match cfg.ini.profile {
            vera20k::util::ini_roots::IniProfile::Yr => "yr",
            vera20k::util::ini_roots::IniProfile::Auto => "auto",
            vera20k::util::ini_roots::IniProfile::Ra2 => "ra2",
            vera20k::util::ini_roots::IniProfile::Mo => "mo",
            vera20k::util::ini_roots::IniProfile::Custom => "custom",
        }
        .to_owned())
    })()
    .unwrap_or_else(|_| "yr".to_owned());
    return_jstring(env, out)
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_org_vera20k_IronHarborBridge_nativeSetIniProfile(
    mut env: jni::JNIEnv,
    _class: JClass,
    profile: JString,
    data_directory: JString,
) -> jstring {
    let out = (|| -> anyhow::Result<String> {
        let profile: String = env.get_string(&profile)?.into();
        let data_directory: String = env.get_string(&data_directory)?.into();
        let parsed: vera20k::util::ini_roots::IniProfile =
            profile.parse().map_err(anyhow::Error::msg)?;
        let data_dir = Path::new(&data_directory);
        let (config_path, previous) = read_config_text(data_dir);
        let updated = vera20k::util::config::set_ini_profile(&previous, parsed);
        if let Some(parent) = config_path.parent() {
            std::fs::create_dir_all(parent)?;
        }
        std::fs::write(&config_path, updated)?;
        Ok(profile)
    })()
    .unwrap_or_else(|_| "yr".to_owned());
    return_jstring(env, out)
}
