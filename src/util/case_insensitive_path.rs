//! Case-insensitive file lookup in a retail install directory.
//!
//! Retail installs come from Windows, where file names ignore case; on macOS and
//! Linux hosts a name such as `RA2.ICO` or `KeyboardMD.ini` must match however the
//! install spells it.

use std::collections::HashMap;
use std::path::{Path, PathBuf};

/// Case-insensitive directory snapshots for a single metadata resolution pass.
///
/// The source of truth remains the filesystem. Callers scope an index to one
/// operation so external edits are observed by the next pass without adding a
/// process-global invalidation problem. Duplicate case spellings preserve
/// [`find`] semantics: the lexicographically first path wins.
#[derive(Default)]
pub struct Index {
    directories: HashMap<PathBuf, Option<HashMap<String, PathBuf>>>,
    directory_reads: usize,
}

impl Index {
    /// Find a file in a directory, enumerating each directory at most once for
    /// this index's lifetime. Failed listings are cached as missing as well.
    pub fn find(&mut self, directory: &Path, name: &str) -> Option<PathBuf> {
        let key = directory.to_owned();
        if !self.directories.contains_key(&key) {
            self.directory_reads += 1;
            let listing = crate::util::file_system::read_dir(directory)
                .ok()
                .map(|entries| {
                    let mut names = HashMap::new();
                    for entry in entries.filter_map(Result::ok) {
                        let path = entry.path();
                        let filename = entry.file_name().to_string_lossy().to_ascii_lowercase();
                        names
                            .entry(filename)
                            .and_modify(|current: &mut PathBuf| {
                                if path < *current {
                                    *current = path.clone();
                                }
                            })
                            .or_insert(path);
                    }
                    names
                });
            self.directories.insert(key.clone(), listing);
        }
        self.directories
            .get(&key)
            .and_then(Option::as_ref)
            .and_then(|names| names.get(&name.to_ascii_lowercase()))
            .cloned()
    }

    /// Number of filesystem directory listings performed in this pass.
    pub fn directory_read_count(&self) -> usize {
        self.directory_reads
    }
}

/// The entry in `directory` whose name equals `name`, ignoring ASCII case.
/// A case-sensitive file system can hold several spellings: the first in byte
/// order wins, whatever order the directory lists them in.
pub fn find(directory: &Path, name: &str) -> Option<PathBuf> {
    crate::util::file_system::read_dir(directory)
        .ok()?
        .filter_map(Result::ok)
        .filter(|entry| {
            entry
                .file_name()
                .to_string_lossy()
                .eq_ignore_ascii_case(name)
        })
        .map(|entry| entry.path())
        .min()
}

/// The entries of `directory` in the order retail's FindFirstFileA and
/// FindNextFileA list them on NTFS: by name ignoring ASCII case, then in byte
/// order between spellings only a case-sensitive file system holds. Hosts list
/// in their own orders (APFS and ext4 by name hashes, the browser's memory
/// store by bytes), and the archive registered first wins the names it shares
/// with later ones, so every enumeration that registers files takes this one.
pub fn native_listing(directory: &Path) -> std::io::Result<Vec<PathBuf>> {
    native_listing_over(&[directory])
}

/// [`native_listing`] of the first directory with each later one's entries
/// copied on top of it: an entry takes the place of an earlier directory's
/// entry of the same name, ignoring ASCII case, and the whole lists in the
/// native order. VERA: a mod folder over the game folder (`app::mods`). A
/// directory that does not exist lists nothing; that is the error only when
/// none exists.
pub fn native_listing_over<P: AsRef<Path>>(directories: &[P]) -> std::io::Result<Vec<PathBuf>> {
    let mut entries: Vec<PathBuf> = Vec::new();
    let mut missing = None;
    let mut listed_any = false;
    for directory in directories {
        let listed = match crate::util::file_system::read_dir(directory.as_ref()) {
            Ok(listed) => listed,
            Err(error) if error.kind() == std::io::ErrorKind::NotFound => {
                missing = Some(error);
                continue;
            }
            Err(error) => return Err(error),
        };
        listed_any = true;
        let over: Vec<PathBuf> = listed
            .filter_map(Result::ok)
            .map(|entry| entry.path())
            .collect();
        // Every spelling an earlier directory holds gives way; two spellings
        // in one directory are two files.
        entries.retain(|kept| {
            !over.iter().any(|path| {
                kept.file_name()
                    .zip(path.file_name())
                    .is_some_and(|(kept, name)| kept.eq_ignore_ascii_case(name))
            })
        });
        entries.extend(over);
    }
    if let Some(error) = missing.filter(|_| !listed_any) {
        return Err(error);
    }
    entries.sort_by_cached_key(|path| {
        let name = path.file_name().unwrap_or_default().as_encoded_bytes();
        (name.to_ascii_uppercase(), name.to_vec())
    });
    Ok(entries)
}

#[cfg(all(test, tests_util))]
mod tests {
    use super::*;

    #[test]
    fn finds_a_file_whatever_its_case() {
        let dir = std::env::temp_dir().join(format!("vera20k-case-path-{}", std::process::id()));
        std::fs::create_dir_all(&dir).unwrap();
        std::fs::write(dir.join("Ra2.Ico"), b"icon").unwrap();

        assert_eq!(find(&dir, "RA2.ICO"), Some(dir.join("Ra2.Ico")));
        assert_eq!(find(&dir, "RA2MD.ICO"), None);
        assert_eq!(find(&dir.join("missing"), "RA2.ICO"), None);

        std::fs::remove_dir_all(&dir).unwrap();
    }

    #[test]
    fn several_spellings_resolve_to_the_first_in_byte_order() {
        let dir =
            std::env::temp_dir().join(format!("vera20k-case-spellings-{}", std::process::id()));
        std::fs::create_dir_all(&dir).unwrap();
        for name in ["ra2.ico", "Ra2.Ico", "RA2.ICO"] {
            std::fs::write(dir.join(name), b"icon").unwrap();
        }
        // A case-insensitive file system holds one spelling.
        if std::fs::read_dir(&dir).unwrap().count() == 3 {
            assert_eq!(find(&dir, "ra2.ico"), Some(dir.join("RA2.ICO")));
        }
        std::fs::remove_dir_all(&dir).unwrap();
    }

    #[test]
    fn indexed_lookups_reuse_one_directory_snapshot_and_keep_case_resolution() {
        let dir = std::env::temp_dir().join(format!("vera20k-case-index-{}", std::process::id()));
        let _ = std::fs::remove_dir_all(&dir);
        std::fs::create_dir_all(&dir).unwrap();
        std::fs::write(dir.join("Ra2.Ico"), b"icon").unwrap();
        std::fs::write(dir.join("MapA.map"), b"a").unwrap();

        let mut index = Index::default();
        assert_eq!(index.find(&dir, "RA2.ICO"), Some(dir.join("Ra2.Ico")));
        assert_eq!(index.find(&dir, "mapa.map"), Some(dir.join("MapA.map")));
        assert_eq!(index.find(&dir, "missing.map"), None);
        assert_eq!(index.directory_read_count(), 1);

        let missing = dir.join("nope");
        assert_eq!(index.find(&missing, "any"), None);
        assert_eq!(index.find(&missing, "other"), None);
        assert_eq!(index.directory_read_count(), 2);

        std::fs::remove_dir_all(&dir).unwrap();
    }
}
