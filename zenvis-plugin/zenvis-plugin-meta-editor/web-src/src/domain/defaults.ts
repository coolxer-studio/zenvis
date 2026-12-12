import { DEFAULT_OPERATOR_LABELS } from './constants';
import { snakeCase } from './identifiers';
import { defaultOperatorsForType, inferDisplayType, inferSearchType } from './meta-types';
import type { MetaAttribute, MetaDocument, MetaEntity, MetaOperator } from './types';

export function createOperator(name = 'equal', label?: string): MetaOperator {
  return {
    name,
    label: label ?? DEFAULT_OPERATOR_LABELS[name] ?? name,
  };
}

export function createEntity(name: string, label: string): MetaEntity {
  return {
    name,
    label,
    description: `${label}的元数据定义。`,
    table_name: name,
    data_source: 'clickhouse',
    auto_create: {
      engine: 'MergeTree()',
      order_by: ['zenvis_insert_time'],
    },
  };
}

export function createAttribute(
  entity: string,
  name: string,
  columnType = 'String',
  label = name,
): MetaAttribute {
  const displayType = inferDisplayType(columnType);
  const searchType = inferSearchType(columnType);
  return {
    entity,
    name,
    label,
    description: label,
    column_name: name,
    column_type: columnType,
    operators: defaultOperatorsForType(columnType),
    display_selected: true,
    must_candidate: false,
    auto_complete: false,
    copyable: false,
    required: false,
    ...(displayType ? { display_type: displayType } : {}),
    ...(searchType ? { search_type: searchType } : {}),
  };
}

export function createDocument(): MetaDocument {
  const entity = createEntity('new_entity', '新实体');
  return {
    entity: [entity],
    attribute: [],
    operator: [createOperator('equal'), createOperator('notequal'), createOperator('in')],
  };
}

export function uniqueEntityName(doc: MetaDocument, preferred = 'new_entity'): string {
  const names = new Set(doc.entity.map((entity) => entity.name));
  const base = snakeCase(preferred) || 'new_entity';
  if (!names.has(base)) {
    return base;
  }
  let index = 2;
  while (names.has(`${base}_${index}`)) {
    index += 1;
  }
  return `${base}_${index}`;
}

export function uniqueAttributeName(
  doc: MetaDocument,
  entityName: string,
  preferred = 'new_field',
): string {
  const names = new Set(
    doc.attribute.filter((attribute) => attribute.entity === entityName).map((attribute) => attribute.name),
  );
  const base = snakeCase(preferred) || 'new_field';
  if (!names.has(base)) {
    return base;
  }
  let index = 2;
  while (names.has(`${base}_${index}`)) {
    index += 1;
  }
  return `${base}_${index}`;
}

export function defaultLabelForOperator(name: string): string {
  return DEFAULT_OPERATOR_LABELS[name] ?? name;
}
