use jni::objects::{JClass, JString};
use jni::sys::jstring;
use std::path::{Path, PathBuf};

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

fn return_jstring(env: jni::JNIEnv, value: String) -> jstring {
    env.new_string(value)
        .map(|s| s.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

fn settings_directory(data_dir: &Path) -> anyhow::Result<PathBuf> {
    let (config_path, text) = read_config_text(data_dir);
    let cfg = vera20k::util::config::GameConfig::parse_text_at(&text, &config_path)?;
    Ok(cfg.paths.settings_dir().to_path_buf())
}

fn renderer_preference(settings_dir: &Path) -> anyhow::Result<&'static str> {
    let Some(path) = vera20k::util::case_insensitive_path::find(settings_dir, "VERA.INI") else {
        return Ok("auto");
    };
    let bytes = std::fs::read(path)?;
    let ini = vera20k::rules::ini_parser::IniFile::from_bytes(&bytes)
        .map_err(|error| anyhow::anyhow!("VERA.INI is invalid: {error}"))?;
    let value = ini
        .section_names()
        .into_iter()
        .find(|name| name.eq_ignore_ascii_case("VERA"))
        .and_then(|name| ini.section(name))
        .and_then(|section| {
            section
                .raw_entries()
                .find(|(key, _)| key.eq_ignore_ascii_case("GraphicsAPI"))
        })
        .map(|(_, value)| value.trim())
        .unwrap_or("auto");
    Ok(match value.to_ascii_lowercase().as_str() {
        "vulkan" | "vk" => "vulkan",
        "opengl" => "opengl",
        _ => "auto",
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_org_vera20k_IronHarborBridge_nativeGetRenderer(
    mut env: jni::JNIEnv,
    _class: JClass,
    data_directory: JString,
) -> jstring {
    let out = (|| -> anyhow::Result<String> {
        let data_directory: String = env.get_string(&data_directory)?.into();
        Ok(renderer_preference(&settings_directory(Path::new(&data_directory))?)?.to_owned())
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
        let normalized = match renderer.trim().to_ascii_lowercase().as_str() {
            "auto" => "Auto",
            "vulkan" => "Vulkan",
            "opengl" => "OpenGL",
            _ => anyhow::bail!("Unsupported renderer: {renderer}"),
        };
        let settings = settings_directory(Path::new(&data_directory))?;
        std::fs::create_dir_all(&settings)?;
        let target = vera20k::util::case_insensitive_path::find(&settings, "VERA.INI")
            .unwrap_or_else(|| settings.join("VERA.INI"));
        let previous = std::fs::read(&target).unwrap_or_default();
        let updated = vera20k::util::ini_writer::set_ini_values(
            &previous,
            "VERA",
            &[("GraphicsAPI", normalized)],
        );
        std::fs::write(target, updated)?;
        Ok(normalized.to_ascii_lowercase())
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
        let cfg = vera20k::util::config::GameConfig::parse_text_at(&text, &config_path)?;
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
