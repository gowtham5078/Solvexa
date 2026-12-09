export function LoadingSkeleton({ rows = 3 }: { rows?: number }) {
  return (
    <div className="form-stack" aria-busy="true" aria-label="Loading content">
      {Array.from({ length: rows }, (_, idx) => (
        <div
          key={idx}
          className="skeleton"
          style={{ width: idx === 0 ? '60%' : idx === rows - 1 ? '80%' : '100%' }}
        />
      ))}
    </div>
  );
}
