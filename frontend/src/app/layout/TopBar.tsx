import * as Dialog from '@radix-ui/react-dialog';
import { Menu, X } from 'lucide-react';
import { useState } from 'react';
import { useLocation } from 'react-router-dom';

import { Button } from '@/shared/ui/Button';

import { BackendStatusLine, Logo, Navigation } from './Sidebar';

export function TopBar() {
  const { key } = useLocation();
  const [openAt, setOpenAt] = useState<string | null>(null);

  return (
    <Dialog.Root open={openAt === key} onOpenChange={(open) => setOpenAt(open ? key : null)}>
      <header className="flex h-12 shrink-0 items-center border-b border-cmd-line bg-cmd-raised pl-3 pr-6">
        <Dialog.Trigger asChild>
          <Button variant="subtle" size="icon" className="h-10 w-10" aria-label="Open navigation">
            <Menu className="h-4 w-4" aria-hidden />
          </Button>
        </Dialog.Trigger>
        <Wordmark />
        <div className="ml-auto pl-4">
          <BackendStatusLine />
        </div>
      </header>

      <Dialog.Portal>
        <Dialog.Overlay className="fixed inset-0 z-40 bg-cmd-bg/70" />
        <Dialog.Content
          aria-describedby={undefined}
          className="fixed inset-y-0 left-0 z-50 flex w-[220px] flex-col border-r border-cmd-line bg-cmd-raised font-mono outline-none"
        >
          <Dialog.Title className="sr-only">Navigation</Dialog.Title>
          <div className="flex h-12 shrink-0 items-center border-b border-cmd-line pl-3">
            <Dialog.Close asChild>
              <Button
                variant="subtle"
                size="icon"
                className="h-10 w-10"
                aria-label="Close navigation"
              >
                <X className="h-4 w-4" aria-hidden />
              </Button>
            </Dialog.Close>
            <Wordmark />
          </div>
          <Navigation />
        </Dialog.Content>
      </Dialog.Portal>
    </Dialog.Root>
  );
}

function Wordmark() {
  return (
    <div className="ml-1 flex items-center gap-2">
      <Logo />
      <span className="font-mono text-base font-semibold text-cmd-fg">workflow</span>
    </div>
  );
}
