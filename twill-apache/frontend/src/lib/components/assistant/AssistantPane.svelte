<script lang="ts">
  /**
   * AssistantPane — the AI assistant page's two-pane body (011-ai-assistant, US1, T029). Its
   * ENTIRE prop surface is `{ workspaceId: string }`, pinned byte-exact by
   * `AssistantPane.svelte.test.ts` (T019): this component reads no further ambient state (unlike
   * `Dashboard.svelte`'s own `shell.current.workspace.id` read) because `workspaceId` is the one
   * value `ItemDetailPanel`'s frozen seam (`{workspaceId, itemUri, onClose}`, 006/D-020) needs
   * verbatim.
   *
   * GEOMETRY (design-notes.md "Layout"; contracts/assistant-page.md "Anatomy"): a fixed 220px
   * history column beside a `flex:1, minWidth:0` conversation region — thread (scrolls) + a
   * docked composer (pinned), with the 340px item panel absolutely positioned as an overlay
   * INSIDE the conversation region (never a third column), covering rather than compressing it.
   * This page renders no `<h1>` — the 003 TopBar already owns it.
   *
   * STORE: reads its `AssistantContext` from `getAssistantContext(workspaceId)` (`$lib/assistant`,
   * T025; hoisted to a module-level per-workspace registry by Phase 8's T079 — see that module's
   * own header "PAGE-SURVIVING LIFETIME & SHARED EXIT GUARD" for the full design record and the
   * user-reported bug it fixes: a member who asks a question and clicks away mid-answer must not
   * silently lose it, live or on return). Unlike `DashboardContext` (constructed once, refreshed
   * for a new workspace via `context.load(id)`), `AssistantContext`'s workspace id is captured
   * once per instance, `readonly` — so a workspace switch needs a DIFFERENT registry entry, not a
   * reload. Verified in this codebase (`AdminPage.svelte`'s own "WORKSPACE-SWITCH RESEED" comment)
   * that a route is NOT remounted by the router across a workspace switch — only reactive
   * props/data update — so `context` is a `$derived` keyed on `workspaceId`, re-resolving (via the
   * registry — never constructing directly) exactly when that prop's value changes. AS OF T079
   * this component no longer calls `context.destroy()` at all, on either edge: NOT on an unmount
   * (leaving the assistant page must never abort a running turn), and NOT when `workspaceId`
   * changes to a fresh registry entry (the OLD workspace's own in-flight turn keeps running in the
   * background too — the settled WORKSPACE-SWITCH ruling, `./context.svelte`'s own header). The
   * registry itself is the ONLY thing that ever tears an instance down, via `resetAssistantStore()`
   * on sign-out (`$lib/shell`'s `resetShellContext()`). This `$derived`-re-resolution design was
   * CONFIRMED by the T033 route wiring and the US1 assembly review (decisions-log.md "T033" and
   * "US1 backbone review" entries): the route mounts this pane bare, with no `{#key}` wrapper
   * needed. A SECOND `$effect` (US4, T067) loads this instance's stored session list once per
   * derived `context` — see that effect's own doc below for the guard/rejection handling.
   *
   * TEST FIXTURE GAP (flagged, not routed around silently — see the `?.()` calls below):
   * `getAssistantContext` is imported from the `$lib/assistant` BARREL (not `./context.svelte`
   * directly) to match `AssistantPane.svelte.test.ts`'s own `vi.mock('$lib/assistant', ...)`
   * strategy, which replaces exactly that specifier's `getAssistantContext` export with a
   * controllable mock returning a `FakeAssistantContext` instance — importing from the concrete
   * module instead would silently bypass the mock and break every seeded-fixture assertion in
   * that suite (the barrel has re-exported `getAssistantContext` since T079; no outstanding
   * `pnpm check` gap remains on that account).
   * Separately: that suite's `FakeAssistantContext` started (T018–T021) with only the
   * geometry/mounting slice (constructor, `messages`, `activity`, `selectedItemUri`, `select`,
   * `clearSelection`) and has since gained REAL implementations of `phase`/`draftAttachments`/
   * `addFiles()`/`removeDraft()` (T055 review fix-loop), a resolved-`Promise` `send()` stub
   * (T070 — load-bearing for that phase's own send-through-DOM test; see that suite's own "T070
   * ADDITION" header paragraph) and a spied `destroy` (T079 — asserted NEVER called by this
   * component's own unmount, see "STORE" above; no longer guarded here at all, since this file no
   * longer calls `context.destroy()` anywhere). It STILL does not implement `openBlocksFor()` or
   * any of US4's session members — `sessions`, `activeSessionId`, `newChat()`, `loadSessions()`,
   * `openSession()`, `deleteSession()`: SEVEN members total, every one guarded below (`?.()` for
   * the five methods, `?? []`/`?? null` for the two value members, mirroring
   * `draftAttachments ?? []`), so this suite's tests — none of which seed or assert on any of the
   * seven — keep observing an unchanged fixture instead of throwing at render/effect time. Every
   * guard is inert in production: the real `AssistantContext` (`./context.svelte`, T025/T066)
   * always defines every one. Left for whoever next extends `FakeAssistantContext` to close the
   * gap for real — a test-file change, out of this file's own scope.
   *
   * WIRING: `MessageThread` (T030) gets `messages`/`activity` straight from the store,
   * `onItemRef={(uri) => context.select(uri)}` (D-020's open path) and `openBlocksFor` (T025's
   * open-tail rendering seam — see that module's own header). `ActivityIndicator` (T031) is NOT
   * imported here: decisions-log.md "T025" and T019's own `message-thread-activity` testid
   * confirm `MessageThread` renders it internally from the `activity` prop alone. `Composer`
   * (T032) gets `disabled` from `context.composerDisabled` and `streaming` from the local
   * `streaming` `$derived` below it (both ultimately `context.phase`-driven, data-model.md §4
   * invariant 1 — `streaming` is hoisted out of the template rather than inlined at each call
   * site; see that declaration's own doc for why) and thin `onSend`/`onStop` wrappers — `send`'s
   * rejection path
   * is swallowed exactly like every other api-consuming store's own effect in this codebase
   * (`Dashboard.svelte`/`AdminPage.svelte`): a `SessionExpiredError` has already redirected to
   * sign-in by the time it would reach here. The composer's own draft text is LOCAL state
   * (`AssistantContext` holds no draft field — data-model.md §6 places it at "Client, per page";
   * its cross-expiry persistence is header "DRAFT PERSISTENCE" below, T070). `onRetry={() =>
   * context.retry()}`
   * re-runs the shared turn pipeline from the failed message's own retry button
   * (`MessageThread.svelte`'s pinned `onRetry?: () => void` seam, extended by that file's own
   * "LATER ADDITION" section) — `retry()`'s own contract is a no-op unless `phase ===
   * 'ended-early'`, so activating a since-superseded failed message's button is harmless.
   * `onCopy={(text) => void navigator.clipboard?.writeText?.(text)}` performs the actual
   * clipboard write: `AssistantMessage.svelte`'s own header is explicit that "the
   * `navigator.clipboard` write itself is the CALLER's business" — this pane is that caller, the
   * only layer in this feature with a reason to touch a browser API directly (optional-chained
   * since `navigator.clipboard` is undefined outside a secure context).
   * `onAnswer={(values) => context.answerQuestion(values)}` (US2, T044) sends the member's chosen
   * answer(s) for whichever message's `StructuredQuestion` fired it — mirrors `onRetry`'s identical
   * thin-passthrough shape (no local `.catch()`: `answerQuestion`'s own no-op guards make an
   * unresolvable/superseded call harmless, exactly like `retry()`).
   * `drafts`/`onAttachFiles`/`onRemoveDraft` (US3, T055) thread `context.draftAttachments`/
   * `addFiles`/`removeDraft` into BOTH the docked `Composer` instance and (T056) `EmptyChat`'s own
   * hosted `Composer` — the SAME additive-optional surface on both, guarded with the same `?.()`/
   * `?? []` pattern `openBlocksFor`/the session members use below even though `FakeAssistantContext`
   * DOES implement these three now (see "TEST FIXTURE GAP" above) — the guard is harmless against
   * the real store either way and was left in place rather than special-cased per member.
   *
   * DRAFT PERSISTENCE (Phase 7 — Polish, T070; spec.md FR-025; data-model.md §6's "Local, across
   * expiry" row — "The composer draft only — restored after re-authentication"): `draftText` is a
   * WRITABLE `$derived` (Svelte >=5.25) of `loadDraft(workspaceId) ?? ''`
   * (`./draft-storage.ts`, `$lib/assistant` barrel) — its declaration's own doc comment below has
   * the mechanism; in short, it re-seeds from storage every time `workspaceId` changes (including
   * once on mount) while staying directly assignable in between, so `Composer`'s
   * `bind:value={draftText}` keeps working exactly as it would against a plain `$state`. This
   * component is never remounted by a workspace switch (header "STORE"), so without the re-seed
   * the composer would keep showing a PREVIOUS workspace's draft. A single `$effect` keyed on
   * `draftText` is the ONLY thing that writes to storage: non-empty calls `saveDraft`, empty calls
   * `clearDraft` — one rule covering persist-on-type, clear-on-send and clear-on-manual-delete
   * alike. `Composer.svelte`'s own
   * pinned contract already clears its bound `value` (this component's `draftText`) to `''`
   * SYNCHRONOUSLY on every dispatched send, so that clear alone drives this same effect's
   * `clearDraft` — `handleSend` below deliberately calls no separate `clearDraft` itself, which
   * would instead risk the OPPOSITE ordering bug (the effect re-`saveDraft`-ing the just-emptied
   * string after an explicit clear had already run, resurrecting the key it just removed). Draft
   * ATTACHMENTS are excluded structurally, not by convention: `draft-storage.ts`'s whole surface
   * operates on a plain `string`, with no field a `File` could ride along in even by accident —
   * they stay `AssistantContext`'s own in-memory `draftAttachments` (data-model.md §6's one row up,
   * "Client, per page"). CORRECTED BY T079 (Phase 8 Convergence — this row's own claim inverted by
   * the store's new page-surviving lifetime, "STORE" above): `draftAttachments` is no longer
   * discarded on a real in-app navigation away and back to the SAME workspace either — it lives on
   * the same registry-held `AssistantContext` instance this pane re-resolves, exactly like
   * `messages`/`phase` do. It is still never written to `localStorage` (a `File` cannot round-trip
   * through it) — genuinely lost only on a real tab/window close or reload (no module state
   * survives that) or on `resetAssistantStore()` (sign-out).
   *
   * ITEM PANEL: mounted at 006's frozen `{workspaceId, itemUri, onClose}` seam exactly as
   * `Dashboard.svelte` hosts it — `itemUri` defensively coalesces `context.selectedItemUri ?? ''`
   * (mirrors `Dashboard.svelte`'s own `detailPanelItemUri`, sidestepping any TS narrowing
   * assumption across the template boundary) and `onClose` calls `context.clearSelection()`
   * alone. `ItemDetailPanel` owns its own enter/exit slide (`overlaySlide|global`, commit
   * b5bbc8c) entirely internally — this component only supplies the conditional
   * `{#if context.selectedItemUri !== null}` mount/unmount its `|global` transition rides on, and
   * the positioned containing block (`.conversation { position: relative }`) its absolutely
   * positioned `.item-detail-clip` host resolves against — deliberately the CONVERSATION region,
   * not the whole pane (unlike `Dashboard.svelte`'s `.dashboard`), per design-notes.md "the item
   * panel covers the conversation rather than compressing it" and D-020.
   *
   * RESPONSIVE (US4, T067 completes what US1 stubbed): a single `--breakpoint-sidebar` (900px /
   * 56.25rem, literal per `src/app.css`'s own note that media queries cannot read custom
   * properties) collapse now switches `.assistant-pane` from a row to a COLUMN and lets
   * `.history-column`'s own fixed width/padding/border/background collapse to nothing, rather
   * than the US1-era rule this task replaces (`display: none` on the whole wrapper — which would
   * have hidden `HistoryColumn`'s own mobile bar too, since a `display:none` ancestor hides every
   * descendant regardless of that descendant's own CSS). The wrapper stays in the DOM and in
   * flow; `HistoryColumn`'s own self-contained 44px bar + 260px drawer (that component's own
   * header "THE <900PX BAR + DRAWER") render correctly through it, full width, above the
   * conversation. The item panel's own <900px full-screen mode is entirely `ItemDetailPanel`'s
   * existing behavior — nothing to add here.
   *
   * PREDEFINED PROMPTS (US3, T056; research.md D-016): `assistantTasks`/`defaultLocale` are read
   * ONCE here from the active `$lib/config` snapshot — mirrors `Dashboard.svelte`'s own `resolved`
   * derivation — and passed BYTE-IDENTICAL to both `HistoryColumn` (the always-visible SUGGESTED
   * TASKS section) and `EmptyChat` (the chip cloud), never re-fetched/re-parsed. Both mounts share
   * ONE `onPromptSelect` handler: `handleSend` itself (its signature, `(text: string) => void`,
   * already matches `onPromptSelect`'s exactly, so no separate wrapper is introduced) — activation
   * SENDS the resolved prompt as an ordinary turn (decisions-log.md "US3 pre-ruling" supersedes
   * the prototype's prefill-only chips). `resolvedConfig` is `null` only in the defensive window
   * outside the `config.state.status === 'active'` gate this component is only ever mounted behind
   * in practice (mirrors `Dashboard.svelte`'s/`ItemDetailPanel.svelte`'s identical `resolved`/`cfg`
   * posture; decisions-log.md "T033" — the ancestor layout, not this component, owns that gate).
   *
   * EMPTY/DOCKED SWAP (US3, T056; design-notes.md "Empty state": "the docked composer is hidden
   * while empty"; review fix-loop, finding 2 — decisions-log.md "US3 review fix-loop"):
   * `context.messages.length === 0 && context.phase === 'idle'` renders `EmptyChat` in place of
   * the hosted `MessageThread` + composer-dock; ANY other combination falls through to the thread
   * view instead. This is deliberately NOT `messages.length === 0` alone (T056's original
   * condition): `context.svelte.ts`'s own attachment-upload preamble (US3 review fix-loop) flips
   * `phase` to `'streaming'` and pushes the member's `UserMessage` synchronously, together, before
   * any upload byte moves — so in practice `messages.length` never stays `0` once `phase` leaves
   * `'idle'` — but keying the swap on BOTH keeps this component's own contract correct independent
   * of that store-side timing guarantee, and is what this file's own Red suite pins directly (a
   * seeded `{messages: [], phase: 'streaming'}` fixture MUST still render the thread — and its
   * `ActivityIndicator` — never the empty state, which has no such indicator at all). Forwards the
   * SAME `tasks`/`defaultLocale`/`onPromptSelect` plus the pane's own
   * `draftText`/`disabled`/`streaming`/`onSend`/`onStop`/draft-attachment props — the identical
   * values the docked `Composer` below receives, so switching between the two never loses or
   * duplicates any in-progress draft. `EmptyChat` is wrapped in a
   * `data-testid="assistant-empty"` host div — reconciling `EmptyChat.svelte.test.ts`'s (T048)
   * OWN pinned root testid (`empty-chat`, unchanged) against `e2e/assistant.e2e.ts`'s (T049)
   * independently-authored expectation of `assistant-empty`/`assistant-prompt-chips` (that file's
   * own header: "PROPOSED HERE... T048's author... MUST reconcile against these or update this
   * file to match" — read directly: T048 did not, so this task does, additively, touching neither
   * test file). The wrapper carries no visual styling beyond the flex pass-through
   * `EmptyChat.svelte`'s own `flex:1` rule already assumes from a flex-column parent (mirrors
   * `.message-thread`'s identical `flex:1; min-height:0`).
   */
  import { config } from '$lib/config';
  import {
    clearDraft,
    getAssistantContext,
    loadDraft,
    saveDraft
  } from '$lib/assistant';
  import ItemDetailPanel from '$lib/components/item-detail/ItemDetailPanel.svelte';
  import { m } from '$lib/paraglide/messages';

  import Composer from './Composer.svelte';
  import EmptyChat from './EmptyChat.svelte';
  import HistoryColumn from './HistoryColumn.svelte';
  import MessageThread from './MessageThread.svelte';

  let { workspaceId }: { workspaceId: string } = $props();

  // T079 (Phase 8 Convergence): re-resolves the module-level registry's instance for this
  // workspace — NEVER constructs `AssistantContext` directly (component header "STORE") — every
  // time `workspaceId` changes. Deliberately has NO companion teardown `$effect` of any kind: the
  // whole point of the registry is that a turn survives both this component's own unmount AND a
  // workspace switch, so nothing here may ever call `context.destroy()`.
  const context = $derived(getAssistantContext(workspaceId));

  // Loads this instance's stored session list once per derived `context` (US4, T067;
  // component header "STORE") — re-runs whenever workspaceId changes and a fresh `context` is
  // derived, reloading for the new workspace exactly once; `?.()` guard — see "TEST FIXTURE GAP"
  // above (the T060-era FakeAssistantContext predates T066/T067's session members, a no-op
  // there). The `.catch()` mirrors AdminPage.svelte/Dashboard.svelte's identical
  // `context.load(id).catch(...)` idiom: a SessionExpiredError has already redirected to
  // sign-in by the time it would reach here; any other rejection leaves `sessions` merely
  // unrefreshed, which HistoryColumn's own empty-history state already renders gracefully
  // (contracts/assistant-page.md "Empty and edge states") — this catch exists solely to prevent
  // an unhandled promise rejection.
  $effect(() => {
    context.loadSessions?.().catch(() => {
      // See this effect's own comment above.
    });
  });

  /** The composer's draft text — local, per-page state (data-model.md §6's "Client, per page"
   *  row); `AssistantContext` itself holds no draft field. A WRITABLE `$derived` (Svelte >=5.25):
   *  its expression re-seeds `draftText` from this workspace's persisted draft (component header
   *  "DRAFT PERSISTENCE", T070/FR-025) every time `workspaceId` changes — including once on
   *  mount — while remaining directly assignable in between, exactly like a plain `$state`, so
   *  `Composer`'s `bind:value={draftText}` can still update it on every keystroke and on its own
   *  synchronous clear-on-send. A `$state` re-seeded from an `$effect` would do the same job with
   *  strictly more code (`eslint-plugin-svelte`'s `prefer-writable-derived` rule flags exactly
   *  that shape); this is the idiomatic Svelte 5 form. */
  let draftText = $derived(loadDraft(workspaceId) ?? '');

  // THE single draft-persisting effect (component header "DRAFT PERSISTENCE") — the only thing
  // that writes a draft to storage: non-empty saves, empty clears. Deliberately ONE rule instead
  // of a save effect plus a separately-triggered clear call (e.g. inside `handleSend`) — see the
  // header paragraph for the ordering bug that split would risk.
  $effect(() => {
    if (draftText.length > 0) {
      saveDraft(workspaceId, draftText);
    } else {
      clearDraft(workspaceId);
    }
  });

  /** `ItemDetailPanel`'s `itemUri` prop — mirrors `Dashboard.svelte`'s own defensive
   *  `context.selectedItemUri ?? ''` coalescing (component header "ITEM PANEL"). The panel only
   *  ever mounts once `context.selectedItemUri` is non-null, so `''` is a placeholder only. */
  const detailPanelItemUri = $derived(context.selectedItemUri ?? '');

  /** Composer's `onSend` — a thin wrapper over `context.send` (component header "WIRING"). Also
   *  reused, unchanged, as `HistoryColumn`/`EmptyChat`'s `onPromptSelect` (component header
   *  "PREDEFINED PROMPTS"): its signature already matches `(prompt: string) => void` exactly, and
   *  routing a one-click prompt through the SAME catch-guarded path as a manually typed message
   *  keeps the unhandled-rejection guard in exactly one place. */
  function handleSend(text: string): void {
    context.send(text).catch(() => {
      // SessionExpiredError: authFetch already redirected to sign-in; every other outcome is
      // already surfaced via context.phase/messages, so this catch exists solely to prevent an
      // unhandled promise rejection (mirrors Dashboard.svelte/AdminPage.svelte's identical idiom).
    });
  }

  /** The active `ResolvedConfig`, read independently of `context`'s own private snapshot — mirrors
   *  `Dashboard.svelte`'s identical `resolved` derivation (component header "PREDEFINED PROMPTS").
   *  `null` only in the defensive window outside the `config.state.status === 'active'` gate this
   *  component is only ever mounted behind in practice (decisions-log.md "T033"). */
  const resolvedConfig = $derived(
    config.state.status === 'active' ? config.state.resolved : null
  );

  /** `ResolvedConfig.assistantTasks` (research.md D-016), or `[]` in the defensive `resolvedConfig
   *  === null` window — `HistoryColumn`/`EmptyChat` both already render an empty `tasks[]` as "no
   *  suggestions", never an error (D-016), so this fallback needs no separate handling here. */
  const assistantTasks = $derived(resolvedConfig?.assistantTasks ?? []);

  /** `ResolvedConfig.defaultInterfaceLocale`, or `''` in the same defensive window — `resolveText`
   *  only reaches this fallback for an object-form label/prompt whose active locale AND `''` both
   *  miss, which cannot occur once `resolvedConfig` is non-null (validation requires every
   *  object-form `LocalizedText` to carry the real default-locale key). */
  const defaultLocale = $derived(resolvedConfig?.defaultInterfaceLocale ?? '');

  /** `Composer`'s `streaming` prop, precomputed once — passed to BOTH the empty-state and docked
   *  instances below. Deliberately hoisted out of the template rather than inlined as
   *  `context.phase === 'streaming'` at each call site: inside the EMPTY/DOCKED SWAP's own
   *  `context.phase === 'idle'` branch (component header), TypeScript's control-flow narrowing
   *  treats repeated `context.phase` reads as the SAME already-narrowed `'idle'` literal, so an
   *  inline `context.phase === 'streaming'` there is flagged as a comparison with no overlap
   *  (correctly, in fact — the two conditions are mutually exclusive by construction) — reading it
   *  through this separately-computed value keeps `pnpm check` clean without changing what either
   *  Composer instance ever actually renders. */
  const streaming = $derived(context.phase === 'streaming');
