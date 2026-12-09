import { formatMinorUnits } from '../utils/currency';

export interface DualBarDatum {
  label: string;
  primaryMinor: number;
  secondaryMinor: number;
}

interface GroupedBarChartProps {
  title: string;
  subtitle?: string;
  data: DualBarDatum[];
  primaryLabel: string;
  secondaryLabel: string;
  primaryColor?: string;
  secondaryColor?: string;
  currency?: string;
}

export function GroupedBarChart({
  title,
  subtitle,
  data,
  primaryLabel,
  secondaryLabel,
  primaryColor = '#10b981',
  secondaryColor = '#2563eb',
  currency = 'INR',
}: GroupedBarChartProps) {
  const maxMinor = Math.max(
    1,
    ...data.flatMap((d) => [Math.abs(d.primaryMinor), Math.abs(d.secondaryMinor)]),
  );
  const height = 190;
  const chartBottom = 158;
  const usableHeight = 132;
  const count = Math.max(data.length, 1);
  const slotWidth = Math.max(44, Math.floor(620 / count));
  const totalWidth = Math.max(620, slotWidth * count + 24);

  return (
    <div className="card chart-card">
      <div>
        <h2>{title}</h2>
        {subtitle && <p className="subtitle">{subtitle}</p>}
      </div>
      <div className="chart-legend">
        <span>
          <span className="legend-dot" style={{ background: primaryColor }} />
          {primaryLabel}
        </span>
        <span>
          <span className="legend-dot" style={{ background: secondaryColor }} />
          {secondaryLabel}
        </span>
      </div>
      {data.length === 0 ? (
        <p className="helper-text">No period data available yet.</p>
      ) : (
        <div className="table-wrap">
          <svg
            viewBox={`0 0 ${totalWidth} ${height}`}
            width="100%"
            height={height}
            role="img"
            aria-label={title}
          >
            <line x1="12" y1={chartBottom} x2={totalWidth - 12} y2={chartBottom} stroke="#cbd5e1" />
            <line
              x1="12"
              y1={chartBottom - usableHeight / 2}
              x2={totalWidth - 12}
              y2={chartBottom - usableHeight / 2}
              stroke="#e2e8f0"
              strokeDasharray="4 4"
            />
            {data.map((item, idx) => {
              const xBase = 18 + idx * slotWidth;
              const barWidth = Math.max(10, Math.min(18, Math.floor(slotWidth * 0.28)));
              const h1 =
                item.primaryMinor === 0
                  ? 0
                  : Math.max(2, Math.round((Math.abs(item.primaryMinor) / maxMinor) * usableHeight));
              const h2 =
                item.secondaryMinor === 0
                  ? 0
                  : Math.max(2, Math.round((Math.abs(item.secondaryMinor) / maxMinor) * usableHeight));
              const shortLabel = item.label.length > 7 ? item.label.slice(-5) : item.label;
              return (
                <g key={`${item.label}-${idx}`}>
                  <rect
                    x={xBase}
                    y={chartBottom - h1}
                    width={barWidth}
                    height={h1}
                    rx="3"
                    fill={primaryColor}
                  >
                    <title>{`${item.label} ${primaryLabel}: ${formatMinorUnits(item.primaryMinor, currency)}`}</title>
                  </rect>
                  <rect
                    x={xBase + barWidth + 4}
                    y={chartBottom - h2}
                    width={barWidth}
                    height={h2}
                    rx="3"
                    fill={secondaryColor}
                  >
                    <title>{`${item.label} ${secondaryLabel}: ${formatMinorUnits(item.secondaryMinor, currency)}`}</title>
                  </rect>
                  <text
                    x={xBase + barWidth + 2}
                    y={height - 10}
                    textAnchor="middle"
                    fontSize="10"
                    fill="#64748b"
                  >
                    {shortLabel}
                  </text>
                </g>
              );
            })}
          </svg>
        </div>
      )}
    </div>
  );
}

interface DualComparisonChartProps {
  title: string;
  assetsMinor: number;
  liabilitiesMinor: number;
  currency?: string;
  solvent?: boolean;
}

