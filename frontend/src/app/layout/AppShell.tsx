import { Outlet } from 'react-router-dom';

import { useMediaQuery } from '@/shared/hooks/useMediaQuery';
import { cn } from '@/shared/lib/cn';
import { NARROW_WINDOW } from '@/shared/lib/windowWidth';
import { TooltipProvider } from '@/shared/ui/Tooltip';

import { Sidebar } from './Sidebar';
import { TopBar } from './TopBar';

export function AppShell() {
  const narrow = useMediaQuery(NARROW_WINDOW);
  return (
    <TooltipProvider>
      <div
        className={cn('flex h-dvh w-screen bg-cmd-bg font-mono text-cmd-fg', narrow && 'flex-col')}
      >
        {narrow ? <TopBar /> : <Sidebar />}
        <main className="min-h-0 min-w-0 flex-1 overflow-hidden">
          <Outlet />
        </main>
      </div>
    </TooltipProvider>
  );
}
