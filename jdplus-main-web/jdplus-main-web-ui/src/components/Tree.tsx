import { type ReactNode, useState } from "react";

export interface TreeNode {
  id: string;
  label: string;
  title?: string;
  children?: TreeNode[];
  actions?: ReactNode;
  /** Data given to the drop targets */
  draggable?: () => void;
  onOpen?: () => void;
}

interface Props {
  nodes: TreeNode[];
  selected?: ReadonlySet<string>;
  onSelect?: (node: TreeNode, event: React.MouseEvent) => void;
  /** Identifiers of the nodes closed at first */
  collapsed?: string[];
}

export function Tree({ nodes, selected, onSelect, collapsed = [] }: Props) {
  const [closed, setClosed] = useState<ReadonlySet<string>>(new Set(collapsed));
  const toggle = (id: string) => setClosed((o) => {
    const result = new Set(o);
    if (!result.delete(id)) result.add(id);
    return result;
  });

  const render = (node: TreeNode, depth: number): ReactNode => {
    const open = !closed.has(node.id);
    return (
      <li key={node.id} role="treeitem" aria-expanded={node.children ? open : undefined} aria-selected={selected?.has(node.id) ?? false}>
        <div className={selected?.has(node.id) ? "node selected" : "node"} style={{ paddingLeft: 4 + depth * 14 }} title={node.title ?? node.label}
          draggable={!!node.draggable} onDragStart={(event) => { event.dataTransfer.setData("text/plain", node.label); node.draggable?.(); }}
          onClick={(event) => (onSelect && (!node.children || node.onOpen || selected) ? onSelect(node, event) : node.children && toggle(node.id))}
          onDoubleClick={() => node.onOpen?.()}>
          {node.children
            ? <button className="arrow" aria-label={open ? "Collapse" : "Expand"} onClick={(event) => { event.stopPropagation(); toggle(node.id); }}>{open ? "▾" : "▸"}</button>
            : <span className="arrow" />}
          <span className="label">{node.label}</span>
          {node.actions && <span className="actions" onClick={(event) => event.stopPropagation()}>{node.actions}</span>}
        </div>
        {node.children && open && <ul role="group">{node.children.map((child) => render(child, depth + 1))}</ul>}
      </li>
    );
  };

  return <ul className="tree" role="tree">{nodes.map((node) => render(node, 0))}</ul>;
}
