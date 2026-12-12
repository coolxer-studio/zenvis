import type { MetaAttribute } from './types';

export interface GridColumn {
  key: keyof MetaAttribute | 'status' | 'actions';
  label: string;
  width: number;
  editable: boolean;
  align?: 'left' | 'center';
}

export function parseTabularText(text: string): string[][] {
  const normalized = text.replace(/\r\n/g, '\n').replace(/\r/g, '\n');
  const rows: string[][] = [[]];
  let cell = '';
  let quoted = false;
  for (let index = 0; index < normalized.length; index += 1) {
    const char = normalized[index];
    const next = normalized[index + 1];
    if (char === '"' && quoted && next === '"') {
      cell += '"';
      index += 1;
      continue;
    }
    if (char === '"') {
      quoted = !quoted;
      continue;
    }
    if (char === '\t' && !quoted) {
      rows[rows.length - 1].push(cell);
      cell = '';
      continue;
    }
    if (char === '\n' && !quoted) {
      rows[rows.length - 1].push(cell);
      rows.push([]);
      cell = '';
      continue;
    }
    cell += char;
  }
  rows[rows.length - 1].push(cell);
  return rows.filter((row, index) => row.length > 1 || row[0] !== '' || index === 0);
}

export function booleanCell(value: string, fallback: boolean): boolean {
  const normalized = value.trim().toLowerCase();
  if (['true', '1', 'yes', 'y', '是', '展示', '必填'].includes(normalized)) {
    return true;
  }
  if (['false', '0', 'no', 'n', '否', '不展示', '非必填'].includes(normalized)) {
    return false;
  }
  return fallback;
}

export function operatorCell(value: string): string[] {
  return value
    .split(/[,，;；|\n]+/)
    .map((item) => item.trim())
    .filter(Boolean);
}

export function coerceCellValue(
  attribute: MetaAttribute,
  column: keyof MetaAttribute,
  raw: string,
): MetaAttribute[keyof MetaAttribute] | undefined {
  switch (column) {
    case 'display_selected':
      return booleanCell(raw, attribute.display_selected ?? true);
    case 'required':
      return booleanCell(raw, attribute.required ?? false);
    case 'copyable':
      return booleanCell(raw, attribute.copyable ?? false);
    case 'must_candidate':
      return booleanCell(raw, attribute.must_candidate ?? false);
    case 'auto_complete':
      return booleanCell(raw, attribute.auto_complete ?? false);
    case 'operators':
      return operatorCell(raw);
    case 'id': {
      const value = Number(raw.trim());
      return Number.isInteger(value) && value >= 0 ? value : attribute.id;
    }
    default:
      return raw;
  }
}

export function displayCellValue(attribute: MetaAttribute, column: keyof MetaAttribute): string {
  const value = attribute[column];
  if (Array.isArray(value)) {
    return value.join(', ');
  }
  if (typeof value === 'boolean') {
    return value ? '是' : '否';
  }
  if (value && typeof value === 'object') {
    return JSON.stringify(value);
  }
  return value === undefined || value === null ? '' : String(value);
}

export function moveItem<T>(items: T[], from: number, to: number): T[] {
  if (from === to || from < 0 || to < 0 || from >= items.length || to >= items.length) {
    return items;
  }
  const copy = items.slice();
  const [item] = copy.splice(from, 1);
  copy.splice(to, 0, item);
  return copy;
}
