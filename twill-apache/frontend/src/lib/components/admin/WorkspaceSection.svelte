<script lang="ts">
  /**
   * WorkspaceSection — the "Workspace" section of the workspace administration page (feature
   * 008-workspace-team-admin, T037; US2 "Configure workspace settings"). Mounted by
   * `AdminPage.svelte` FIRST inside `.sections` (design-notes.md "UI flow" section order:
   * Workspace -> Teams -> Admins -> Ownership), gated there by `canManageWorkspace(role)` —
   * unlike `TeamsSection` (which always renders regardless of role), an editor never reaches
   * this component at all. This component owns its own section chrome (title + description,
   * design-notes.md §Workspace `SectionHeader`).
   *
   * Normative sources: design/design-notes.md §Workspace (field pattern: dim `FieldLabel` -> a
   * control row [input/select + primary Save + transient "Saved" badge]; the content-language
   * helper/unavailable line sits between the label and the control row) + the T031 addendum
   * (disabled/unavailable state reuses `TeamMembers.svelte`'s token-driven `:disabled` treatment;
   * the select's caret is the vendored `CaretDown` icon absolutely positioned over an
   * `appearance: none` select, never a literal data-URI); contracts/admin-page.md "Section × role
   * matrix" (name: owner editable+Save, admin read-only text with NO control; content language:
   * selector+Save for BOTH roles) and "Per-section behavior" > Workspace; research.md D-005
   * (content-language save = GET-retry-PUT with one silent retry on 409/412 — a persistent
   * conflict surfaces truthfully and the selector keeps the last-saved value); data-model.md
   * "Validation rules" (name: non-empty after trim, <= `MAX_NAME_LENGTH`) and "Internal model"
   * (`KbLanguage`); decisions-log.md D-018 item 4 (`MAX_NAME_LENGTH` = 50, shared with
   * `TeamsSection` so both name fields can never drift apart). The exact prop/DOM/testid
   * contract below is pinned VERBATIM by `workspace-section.svelte.test.ts` (T032) — do not
   * diverge.
   *
   * Props:
   * - `context`: the page store (`AdminContext`, `$lib/admin`), passed WHOLE — several members
   *   are inter-dependent pending/error/state trios that don't flatten cleanly (mirrors
   *   `TeamsSection`'s own rationale). Typed against the local `WorkspaceSectionContext`
   *   STRUCTURAL interface below, not the concrete `AdminContext` class (`TeamsSection`'s own
   *   "TYPING NOTE", restated) — a class type would additionally brand-check `AdminContext`'s
   *   `#private` fields, which no plain test fixture could ever satisfy. Unlike `TeamsSection`,
   *   this component never reads `context.state` (only the settings/rename surface), so
   *   `AdminPage` passes its real `AdminContext` instance straight through with no
   *   resolving/narrowing step — the class's public members already satisfy this structural
   *   interface as-is.
   * - `role`: `shell.current.role`, the raw backend value (never pre-narrowed) — `isOwner = role
   *   === 'owner'` is this component's ENTIRE role branch (binary): every role this component is
   *   ever mounted for besides 'owner' is 'admin' (`AdminPage` gates entry via
   *   `canManageWorkspace`, so editor/member/viewer never reach this component at all).
   *
   * Name seed: `shell.current.workspace.name`, read directly via `$lib/shell` (no prop) —
   * mirrors `AccountSection`/`DisplayNameSection` (007), which read `shell.user`/`shell.current`
   * directly with no prop for that data.
   *
   * RESEED ON WORKSPACE SWITCH: `AdminPage` never remounts across a workspace switch (only its
   * `AdminContext.state`/`.load()` re-run), so this component's own local edit buffers (the name
   * input, the picked language) would otherwise keep showing the PREVIOUS workspace's values.
   * `AdminPage` wraps its `<WorkspaceSection>` mount in `{#key workspaceId}` (see its own
   * comment) so this component is destroyed and recreated — fresh `$state` seeds — on every
   * workspace switch, rather than this component tracking `workspaceId` itself.
   *
   * LOCAL STATE (never lifted to the store): the name input's current value (seeded once from
   * `shell.current.workspace.name`) and the content-language picker's own local override (`null`
   * until the admin picks a different option, so the select falls back to `kbLanguage.selected`
   * — required because `context.languageState` can still be `loading` when this component
   * mounts and transition to `ready` afterward: a plain once-only seed would miss that later
   * value; mirrors `FolderAccessPanel.svelte`'s own `selectedTeamId`/`effectiveTeamId` pair).
   * Both "Saved" badges are local transient `$state` flags with their own `setTimeout` (~2.5s,
   * design-notes.md), cleared on destroy and on every resubmit — mirrors
   * `DisplayNameSection.svelte`'s own success-badge timer.
   *
   * SAVE WIRING: both `saveName`/`saveLanguage` `await` the store call (neither
   * `renameWorkspace`/`saveContentLanguage` ever rejects — every failure is classified into the
   * store's own error/conflict fields instead) and only show the transient "Saved" badge once
   * the corresponding error bucket (`renameError`/`saveLanguageError`) comes back `null` —
   * mirrors `TeamsSection`'s `if (context.createTeamError === null) { ... }` post-await
   * convention, generalized here to gate the badge rather than closing an edit mode (this
   * component has no separate "edit mode" to close). `saveLanguage` additionally clears the
   * local picked-language override on EVERY settle, success or failure: on success
   * `context.languageState.kbLanguage.selected` already reflects the just-saved value (the store
   * refetches after a successful PUT), and on failure/conflict `languageState` is left
   * completely untouched by the store (its own TSDoc) — either way the select ends up showing
   * `kbLanguage.selected`, i.e. "the selector keeps the last-saved value" (research.md D-005).
   *
   * ERROR PRECEDENCE: `workspace-name-error` shows the CLIENT too-long message whenever the
   * CURRENT trimmed input exceeds `MAX_NAME_LENGTH`, else the store's `renameError` verbatim — a
   * fresh too-long edit can never be masked by a stale store error (pinned by its own test).
   * `content-language-error` shows the wsadmin conflict message whenever
   * `context.saveLanguageConflict`, else `context.saveLanguageError` verbatim (mirrors
   * `TeamsSection`/`TeamMembers`'s own row/form-error convention — never wrapped in
   * `wsadmin_error_generic`).
   */
  import { onDestroy } from 'svelte';

  import { MAX_NAME_LENGTH } from '$lib/admin';
  import type { AdminContext, AdminLanguageState } from '$lib/admin';
  import { SessionExpiredError } from '$lib/auth';
  import { shell } from '$lib/shell';
  import { m } from '$lib/paraglide/messages';
  import { CaretDown } from '$lib/components/icons';
  import {
    getWorkspaceTemplates,
    type WorkspaceTemplateList
  } from '$lib/workspace-templates';

  import InlineFeedback from './InlineFeedback.svelte';
  import ActionButton from '$lib/components/common/ActionButton.svelte';
  import Modal from '$lib/components/common/Modal.svelte';

  /** Transient "Saved" badge duration (design-notes.md §Workspace "~2.5s"), shared by both
   *  fields — mirrors `DisplayNameSection.svelte`'s own `SUCCESS_BADGE_DURATION_MS`. */
  const SAVED_BADGE_DURATION_MS = 2500;

  /**
   * Structural subset of `AdminContext` this component reads (see the header comment's "Props"
   * section for the full typing rationale).
   */
  interface WorkspaceSectionContext {
    readonly languageState: AdminLanguageState;
    readonly saveLanguagePending: boolean;
    readonly saveLanguageError: string | null;
    readonly saveLanguageConflict: boolean;
    saveContentLanguage: (language: string) => Promise<void>;
    readonly renamePending: boolean;
    readonly renameError: string | null;
    renameWorkspace: (name: string) => Promise<void>;
  }

  type TemplateContext = Pick<
    AdminContext,
    'applyWorkspaceTemplate' | 'retryWorkspaceConfiguration' | 'templatePending'
  >;

  let {
    context,
    role,
    settingsPending = false,
    nameSyncFailed = false,
    onRetryNameSync,
    templateContext
  }: {
    context: WorkspaceSectionContext;
    role: string;
    settingsPending?: boolean;
    nameSyncFailed?: boolean;
    onRetryNameSync?: () => Promise<void>;
    templateContext?: TemplateContext;
  } = $props();

  const isOwner = $derived(role === 'owner');
  const nameLabelId = $props.id();
  const templateSelectId = nameLabelId + '-template';
  const templateDialogTitleId = nameLabelId + '-template-confirmation';

  // --- workspace name (owner: editable; admin: read-only text) ------------------------------
  const seededName = $derived(shell.current?.workspace.name ?? '');

  let nameDraft = $state<string | null>(null);
  const nameValue = $derived(nameDraft ?? seededName);
  let nameSaved = $state(false);
  let nameSavedTimer: ReturnType<typeof setTimeout> | undefined;

  const trimmedName = $derived(nameValue.trim());
  const nameTooLong = $derived(trimmedName.length > MAX_NAME_LENGTH);
  const namePristine = $derived(trimmedName === seededName);
  const nameSaveDisabled = $derived(
    namePristine ||
      trimmedName === '' ||
      nameTooLong ||
      context.renamePending ||
      settingsPending
  );
  const nameErrorText = $derived(
    nameTooLong ? m.wsadmin_error_name_too_long() : context.renameError
  );

  function clearNameSavedTimer(): void {
    if (nameSavedTimer !== undefined) {
      clearTimeout(nameSavedTimer);
      nameSavedTimer = undefined;
    }
  }

  async function saveName(): Promise<void> {
    const value = trimmedName;
    clearNameSavedTimer();
    await context.renameWorkspace(value);
    if (context.renameError === null && seededName === value) nameDraft = null;
    if (context.renameError === null && !nameSyncFailed) {
      nameSaved = true;
      nameSavedTimer = setTimeout(() => {
        nameSaved = false;
        nameSavedTimer = undefined;
      }, SAVED_BADGE_DURATION_MS);
    }
  }

  // --- content language (both roles) ---------------------------------------------------------
  const languageState = $derived(context.languageState);
  const languageReady = $derived(languageState.status === 'ready');
  const currentKbLanguage = $derived(
    languageState.status === 'ready' ? languageState.kbLanguage : null
  );
  const availableLanguages = $derived(currentKbLanguage?.available ?? []);
  const savedLanguage = $derived(currentKbLanguage?.selected ?? '');

  let userPickedLanguage = $state<string | null>(null);
  let languageSaved = $state(false);
  let languageSavedTimer: ReturnType<typeof setTimeout> | undefined;

  const pickedLanguage = $derived(userPickedLanguage ?? savedLanguage);
  const languageUnchanged = $derived(pickedLanguage === savedLanguage);
  const languageSelectDisabled = $derived(
    !languageReady || context.saveLanguagePending || settingsPending
  );
  const languageSaveDisabled = $derived(
    languageUnchanged || languageSelectDisabled
  );
  const languageErrorText = $derived(
    context.saveLanguageError === null
      ? null
      : context.saveLanguageConflict
        ? m.wsadmin_error_settings_conflict()
        : context.saveLanguageError
  );

  function clearLanguageSavedTimer(): void {
    if (languageSavedTimer !== undefined) {
      clearTimeout(languageSavedTimer);
      languageSavedTimer = undefined;
    }
  }

  function handleLanguageChange(event: Event): void {
    userPickedLanguage = (event.currentTarget as HTMLSelectElement).value;
  }

  async function saveLanguage(): Promise<void> {
    const value = pickedLanguage;
    clearLanguageSavedTimer();
    await context.saveContentLanguage(value);
    // Either way the select now shows `kbLanguage.selected` (research.md D-005 "keeps the
    // last-saved value") — see the header comment's "SAVE WIRING".
    userPickedLanguage = null;
    if (context.saveLanguageError === null) {
      languageSaved = true;
      languageSavedTimer = setTimeout(() => {
        languageSaved = false;
        languageSavedTimer = undefined;
      }, SAVED_BADGE_DURATION_MS);
    }
  }

  let templates = $state<WorkspaceTemplateList | { status: 'loading' }>({
    status: 'loading'
  });
  let selectedTemplate = $state('');
  let templateResult = $state<Awaited<
    ReturnType<TemplateContext['applyWorkspaceTemplate']>
  > | null>(null);
  let templateConfirmOpen = $state(false);
  let templateButton: HTMLButtonElement | undefined = $state();
  const templateMessages = {
    saved: m.wsadmin_badge_saved,
    'refresh-failed': m.wsadmin_template_refresh_failed,
    conflict: m.wsadmin_error_settings_conflict,
    incomplete: m.wsadmin_template_incomplete_settings,
    invalid: m.wsadmin_template_invalid,
    'download-failed': m.wsadmin_template_download_failed,
    'save-failed': m.wsadmin_template_save_failed
  };

  async function loadTemplates(): Promise<void> {
    templates = { status: 'loading' };
    templates = await getWorkspaceTemplates();
  }

  $effect(() => {
    if (templateContext) void loadTemplates();
  });

  async function applyTemplate(): Promise<void> {
    if (
      !templateContext ||
      settingsPending ||
      templates.status !== 'ready' ||
      !templates.ids.includes(selectedTemplate)
    )
      return;

    templateConfirmOpen = false;
    templateResult = null;
    try {
      templateResult =
        await templateContext.applyWorkspaceTemplate(selectedTemplate);
      if (templateResult === 'saved') selectedTemplate = '';
    } catch (error) {
      if (!(error instanceof SessionExpiredError))
        templateResult = 'save-failed';
    }
  }

  async function refreshAfterTemplate(): Promise<void> {
    if (await templateContext?.retryWorkspaceConfiguration()) {
      templateResult = 'saved';
      selectedTemplate = '';
    }
  }

  onDestroy(() => {
    clearNameSavedTimer();
    clearLanguageSavedTimer();
  });
