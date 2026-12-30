# Publishing to Maven Central

> Sources: Project owner, 2026-12-29; sideeffffect/dapr4s build (`build.mill`, `buildsupport.mill`, `ci.yml`), 2026-12-29
> Raw: none (owner decision; setup copied from the owner's dapr4s repository)

## Overview

Decision (project owner, 2026-12-29): the libraries are published to **Maven Central** as
`com.github.sideeffffect::reactors-<module>`, Apache-2.0, configured like the owner's `dapr4s`
(Mill). Only libraries are published. Release 0.1.0 **waits** until zio-blocks releases a version
with the fixes that the snapshot dependency carries (`Versions.zioBlocks` in `build.mill`).
Later the same day the owner chose to release 0.1.0 **now**, without CI, from a local machine
(see "Publish from a local machine"). Maven Central rejected the first upload: "Dependencies to
SNAPSHOT versions not allowed" (`reactors-runtime-zio_3`), and a Central deployment is all or
nothing. Owner decision: 0.1.0 ships without `runtime-zio`; it comes back after a zio-blocks release.

## Setup

- `publish.mill`: `Dynver` (version from git, like sbt-dynver) and trait `ReactorsPublish`
  (POM, artifact name `reactors-<module>`). `build.mill`: top-level `publishVersion`, because a
  `Task` must be defined in `build.mill` or `package.mill`, not in another `.mill` file
  (Mill error: "Modules and Tasks can only be defined within a mill Module").
- Published (10, checked 2026-12-30): `core`, `library`, `lfsyntax`, `lf`, `lfs-common`, `runtime-typelevel`,
  `lfparser-typelevel`, `lfparser-zio`, `lfs-typelevel`, `lfs-zio`. `runtime-zio` is not
  published while it depends on the zio-blocks snapshot; add `ReactorsPublish` back after a release. Check with
  `./mill resolve __.publishArtifacts`. Not published: `examples-*`, `literature-zio`,
  `features*`, `crosscheck`, `bench`.
- Versions: clean checkout of tag `vX.Y.Z` gives `X.Y.Z`; else
  `X.Y.Z+<distance>-<sha>[+<stamp>]-SNAPSHOT`.
- **Snapshot guard**: `ReactorsPublish.publishArtifacts` fails a non-snapshot version that has a
  `-SNAPSHOT` dependency (`Task.fail`). `publishLocal` does not go through `publishArtifacts`, so the
  guard only covers `SonatypeCentralPublishModule/publishAll`. No override: Central itself rejects
  snapshot dependencies (an override `REACTORS_ALLOW_SNAPSHOT_DEPS` was tried and removed).
- Central Portal deployment state: POST `/api/v1/publisher/status?id=<deploymentId>` with
  `Authorization: Bearer base64(user:token)`; list recent ones with POST
  `/api/v1/publisher/deployments/files`. `publishAll` reports success after the upload, before
  validation, so check the state (`PUBLISHED` or `FAILED` with `errors`).
- The bundle (deployment) name is `<checkout directory>-<version>`, so a worktree name shows up.
- A module whose `moduleDeps` mixes modules needs `Seq[PublishModule](...)` once it is a
  `PublishModule` (`LfsModule`); `Seq[JavaModule]` does not type-check.
- CI (`.github/workflows/ci.yml`, job `publish`): runs after `build-and-test` on push to `main`
  (snapshot) and on a published GitHub release (tag `vX.Y.Z`). Secrets, same names as dapr4s:
  `PUBLISH_USER`, `PUBLISH_PASSWORD`, `PUBLISH_SECRET_KEY`, `PUBLISH_SECRET_KEY_PASSWORD`; set on
  2026-12-29 from the `liquibase-doobie` variables (piped, never printed).
  A push to `main` whose version is not a snapshot (tagged commit) skips publishing: the release
  event publishes it. After a release upload, `scripts/central-await.py <dir>-<version>` polls the
  Portal and fails the job on `FAILED`.
- Do not run `ScalafmtModule/` over the whole repo: it also reformats `.mill` files and docs
  that `__.checkFormat` does not check.

## How to release

1. Checks green on `main`. (For `runtime-zio`: a zio-blocks release, `Versions.zioBlocks` set to
   it, `ReactorsPublish` back on `runtime-zio`.)
2. Create a GitHub release with a new tag `vX.Y.Z` on `main`. CI publishes `X.Y.Z` and waits
   until Central has validated it.

## Publish from a local machine

Credentials: the owner's personal ones, never Chili Piper's. They are GitHub Actions *variables*
(not secrets, so readable with `gh variable get`) of `sideeffffect/liquibase-doobie`: `USERNAME`,
`PASSWORD` (Central Portal token), `PGP_SECRET` (base64 of the armored key of the
"sbt-ci-release bot" key), `PGP_PASSPHRASE`. Never print them.

```sh
R=sideeffffect/liquibase-doobie
MILL_SONATYPE_USERNAME=$(gh variable get USERNAME -R $R) \
MILL_SONATYPE_PASSWORD=$(gh variable get PASSWORD -R $R) \
MILL_PGP_SECRET_BASE64=$(gh variable get PGP_SECRET -R $R) \
MILL_PGP_PASSPHRASE=$(gh variable get PGP_PASSPHRASE -R $R) \
./mill mill.javalib.SonatypeCentralPublishModule/publishAll
```

Run it on a clean checkout of the tag (else the version is a snapshot).

## Open blockers (2026-12-29)

- zio-blocks snapshot dependency (above): blocks `runtime-zio` only.
- GitHub Actions do not start on this repo (account billing), so CI cannot publish.
- The repo is private; the POM links to it.

## See Also

- [Build Tool Decision](build-tool-decision.md)
- [ZIO Blocks](../scala/zio-blocks.md)
