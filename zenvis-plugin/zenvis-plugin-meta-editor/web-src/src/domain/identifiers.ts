const IDENTIFIER = /^[A-Za-z_][A-Za-z0-9_]*$/;
const PHYSICAL_IDENTIFIER = /^[A-Za-z_][A-Za-z0-9_]*(?:\.[A-Za-z_][A-Za-z0-9_]*)?$/;
const SAFE_FILE_NAME = /^[A-Za-z0-9._-]+\.json$/;

export function isIdentifier(value: string): boolean {
  return IDENTIFIER.test((value || '').trim());
}

export function isPhysicalIdentifier(value: string): boolean {
  return PHYSICAL_IDENTIFIER.test((value || '').trim());
}

export function isSafeFileName(value: string): boolean {
  return SAFE_FILE_NAME.test((value || '').trim()) && !value.startsWith('.');
}

export function snakeCase(value: string): string {
  return (value || '')
    .trim()
    .replace(/([a-z0-9])([A-Z])/g, '$1_$2')
    .replace(/[^A-Za-z0-9_]+/g, '_')
    .replace(/^_+|_+$/g, '')
    .replace(/_+/g, '_')
    .toLowerCase();
}

export function defaultTableName(value: string): string {
  return snakeCase(value);
}

export function tableIdentity(value: string): string {
  const trimmed = (value || '').trim();
  if (!trimmed) {
    return '';
  }
  return trimmed.includes('.') ? trimmed : `zenvis.${trimmed}`;
}

export function deriveFileName(base: string, existing: string[]): string {
  const clean = snakeCase(base) || 'meta';
  const names = new Set(existing.map((item) => item.toLowerCase()));
  let candidate = `${clean}.json`;
  let suffix = 2;
  while (names.has(candidate.toLowerCase())) {
    candidate = `${clean}-${suffix}.json`;
    suffix += 1;
  }
  return candidate;
}

export function normalizeFileName(value: string): string {
  const trimmed = (value || '').trim();
  if (isSafeFileName(trimmed)) {
    return trimmed;
  }
  const base = trimmed.replace(/\.json$/i, '');
  return `${snakeCase(base) || 'meta'}.json`;
}
