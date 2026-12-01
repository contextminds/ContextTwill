import { beforeNavigate } from '$app/navigation';
import { updated } from '$app/state';

export const updateDeliveryMode = 'navigation-reload';

let initialized = false;

export function initUpdateOnNavigation(): void {
  if (initialized) {
    return;
  }

  initialized = true;

  beforeNavigate(({ willUnload, to }) => {
    if (updated.current && !willUnload && to?.url) {
      window.location.href = to.url.href;
    }
  });
}
