# B103 — direct game-folder selection (312)

Scope: storage/setup only. Native interface, rendering, gameplay and performance
are unchanged. Supersedes B102's automatic folder-copy fallback.

## Cause and references

- B102 (`f61f803a21`) mapped an external-storage SAF tree to a path, but silently
  called the transactional importer when that path could not be opened. This
  duplicated the installation instead of resolving permissions.
- B89 (`5b76ddd48a`) and B95 (`58a93c0e35`) used local filesystem paths, an
  explicit All-files settings action with a global-settings fallback, and saved
  GameRoot separately from UserDataRoot. Neither provided a native SAF VFS.
- RA3-Native, inspected at `af9aa64d92939f555165b575b388dffffc7a9c9c`:
  `LauncherActivity.java` uses `Environment.isExternalStorageManager()` on 30+
  and opens package-specific All-files settings, falling back to the global list.
  Its pre-30 assumption is not copied: we explicitly request legacy read access.
  Reference: https://github.com/blackorange-sketch/RA3-Native
  No reference-project source/assets were copied.

## Behavior

- Selected folders are NEVER copied. Their actual readable archive directory
  (bounded nested search, four levels/128 directories) becomes GameRoot.
- Real archive opens are tested, not just directory listing or `canRead()`.
  RA2 requires ra2.mix; YR also requires readable ra2md.mix when present.
  Empty archives, archive-named directories and orphan ra2md.mix are rejected.
- SAF remains the Android system folder selector; its read grant is persisted.
  Local primary/removable volume IDs are confined to their volume.
- API 26–29: request READ_EXTERNAL_STORAGE when needed; declare it only through
  API 29 and opt into Android 10 legacy external storage.
- API 30+: offer package-specific All-files settings only when direct access
  fails, with a global-list fallback. Already-readable folders need no grant.
  Declining never triggers copying. Cloud/SAF-only providers report unsupported
  direct access instead of requesting unrelated broad permissions.
- Recover saved `ironharbor_roots` / `ironharbor_user_storage` paths and readable
  persisted tree grants at native startup, before app-owned import discovery.
  An interrupted permission flow remembers its selected tree.
- Both picker and existing Settings action use the same native config editor,
  including base-RA2 INI selection. Publish config atomically to the adopted
  UserDataRoot/Config/config.toml, never into GameRoot.
- Do not switch UserDataRoot just because All-files access becomes available.
  Preserve an existing adopted root; otherwise keep upstream's app-private root.
  Existing config and user assets are retained. B102 copies are not deleted.
- ZIP extraction remains a separate explicit upstream action, not a folder fallback.

## SAF-native investigation and device unknowns

`src/assets/mix_archive.rs` opens archives with File::open and memmap2::MmapOptions;
asset discovery also uses std::fs directory enumeration. A ContentResolver grant
does not grant those path operations. A seekable provider descriptor could back
one mmap, but it does not supply directory traversal or reopen-by-path semantics,
and cloud providers may return pipes. A correct SAF-native backend needs a
directory/descriptor abstraction across the loader (and map helper), not a URI
masquerading as a path. No untested descriptor/symlink workaround or copy fallback
is introduced in this storage-only change.

The manifest already declared MANAGE_EXTERNAL_STORAGE. The first-launch flow
lacked the settings request and legacy permission handling; the existing Settings
action lacked a fallback and gated even readable folders. Those source defects
are corrected. The supplied earlier Poco log reports API 36 and the debug package
org.ironharbor.mobile.debug, but contains no AppOps denial for the reported toggle.
Debug/release permissions are isolated; settings now identifies the actual package.
An OEM-disabled toggle still requires current device evidence. No attached-device
verification is available here. No evidence justifies raising minSdk above 26.

## Validation / release gates

- Lightweight local javac + JUnit: DirectGameStorageTest **12/12 passed**.
- Matrix generation and diff whitespace checks: passed after adding android_storage
  to the audited Rust filter inventory (74 filters).
- CI must run Rust storage/relaunch regressions and Android JVM tests before the
  ARM64 packaging run. All heavy workloads stay on GitHub Actions.
- Publish debug B103, versionCode 312, to `testing` only after validation; read
  back APK bytes, identity, source manifest and SHA-256. Never promote nightly.
- Physical-device first launch, optional permission denial/grant, nested selection,
  relaunch and gameplay remain required before promotion.

## Verified testing publication

- Source: `c4e08d79ddf0b4d4fafdaceb7121cab80f384ba5`.
- Test-only gate `48509075798`: success (JVM and audited Rust regression groups).
- ARM64/package/publication run `48511432386`: success on that exact source.
- Downloaded released APK and independently verified package
  `org.ironharbor.mobile.debug`, versionCode `312`, B103 label and embedded source.
- SHA-256: `accb734d363c07cd757885d0eece51dd3d5789fcd4924c3dc79942b5371bfab5`;
  matches release asset digest, build-manifest.txt and SHA256SUMS.txt.
- APK v2/v3 signatures verify; signer SHA-256:
  `7440ad6a732f410f570b55b8d7e0138b0a9ab318ce5553afc02e8e0527ce1711`.
- Nightly APK remains byte-identical:
  `5c70eeb305d30ccc422ab10a5ed50974c59d655fe5cf6635536bd67f00e42002`.
- Local readback: `E:\Temp\ih-b103-verified`. Real-device gates remain open.
