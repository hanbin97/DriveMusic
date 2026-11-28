# DriveMusic migration base

This branch is based on the upstream SimpMusic repository.

- Upstream: https://github.com/maxrave-dev/SimpMusic
- Source branch: dev
- Listen Together implementation: existing SimpMusic + pinned core submodule
- Browser guest client: not included yet; it must be added as a separate client using the existing protocol.
- Premium quality: preserve SimpMusic's existing Premium-aware stream selection; do not replace the playback engine.

The original Metrolist-based DriveMusic history is preserved in the remote backup branch:
$backupBranch

Do not replace main until the migration branch builds and the app is installed and tested on the user's Galaxy S22+.
