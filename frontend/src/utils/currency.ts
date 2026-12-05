export function formatMinorUnits(amountMinor: number, currency = 'INR'): string {
  const negative = amountMinor < 0;
  const abs = Math.abs(amountMinor);
  const major = Math.floor(abs / 100);
  const minor = abs % 100;
  const formattedMajor = major.toLocaleString('en-IN');
  const formattedMinor = String(minor).padStart(2, '0');
  const prefix = currency === 'INR' ? '₹' : `${currency} `;
  return `${negative ? '-' : ''}${prefix}${formattedMajor}.${formattedMinor}`;
}

export function parseMajorToMinorUnits(rawValue: string): number | null {
  const trimmed = rawValue.trim();
  if (!/^\d+(\.\d{1,2})?$/.test(trimmed)) {
    return null;
  }
  const [majorPart, minorPart = ''] = trimmed.split('.');
  const major = Number(majorPart);
  const minor = Number(minorPart.padEnd(2, '0'));
  if (!Number.isSafeInteger(major) || !Number.isSafeInteger(minor)) {
    return null;
  }
  const total = major * 100 + minor;
  if (!Number.isSafeInteger(total) || total <= 0) {
    return null;
  }
  return total;
}

export function createIdempotencyKey(): string {
  if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function') {
    return crypto.randomUUID();
  }
  return `vl-${Date.now()}-${Math.random().toString(16).slice(2)}`;
}
