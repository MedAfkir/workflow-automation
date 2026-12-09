import { useRef, useState } from 'react';
import { useLocation, useNavigate } from 'react-router-dom';

import {
  addressSearch,
  fieldTextFromAddress,
  parseListFilter,
} from '@/features/executions/lib/listFilter';
import { EXECUTION_STATES } from '@/features/executions/lib/state';
import { listTabTitle } from '@/features/executions/lib/tabTitle';
import { useBackendStatus } from '@/shared/api/backendStatus';
import { errorMessage } from '@/shared/api/client';
import type { FilterSchema } from '@/shared/filter/filterQuery';
import { useDocumentTitle } from '@/shared/hooks/useDocumentTitle';
import { useHotkeys } from '@/shared/hooks/useHotkeys';
import { PageHeader } from '@/shared/ui/PageHeader';
import { ErrorState } from '@/shared/ui/States';
import { TableSkeleton } from '@/shared/ui/Table';

import { ExecutionFilters } from '../components/ExecutionFilters';
import { ExecutionRowSkeleton } from '../components/ExecutionRow';
import { ExecutionsTable } from '../components/ExecutionsTable';
import { EXECUTION_COLUMNS, ROW_GRID } from '../components/grid';
import { OutageBanner } from '../components/OutageBanner';
import { RetryNowButton } from '../components/RetryNowButton';
import type { OpenedRow } from '../hooks/useBackToTheOpenedRow';
import { useExecutionsList } from '../queries';
import type { ExecutionSummary } from '../types';

const EXEC_FILTER_SCHEMA: FilterSchema<ExecutionSummary> = {
  fields: [
    {
      key: 'state',
      label: 'State',
      description: 'Run status',
      match: 'enum',
      values: EXECUTION_STATES,
      get: (e) => e.state,
    },
    {
      key: 'trigger',
      label: 'Trigger',
      description: 'How it started',
      match: 'enum',
      values: ['MANUAL', 'SCHEDULE', 'WEBHOOK'],
      get: (e) => e.triggerType,
    },
    {
      key: 'workflow',
      label: 'Workflow',
      description: 'Workflow key',
      match: 'substring',
      get: (e) => e.workflowKey,
    },
    {
      key: 'namespace',
      label: 'Namespace',
      description: 'Workflow namespace',
      match: 'substring',
      get: (e) => e.workflowNamespace,
    },
    {
      key: 'execution',
      label: 'Execution',
      description: 'Execution id',
      match: 'substring',
      suggest: false,
      get: (e) => e.id,
    },
  ],
  text: (e) => [e.workflowKey, e.workflowNamespace, e.id],
};

const LIST_LIMIT = 50;

export function ExecutionsListPage() {
  const { query, setQuery, submittedQuery, submitQuery } = useFilterInTheAddress();
  const { openedRow, rememberOpenedRow } = useOpenedRowInTheHistory();
  const searchInputRef = useRef<HTMLInputElement>(null);
  const { data, isLoading, isError, isFetching, error, freshness, refetch } = useExecutionsList({
    ...parseListFilter(submittedQuery),
    limit: LIST_LIMIT,
  });
  const executions = data ?? [];
  const backendUnreachable = useBackendStatus((status) => status.reachable === false);
  const lastError = useErrorKeptWhileRetrying(error);
  const retry = () => void refetch({ cancelRefetch: false });

  useDocumentTitle(listTabTitle(executions));
  useHotkeys({ '/': () => searchInputRef.current?.focus() });

  return (
    <div className="flex h-full flex-col bg-cmd-bg font-mono text-cmd-fg">
      <PageHeader title="Executions" description="Recent runs across all workflows." />

      <ExecutionFilters
        query={query}
        onQueryChange={setQuery}
        onQuerySubmit={submitQuery}
        schema={EXEC_FILTER_SCHEMA}
        items={executions}
        resultCount={data?.length}
        resultLimit={LIST_LIMIT}
        freshness={freshness}
        searchInputRef={searchInputRef}
      />

      {!data && (isError || backendUnreachable) ? (
        <ErrorState
          title={backendUnreachable ? "Can't reach the API" : "Can't load the executions"}
          message={lastError && errorMessage(lastError)}
        >
          <div className="mt-4 flex items-center justify-center gap-3">
            <span className="text-xs text-cmd-fg-dim">Retrying every 5s.</span>
            <RetryNowButton retrying={isFetching} onRetry={retry} />
          </div>
        </ErrorState>
      ) : isLoading ? (
        <TableSkeleton grid={ROW_GRID} columns={EXECUTION_COLUMNS} rows={8}>
          <ExecutionRowSkeleton />
        </TableSkeleton>
      ) : (
        <>
          {backendUnreachable && <OutageBanner retrying={isFetching} onRetry={retry} />}
          <ExecutionsTable
            key={submittedQuery}
            executions={executions}
            resultLimit={LIST_LIMIT}
            isFiltered={submittedQuery.trim() !== ''}
            onClearFilters={() => submitQuery('')}
            openedRow={openedRow}
            onRowOpen={rememberOpenedRow}
          />
        </>
      )}
    </div>
  );
}

function useFilterInTheAddress() {
  const { search } = useLocation();
  const navigate = useNavigate();
  const submittedQuery = fieldTextFromAddress(search);
  const [query, setQuery] = useState(submittedQuery);
  const [followedQuery, setFollowedQuery] = useState(submittedQuery);
  // After a submit the field keeps the text as typed; Back, Forward or a link replace it.
  if (submittedQuery !== followedQuery) {
    setFollowedQuery(submittedQuery);
    if (addressOf(query) !== addressOf(submittedQuery)) setQuery(submittedQuery);
  }
  const submitQuery = (value: string) => {
    setQuery(value);
    const address = addressOf(value);
    if (address !== addressOf(submittedQuery)) navigate({ search: address });
  };
  return { query, setQuery, submittedQuery, submitQuery };
}

function useOpenedRowInTheHistory() {
  const { search, state } = useLocation();
  const navigate = useNavigate();
  return {
    openedRow: (state as { openedRow?: OpenedRow } | null)?.openedRow,
    // Called before the row's link pushes the Execution, so it writes the list's own history entry.
    rememberOpenedRow: (openedRow: OpenedRow) =>
      navigate({ search }, { replace: true, state: { openedRow } }),
  };
}

function addressOf(fieldText: string) {
  return addressSearch(parseListFilter(fieldText));
}

function useErrorKeptWhileRetrying(error: Error | null) {
  const [kept, setKept] = useState(error);
  if (error && error !== kept) setKept(error);
  return error ?? kept;
}
