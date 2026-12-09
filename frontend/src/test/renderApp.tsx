import { QueryClientProvider } from '@tanstack/react-query';
import { render } from '@testing-library/react';
import { userEvent } from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import { vi } from 'vitest';

import { App } from '@/app/App';
import { createQueryClient } from '@/app/queryClient';
import { useBackendStatus } from '@/shared/api/backendStatus';

export function renderApp(url: string) {
  useBackendStatus.setState(useBackendStatus.getInitialState(), true);
  const user = userEvent.setup({ advanceTimers: advanceFakeTimers });
  const view = render(
    <QueryClientProvider client={createQueryClient()}>
      <MemoryRouter initialEntries={[url]}>
        <App />
      </MemoryRouter>
    </QueryClientProvider>,
  );
  return { user, ...view };
}

function advanceFakeTimers(ms: number) {
  if (vi.isFakeTimers()) vi.advanceTimersByTime(ms);
}
