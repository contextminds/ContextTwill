<script lang="ts">
  import { m } from '$lib/paraglide/messages';
  import { roleLabel, shell } from '$lib/shell';

  /**
   * Account section of the personal-settings page (T011;
   * contracts/settings-page.md § Page composition "Account" row;
   * design-notes.md § Page structure / conflicts #2, #5).
   *
   * Presentation-only — reads `shell.user`/`shell.current` directly (no
   * props, same convention as `UserIdentity`): monogram + display name +
   * workspace-only role (`roleLabel(shell.current.role)` — the prototype's
   * domain team role is deliberately dropped, conflict #2), a read-only
   * email presentation, and a static admin-contact note. FR-010/011: there
   * is no email-edit or account-delete affordance anywhere in this
   * component, so it never renders a `<button>` or `<input>`. The email
   * value is exposed as a labelled `role="group"` (an accessible name via
   * `aria-labelledby`) rather than a disabled input, which a screen reader
   * would otherwise skip (contract § Accessibility).
   *
   * Monogram initials mirror `UserIdentity`'s `computeInitials` derivation
   * exactly (same `nick || email` source, trim → slice(0, 2) → uppercase)
   * rather than introducing a second, potentially divergent
   * implementation — no shared helper exists yet to import (conflict #5).
   */

  const displayName = $derived(shell.user?.nick ?? '');
  const initialsSource = $derived(shell.user?.nick || shell.user?.email || '');
  const initials = $derived(computeInitials(initialsSource));
  const roleText = $derived(shell.current ? roleLabel(shell.current.role) : '');
  const email = $derived(shell.user?.email ?? '');

  const emailLabelId = $props.id();

  function computeInitials(source: string): string {
    const trimmed = source.trim();
    if (!trimmed) return '';
    return trimmed.slice(0, 2).toUpperCase();
  }
</script>

<div class="account-section">
  <h2>{m.settings_section_account()}</h2>

  <div class="identity">
    <div class="avatar" aria-hidden="true">{initials}</div>
    <div class="identity-text">
      <p class="name">{displayName}</p>
      {#if roleText}
        <p class="role">{roleText}</p>
      {/if}
    </div>
  </div>

  <div class="email-field">
    <span id={emailLabelId} class="email-label">{m.settings_email_label()}</span
    >
    <div class="email-value" role="group" aria-labelledby={emailLabelId}>
      {email}
    </div>
  </div>

  <p class="admin-note">{m.settings_email_admin_note()}</p>
</div>

<style>
  .account-section {
    display: flex;
    flex-direction: column;
  }

  h2 {
    margin: 0 0 1.25rem;
    color: var(--color-text);
    font-size: 0.8125rem;
    font-weight: 600;
  }

  .identity {
    display: flex;
    align-items: center;
    gap: 0.875rem;
    margin-bottom: 1.25rem;
  }

  .avatar {
    display: flex;
    flex: none;
    align-items: center;
    justify-content: center;
    width: 3rem;
    height: 3rem;
    border: 1px solid var(--color-accent-line);
    border-radius: var(--radius-surface);
    background: var(--color-accent-soft);
    color: var(--color-accent);
    font-family: var(--font-mono);
    font-size: 0.9375rem;
    font-weight: 700;
  }

  .identity-text {
    display: flex;
    min-width: 0;
    flex-direction: column;
  }

  .name {
    margin: 0;
    overflow: hidden;
    color: var(--color-text);
    font-size: 0.875rem;
    font-weight: 600;
    line-height: 1.3;
    text-overflow: ellipsis;
    white-space: nowrap;
  }

  .role {
    margin: 0.125rem 0 0;
    overflow: hidden;
    color: var(--color-text-muted);
    font-family: var(--font-mono);
    font-size: 0.75rem;
    text-overflow: ellipsis;
    white-space: nowrap;
  }

  .email-field {
    margin-bottom: 0.875rem;
  }

  .email-label {
    display: block;
    margin-bottom: 0.25rem;
    color: var(--color-text-muted);
    font-size: 0.75rem;
    font-weight: 500;
  }

  .email-value {
    color: var(--color-text-muted);
    border: 1px solid var(--color-border-soft);
    border-radius: var(--radius-control);
    background: var(--color-surface-alt);
    padding: 0.5625rem 0.8125rem;
    font-family: var(--font-mono);
    font-size: 0.84375rem;
  }

  .admin-note {
    margin: 0;
    color: var(--color-text-faint);
    border: 1px solid var(--color-border-soft);
    border-radius: var(--radius-control);
    background: var(--color-surface-alt);
    padding: 0.5625rem 0.8125rem;
    font-size: 0.75rem;
    line-height: 1.6;
  }
</style>
