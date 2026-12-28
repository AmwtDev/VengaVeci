import type { CSSProperties } from 'react';

/**
 * Placeholders shaped like the content that is loading, so the page does not
 * jump when data arrives. The shimmer stops for people who prefer reduced motion.
 */
export function Skeleton({ width = '100%', height = 14, radius = 8, style }: {
  width?: number | string; height?: number | string; radius?: number; style?: CSSProperties;
}) {
  return <span className="skeleton" aria-hidden="true" style={{ width, height, borderRadius: radius, ...style }} />;
}

export function SkeletonText({ lines = 3 }: { lines?: number }) {
  return <div className="skeleton-stack">
    {Array.from({ length: lines }, (_, index) => <Skeleton key={index} width={index === lines - 1 ? '60%' : '100%'} />)}
  </div>;
}

export function SkeletonTiles({ count = 8 }: { count?: number }) {
  return <div className="tile-grid" role="status" aria-label="Cargando">
    {Array.from({ length: count }, (_, index) => <div className="tile tile-skeleton" key={index}>
      <Skeleton height={44} width={44} radius={14} />
      <Skeleton width="80%" />
      <Skeleton width="45%" height={22} radius={6} />
    </div>)}
  </div>;
}

export function SkeletonRows({ rows = 5, columns = 4 }: { rows?: number; columns?: number }) {
  return <div className="table-skeleton" role="status" aria-label="Cargando">
    {Array.from({ length: rows }, (_, row) => <div className="table-skeleton-row" key={row}>
      {Array.from({ length: columns }, (_, column) => <Skeleton key={column} width={column === 0 ? '90%' : '60%'} />)}
    </div>)}
  </div>;
}

export function SkeletonMetrics({ count = 3 }: { count?: number }) {
  return <div className="metric-grid" role="status" aria-label="Cargando">
    {Array.from({ length: count }, (_, index) => <div className="card metric" key={index}>
      <Skeleton width="50%" height={12} />
      <Skeleton width="70%" height={30} radius={8} />
      <Skeleton width="40%" height={12} />
    </div>)}
  </div>;
}
