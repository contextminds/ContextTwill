/**
 * Fills an ALREADY-OPENED browser tab with a blob (openspec change
 * `document-graph-visualizer`, design.md D13). Generalized out of feature 009's
 * `openInNewTab` (`src/lib/library/api.ts`), which is now a thin wrapper over this — the
 * document graph view's raw-data download is the second call site.
 *
 * POPUP-BLOCKER CONTRACT (load-bearing — read before calling): most browsers only allow
 * `window.open` to succeed as a DIRECT, SYNCHRONOUS result of a user gesture (e.g. a click
 * handler). An async function's post-`await` continuation runs on a microtask AFTER the
 * gesture completed, so `window.open` called there is popup-blocked. This helper therefore
 * NEVER calls `window.open` itself — the CALLER must open the tab synchronously in the click
 * handler (`const tab = window.open('about:blank')`) and pass the handle in here; only the
 * (already-permitted) `tab.location` assignment happens after the `await`. This is the single
 * reuse point for that sequencing, so every call site gets it right by construction rather
 * than re-deriving it.
 *
 * `tab` may be `null` (the synchronous `window.open` itself returns `null` when the popup was
 * blocked) — this then does nothing after the load resolves, and the CALLER surfaces that
 * failure, since there is no window left to report an error into. If `load` rejects, this
 * closes `tab` (when non-null) and RETHROWS, so the caller surfaces the failure truthfully
 * rather than leaving a blank stray tab open with no explanation.
 *
 * The object URL is revoked on the next macrotask tick (`setTimeout(…, 0)`): it only needs to
 * survive long enough for the browser to begin navigating `tab.location` to it, and revoking
 * it synchronously can race that navigation in some browsers.
 *
 * LEAF MODULE (mirrors `./id.ts`, `./timestamp.ts`): zero `$lib`/`$app` imports.
 */

export async function fillTab(
  tab: Window | null,
  load: () => Promise<Blob>
): Promise<void> {
  let blob: Blob;

  try {
    blob = await load();
  } catch (error) {
    tab?.close();
    throw error;
  }

  if (tab === null) {
    return;
  }

  const objectUrl = URL.createObjectURL(blob);
  tab.location.href = objectUrl;
  setTimeout(() => URL.revokeObjectURL(objectUrl), 0);
}
