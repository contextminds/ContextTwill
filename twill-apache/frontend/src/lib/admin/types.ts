/**
 * Wire and internal types for workspace & team administration (008-workspace-team-admin).
 *
 * Source of truth for the "wire" section: `twill-test/contracts/openapi.yaml` — see
 * `specs/008-workspace-team-admin/data-model.md` ("Wire shapes consumed") and
 * `specs/008-workspace-team-admin/contracts/backend-usage.md`, which this file restates
 * (never redefines). The "internal" section restates data-model.md's "Internal model" — the
 * shapes this feature's leaf parsers (`./parse.ts`) produce for the UI.
 *
 * LEAF MODULE — zero imports (mirrors `src/lib/shell/api/types.ts` and
 * `src/lib/library/types.ts`): this file must be importable from the standalone
 * `tests/live/vitest.config.ts`, which has no SvelteKit runtime and cannot resolve
 * `$lib`/`$app`. Do not import anything here, even type-only. Fetchers/parsers that consume
 * these types live in `./api.ts`/`./parse.ts`; this file is pure `export type`/
 * `export interface` declarations.
 */

// ---------------------------------------------------------------------------
// Wire types (raw shapes as returned by the backend, pre-normalization)
// ---------------------------------------------------------------------------

/**
 * Local structural alias for a wire `Id` (openapi `components.schemas.Id`: a single
 * `IdVariant` object, a flat array of `IdVariant`s, or `null`). Modeled as `unknown` — the
 * exact shape is never inspected here, only by `normalizeId` (`src/lib/shell/api/id.ts`,
 * itself typed `(raw: unknown, context: string) => string`) inside `./parse.ts`.
 * `src/lib/shell/api/id.ts` exports no type named `Id` (only the `normalizeId` function and
 * the `MalformedIdError` class), so there is nothing leaf to import here; this file declares
 * its own local alias instead, mirroring `src/lib/library/types.ts`, which models the same
 * kind of wire id fields as plain `unknown`. Never normalize a value typed `Id` in this file
 * — that is exclusively `./parse.ts`'s job.
 */
export type Id = unknown;

/**
 * `components.schemas.User` (required: `id`, `email`, `nick`, `locale`) — same shape the
 * shell's `parseUser` (`src/lib/shell/api/parse.ts`) handles; restated here as a distinct
 * wire type because this feature's parsers/tests import from `./types`, not `$lib/shell/api`
 * (data-model.md "Wire shapes consumed", row `User`).
 */
export interface UserWire {
  id: Id;
  email: string;
  nick: string;
  locale: string | null;
}

/**
 * `components.schemas.Team` (required: `id`, `workspace`, `name`, `isPrimary`) — a workspace
 * team. `isPrimary` marks the immutable `Everyone` team (data-model.md "Wire shapes
 * consumed", row `Team`; research.md D-004).
 */
export interface TeamWire {
  id: Id;
  workspace: Id;
  name: string;
  isPrimary: boolean;
}

/**
 * `components.schemas.TeamWithFolders` (required: `team`, `folders`) — the `GET /teams`
 * list-entry shape. Do not confuse with the bare `TeamWire` returned by team-create/get
 * (contracts/backend-usage.md quirk 8). `folders` is normalized but carried unused by this
 * feature (data-model.md: "009's concern").
 */
export interface TeamWithFoldersWire {
  team: TeamWire;
  folders: Id[];
}

/**
 * `components.schemas.TeamMember` (required: `user`, `isEditor`) — one row of
 * `GET /teams/{teamId}/members`. No registered/invited signal exists on the wire (spec
 * Clarifications 2026-07-10; data-model.md "Wire shapes consumed", row `TeamMember[]`).
 */
export interface TeamMemberWire {
  user: UserWire;
  isEditor: boolean;
}

/**
 * `components.schemas.FileInfo` (required: `path`, `size`, `lastModified`, `etag`;
 * `contentType` is nullable) — the `PUT /settings` response body. `etag` feeds the next
 * conditional PUT's `If-Match` header (research.md D-005; contracts/backend-usage.md quirk
 * 4). `lastModified` is epoch-millis, not an ISO string. Same wire schema as
 * `src/lib/library/types.ts`'s `FileInfo` (feature 009) — field shapes match deliberately.
 */
export interface FileInfoWire {
  path: string;
  size: number;
  lastModified: number;
  contentType: string | null;
  etag: string;
}

/**
 * `components.schemas.Error` (required: `code`, `message`) — the envelope returned on every
 * non-200 response. Parsed defensively (`./parse.ts`'s error parser) since proxy/gateway
 * failures may return a body that doesn't match this shape at all (contracts/backend-usage.md
 * quirk 7; research.md D-010).
 */
export interface ErrorEnvelope {
  code: string;
  message: string;
}

// ---------------------------------------------------------------------------
// Internal types (parser outputs — normalized, consumed by the UI)
// ---------------------------------------------------------------------------

/**
 * One team as the administration page consumes it — the normalized, flat counterpart of
 * `TeamWithFoldersWire` (data-model.md "Internal model"; produced by `parseTeams`/`parseTeam`
 * in `./parse.ts`).
 */
export interface AdminTeam {
  /** Normalized team id. */
  id: string;
  /** Backend data, rendered verbatim. */
  name: string;
  /** Marks the immutable `Everyone` team (guards rename/delete — FR-017). */
  isPrimary: boolean;
  /** Normalized `folders`; carried but unused by this feature (009 consumes). */
  folderIds: string[];
}

/**
 * One row of a team's member list — the normalized counterpart of `TeamMemberWire`
 * (data-model.md "Internal model"; produced by `parseTeamMembers` in `./parse.ts`).
 */
export interface AdminTeamMember {
  /** Normalized user id. */
  id: string;
  email: string;
  nick: string;
  isEditor: boolean;
  /** Derived: `email` starts with `*@` (display-only; research.md D-008). */
  isWildcard: boolean;
}

/**
 * One row of the admin (secondary-owners) list; also the input to Owner-badge resolution
 * (`isOwnerEntry`, data-model.md "Internal model" — id equality against `workspace.owner`
 * after normalization). Produced by `parseAdminUsers` in `./parse.ts`.
 */
export interface AdminUser {
  /** Normalized user id. */
  id: string;
  email: string;
  nick: string;
}

/**
 * Extracted view of the settings document's `kbLanguage` key
 * (implementation-details.md "Settings document structure"). `selected` = the wire
 * `kbLanguage.default`; `available` is the FR-003 "prepared list", rendered verbatim (never
 * localized — content-language values are data, not UI copy). Produced by
 * `extractKbLanguage` (`./kb-language.ts`, data-model.md "Internal model"): an absent or
 * malformed `kbLanguage` key does NOT produce a value of this type — the whole result is
 * `null` instead (control disabled, truthful note — research.md D-005). That fallback is
 * `kb-language.ts`'s concern; this type only describes the well-formed case.
 */
export interface KbLanguage {
  available: string[];
  selected: string;
}
