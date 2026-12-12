import type {
  ExtraFields,
  JsonParseFailure,
  JsonValue,
  MetaAttribute,
  MetaAutoCreate,
  MetaDocument,
  MetaEntity,
  MetaLinkCondition,
  MetaOperator,
  MetaTtl,
} from './types';

const ROOT_KEYS = new Set(['entity', 'attribute', 'operator']);
const ENTITY_KEYS = new Set([
  'id',
  'name',
  'label',
  'description',
  'table_name',
  'data_source',
  'sort_column',
  'auto_create',
]);
const AUTO_CREATE_KEYS = new Set(['engine', 'order_by', 'partition_by', 'ttl']);
const TTL_KEYS = new Set(['column', 'expire_after', 'unit']);
const ATTRIBUTE_KEYS = new Set([
  'id',
  'entity',
  'name',
  'label',
  'description',
  'column_name',
  'column_type',
  'operators',
  'display_selected',
  'must_candidate',
  'auto_complete',
  'copyable',
  'required',
  'mapping',
  'enums',
  'display_type',
  'display_name',
  'search_type',
  'retrieval_type',
  'link_template',
  'link_condition',
]);
const LINK_CONDITION_KEYS = new Set(['field', 'operator', 'value']);
const OPERATOR_KEYS = new Set(['id', 'name', 'label']);

function isObject(value: unknown): value is Record<string, unknown> {
  return value !== null && typeof value === 'object' && !Array.isArray(value);
}

function cloneJson<T>(value: T): T {
  return value === undefined ? value : (JSON.parse(JSON.stringify(value)) as T);
}

function stringValue(value: unknown): string {
  return typeof value === 'string' ? value : '';
}

function booleanValue(value: unknown): boolean | undefined {
  return typeof value === 'boolean' ? value : undefined;
}

function numberValue(value: unknown): number | undefined {
  return typeof value === 'number' && Number.isInteger(value) ? value : undefined;
}

function stringArray(value: unknown): string[] {
  return Array.isArray(value) ? value.filter((item): item is string => typeof item === 'string') : [];
}

function collectExtras(value: Record<string, unknown>, known: Set<string>): ExtraFields | undefined {
  const extra: ExtraFields = {};
  for (const [key, item] of Object.entries(value)) {
    if (!known.has(key)) {
      extra[key] = cloneJson(item as JsonValue);
    }
  }
  return Object.keys(extra).length ? extra : undefined;
}

function parseTtl(value: unknown): MetaTtl | undefined {
  if (!isObject(value)) {
    return undefined;
  }
  return {
    column: stringValue(value.column),
    expire_after: numberValue(value.expire_after) ?? 0,
    unit: stringValue(value.unit),
    extra: collectExtras(value, TTL_KEYS),
  };
}

function parseAutoCreate(value: unknown): MetaAutoCreate | undefined {
  if (!isObject(value)) {
    return undefined;
  }
  return {
    engine: stringValue(value.engine),
    order_by: stringArray(value.order_by),
    ...(typeof value.partition_by === 'string' ? { partition_by: value.partition_by } : {}),
    ...(isObject(value.ttl) ? { ttl: parseTtl(value.ttl) } : {}),
    extra: collectExtras(value, AUTO_CREATE_KEYS),
  };
}

function parseEntity(value: unknown): MetaEntity {
  if (!isObject(value)) {
    return {
      name: '',
      label: '',
      description: '',
      table_name: '',
      data_source: 'clickhouse',
    };
  }
  return {
    ...(numberValue(value.id) !== undefined ? { id: numberValue(value.id) } : {}),
    name: stringValue(value.name),
    label: stringValue(value.label),
    description: stringValue(value.description),
    table_name: stringValue(value.table_name ?? value.tableName),
    data_source: stringValue(value.data_source ?? value.dataSource),
    ...(typeof value.sort_column === 'string'
      ? { sort_column: value.sort_column }
      : typeof value.sortColumn === 'string'
        ? { sort_column: value.sortColumn }
        : {}),
    ...(isObject(value.auto_create ?? value.autoCreate)
      ? { auto_create: parseAutoCreate(value.auto_create ?? value.autoCreate) }
      : {}),
    extra: collectExtras(value, ENTITY_KEYS),
  };
}