</script>

<div class="assistant-pane" data-testid="assistant-pane">
  <div class="history-column" data-testid="assistant-history-column">
    <HistoryColumn
      tasks={assistantTasks}
      {defaultLocale}
      onPromptSelect={handleSend}
      sessions={context.sessions ?? []}
      activeSessionId={context.activeSessionId ?? null}
      onNewChat={() => context.newChat?.()}
      onOpenSession={(id: string) => context.openSession?.(id)}
      onDeleteSession={(id: string) => context.deleteSession?.(id)}
    />
  </div>

  <div class="conversation" data-testid="assistant-conversation">
    {#if context.messages.length === 0 && context.phase === 'idle'}
      <div class="empty-chat-host" data-testid="assistant-empty">
        <EmptyChat
          tasks={assistantTasks}
          {defaultLocale}
          onPromptSelect={handleSend}
          bind:value={draftText}
          disabled={context.composerDisabled}
          {streaming}
          onSend={handleSend}
          onStop={() => context.stop()}
          drafts={context.draftAttachments ?? []}
          onAttachFiles={(files: File[]) => context.addFiles?.(files)}
          onRemoveDraft={(index: number) => context.removeDraft?.(index)}
        />
      </div>
    {:else}
      <MessageThread
        messages={context.messages}
        activity={context.activity}
        onItemRef={(uri: string) => context.select(uri)}
        onCopy={(text: string) => {
          void navigator.clipboard?.writeText?.(text);
        }}
        onRetry={() => context.retry()}
        onAnswer={(values: string[]) => context.answerQuestion(values)}
        openBlocksFor={(id: string) => context.openBlocksFor?.(id) ?? []}
      />

      <div class="composer-dock">
        <div class="composer-rail">
          <Composer
            bind:value={draftText}
            disabled={context.composerDisabled}
            {streaming}
            onSend={handleSend}
            onStop={() => context.stop()}
            drafts={context.draftAttachments ?? []}
            onAttachFiles={(files: File[]) => context.addFiles?.(files)}
            onRemoveDraft={(index: number) => context.removeDraft?.(index)}
          />
          <p class="composer-disclaimer">{m.assistant_disclaimer()}</p>
        </div>
      </div>
    {/if}

    {#if context.selectedItemUri !== null}
      <ItemDetailPanel
        {workspaceId}
        itemUri={detailPanelItemUri}
        onClose={() => context.clearSelection()}
      />
    {/if}
  </div>
</div>

<style>
  .assistant-pane {
    display: flex;
    height: 100%;
    min-height: 0;
    background: var(--color-bg);
  }

  .history-column {
    flex-shrink: 0;
    width: 13.75rem; /* 220px, design-notes.md "Layout" */
    padding: 0.75rem 0.625rem; /* 12px 10px, design-notes.md "Layout" */
    border-right: 1px solid var(--color-border);
    background: var(--color-bg);
  }

  .conversation {
    flex: 1;
    min-width: 0;
    min-height: 0;
    display: flex;
    flex-direction: column;
    /* The item panel's own positioned containing block (component header "ITEM PANEL") —
       deliberately the conversation region alone, never the whole pane (D-020). */
    position: relative;
  }

  .composer-dock {
    flex-shrink: 0;
    padding: 0.5rem 2rem 1rem; /* 8px 32px 16px, design-notes.md "Layout" */
  }

  /* The empty/docked swap's `assistant-empty` host (component header "EMPTY/DOCKED SWAP") — pure
     flex pass-through, no visual styling of its own: `EmptyChat.svelte`'s own `.empty-chat` rule
     already assumes a `display:flex; flex-direction:column` parent to fill (mirrors
     `.message-thread`'s identical `flex:1; min-height:0` role as the OTHER thing that can occupy
     this same conversation-column slot). */
  .empty-chat-host {
    display: flex;
    flex: 1;
    flex-direction: column;
    min-height: 0;
  }

  .composer-rail {
    max-width: 42.5rem; /* 680px — the same reading-rail measure MessageThread's own rail uses */
    margin: 0 auto;
  }

  .composer-disclaimer {
    margin: 0.375rem 0 0;
    color: var(--color-text-faint);
    font-size: 0.65625rem; /* 10.5px, design-notes.md "Composer" */
    line-height: 1.4;
    text-align: center;
  }

  /* --breakpoint-sidebar (56.25rem / 900px, literal per src/app.css's own note that media
     queries cannot read custom properties) — matches ItemDetailPanel.svelte's/AppShell.svelte's
     identical literal. COMPANION EDIT (US4, T067; HistoryColumn.svelte.test.ts's own header
     flags this file by name): this rule used to `display: none` the WHOLE `.history-column`
     wrapper below the breakpoint — since a `display:none` ancestor hides every descendant
     regardless of that descendant's own CSS, HistoryColumn's self-contained mobile bar could
     never actually become visible through it. The wrapper now stays in the DOM and in flow, with
     its fixed width/padding/border/background collapsed to nothing (HistoryColumn's own <900px
     bar + drawer supply their own background/padding, and the drawer escapes this wrapper's box
     entirely via `position: fixed`) — and `.assistant-pane` stacks its two regions in a column so
     the now-full-width bar sits above the conversation exactly as design-notes.md "Layout"
     describes, rather than being squeezed into a flex row alongside it. */
  @media (max-width: 56.25rem) {
    .assistant-pane {
      flex-direction: column;
    }

    .history-column {
      width: auto;
      padding: 0;
      border-right: none;
      background: transparent;
    }
  }
</style>
