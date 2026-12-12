import { DEFAULT_OPERATOR_LABELS } from './constants';
import { defaultLabelForOperator, createOperator } from './defaults';
import {
  defaultOperatorsForType,
  inferDisplayType,
  inferSearchType,
} from './meta-types';
import { cloneDocument } from './json';
import type { MetaDocument, Repair } from './types';

type MutableRecord = Record<string, unknown> & { extra?: Record<string, unknown> };

function moveAlias(
  target: MutableRecord,
  from: string,
  to: string,
  path: string,
  repairs: Repair[],
) {
  const hasFrom = Object.prototype.hasOwnProperty.call(target, from);
  const extra = target.extra as MutableRecord | undefined;
  const hasExtra = extra ? Object.prototype.hasOwnProperty.call(extra, from) : false;
  if (!hasFrom && !hasExtra) {
    return;
  }
  const value = hasFrom ? target[from] : extra?.[from];
  if (!Object.prototype.hasOwnProperty.call(target, to)) {
    target[to] = value;
  }
  delete target[from];
  if (extra) {
    delete extra[from];
    if (!Object.keys(extra).length) {
      delete target.extra;
    }
  }
  repairs.push({ path: `${path}.${from}`, message: `将 ${from} 规范为 ${to}` });
}

export function normalizeDocument(source: MetaDocument): { doc: MetaDocument; repairs: Repair[] } {
  const doc = cloneDocument(source);
  const repairs: Repair[] = [];

  const root = doc as unknown as MutableRecord;
  moveAlias(root, 'entities', 'entity', '$', repairs);
  moveAlias(root, 'attributes', 'attribute', '$', repairs);
  moveAlias(root, 'operators', 'operator', '$', repairs);

  doc.entity.forEach((entity, index) => {
    const path = `$.entity[${index}]`;
    const item = entity as unknown as MutableRecord;
    moveAlias(item, 'tableName', 'table_name', path, repairs);
    moveAlias(item, 'dataSource', 'data_source', path, repairs);
    moveAlias(item, 'sortColumn', 'sort_column', path, repairs);
    moveAlias(item, 'autoCreate', 'auto_create', path, repairs);
    if (entity.data_source !== 'clickhouse') {
      entity.data_source = 'clickhouse';
      repairs.push({ path: `${path}.data_source`, message: '数据源固定为 clickhouse' });
    }
    if (entity.name && !entity.table_name) {
      entity.table_name = entity.name;
      repairs.push({ path: `${path}.table_name`, message: '按实体名补齐目标表' });
    }
    if (!entity.auto_create) {
      entity.auto_create = {
        engine: 'MergeTree()',
        order_by: [entity.sort_column || 'zenvis_insert_time'],
      };
      repairs.push({ path: `${path}.auto_create`, message: '补齐 MergeTree 自动建表定义' });
    } else {
      const autoCreate = entity.auto_create;
      const auto = autoCreate as unknown as MutableRecord;
      moveAlias(auto, 'orderBy', 'order_by', `${path}.auto_create`, repairs);
      moveAlias(auto, 'partitionBy', 'partition_by', `${path}.auto_create`, repairs);
      if (autoCreate.ttl) {
        moveAlias(autoCreate.ttl as unknown as MutableRecord, 'expireAfter', 'expire_after',
          `${path}.auto_create.ttl`, repairs);
      }
      if (!autoCreate.engine) {
        autoCreate.engine = 'MergeTree()';
        repairs.push({ path: `${path}.auto_create.engine`, message: '补齐 MergeTree 引擎' });
      }
      if (!Array.isArray(autoCreate.order_by) || autoCreate.order_by.length === 0) {
        autoCreate.order_by = [entity.sort_column || 'zenvis_insert_time'];
        repairs.push({ path: `${path}.auto_create.order_by`, message: '补齐排序键' });
      }
    }
  });

  doc.operator.forEach((operator, index) => {
    const path = `$.operator[${index}]`;
    const item = operator as unknown as MutableRecord;
    moveAlias(item, 'description', 'label', path, repairs);
    if (operator.name && !operator.label) {
      operator.label = defaultLabelForOperator(operator.name);
      repairs.push({ path: `${path}.label`, message: '补齐操作符展示名称' });
    }
  });

  doc.attribute.forEach((attribute, index) => {
    const path = `$.attribute[${index}]`;
    const item = attribute as unknown as MutableRecord;
    moveAlias(item, 'columnName', 'column_name', path, repairs);
    moveAlias(item, 'columnType', 'column_type', path, repairs);
    moveAlias(item, 'displaySelected', 'display_selected', path, repairs);
    moveAlias(item, 'displayName', 'display_name', path, repairs);
    moveAlias(item, 'displayType', 'display_type', path, repairs);
    moveAlias(item, 'operatorList', 'operators', path, repairs);
    moveAlias(item, 'mustCandidate', 'must_candidate', path, repairs);
    moveAlias(item, 'autoComplete', 'auto_complete', path, repairs);
    moveAlias(item, 'retrievalType', 'retrieval_type', path, repairs);
    moveAlias(item, 'searchType', 'search_type', path, repairs);
    moveAlias(item, 'linkTemplate', 'link_template', path, repairs);
    moveAlias(item, 'linkCondition', 'link_condition', path, repairs);
    if (attribute.name && !attribute.column_name) {
      attribute.column_name = attribute.name;
      repairs.push({ path: `${path}.column_name`, message: '物理列名默认使用逻辑名' });
    }
    if (attribute.display_selected === undefined) {
      attribute.display_selected = true;
      repairs.push({ path: `${path}.display_selected`, message: '字段默认展示' });
    }
    if (!Array.isArray(attribute.operators)) {
      attribute.operators = [];
    }
    if (attribute.operators.length === 0) {
      attribute.operators = defaultOperatorsForType(attribute.column_type);
      repairs.push({ path: `${path}.operators`, message: '按字段类型补齐默认检索操作符' });
    }
    if (!attribute.display_type) {
      const inferred = inferDisplayType(attribute.column_type);
      if (inferred) {
        attribute.display_type = inferred;
        repairs.push({ path: `${path}.display_type`, message: `推断展示类型为 ${inferred}` });
      }
    }
    if (!attribute.search_type) {
      const inferred = inferSearchType(attribute.column_type);
      if (inferred) {
        attribute.search_type = inferred;
        repairs.push({ path: `${path}.search_type`, message: `推断检索类型为 ${inferred}` });
      }
    }
  });

  const declared = new Set(doc.operator.map((operator) => operator.name));
  doc.attribute.forEach((attribute) => {
    for (const name of attribute.operators) {
      if (!declared.has(name)) {
        doc.operator.push(createOperator(name, DEFAULT_OPERATOR_LABELS[name]));
        declared.add(name);
        repairs.push({ path: '$.operator', message: `补齐被字段引用的操作符 ${name}` });
      }
    }
  });

  return { doc, repairs };
}
