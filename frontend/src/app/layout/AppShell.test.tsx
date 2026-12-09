import { screen, waitFor, within } from '@testing-library/react';
import { expect, test } from 'vitest';

import { fakeApi } from '@/test/fakeApi';
import { renderApp } from '@/test/renderApp';
import { backendStatus } from '@/test/sidebar';
import { resizeWindow } from '@/test/windowWidth';

const PHONE_WIDTH = 390;
const EVERY_PAGE = ['Executions', 'Workflows', 'Namespaces', 'Plugins', 'Secrets'];

test('shouldShowTheNavigationWithoutAMenuButtonWhenTheWindowIsWide', () => {
  openTheExecutionsList();

  expect(navigationLinks()).toEqual(EVERY_PAGE);
  expect(screen.queryByRole('button', { name: 'Open navigation' })).toBeNull();
});

test('shouldOpenTheNavigationFromTheMenuButtonWhenTheWindowIsNarrow', async () => {
  resizeWindow(PHONE_WIDTH);
  const { user } = openTheExecutionsList();
  expect(screen.queryByRole('navigation')).toBeNull();

  await user.click(screen.getByRole('button', { name: 'Open navigation' }));

  expect(navigationLinks()).toEqual(EVERY_PAGE);
});

test('shouldOpenThePickedPageAndCloseTheNavigationWhenTheWindowIsNarrow', async () => {
  resizeWindow(PHONE_WIDTH);
  const { api, user } = openTheExecutionsList();
  api.get('/api/v1/workflows', () => []);
  await user.click(screen.getByRole('button', { name: 'Open navigation' }));

  await user.click(screen.getByRole('link', { name: 'Workflows' }));

  expect(window.location.pathname).toBe('/workflows');
  expect(screen.queryByRole('navigation')).toBeNull();
});

test('shouldCloseTheNavigationWithEscapeAndGiveTheFocusBackToTheMenuButton', async () => {
  resizeWindow(PHONE_WIDTH);
  const { user } = openTheExecutionsList();
  const menuButton = screen.getByRole('button', { name: 'Open navigation' });
  await user.click(menuButton);

  await user.keyboard('{Escape}');

  expect(screen.queryByRole('navigation')).toBeNull();
  expect(document.activeElement).toBe(menuButton);
});

test('shouldKeepTheBackendStatusInViewWhileTheNavigationIsClosed', async () => {
  resizeWindow(PHONE_WIDTH);
  openTheExecutionsList();

  await waitFor(() => expect(backendStatus()).toBe('backend connected'));
  expect(screen.queryByRole('navigation')).toBeNull();
});

function openTheExecutionsList() {
  const api = fakeApi();
  api.get('/api/v1/executions', () => []);
  return { api, ...renderApp('/executions') };
}

function navigationLinks() {
  return within(screen.getByRole('navigation'))
    .getAllByRole('link')
    .map((link) => link.textContent);
}
