import { beforeEach, expect, test } from 'vitest';
import { parse } from 'yaml';

import { draftEdges, resolveDependencies } from './lib/dependencies';
import { serializeWorkflow } from './lib/serialize';
import { useEditorStore } from './store';

const LOG = 'io.workflowplatform.builtin.Log';

function editor() {
  return useEditorStore.getState();
}

function addTasks(...ids: string[]) {
  for (const id of ids) {
    editor().addTask(LOG);
    editor().renameTask(editor().selectedId ?? '', id);
  }
}

function writtenTask(id: string) {
  const workflow = parse(serializeWorkflow(editor())) as {
    tasks: { id: string; dependsOn?: unknown }[];
  };
  const task = workflow.tasks.find((t) => t.id === id);
  if (!task) throw new Error(`No task ${id} in the YAML`);
  return task;
}

function dependenciesOf(id: string) {
  const task = resolveDependencies(editor().tasks).find((t) => t.id === id);
  if (!task) throw new Error(`No task ${id} in the draft`);
  return task.dependsOn;
}

function edgesDrawn() {
  return draftEdges(editor().tasks).map((e) => ({
    from: e.source,
    to: e.target,
    dashed: e.className === 'dashed',
  }));
}

beforeEach(() => {
  editor().reset();
});

test('shouldWriteNoDependsOnAndDrawADashedEdgeFromThePreviousTaskForANewTask', () => {
  addTasks('extract', 'transform');

  expect(writtenTask('transform')).not.toHaveProperty('dependsOn');
  expect(edgesDrawn()).toEqual([{ from: 'extract', to: 'transform', dashed: true }]);
});

test('shouldWriteAnEmptyDependsOnAndDrawNoEdgeWhenATaskStartsRightAway', () => {
  addTasks('extract', 'transform');

  editor().setStart('transform', 'rightAway');

  expect(writtenTask('transform').dependsOn).toEqual([]);
  expect(edgesDrawn()).toEqual([]);
});

test('shouldWriteNoDependsOnAgainWhenATaskIsSetBackToStartAfterThePreviousTask', () => {
  addTasks('extract', 'transform');
  editor().setStart('transform', 'rightAway');

  editor().setStart('transform', 'previous');

  expect(writtenTask('transform')).not.toHaveProperty('dependsOn');
  expect(edgesDrawn()).toEqual([{ from: 'extract', to: 'transform', dashed: true }]);
});

test('shouldDeclareThePreviousTaskWhenATaskThatFollowsItIsSetToStartAfterChosenTasks', () => {
  addTasks('extract', 'transform');

  editor().setStart('transform', 'chosen');

  expect(writtenTask('transform').dependsOn).toEqual(['extract']);
  expect(edgesDrawn()).toEqual([{ from: 'extract', to: 'transform', dashed: false }]);
});

test('shouldKeepTheImplicitDependencyWhenConnectingOntoATaskThatFollowsThePreviousTask', () => {
  addTasks('extract', 'transform', 'load');

  editor().connect('extract', 'load');

  expect(dependenciesOf('load')).toEqual(['transform', 'extract']);
  expect(writtenTask('load').dependsOn).toEqual(['transform', 'extract']);
});

test('shouldMakeTheConnectedTaskTheOnlyDependencyWhenConnectingOntoATaskThatStartsRightAway', () => {
  addTasks('extract', 'transform', 'load');
  editor().setStart('load', 'rightAway');

  editor().connect('extract', 'load');

  expect(dependenciesOf('load')).toEqual(['extract']);
});

test('shouldAppendToTheDeclaredDependenciesInTheOrderTheyWereConnected', () => {
  addTasks('extract', 'transform', 'load');
  editor().setStart('load', 'rightAway');
  editor().connect('extract', 'load');

  editor().connect('transform', 'load');

  expect(writtenTask('load').dependsOn).toEqual(['extract', 'transform']);
});

test('shouldNotRepeatThePreviousTaskWhenConnectingItOntoTheTaskThatFollowsIt', () => {
  addTasks('extract', 'transform');

  editor().connect('extract', 'transform');

  expect(writtenTask('transform').dependsOn).toEqual(['extract']);
});

test('shouldStartRightAwayWhenItsLastDeclaredDependencyIsRemoved', () => {
  addTasks('extract', 'transform', 'load');
  editor().connect('extract', 'load');
  editor().disconnect('transform', 'load');

  editor().disconnect('extract', 'load');

  expect(writtenTask('load').dependsOn).toEqual([]);
  expect(edgesDrawn()).toEqual([{ from: 'extract', to: 'transform', dashed: true }]);
});

test('shouldRemoveADeletedTaskFromEveryDeclaredListAndStartRightAwayWhenItEmptiesOne', () => {
  addTasks('extract', 'transform', 'load', 'report');
  editor().connect('extract', 'load');
  editor().setStart('report', 'rightAway');
  editor().connect('transform', 'report');

  editor().removeTask('transform');

  expect(writtenTask('load').dependsOn).toEqual(['extract']);
  expect(writtenTask('report').dependsOn).toEqual([]);
});

test('shouldRenameATaskInEveryDeclaredList', () => {
  addTasks('extract', 'transform', 'load');
  editor().connect('extract', 'load');

  editor().renameTask('transform', 'clean');

  expect(writtenTask('load').dependsOn).toEqual(['clean', 'extract']);
  expect(edgesDrawn()).toEqual([
    { from: 'extract', to: 'clean', dashed: true },
    { from: 'clean', to: 'load', dashed: false },
    { from: 'extract', to: 'load', dashed: false },
  ]);
});

test('shouldRefuseToConnectATaskToItself', () => {
  addTasks('extract', 'transform');

  editor().connect('transform', 'transform');

  expect(writtenTask('transform')).not.toHaveProperty('dependsOn');
});

test('shouldReadAnEmptyListInASavedDraftAsStartingRightAway', () => {
  editor().hydrate({
    namespace: 'demo',
    key: 'etl',
    tasks: [
      { id: 'extract', type: LOG, dependsOn: [], config: {}, children: {} },
      { id: 'transform', type: LOG, dependsOn: [], config: {}, children: {} },
    ],
  });

  expect(writtenTask('transform').dependsOn).toEqual([]);
  expect(edgesDrawn()).toEqual([]);
});

test('shouldWriteNothingWhenTheFirstTaskIsSetToStartAfterChosenTasks', () => {
  addTasks('extract', 'transform');

  editor().setStart('extract', 'chosen');

  expect(writtenTask('extract')).not.toHaveProperty('dependsOn');
});
