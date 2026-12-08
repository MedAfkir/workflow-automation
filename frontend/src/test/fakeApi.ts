import { expect, onTestFinished, vi } from 'vitest';

export interface ApiRequest {
  method: string;
  url: URL;
}

type Handler = (request: ApiRequest) => unknown;

export function fakeApi() {
  const handlers = new Map<string, Handler>();
  const requests: ApiRequest[] = [];
  const unanswered: string[] = [];

  vi.stubGlobal('fetch', (input: string | URL, init: RequestInit = {}) => {
    const request = { method: init.method ?? 'GET', url: new URL(input, window.location.origin) };
    requests.push(request);
    const route = `${request.method} ${request.url.pathname}`;
    const handler = handlers.get(route);
    if (!handler) {
      unanswered.push(route);
      return Promise.reject(new TypeError(`fakeApi has no answer for ${route}`));
    }
    const answer = Promise.resolve()
      .then(() => handler(request))
      .then(toResponse);
    return abortable(answer, init.signal);
  });
  vi.stubGlobal('EventSource', EventSourceThatNeverSends);

  onTestFinished(() => {
    expect(unanswered, 'requests fakeApi has no answer for').toEqual([]);
  });

  return {
    get(path: string, handler: Handler) {
      handlers.set(`GET ${path}`, handler);
    },
    requests,
  };
}

class EventSourceThatNeverSends {
  addEventListener() {}
  removeEventListener() {}
  close() {}
}

function toResponse(answer: unknown): Response {
  return answer instanceof Response ? answer : Response.json(answer);
}

function abortable(answer: Promise<Response>, signal?: AbortSignal | null): Promise<Response> {
  if (!signal) return answer;
  return new Promise((resolve, reject) => {
    if (signal.aborted) {
      reject(signal.reason);
      return;
    }
    signal.addEventListener('abort', () => reject(signal.reason), { once: true });
    answer.then(resolve, reject);
  });
}
