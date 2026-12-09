import { Activity, GitBranch, KeyRound, Layers, Plug, Workflow } from 'lucide-react';
import { NavLink } from 'react-router-dom';

import { useBackendStatus } from '@/shared/api/backendStatus';
import { cn } from '@/shared/lib/cn';
import { DEMO_MODE } from '@/shared/lib/env';

const NAV_ITEMS = [
  {
    to: '/executions',
    label: 'Executions',
    icon: Activity,
  },
  {
    to: '/workflows',
    label: 'Workflows',
    icon: GitBranch,
  },
  {
    to: '/namespaces',
    label: 'Namespaces',
    icon: Layers,
  },
  {
    to: '/plugins',
    label: 'Plugins',
    icon: Plug,
  },
  {
    to: '/secrets',
    label: 'Secrets',
    icon: KeyRound,
  },
] as const;

export function Sidebar() {
  return (
    <aside
      className={cn(
        'flex h-full w-[220px] shrink-0 flex-col',
        'border-r border-cmd-line bg-cmd-raised',
      )}
    >
      <div className="flex h-16 items-center gap-2 border-b border-cmd-line px-5">
        <Logo />
        <div>
          <div className="font-mono text-base font-semibold text-cmd-fg">workflow</div>
          <div className="-mt-0.5 font-mono text-2xs text-cmd-fg-mute">platform - v0.1</div>
        </div>
      </div>

      <Navigation />

      <div className="border-t border-cmd-line px-5 py-3">
        <BackendStatusLine />
      </div>
    </aside>
  );
}

export function Logo() {
  return (
    <div className="flex h-7 w-7 shrink-0 items-center justify-center rounded-md border border-cmd-line bg-cmd-surface">
      <Workflow className="h-3.5 w-3.5 text-cmd-fg" />
    </div>
  );
}

export function Navigation() {
  return (
    <nav className="flex-1 px-2 py-4">
      <ul className="flex flex-col gap-0.5">
        {NAV_ITEMS.map(({ to, label, icon: Icon }) => (
          <li key={to}>
            <NavLink
              to={to}
              className={({ isActive }) =>
                cn(
                  'flex items-center gap-2.5 px-3 py-1.5 touch:py-2.5',
                  'font-mono text-base outline-none',
                  'rounded-md transition-colors',
                  'focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-cmd-accent',
                  isActive
                    ? 'bg-cmd-sel text-cmd-accent'
                    : 'text-cmd-fg-mute hover:bg-cmd-hover hover:text-cmd-fg',
                )
              }
            >
              <Icon className="h-3.5 w-3.5" />
              {label}
            </NavLink>
          </li>
        ))}
      </ul>
    </nav>
  );
}

const STATUS_LINES = {
  demo: { dot: 'bg-run-waiting', label: 'demo data' },
  connecting: { dot: 'border border-cmd-fg-mute', label: 'connecting...' },
  connected: { dot: 'bg-run-success motion-safe:animate-live-pulse', label: 'backend connected' },
  unreachable: { dot: 'bg-run-waiting', label: 'backend unreachable' },
};

export function BackendStatusLine() {
  const line = statusLine(useBackendStatus((status) => status.reachable));
  return (
    <div className="flex items-center gap-2">
      <span className={cn('h-1.5 w-1.5 shrink-0 rounded-full', line.dot)} />
      <span className="whitespace-nowrap font-mono text-2xs text-cmd-fg-mute">{line.label}</span>
    </div>
  );
}

function statusLine(reachable: boolean | undefined) {
  if (DEMO_MODE) return STATUS_LINES.demo;
  if (reachable === undefined) return STATUS_LINES.connecting;
  return reachable ? STATUS_LINES.connected : STATUS_LINES.unreachable;
}
