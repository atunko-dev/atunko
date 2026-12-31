## Why

Every new atunko process asks Gradle or Maven about the project again: 1.6 s with a warm Gradle
daemon and 7.5 s with a cold one, on a small sample.

## What Changes

- Save the scan result (`ProjectInfo`) under the cache directory and reuse it while its inputs hold.
- Expire it after 24 hours, because some inputs cannot be seen.
- `atunko.scan.cache.disabled` turns it off.

## Capabilities

### New Capabilities

- `scan-disk-cache`: reuse of build scans across processes.

### Modified Capabilities

None.

## Impact

`atunko-core` (`ScanCache`, `ProjectLoader`, `ParsedSourcesCache`, `SessionHolder`, `LstCodec`),
`atunko-daemon` (forwards the property), user docs. Builds on `lst-disk-cache`.
