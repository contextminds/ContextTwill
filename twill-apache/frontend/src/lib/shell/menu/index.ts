import type { Component } from 'svelte';

import {
  Files,
  GearSix,
  Sparkle,
  SquaresFour,
  UploadSimple
} from '$lib/components/icons';
import { m } from '$lib/paraglide/messages';

/**
 * Static shell menu registry (feature 003-workspace-shell-navigation) —
 * normative shape: specs/003-workspace-shell-navigation/contracts/workspace-context.md
 * § "Menu registry" (data-model.md ShellMenuItem rules, research.md D5).
 *
 * `route` is workspace-scoped per contracts/shell-routes.md's URL map; `icon`
 * is a vendored T001 component (identity-compared by ShellNav/tests, never
 * re-created); `labelKey` is a Paraglide message FUNCTION — call it at
 * render time so the label re-resolves on locale switch, never cache the
 * string.
 */
export interface ShellMenuItem {
  id: string;
  route: (workspaceId: string) => string;
  icon: Component;
  labelKey: () => string;
  placement: 'nav' | 'footer';
}

/**
 * Registry order is display order (data-model.md rule): dashboard, assistant,
 * documents, upload render in the sidebar nav in this order; settings is
 * pinned to the sidebar footer (prototype). Adding a page later is a
 * registry + route change only — the shell renders whatever this array
 * contains (Constitution I: no hardcoded domain concepts here, only the
 * shell's own fixed navigation surface).
 */
export {
  isPersonalSettingsActive,
  personalSettingsRoute
} from './personal-settings';

export const SHELL_MENU: ShellMenuItem[] = [
  {
    id: 'dashboard',
    route: (workspaceId) => `/w/${workspaceId}`,
    icon: SquaresFour,
    labelKey: () => m.shell_nav_dashboard(),
    placement: 'nav'
  },
  {
    id: 'assistant',
    route: (workspaceId) => `/w/${workspaceId}/assistant`,
    icon: Sparkle,
    labelKey: () => m.shell_nav_assistant(),
    placement: 'nav'
  },
  {
    id: 'documents',
    route: (workspaceId) => `/w/${workspaceId}/documents`,
    icon: Files,
    labelKey: () => m.shell_nav_documents(),
    placement: 'nav'
  },
  {
    id: 'upload',
    route: (workspaceId) => `/w/${workspaceId}/upload`,
    icon: UploadSimple,
    labelKey: () => m.shell_nav_upload(),
    placement: 'nav'
  },
  {
    id: 'settings',
    // Links straight to the workspace-settings page, skipping the
    // `/settings` index (which only lists "Personal"/"Workspace" links) —
    // that index route still exists as the `canOpenWorkspaceAdmin` redirect
    // target for roles that can't open workspace settings (see
    // `settings/workspace/+page.ts`), and ShellNav's isActive() matches on
    // that shared `/settings` base so the entry stays highlighted there too.
    route: (workspaceId) => `/w/${workspaceId}/settings/workspace`,
    icon: GearSix,
    labelKey: () => m.shell_nav_settings(),
    placement: 'footer'
  }
];
