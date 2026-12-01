import { paraglideVitePlugin } from '@inlang/paraglide-js';
import { sveltekit } from '@sveltejs/kit/vite';
import { playwright } from '@vitest/browser-playwright';
import { loadEnv } from 'vite';
import { defineConfig } from 'vitest/config';

export default defineConfig(({ mode }) => {
  const apiProxyTarget = loadEnv(mode, process.cwd(), '').API_PROXY_TARGET;

  // The PHP middleware (docmap-api etc.) is served from the SAME origin root as `/api`, not a
  // separate host — see php-endpoints.yaml's `servers` and
  // specs/010-document-upload-ingestion/research.md D-009. One proxy target covers both
  // prefixes; there is no separate SCRIPTS_PROXY_TARGET.
  const proxyRoutes = (target: string) => ({
    '/api': { target, changeOrigin: true },
    '/scripts': { target, changeOrigin: true }
  });

  return {
    plugins: [
      paraglideVitePlugin({
        project: './project.inlang',
        outdir: './src/lib/paraglide',
        strategy: ['localStorage', 'cookie', 'preferredLanguage', 'baseLocale'],
        cookieName: 'twill_language',
        localStorageKey: 'twill.language'
      }),
      sveltekit()
    ],
    // API_PROXY_TARGET has three states (explicit-empty added by the 2026-07-17 hermetic-e2e
    // fix; `proxyRoutes` is defined above `return`):
    // - unset → dev-only convenience: `pnpm run dev` proxies `/api` to a local bm-backend
    //   (api module) on 8801 (its configured cm.http.server.port; see twill-test/contracts/openapi.yaml's
    //   server URL — NOT 8080, which is the separate RDF4J triplestore the backend depends on).
    // - a URL → dev AND preview proxy to that remote backend instead, e.g.
    //   API_PROXY_TARGET=https://staging.example pnpm run dev. The preview side exists for the
    //   live e2e tier (specs/live-backend-testing, research.md D4): `vite preview` serves the
    //   production build, and the live smoke config (e2e/live/playwright.config.ts) sets
    //   API_PROXY_TARGET in its webServer env so the built app's relative `/api/...` calls
    //   reach the live backend same-origin.
    // - explicitly '' → NO proxy config at all. vite's preview server inherits `server.proxy`
    //   whenever `preview.proxy` is absent (vite resolvePreviewOptions:
    //   `preview?.proxy ?? server.proxy`), so the hermetic e2e webServer
    //   (playwright.config.ts) blanks the variable to guarantee unmocked `/api`|`/scripts`
    //   requests can never reach a real backend — omitting only the `preview` block below
    //   would still leak the dev-server proxy into preview.
    // Production is same-origin: the built static SPA calls relative `/api/...` paths and
    // expects a reverse proxy to route them to the backend, no base URL is configured here.
    server: {
      // Agent worktrees live at `.claude/worktrees/<name>/` — INSIDE this repo's vite `root`.
      // Vite's `reloadOnTsconfigChange` fires on ANY watched file whose path ends in
      // `/tsconfig.json`, with NO check that the file belongs to this project: it invalidates
      // every module graph and broadcasts `full-reload` to all environments. Each worktree has
      // its own `tsconfig.json` AND a `.svelte-kit/tsconfig.json` that `svelte-kit sync`
      // rewrites on virtually every command another agent runs, so without this ignore a
      // sibling agent's activity force-reloads THIS process's page mid-run — observed three
      // times in a single 4-minute browser run on 2026-07-21. Under the vitest `browser`
      // project a mid-run reload can destroy the tester page while a file is still loading and
      // strand the run. (This is NOT what caused src/lib/admin/context.svelte.test.ts to hang —
      // that was a self-referential `vi.mock` cycle, fixed in the file itself — but it is a real
      // independent source of cross-agent flakiness, so the watcher ignores the worktrees.)
      // `ignored` is merged with vite's own defaults, it does not replace them.
      watch: { ignored: ['**/.claude/worktrees/**'] },
      ...(apiProxyTarget === ''
        ? {}
        : { proxy: proxyRoutes(apiProxyTarget ?? 'http://127.0.0.1:8801') })
    },
    ...(apiProxyTarget
      ? { preview: { proxy: proxyRoutes(apiProxyTarget) } }
      : {}),
    test: {
      projects: [
        {
          extends: true,
          test: {
            name: 'node',
            environment: 'node',
            // tests/live/lib/**/*.test.ts are the live-test framework's hermetic library
            // unit tests (plain .test.ts suffix) and belong in the default suite. Its
            // *.live.test.ts files are live-only and intentionally NOT matched here — they
            // run via the separate tests/live/vitest.config.ts.
            // tests/user-tests/**/*.test.ts is the 013 structural test for the
            // user-tests/ scenario catalog — it parses committed Markdown only and
            // touches no backend, so it belongs in the default hermetic suite.
            include: [
              'src/**/*.test.ts',
              'scripts/**/*.test.mjs',
              'tests/live/lib/**/*.test.ts',
              'tests/user-tests/**/*.test.ts'
            ],
            exclude: ['src/**/*.svelte.test.ts']
          }
        },
        {
          extends: true,
          test: {
            name: 'browser',
            include: ['src/**/*.svelte.test.ts'],
            // Reset browser-origin state (persisted i18n locale etc.) between tests;
            // it survives DOM cleanup and otherwise leaks across files in a session.
            setupFiles: ['./vitest-setup.browser.ts'],
            browser: {
              enabled: true,
              headless: true,
              provider: playwright(),
              instances: [{ browser: 'chromium' }]
            }
          }
        }
      ]
    }
  };
});
