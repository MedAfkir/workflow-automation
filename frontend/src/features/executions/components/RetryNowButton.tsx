import { Button } from '@/shared/ui/Button';

export interface RetryProps {
  retrying: boolean;
  onRetry: () => void;
}

export function RetryNowButton({ retrying, onRetry }: RetryProps) {
  return (
    <Button variant="ghost" size="sm" className="min-w-[15ch]" onClick={onRetry}>
      {retrying ? 'Retrying...' : 'Retry now'}
    </Button>
  );
}