</script>

<div class="workspace-section" data-testid="workspace-section">
  <div class="section-header">
    <h2>{m.wsadmin_section_workspace_title()}</h2>
    <p class="description">{m.wsadmin_section_workspace_description()}</p>
  </div>

  <div class="field">
    <span id={nameLabelId} class="field-label"
      >{m.wsadmin_workspace_name_label()}</span
    >
    {#if isOwner}
      <div class="control-row">
        <input
          type="text"
          class="text-input"
          data-testid="workspace-name-input"
          aria-label={m.wsadmin_workspace_name_label()}
          disabled={settingsPending}
          value={nameValue}
          oninput={(event) => {
            nameDraft = event.currentTarget.value;
          }}
        />
        <button
          type="button"
          class="primary-button"
          data-testid="workspace-name-save"
          disabled={nameSaveDisabled}
          onclick={saveName}
        >
          {m.wsadmin_save()}
        </button>
        {#if nameSaved}
          <InlineFeedback
            kind="success"
            message={m.wsadmin_badge_saved()}
            testid="workspace-name-saved"
          />
        {/if}
      </div>
      {#if nameErrorText}
        <div class="field-message">
          <InlineFeedback
            kind="error"
            message={nameErrorText}
            testid="workspace-name-error"
          />
        </div>
      {/if}
      {#if nameSyncFailed}
        <div class="field-message">
          <InlineFeedback kind="error" message={m.wsadmin_name_sync_failed()} />
          <ActionButton disabled={settingsPending} onclick={onRetryNameSync}>
            {m.wsadmin_name_sync_retry()}
          </ActionButton>
        </div>
      {/if}
    {:else}
      <div
        class="readonly-value"
        role="group"
        aria-labelledby={nameLabelId}
        data-testid="workspace-name-readonly"
      >
        {seededName}
      </div>
      <p class="field-note" data-testid="workspace-name-readonly-note">
        {m.wsadmin_workspace_name_readonly_note()}
      </p>
    {/if}
  </div>

  <div class="field">
    <span class="field-label">{m.wsadmin_content_language_label()}</span>
    {#if languageState.status === 'ready'}
      <p class="field-helper" data-testid="content-language-helper">
        {m.wsadmin_content_language_helper()}
      </p>
    {:else if languageState.status === 'unavailable'}
      <p class="field-helper" data-testid="content-language-unavailable">
        {m.wsadmin_content_language_unavailable()}
      </p>
    {/if}
    <div class="control-row">
      <div class="select-wrapper">
        <select
          class="select-input"
          data-testid="content-language-select"
          aria-label={m.wsadmin_content_language_label()}
          disabled={languageSelectDisabled}
          value={pickedLanguage}
          onchange={handleLanguageChange}
        >
          {#each availableLanguages as language (language)}
            <option value={language}>{language}</option>
          {/each}
        </select>
        <CaretDown size="0.75rem" class="select-caret" aria-hidden="true" />
      </div>
      <button
        type="button"
        class="primary-button"
        data-testid="content-language-save"
        disabled={languageSaveDisabled}
        onclick={saveLanguage}
      >
        {m.wsadmin_save()}
      </button>
      {#if languageSaved}
        <InlineFeedback
          kind="success"
          message={m.wsadmin_badge_saved()}
          testid="content-language-saved"
        />
      {/if}
    </div>
    {#if languageErrorText}
      <div class="field-message">
        <InlineFeedback
          kind="error"
          message={languageErrorText}
          testid="content-language-error"
        />
      </div>
    {/if}
  </div>
  {#if templateContext}
    <div class="field">
      {#if templates.status === 'ready'}
        <label class="field-label" for={templateSelectId}
          >{m.wsadmin_template_label()}</label
        >
        <div class="control-row">
          <div class="select-wrapper">
            <select
              id={templateSelectId}
              class="select-input"
              bind:value={selectedTemplate}
              disabled={settingsPending}
            >
              <option value=""
                >{m.workspace_create_template_placeholder()}</option
              >
              {#each templates.ids as id, index (index)}
                <option value={id}>{id}</option>
              {/each}
            </select>
            <CaretDown size="0.75rem" class="select-caret" aria-hidden="true" />
          </div>
          <button
            type="button"
            class="primary-button"
            bind:this={templateButton}
            disabled={settingsPending || !selectedTemplate}
            onclick={() => {
              templateConfirmOpen = true;
            }}
          >
            {m.wsadmin_template_apply()}
          </button>
        </div>
      {:else}
        <span class="field-label">{m.wsadmin_template_label()}</span>
        {#if templates.status === 'loading'}
          <p class="field-helper" role="status">
            {m.workspace_create_loading_templates()}
          </p>
        {:else if templates.status === 'empty'}
          <p class="field-helper" role="status">{m.wsadmin_template_empty()}</p>
        {:else}
          <div class="control-row">
            <InlineFeedback
              kind="error"
              message={m.workspace_create_templates_error()}
            />
            <ActionButton onclick={loadTemplates}
              >{m.wsadmin_retry()}</ActionButton
            >
          </div>
        {/if}
      {/if}
      {#if templateContext.templatePending}
        <p class="field-note" role="status">{m.wsadmin_template_saving()}</p>
      {:else if templateResult}
        <div class="field-message control-row">
          <InlineFeedback
            kind={templateResult === 'saved' ? 'success' : 'error'}
            message={templateMessages[templateResult]()}
          />
          {#if templateResult === 'refresh-failed'}
            <ActionButton
              disabled={settingsPending}
              onclick={refreshAfterTemplate}
            >
              {m.wsadmin_template_reload()}
            </ActionButton>
          {/if}
        </div>
      {/if}
    </div>
  {/if}
</div>

{#if templateConfirmOpen}
  <Modal
    ariaLabelledby={templateDialogTitleId}
    returnFocusTo={templateButton}
    onClose={() => {
      templateConfirmOpen = false;
    }}
  >
    <div class="template-confirmation">
      <h2 id={templateDialogTitleId}>{m.wsadmin_template_apply()}</h2>
      <p>{m.wsadmin_template_confirm({ template: selectedTemplate })}</p>
      <div class="control-row">
        <ActionButton
          onclick={() => {
            templateConfirmOpen = false;
          }}>{m.wsadmin_cancel()}</ActionButton
        >
        <ActionButton
          tone="friendly"
          appearance="solid"
          disabled={settingsPending}
          onclick={applyTemplate}
        >
          {m.wsadmin_template_apply()}
        </ActionButton>
      </div>
    </div>
  </Modal>
{/if}

<style>
  .template-confirmation {
    display: grid;
    gap: 0.625rem;
    padding: 1.25rem;
  }

  .template-confirmation h2 {
    margin: 0;
    color: var(--color-text);
    font-size: 0.9375rem;
    font-weight: 600;
    line-height: 1.4;
  }

  .template-confirmation p {
    margin: 0;
    color: var(--color-text-muted);
    font-size: 0.8125rem;
    line-height: 1.5;
  }

  .template-confirmation .control-row {
    justify-content: flex-end;
  }
  .workspace-section {
    display: flex;
    flex-direction: column;
  }

  .section-header {
    margin-bottom: 1.25rem; /* 20px, design-notes.md "SectionHeader ... 20px bottom margin" */
  }

  .section-header h2 {
    margin: 0 0 0.25rem;
    color: var(--color-text);
    font-size: 0.8125rem; /* 13px */
    font-weight: 600;
  }

  .section-header .description {
    margin: 0;
    color: var(--color-text-faint);
    font-size: 0.78125rem; /* 12.5px */
    line-height: 1.5;
  }

  .field {
    display: flex;
    flex-direction: column;
  }

  .field + .field {
    margin-top: 1.25rem;
  }

  .field-label {
    margin-bottom: 0.3125rem; /* 5px, design-notes.md "dim FieldLabel (5px gap)" */
    color: var(--color-text-muted);
    font-size: 0.75rem; /* 12px */
    font-weight: 500;
  }

  .field-helper {
    margin: 0 0 0.5rem;
    color: var(--color-text-faint);
    font-size: 0.75rem; /* 12px faint, design-notes.md helper line */
    line-height: 1.5;
  }

  .field-note {
    margin: 0.375rem 0 0;
    color: var(--color-text-faint);
    font-size: 0.75rem;
    line-height: 1.5;
  }

  .field-message {
    margin-top: 0.5rem;
  }

  .control-row {
    display: flex;
    flex-wrap: wrap;
    align-items: center;
    gap: 0.5rem; /* 8px, design-notes.md control row gap */
  }

  .text-input {
    flex: 1;
    min-width: 10rem;
    padding: 0.5625rem 0.75rem; /* 9px 12px */
    border: 1px solid var(--color-border);
    border-radius: var(--radius-control);
    background: var(--color-surface);
    color: var(--color-text);
    font: inherit;
    font-size: 0.84375rem; /* 13.5px */
  }

  .text-input:focus-visible {
    outline: none;
    border-color: var(--color-accent);
    box-shadow: var(--focus-ring-accent);
  }

  .select-wrapper {
    position: relative;
    flex: 1;
    min-width: 10rem;
  }

  .select-input {
    width: 100%;
    padding: 0.5625rem 2rem 0.5625rem 0.75rem;
    border: 1px solid var(--color-border);
    border-radius: var(--radius-control);
    background: var(--color-surface);
    color: var(--color-text);
    font: inherit;
    font-size: 0.84375rem;
    appearance: none;
  }

  .select-input:focus-visible {
    outline: none;
    border-color: var(--color-accent);
    box-shadow: var(--focus-ring-accent);
  }

  .select-input:disabled {
    cursor: not-allowed;
    opacity: 0.6;
  }

  .select-wrapper :global(.select-caret) {
    position: absolute;
    top: 50%;
    right: 0.75rem;
    color: var(--color-text-muted);
    pointer-events: none;
    transform: translateY(-50%);
  }

  .primary-button {
    flex-shrink: 0;
    padding: 0.5rem 1rem; /* 8px 16px */
    border: 1px solid transparent;
    border-radius: var(--radius-control);
    background: var(--color-accent);
    color: var(--color-accent-contrast);
    font: inherit;
    font-size: 0.78125rem;
    font-weight: 600;
    cursor: pointer;
  }

  .primary-button:not(:disabled):hover {
    filter: brightness(1.05);
  }

  .primary-button:disabled {
    border-color: var(--color-border);
    background: var(--color-surface);
    color: var(--color-text-faint);
    cursor: not-allowed;
  }

  .primary-button:focus-visible {
    outline: none;
    box-shadow: var(--focus-ring-accent);
  }

  .readonly-value {
    padding: 0.5625rem 0.8125rem;
    border: 1px solid var(--color-border-soft);
    border-radius: var(--radius-control);
    background: var(--color-surface-alt);
    color: var(--color-text-muted);
    font-size: 0.84375rem;
  }

  /* Accessibility floor (T051 a11y sweep, design/tokens.md "Touch targets"): unlike a `<button>`
     (app.css's global `button { min-height: var(--touch-target) }` reset already covers
     `.primary-button` above at every width) or a plain text `<input>` (already comfortably sized
     by its own padding), a native `<select>` has no such free floor. Every OTHER select in this
     feature (`TeamMembers.svelte`'s `.member-role-select`/`.add-role-select`) already gets this
     exact phone-width bump — this keeps `.select-input` consistent with that precedent rather
     than being the one select left unbumped. Matches the existing <=56.25rem breakpoint used by
     AppShell.svelte/DocumentLibrary.svelte. */
  @media (max-width: 56.25rem) {
    .select-input {
      min-width: var(--control-dense);
      min-height: var(--control-dense);
    }
  }
</style>
