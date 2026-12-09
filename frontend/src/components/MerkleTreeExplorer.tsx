import { useEffect, useMemo, useState } from 'react';
import { extractApiErrorMessage, fetchMerkleTreeStructure } from '../api/client';
import type { MerkleNodeView, MerkleTreeStructureResponse } from '../types/api';
import { formatMinorUnits } from '../utils/currency';
import { AlertBanner } from './AlertBanner';
import { LoadingSkeleton } from './LoadingSkeleton';
import { StatusBadge } from './StatusBadge';

interface MerkleTreeExplorerProps {
  snapshotId: string;
  currency?: string;
}

export function MerkleTreeExplorer({ snapshotId, currency = 'INR' }: MerkleTreeExplorerProps) {
  const [treeData, setTreeData] = useState<MerkleTreeStructureResponse | null>(null);
  const [selectedNode, setSelectedNode] = useState<MerkleNodeView | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    let active = true;
    setLoading(true);
    setError(null);
    fetchMerkleTreeStructure(snapshotId)
      .then((res) => {
        if (!active) return;
        setTreeData(res);
        const sortedByLevelDesc = [...res.nodes].sort((a, b) => b.level - a.level || a.index - b.index);
        setSelectedNode(sortedByLevelDesc[0] ?? null);
      })
      .catch((err) => {
        if (active) {
          setTreeData(null);
          setSelectedNode(null);
          setError(extractApiErrorMessage(err, 'Unable to load Merkle tree structure for this snapshot.'));
        }
      })
      .finally(() => {
        if (active) setLoading(false);
      });
    return () => {
      active = false;
    };
  }, [snapshotId]);

  const levels = useMemo(() => {
    if (!treeData) return [];
    const grouped = new Map<number, MerkleNodeView[]>();
    for (const node of treeData.nodes) {
      const list = grouped.get(node.level) ?? [];
      list.push(node);
      grouped.set(node.level, list);
    }
    return [...grouped.entries()]
      .sort((a, b) => b[0] - a[0])
      .map(([level, nodes]) => ({
        level,
        nodes: [...nodes].sort((a, b) => a.index - b.index),
      }));
  }, [treeData]);

  if (loading) {
    return <LoadingSkeleton rows={4} />;
  }

  if (error) {
    return <AlertBanner tone="warn">{error}</AlertBanner>;
  }

  if (!treeData) {
    return null;
  }

  return (
    <div className="page-stack">
      <AlertBanner tone="info" title="Privacy & Cryptographic Guarantee Notice">
        {treeData.leafSumsRedacted
          ? 'Per-customer leaf balances (Level 0) are redacted for Auditor privacy.'
          : 'Admin view includes leaf and aggregate node sums.'}{' '}
        Poseidon Merkle Sum Tree verifies <strong>hash integrity</strong> and{' '}
        <strong>aggregate sum consistency</strong>; completeness relies on ledger reconciliation and
        signed bank reserve attestations.
      </AlertBanner>

      <div className="kpi-grid">
        <div className="kpi-card">
          <span className="kpi-title">Merkle Root ({treeData.tree.hashAlgorithm})</span>
          <span className="mono" style={{ wordBreak: 'break-all' }}>
            {treeData.tree.rootHash}
          </span>
        </div>
        <div className="kpi-card">
          <span className="kpi-title">Committed Total Liability</span>
          <span className="kpi-value">{formatMinorUnits(treeData.tree.rootSumMinor, currency)}</span>
          <span className="kpi-subtitle">
            {treeData.tree.customerCount} customers across {treeData.tree.leafCount} leaves (depth {treeData.tree.treeDepth})
          </span>
        </div>
      </div>

      {treeData.tree.treeDepth <= 5 && levels.length > 1 && (
        <div className="card" style={{ padding: '0.85rem' }}>
          <h3 style={{ marginBottom: '0.5rem' }}>Binary Tree Edge Topology</h3>
          <svg
            viewBox={`0 0 ${Math.max(520, (levels[levels.length - 1]?.nodes.length ?? 2) * 34)} ${levels.length * 52}`}
            width="100%"
            height={Math.min(260, levels.length * 52)}
            role="img"
            aria-label="Merkle Sum Tree topology edges"
          >
            {(() => {
              const svgW = Math.max(520, (levels[levels.length - 1]?.nodes.length ?? 2) * 34);
              const nodeCoords = new Map<string, { x: number; y: number; node: MerkleNodeView }>();
              levels.forEach((tier, tierIdx) => {
                const y = 26 + tierIdx * 48;
                const count = tier.nodes.length;
                tier.nodes.forEach((node, i) => {
                  const x = ((i + 0.5) / count) * (svgW - 24) + 12;
                  nodeCoords.set(node.id, { x, y, node });
                });
              });
              const edges: Array<{ from: { x: number; y: number }; to: { x: number; y: number }; key: string }> = [];
              nodeCoords.forEach((p) => {
                if (p.node.leftChildId && nodeCoords.has(p.node.leftChildId)) {
                  const child = nodeCoords.get(p.node.leftChildId)!;
                  edges.push({ from: p, to: child, key: `${p.node.id}-L` });
                }
                if (p.node.rightChildId && nodeCoords.has(p.node.rightChildId)) {
                  const child = nodeCoords.get(p.node.rightChildId)!;
                  edges.push({ from: p, to: child, key: `${p.node.id}-R` });
                }
              });
              return (
                <>
                  {edges.map((e) => (
                    <line
                      key={e.key}
                      x1={e.from.x}
                      y1={e.from.y}
                      x2={e.to.x}
                      y2={e.to.y}
                      stroke="#94a3b8"
                      strokeWidth="1.5"
                    />
                  ))}
                  {[...nodeCoords.values()].map(({ x, y, node }) => (
                    <circle
                      key={node.id}
                      cx={x}
                      cy={y}
                      r={selectedNode?.id === node.id ? 7 : 5}
                      fill={selectedNode?.id === node.id ? '#2563eb' : node.emptyLeaf ? '#cbd5e1' : '#0f766e'}
                      style={{ cursor: 'pointer' }}
                      onClick={() => setSelectedNode(node)}
                    >
                      <title>{`L${node.level} #${node.index}: ${node.nodeHash.slice(0, 12)}...`}</title>
                    </circle>
                  ))}
                </>
              );
            })()}
          </svg>
        </div>
      )}

      <div className="merkle-canvas" aria-label="Merkle Sum Tree nodes">
        {levels.map((tier) => (
          <div key={tier.level} className="merkle-tier">
            <div className="merkle-tier-label">
              {tier.level === levels[0]?.level
                ? `Level ${tier.level} — Merkle Root`
                : tier.level === 0
                  ? `Level 0 — Leaf Layer (${tier.nodes.length} nodes)`
                  : `Level ${tier.level} — Internal Aggregation Layer`}
            </div>
            <div className="merkle-tier-nodes">
              {tier.nodes.map((node) => {
                const isSelected = selectedNode?.id === node.id;
                return (
                  <button
                    key={node.id}
                    type="button"
                    className={`merkle-node-btn${isSelected ? ' selected' : ''}`}
                    onClick={() => setSelectedNode(node)}
                  >
                    <div className="kpi-top">
                      <span className="mono">
                        L{node.level} #{node.index}
                      </span>
                      {node.sumRedacted ? (
                        <StatusBadge status="ASSIGNED" label="REDACTED" />
                      ) : (
                        <strong className="num">
                          {node.nodeSumMinor !== null
                            ? formatMinorUnits(node.nodeSumMinor, currency)
                            : 'N/A'}
                        </strong>
                      )}
                    </div>
                    <span className="mono" style={{ color: '#475569' }}>
                      {node.nodeHash.slice(0, 16)}...
                    </span>
                  </button>
                );
              })}
            </div>
          </div>
        ))}
      </div>

      {selectedNode && (
        <div className="status-panel">
          <h3>
            Selected Node Inspector — Level {selectedNode.level}, Index #{selectedNode.index}
          </h3>
          <dl className="status-grid" style={{ marginTop: '0.65rem' }}>
            <dt>Node Hash</dt>
            <dd className="mono" style={{ wordBreak: 'break-all' }}>
              {selectedNode.nodeHash}
            </dd>
            <dt>Subtree Liability Sum</dt>
            <dd>
              {selectedNode.sumRedacted ? (
                <StatusBadge status="ASSIGNED" label="REDACTED (Per-Account Leaf Privacy Preserved)" />
              ) : selectedNode.nodeSumMinor !== null ? (
                <strong className="num">{formatMinorUnits(selectedNode.nodeSumMinor, currency)}</strong>
              ) : (
                'Unavailable'
              )}
            </dd>
            <dt>Left Child ID</dt>
            <dd className="mono">{selectedNode.leftChildId ?? 'Leaf / None'}</dd>
            <dt>Right Child ID</dt>
            <dd className="mono">{selectedNode.rightChildId ?? 'Leaf / None'}</dd>
          </dl>
        </div>
      )}
    </div>
  );
}