export function DualComparisonChart({
  title,
  assetsMinor,
  liabilitiesMinor,
  currency = 'INR',
  solvent,
}: DualComparisonChartProps) {
  const max = Math.max(1, assetsMinor, liabilitiesMinor);
  const assetPct = Math.min(100, Math.round((assetsMinor / max) * 100));
  const liabPct = Math.min(100, Math.round((liabilitiesMinor / max) * 100));
  const coveragePct =
    liabilitiesMinor > 0 ? ((assetsMinor / liabilitiesMinor) * 100).toFixed(2) : assetsMinor > 0 ? '100.00' : '0.00';

  return (
    <div className="card chart-card">
      <div className="kpi-top">
        <h2>{title}</h2>
        <span className={`status-pill ${solvent === false ? 'pill-danger' : 'pill-success'}`}>
          Coverage: {coveragePct}%
        </span>
      </div>
      <div className="form-stack">
        <div>
          <div className="kpi-top" style={{ marginBottom: 4 }}>
            <span className="subtitle">Verified Bank Reserve Assets</span>
            <strong className="num">{formatMinorUnits(assetsMinor, currency)}</strong>
          </div>
          <div className="solvency-bar-track">
            <div className="solvency-bar-assets" style={{ width: `${assetPct}%` }} />
          </div>
        </div>
        <div>
          <div className="kpi-top" style={{ marginBottom: 4 }}>
            <span className="subtitle">Customer Ledger Liabilities</span>
            <strong className="num">{formatMinorUnits(liabilitiesMinor, currency)}</strong>
          </div>
          <div className="solvency-bar-track">
            <div style={{ width: `${liabPct}%`, background: '#2563eb', height: '100%' }} />
          </div>
        </div>
      </div>
      <p className="helper-text">
        Surplus / Reserve Buffer:{' '}
        <strong className="num">{formatMinorUnits(assetsMinor - liabilitiesMinor, currency)}</strong>
      </p>
    </div>
  );
}

interface CoverageTrendPoint {
  label: string;
  ratioPercent: number;
}

export function CoverageTrendChart({
  title,
  points,
}: {
  title: string;
  points: CoverageTrendPoint[];
}) {
  const width = 560;
  const height = 165;
  const maxVal = Math.max(110, ...points.map((p) => p.ratioPercent));

  if (points.length === 0) {
    return (
      <div className="card">
        <h2>{title}</h2>
        <p className="helper-text">No snapshot solvency history available yet.</p>
      </div>
    );
  }

  const coords = points.map((p, idx) => {
    const x = points.length === 1 ? width / 2 : 36 + (idx / (points.length - 1)) * (width - 72);
    const y = 135 - Math.min(115, (p.ratioPercent / maxVal) * 115);
    return { x, y, ...p };
  });

  const polyline = coords.map((c) => `${c.x},${c.y}`).join(' ');
  const targetY = 135 - Math.min(115, (100 / maxVal) * 115);

  return (
    <div className="card chart-card">
      <h2>{title}</h2>
      <div className="table-wrap">
        <svg viewBox={`0 0 ${width} ${height}`} width="100%" height={height} role="img" aria-label={title}>
          <line x1="28" y1={targetY} x2={width - 28} y2={targetY} stroke="#10b981" strokeDasharray="4 4" />
          <text x="6" y={targetY + 3} fontSize="10" fill="#047857">
            100%
          </text>
          {coords.length > 1 && (
            <polyline fill="none" stroke="#2563eb" strokeWidth="2.5" points={polyline} />
          )}
          {coords.map((c, idx) => (
            <g key={`${c.label}-${idx}`}>
              <circle cx={c.x} cy={c.y} r="4.5" fill={c.ratioPercent >= 100 ? '#059669' : '#dc2626'}>
                <title>{`${c.label}: ${c.ratioPercent.toFixed(2)}%`}</title>
              </circle>
              <text x={c.x} y="155" textAnchor="middle" fontSize="10" fill="#64748b">
                {c.label}
              </text>
            </g>
          ))}
        </svg>
      </div>
    </div>
  );
}
