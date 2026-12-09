import { screen } from '@testing-library/react';

const BACKEND_STATUS = /^(backend \w+|connecting\.\.\.|demo data)$/;

export function backendStatus() {
  return screen.getByText(BACKEND_STATUS).textContent;
}
