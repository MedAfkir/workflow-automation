import casesYaml from '@testdata/workflow-definition/cases.yaml?raw';
import { beforeEach, expect, test } from 'vitest';
import { parse } from 'yaml';

import { useEditorStore } from '@/features/editor/store';
import type { DraftSnapshot, DraftTask } from '@/features/editor/types';

import { resolveDependencies } from './dependencies';
import { branchesFor } from './flowables';
import { validate } from './validate';

interface CaseTask {
  id: string;
  type: string;
  dependsOn?: string[];
  config?: Record<string, unknown>;
}

interface DefinitionCase {
  name: string;
  verdict: 'valid' | 'invalid';
  workflow: { namespace: string; key: string; tasks: CaseTask[] };
  dependencies?: Record<string, string[]>;
}

const { cases } = parse(casesYaml) as { cases: DefinitionCase[] };

const LOG = 'io.workflowplatform.builtin.Log';
const FOR_EACH = 'io.workflowplatform.builtin.ForEach';

function editor() {
  return useEditorStore.getState();
}

function errors() {
  return validate(editor()).filter((issue) => issue.level === 'error');
}

function resolvedDependencies() {
  return resolveDependencies(editor().tasks).map((t) => [t.id, t.dependsOn]);
}

function toDraftTask(task: CaseTask): DraftTask {
  const config = { ...task.config };
  const children: Record<string, DraftTask[]> = {};
  for (const branch of branchesFor(task.type)) {
    children[branch] = ((config[branch] ?? []) as CaseTask[]).map(toDraftTask);
    delete config[branch];
  }
  return {
    id: task.id,
    type: task.type,
    ...(task.dependsOn !== undefined && { dependsOn: task.dependsOn }),
    config,
    children,
  };
}

function toDraft(workflow: DefinitionCase['workflow']): DraftSnapshot {
  return {
    namespace: workflow.namespace,
    key: workflow.key,
    tasks: workflow.tasks.map(toDraftTask),
  };
}

beforeEach(() => {
  editor().reset();
});

test.each(cases)(
  'shouldJudgeEachCaseAndResolveItsDependenciesAsItStates: $name',
  (definitionCase) => {
    editor().hydrate(toDraft(definitionCase.workflow));

    const messages = errors().map((issue) => issue.message);

    switch (definitionCase.verdict) {
      case 'invalid':
        expect(messages).not.toEqual([]);
        break;
      case 'valid':
        expect(messages).toEqual([]);
        expect(resolvedDependencies()).toEqual(Object.entries(definitionCase.dependencies ?? {}));
        break;
      default:
        throw new Error(`Unknown verdict: ${String(definitionCase.verdict)}`);
    }
  },
);

test('shouldReportANamespaceThatBreaksTheRuleOnTheNamespaceField', () => {
  editor().setNamespace('-sync');
  editor().setKey('customers');
  editor().addTask(LOG);

  expect(errors()).toEqual([
    expect.objectContaining({ field: 'namespace', message: expect.stringContaining('"-sync"') }),
  ]);
});

test('shouldReportATaskIdInsideAFlowableTaskThatBreaksTheTaskIdRule', () => {
  editor().setNamespace('demo');
  editor().setKey('items');
  editor().addTask(FOR_EACH);
  editor().addChild('foreach', 'tasks', LOG);

  editor().renameChild('foreach', 'tasks', 'log', 'log-item');

  expect(errors()).toEqual([
    expect.objectContaining({ taskId: 'foreach', message: expect.stringContaining('"log-item"') }),
  ]);
});
