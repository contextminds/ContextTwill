import { fetchRuntimeConfig } from './api';

class RuntimeConfiguration {
  #status = $state<'idle' | 'loading' | 'ready' | 'error'>('idle');
  #value = $state.raw<Awaited<ReturnType<typeof fetchRuntimeConfig>>>(null);

  get status() {
    return this.#status;
  }

  get value() {
    return this.#value;
  }

  load(): void {
    if (this.#status === 'idle') void this.#request();
  }

  async #request(): Promise<void> {
    this.#status = 'loading';
    this.#value = await fetchRuntimeConfig();
    this.#status = this.#value ? 'ready' : 'error';
  }
}

export const runtimeConfiguration = new RuntimeConfiguration();