function parseLinkCondition(value: unknown): MetaLinkCondition | undefined {
  if (!isObject(value)) {
    return undefined;
  }
  return {
    field: stringValue(value.field),
    operator: stringValue(value.operator),
    ...(typeof value.value === 'string' ? { value: value.value } : {}),
    extra: collectExtras(value, LINK_CONDITION_KEYS),
  };
}

function parseAttribute(value: unknown): MetaAttribute {
  if (!isObject(value)) {
    return {
      entity: '',
      name: '',
      label: '',
      description: '',
      column_name: '',
      column_type: 'String',
      operators: [],
    };
  }
  const mapping = isObject(value.mapping) ? cloneJson(value.mapping as Record<string, JsonValue>) : undefined;
  return {
    ...(numberValue(value.id) !== undefined ? { id: numberValue(value.id) } : {}),
    entity: stringValue(value.entity),
    name: stringValue(value.name),
    label: stringValue(value.label),
    description: stringValue(value.description),
    column_name: stringValue(value.column_name ?? value.columnName),
    column_type: stringValue(value.column_type ?? value.columnType),
    operators: stringArray(value.operators),
    ...(booleanValue(value.display_selected ?? value.displaySelected) !== undefined
      ? { display_selected: booleanValue(value.display_selected ?? value.displaySelected) }
      : {}),
    ...(booleanValue(value.must_candidate ?? value.mustCandidate) !== undefined
      ? { must_candidate: booleanValue(value.must_candidate ?? value.mustCandidate) }
      : {}),
    ...(booleanValue(value.auto_complete ?? value.autoComplete) !== undefined
      ? { auto_complete: booleanValue(value.auto_complete ?? value.autoComplete) }
      : {}),
    ...(booleanValue(value.copyable) !== undefined ? { copyable: booleanValue(value.copyable) } : {}),
    ...(booleanValue(value.required) !== undefined ? { required: booleanValue(value.required) } : {}),
    ...(mapping ? { mapping } : {}),
    ...(Array.isArray(value.enums) ? { enums: stringArray(value.enums) } : {}),
    ...(typeof value.display_type === 'string' ? { display_type: value.display_type } : {}),
    ...(typeof value.display_name === 'string' ? { display_name: value.display_name } : {}),
    ...(typeof value.search_type === 'string' ? { search_type: value.search_type } : {}),
    ...(typeof value.retrieval_type === 'string' ? { retrieval_type: value.retrieval_type } : {}),
    ...(typeof value.link_template === 'string' ? { link_template: value.link_template } : {}),
    ...(isObject(value.link_condition ?? value.linkCondition)
      ? { link_condition: parseLinkCondition(value.link_condition ?? value.linkCondition) }
      : {}),
    extra: collectExtras(value, ATTRIBUTE_KEYS),
  };
}

function parseOperator(value: unknown): MetaOperator {
  if (!isObject(value)) {
    return { name: '', label: '' };
  }
  return {
    ...(numberValue(value.id) !== undefined ? { id: numberValue(value.id) } : {}),
    name: stringValue(value.name),
    label: stringValue(value.label),
    extra: collectExtras(value, OPERATOR_KEYS),
  };
}

function locateFailure(text: string, error: unknown): JsonParseFailure {
  const raw = error instanceof Error ? error.message : String(error);
  const positionMatch = raw.match(/position\s+(\d+)/i);
  let position = positionMatch ? Number(positionMatch[1]) : undefined;
  if (position === undefined) {
    const tokenMatch = raw.match(/Unexpected token '(.+?)'/);
    if (tokenMatch) {
      const tokenIndex = text.lastIndexOf(tokenMatch[1]);
      if (tokenIndex >= 0) {
        position = tokenIndex;
      }
    }
  }
  if (position === undefined && /end of (?:json )?input/i.test(raw)) {
    position = text.length;
  }
  if (position === undefined) {
    const lineMatch = raw.match(/line\s+(\d+)\s+column\s+(\d+)/i);
    if (lineMatch) {
      const line = Number(lineMatch[1]);
      const column = Number(lineMatch[2]);
      const lines = text.split(/\r?\n/);
      position = lines.slice(0, Math.max(0, line - 1)).reduce((sum, item) => sum + item.length + 1, 0);
      position += Math.max(0, column - 1);
    }
  }
  const safePosition = Math.max(0, Math.min(position ?? 0, text.length));
  const before = text.slice(0, safePosition);
  const lines = before.split(/\r?\n/);
  return {
    message: raw,
    ...(position !== undefined ? { position: safePosition } : {}),
    line: lines.length,
    column: (lines[lines.length - 1]?.length ?? 0) + 1,
  };
}

