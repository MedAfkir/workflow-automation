import dagre from '@dagrejs/dagre';
import type { XYPosition } from '@xyflow/react';

const NODE_WIDTH = 200;
const NODE_HEIGHT = 56;

export function layoutTasks(
  tasks: readonly { id: string }[],
  edges: readonly { source: string; target: string }[],
): Map<string, XYPosition> {
  const g = new dagre.graphlib.Graph();
  g.setDefaultEdgeLabel(() => ({}));
  g.setGraph({ rankdir: 'TB', nodesep: 48, ranksep: 64 });
  for (const t of tasks) {
    g.setNode(t.id, { width: NODE_WIDTH, height: NODE_HEIGHT });
  }
  for (const e of edges) {
    if (g.hasNode(e.source) && g.hasNode(e.target)) g.setEdge(e.source, e.target);
  }
  dagre.layout(g);
  const out = new Map<string, XYPosition>();
  for (const t of tasks) {
    const n = g.node(t.id);
    if (n) out.set(t.id, { x: n.x - NODE_WIDTH / 2, y: n.y - NODE_HEIGHT / 2 });
  }
  return out;
}
