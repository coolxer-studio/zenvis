import { COLUMN_BASE_TYPES } from './constants';

const NUMBER_TYPE = /^(?:u?int(?:8|16|32|64|128|256)|float(?:32|64)|decimal\(\s*\d+\s*,\s*\d+\s*\))$/i;
const SAFE_TYPE_TOKEN = /^[A-Za-z][A-Za-z0-9_]*(?:\([^;\r\n]*\))?$/;

export function unwrapType(value: string): string {
  let current = (value || '').toLowerCase().replace(/\s+/g, '');
  while (
    current.endsWith(')') &&
    (current.startsWith('nullable(') ||
      current.startsWith('lowcardinality(') ||
      current.startsWith('array('))
  ) {
    current = current.slice(current.indexOf('(') + 1, -1);
  }
  return current;
}

function unwrapNullableType(value: string): string {
  let current = (value || '').toLowerCase().replace(/\s+/g, '');
  while (
    current.endsWith(')') &&
    (current.startsWith('nullable(') || current.startsWith('lowcardinality('))
  ) {
    current = current.slice(current.indexOf('(') + 1, -1);
  }
  return current;
}

export function defaultOperatorsForType(columnType: string): string[] {
  const type = unwrapNullableType(columnType);
  if (type.startsWith('array')) {
    return ['equal', 'notequal', 'isnull', 'isnotnull', 'in', 'match'];
  }
  if (type.startsWith('date')) {
    return [
      'equal',
      'notequal',
      'isnull',
      'isnotnull',
      'greatthan',
      'greatequalthan',
      'lessthan',
      'lessequalthan',
      'between',
    ];
  }
  if (
    type.startsWith('int') ||
    type.startsWith('uint') ||
    type.startsWith('float') ||
    type.startsWith('decimal')
  ) {
    return [
      'equal',
      'notequal',
      'isnull',
      'isnotnull',
      'in',
      'greatthan',
      'greatequalthan',
      'lessthan',
      'lessequalthan',
      'between',
    ];
  }
  if (type.includes('string') || type === '') {
    return ['equal', 'notequal', 'isnull', 'isnotnull', 'in', 'match'];
  }
  return ['equal', 'notequal', 'isnull', 'isnotnull', 'in'];
}

export function inferDisplayType(columnType: string): string {
  const type = unwrapNullableType(columnType);
  if (type.startsWith('array')) {
    return 'array';
  }
  const scalar = unwrapType(type);
  if (scalar === 'json' || scalar === 'object') {
    return 'json';
  }
  return '';
}

export function inferSearchType(columnType: string): string {
  const type = unwrapType(columnType);
  if (type.startsWith('date')) {
    return 'datetime';
  }
  if (NUMBER_TYPE.test(type)) {
    return 'number';
  }
  return '';
}

export function isNonNullableTemporalType(columnType: string): boolean {
  const type = unwrapNullableType(columnType);
  return (
    type === 'date' ||
    type === 'date32' ||
    type === 'datetime' ||
    type.startsWith('datetime(') ||
    type.startsWith('datetime64(')
  );
}

export function isSupportedEngineExpression(engine: string): boolean {
  const raw = (engine || '').trim();
  if (!raw || raw.length > 512 || /[\u0000-\u001f\u007f]/.test(raw)) {
    return false;
  }
  if (raw.includes(';') || raw.includes('--') || raw.includes('/*') || raw.includes('*/')) {
    return false;
  }
  const base = raw.match(/^[A-Za-z][A-Za-z0-9_]*/)?.[0] ?? '';
  if (!base) {
    return false;
  }
  const rest = raw.slice(base.length).trim();
  if (!rest) {
    return true;
  }
  if (!rest.startsWith('(') || !rest.endsWith(')')) {
    return false;
  }
  let depth = 0;
  let quote = '';
  for (const char of rest) {
    if (quote) {
      if (char === quote) {
        quote = '';
      }
      continue;
    }
    if (char === "'" || char === '"') {
      quote = char;
    } else if (char === '(') {
      depth += 1;
    } else if (char === ')') {
      depth -= 1;
      if (depth < 0) {
        return false;
      }
    } else if (!/[A-Za-z0-9_.,\s]/.test(char)) {
      return false;
    }
  }
  return depth === 0 && !quote;
}

export function isSupportedColumnType(columnType: string): boolean {
  const raw = (columnType || '').trim();
  if (
    !raw ||
    raw.includes(';') ||
    raw.includes('--') ||
    raw.includes('/*') ||
    raw.includes('*/') ||
    /[\r\n]/.test(raw)
  ) {
    return false;
  }
  return supportedTypeExpression(raw);
}

function supportedTypeExpression(value: string): boolean {
  const normalized = value.replace(/\s+/g, '');
  const lower = normalized.toLowerCase();
  const open = lower.indexOf('(');
  const base = open < 0 ? lower : lower.slice(0, open);
  if (['nullable', 'lowcardinality', 'array'].includes(base)) {
    return normalized.endsWith(')') && supportedTypeExpression(normalized.slice(open + 1, -1));
  }
  if (
    [
      'datetime64',
      'fixedstring',
      'decimal',
      'decimal32',
      'decimal64',
      'decimal128',
      'decimal256',
      'enum8',
      'enum16',
    ].includes(base)
  ) {
    return lower.startsWith(`${base}(`) && normalized.endsWith(')');
  }
  if (base === 'datetime') {
    return open < 0 || (lower.startsWith('datetime(') && normalized.endsWith(')'));
  }
  if (['map', 'tuple', 'nested'].includes(base)) {
    return normalized.endsWith(')') && SAFE_TYPE_TOKEN.test(normalized);
  }
  return open < 0 && COLUMN_BASE_TYPES.has(base);
}
