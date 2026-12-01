/**
 * NDJSON line reader over a `ReadableStream<Uint8Array>` — the assistant's TRANSPORT FRAMING
 * layer only (feature 011-ai-assistant). It decodes bytes, splits on `\n`, and yields the raw
 * `JSON.parse` result of every complete line, in wire order. It does NOT interpret what a
 * parsed line means — no envelope discriminant, no field default, no unknown-key filtering.
 * Per plan.md's Structure Decision, the streaming reader is deliberately split into this module
 * (transport framing) and `envelopes.ts` (semantics, T014) "so the non-JSON tolerance (D-001)
 * is unit-testable independently of envelope shape (D-002)" — exactly the pair the live wire
 * and the bm-docs contract disagree about. A parsed object with an unrecognized key passes
 * through this module completely unchanged; envelope interpretation is the caller's job.
 *
 * D-001 (research.md): the live stream interleaves raw, non-JSON PHP-warning HTML into the
 * NDJSON body mid-turn (reproduced verbatim in `e2e/fixtures/assistant/php-warning.ndjson`). A
 * line that fails `JSON.parse` is therefore **discarded silently** — never surfaced as
 * transcript content, never thrown — and only counted via `diagnostics.discardedLines`, so a
 * caller can observe that loss happened without the member ever seeing broken markup. A blank
 * line (ordinary NDJSON framing between two `\n`s, not malformed content) is skipped WITHOUT
 * incrementing that counter.
 *
 * Held-partial-line invariant: per implementation-details.md's "Chat Streaming Protocol
 * (NDJSON)" ("buffers until it sees `\n` ... and keeps any trailing partial line in the buffer
 * for the next chunk") and research.md D-010 (live chunks measured at 32-41 bytes, splitting
 * mid-construct, never aligned to line boundaries) — a chunk that ends mid-line is held and is
 * NEVER yielded until either its terminating `\n` arrives or the stream ends, at which point the
 * remainder is flushed through the same parse/blank/discard rules.
 *
 * LEAF MODULE — zero `$lib`/`$app` imports, zero external imports (AGENTS.md "Leaf-module
 * rule"): so `tests/live/assistant.live.test.ts` can import this parser directly against a real
 * response body, with no SvelteKit runtime and no `$lib`/`$app` resolution.
 */

/** Sentinel distinguishing "nothing to yield" from a legitimately parsed `null`/falsy line. */
const SKIP = Symbol('ndjson-skip-line');

/** Live diagnostic counters exposed alongside the yielded lines of a {@link NdjsonReader}. */
export interface NdjsonDiagnostics {
  /**
   * Count of lines that failed `JSON.parse` and were discarded (D-001) — the live PHP-warning
   * HTML lines are the motivating case. Blank lines never contribute to this count. The object
   * is mutated in place as the reader is consumed, so it reflects the current progress at any
   * point during iteration and the final total once the reader is fully drained.
   */
  discardedLines: number;
}

/**
 * A single-pass async line reader returned by {@link readNdjsonLines}. Async-iterate it (e.g.
 * `for await`) to drain the underlying stream; `diagnostics` is the same live object for the
 * lifetime of the reader.
 */
export interface NdjsonReader extends AsyncIterable<unknown> {
  /** See {@link NdjsonDiagnostics}. */
  readonly diagnostics: NdjsonDiagnostics;
}

/**
 * Frames `stream` as newline-delimited JSON and yields the `JSON.parse` result of every
 * complete, non-blank line, typed `unknown`, in wire order — transport framing only, with no
 * envelope interpretation (see the module header). Decoding uses `TextDecoder` in streaming
 * mode so a multi-byte UTF-8 sequence split across a chunk boundary is never corrupted (live
 * chunks are 32-41 bytes and split mid-anything, D-010); the decoder is flushed once the
 * underlying stream ends.
 *
 * - A line that fails `JSON.parse` is discarded silently and counted in
 *   `diagnostics.discardedLines` (D-001).
 * - A blank line is skipped without counting (ordinary NDJSON framing noise).
 * - A trailing partial line (no `\n` yet) is held across chunks and never yielded early.
 * - At stream end, a non-blank buffered remainder with no trailing newline is flushed through
 *   the same parse/blank/discard rules; a stream that ends exactly on `\n`, or an empty stream,
 *   flushes nothing.
 *
 * @param stream - The body to frame, e.g. a `fetch` `Response.body`.
 * @returns A single-pass {@link NdjsonReader}. Async-iterating it more than once, or
 *   concurrently, is unsupported — like the underlying stream itself, it locks on first read.
 */
export function readNdjsonLines(
  stream: ReadableStream<Uint8Array>
): NdjsonReader {
  const diagnostics: NdjsonDiagnostics = { discardedLines: 0 };

  /** Parses one already-unterminated line, updating `diagnostics` on a discard. */
  function parseLine(line: string): unknown {
    if (line.length === 0) return SKIP; // blank: framing noise, never counted
    try {
      return JSON.parse(line);
    } catch {
      diagnostics.discardedLines += 1; // D-001: discard silently, count for diagnostics
      return SKIP;
    }
  }

  async function* iterate(): AsyncGenerator<unknown, void, undefined> {
    const reader = stream.getReader();
    const decoder = new TextDecoder();
    let buffer = '';

    try {
      for (;;) {
        const { value, done } = await reader.read();
        if (done) break;

        buffer += decoder.decode(value, { stream: true });

        let newlineAt = buffer.indexOf('\n');
        while (newlineAt !== -1) {
          const parsed = parseLine(buffer.slice(0, newlineAt));
          buffer = buffer.slice(newlineAt + 1);
          if (parsed !== SKIP) yield parsed;
          newlineAt = buffer.indexOf('\n');
        }
      }

      // Flush the decoder's own pending multi-byte tail, then whatever line remains buffered —
      // the final line if the body did not end on `\n`. A body ending exactly on `\n` (or an
      // empty stream) leaves `buffer` empty here, so nothing is flushed.
      buffer += decoder.decode();
      if (buffer.length > 0) {
        const parsed = parseLine(buffer);
        if (parsed !== SKIP) yield parsed;
      }
    } finally {
      reader.releaseLock();
    }
  }

  return {
    diagnostics,
    [Symbol.asyncIterator]: iterate
  };
}
