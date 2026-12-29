// Shared request helpers: pagination params and input validation.

export const MAX_PAGE_SIZE = 100;

/** Parse ?page=&limit= query params. Returns { page, limit, skip }. */
export function pagination(req, defaultLimit = 20) {
  const page = Math.max(1, parseInt(req.query.page, 10) || 1);
  const limit = Math.min(MAX_PAGE_SIZE, Math.max(1, parseInt(req.query.limit, 10) || defaultLimit));
  return { page, limit, skip: (page - 1) * limit };
}

/** Escape a string for safe use in a MongoDB regex. */
export function escapeRegex(s) {
  return s.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
}

export function isNonEmptyString(v, max = 500) {
  return typeof v === 'string' && v.trim().length > 0 && v.length <= max;
}

export function isOptionalString(v, max = 2000) {
  return v === undefined || v === null || (typeof v === 'string' && v.length <= max);
}

export function isValidPrice(v) {
  return v === null || v === undefined ||
    (typeof v === 'number' && Number.isFinite(v) && v >= 0 && v <= 10_000_000);
}

export function isValidSizeMm(v) {
  return v === null || v === undefined ||
    (typeof v === 'number' && Number.isFinite(v) && v > 0 && v <= 100_000);
}

/** Trim string fields in place on a plain object; returns cleaned object or null on bad type. */
export function cleanStrings(obj, fields) {
  const out = {};
  for (const f of fields) {
    const v = obj[f];
    if (v === undefined) continue;
    if (typeof v !== 'string') return null;
    out[f] = v.trim();
  }
  return out;
}