export class MetaJsonError extends Error {
  failure: JsonParseFailure;

  constructor(failure: JsonParseFailure) {
    super(`第 ${failure.line} 行第 ${failure.column} 列：${failure.message}`);
    this.failure = failure;
  }
}

export function parseMetaText(text: string): MetaDocument {
  let parsed: unknown;
  try {
    parsed = JSON.parse(text);
  } catch (error) {
    throw new MetaJsonError(locateFailure(text, error));
  }
  if (!isObject(parsed)) {
    throw new MetaJsonError({
      message: 'Meta 配置顶层必须是 JSON 对象',
      line: 1,
      column: 1,
    });
  }
  return {
    entity: Array.isArray(parsed.entity) ? parsed.entity.map(parseEntity) : [],
    attribute: Array.isArray(parsed.attribute) ? parsed.attribute.map(parseAttribute) : [],
    operator: Array.isArray(parsed.operator) ? parsed.operator.map(parseOperator) : [],
    extra: collectExtras(parsed, ROOT_KEYS),
  };
}

export function emptyDocument(): MetaDocument {
  return { entity: [], attribute: [], operator: [] };
}

function assignKnown(target: Record<string, unknown>, source: Record<string, unknown>, keys: string[]) {
  for (const key of keys) {
    if (source[key] !== undefined) {
      target[key] = source[key];
    }
  }
  for (const [key, value] of Object.entries(source.extra ?? {})) {
    target[key] = cloneJson(value);
  }
}

function serializeTtl(ttl: MetaTtl): Record<string, unknown> {
  const result: Record<string, unknown> = {};
  assignKnown(result, ttl as unknown as Record<string, unknown>, ['column', 'expire_after', 'unit']);
  return result;
}

function serializeAutoCreate(autoCreate: MetaAutoCreate): Record<string, unknown> {
  const result: Record<string, unknown> = {};
  assignKnown(result, autoCreate as unknown as Record<string, unknown>, ['engine', 'order_by', 'partition_by']);
  if (autoCreate.ttl) {
    result.ttl = serializeTtl(autoCreate.ttl);
  }
  return result;
}

function serializeEntity(entity: MetaEntity): Record<string, unknown> {
  const result: Record<string, unknown> = {};
  assignKnown(result, entity as unknown as Record<string, unknown>, [
    'id',
    'name',
    'label',
    'description',
    'table_name',
    'data_source',
    'sort_column',
  ]);
  if (entity.auto_create) {
    result.auto_create = serializeAutoCreate(entity.auto_create);
  }
  return result;
}

function serializeLinkCondition(condition: MetaLinkCondition): Record<string, unknown> {
  const result: Record<string, unknown> = {};
  assignKnown(result, condition as unknown as Record<string, unknown>, ['field', 'operator', 'value']);
  return result;
}

function serializeAttribute(attribute: MetaAttribute): Record<string, unknown> {
  const result: Record<string, unknown> = {};
  assignKnown(result, attribute as unknown as Record<string, unknown>, [
    'id',
    'entity',
    'name',
    'label',
    'description',
    'column_name',
    'column_type',
    'operators',
    'display_selected',
    'must_candidate',
    'auto_complete',
    'copyable',
    'required',
    'mapping',
    'enums',
    'display_type',
    'display_name',
    'search_type',
    'retrieval_type',
    'link_template',
  ]);
  if (attribute.link_condition) {
    result.link_condition = serializeLinkCondition(attribute.link_condition);
  }
  return result;
}

function serializeOperator(operator: MetaOperator): Record<string, unknown> {
  const result: Record<string, unknown> = {};
  assignKnown(result, operator as unknown as Record<string, unknown>, ['id', 'name', 'label']);
  return result;
}

export function serializeMeta(doc: MetaDocument): string {
  const result: Record<string, unknown> = {
    entity: doc.entity.map(serializeEntity),
    attribute: doc.attribute.map(serializeAttribute),
    operator: doc.operator.map(serializeOperator),
  };
  for (const [key, value] of Object.entries(doc.extra ?? {})) {
    result[key] = cloneJson(value);
  }
  return `${JSON.stringify(result, null, 2)}\n`;
}

export function cloneDocument<T>(doc: T): T {
  return cloneJson(doc);
}

export function prettyPrint(text: string): string {
  return `${JSON.stringify(JSON.parse(text), null, 2)}\n`;
}
