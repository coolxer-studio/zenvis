import type { ErrorObject } from 'ajv';
import validateSchemaModule from './meta-schema-validator.js';
import {
  DEFAULT_OPERATORS,
  LINK_CONDITION_OPERATORS,
  LINK_CONDITION_VALUELESS,
  RESERVED_ATTRIBUTES,
  SEARCH_TYPES,
} from './constants';
import { isIdentifier, isPhysicalIdentifier, tableIdentity } from './identifiers';
import {
  defaultOperatorsForType,
  isNonNullableTemporalType,
  isSupportedColumnType,
  isSupportedEngineExpression,
} from './meta-types';
import type {
  Diagnostic,
  DiagnosticColumn,
  DiagnosticFocus,
  ExtraFields,
  MetaAttribute,
  MetaAutoCreate,
  MetaDocument,
  MetaEntity,
  MetaLinkCondition,
  MetaTtl,
} from './types';

const validateSchema = validateSchemaModule;

interface ValidationFile {
  id: string;
  fileName: string;
  doc: MetaDocument;
}

const COLUMN_FOCUS = new Set<DiagnosticColumn>([
  'name',
  'column_name',
  'label',
  'column_type',
  'display_selected',
  'required',
  'copyable',
  'search_type',
  'operators',
  'description',
  'entity',
]);

function pathToFocus(path: string, doc: MetaDocument): DiagnosticFocus | undefined {
  const attributeMatch = path.match(/^\$\.attribute\[(\d+)\]/);
  if (attributeMatch) {
    const attributeIndex = Number(attributeMatch[1]);
    const attribute = doc.attribute[attributeIndex];
    const key = path.split('.').pop()?.replace(/\[\d+]$/, '') ?? '';
    return {
      entityName: attribute?.entity,
      attributeIndex,
      column: COLUMN_FOCUS.has(key as DiagnosticColumn) ? (key as DiagnosticColumn) : undefined,
    };
  }
  const entityMatch = path.match(/^\$\.entity\[(\d+)\]/);
  if (entityMatch) {
    return { entityName: doc.entity[Number(entityMatch[1])]?.name };
  }
  const operatorMatch = path.match(/^\$\.operator\[(\d+)\]/);
  if (operatorMatch) {
    return { operatorIndex: Number(operatorMatch[1]) };
  }
  return undefined;
}

function fromAjvError(
  file: ValidationFile,
  error: ErrorObject,
  index: number,
): Diagnostic {
  const path = error.instancePath ? `$${error.instancePath.replace(/\//g, '.')}` : '$';
  const missing =
    error.keyword === 'required'
      ? String((error.params as { missingProperty?: string }).missingProperty ?? '')
      : '';
  const fullPath = missing ? `${path}.${missing}` : path;
  const hint =
    error.keyword === 'additionalProperties'
      ? '删除该字段或改用平台支持的 snake_case 字段名。'
      : error.keyword === 'required'
        ? '补齐 Schema 要求的必填字段。'
        : '按当前 Meta 契约修正字段类型、格式或取值。';
  return {
    id: `${file.id}:schema:${index}:${fullPath}`,
    code: `META_SCHEMA_${error.keyword.toUpperCase()}`,
    severity: 'error',
    path: fullPath,
    message:
      error.keyword === 'additionalProperties'
        ? `未识别字段：${String((error.params as { additionalProperty?: string }).additionalProperty ?? '')}`
        : error.message || '不符合 Meta Schema',
    hint,
    fileId: file.id,
    fileName: file.fileName,
    focus: pathToFocus(fullPath, file.doc),
  };
}

function expandExtra<T extends { extra?: ExtraFields }>(value: T): Record<string, unknown> {
  const { extra, ...rest } = value as unknown as Record<string, unknown>;
  return {
    ...rest,
    ...(extra && typeof extra === 'object' ? extra : {}),
  };
}

function schemaTtl(ttl: MetaTtl): Record<string, unknown> {
  return expandExtra(ttl);
}

function schemaAutoCreate(autoCreate: MetaAutoCreate): Record<string, unknown> {
  const result = expandExtra(autoCreate);
  if (autoCreate.ttl) {
    result.ttl = schemaTtl(autoCreate.ttl);
  }
  return result;
}

function schemaEntity(entity: MetaEntity): Record<string, unknown> {
  const result = expandExtra(entity);
  if (entity.auto_create) {
    result.auto_create = schemaAutoCreate(entity.auto_create);
  }
  return result;
}

function schemaLinkCondition(condition: MetaLinkCondition): Record<string, unknown> {
  return expandExtra(condition);
}

function schemaAttribute(attribute: MetaAttribute): Record<string, unknown> {
  const result = expandExtra(attribute);
  if (attribute.link_condition) {
    result.link_condition = schemaLinkCondition(attribute.link_condition);
  }
  return result;
}

function add(
  target: Diagnostic[],
  file: ValidationFile,
  code: string,
  severity: Diagnostic['severity'],
  path: string,
  message: string,
  hint?: string,
  focus?: DiagnosticFocus,
) {
  target.push({
    id: `${file.id}:${code}:${path}:${message}`,
    code,
    severity,
    path,
    message,
    hint,
    fileId: file.id,
    fileName: file.fileName,
    focus: focus ?? pathToFocus(path, file.doc),
  });
}

function hasText(value: unknown): value is string {
  return typeof value === 'string' && value.trim().length > 0;
}

function validateEntitySemantics(file: ValidationFile, diagnostics: Diagnostic[]) {
  const { doc } = file;
  const entityNames = new Set<string>();
  const entityIds = new Set<number>();
  const tableNames = new Set<string>();
  const attributesByEntity = new Map<string, MetaAttribute[]>();
  for (const attribute of doc.attribute) {
    const list = attributesByEntity.get(attribute.entity) ?? [];
    list.push(attribute);
    attributesByEntity.set(attribute.entity, list);
  }

  doc.entity.forEach((entity, index) => {
    const path = `$.entity[${index}]`;
    if (hasText(entity.name)) {
      if (!isIdentifier(entity.name)) {
        add(diagnostics, file, 'META_ENTITY_NAME_INVALID', 'error', `${path}.name`,
          `实体名不合法：${entity.name}`, '使用字母或下划线开头的 snake_case。', { entityName: entity.name });
      }
      if (entityNames.has(entity.name)) {
        add(diagnostics, file, 'META_DUPLICATE_ENTITY', 'error', `${path}.name`,
          `重复实体：${entity.name}`, '每个实体只定义一次。', { entityName: entity.name });
      }
      entityNames.add(entity.name);
    }
    if (hasText(entity.table_name)) {
      const identity = tableIdentity(entity.table_name);
      if (!isPhysicalIdentifier(entity.table_name)) {
        add(diagnostics, file, 'META_TABLE_NAME_INVALID', 'error', `${path}.table_name`,
          `目标表名不合法：${entity.table_name}`,
          '使用 snake_case_table，或使用 db.snake_case_table；省略数据库时默认 zenvis。',
          { entityName: entity.name });
      }
      if (tableNames.has(identity)) {
        add(diagnostics, file, 'META_DUPLICATE_TABLE', 'error', `${path}.table_name`,
          `重复目标表：${entity.table_name}`, '不同实体不能共用同一目标表。', { entityName: entity.name });
      }
      tableNames.add(identity);
    }
    if (entity.id !== undefined) {
      if (!Number.isInteger(entity.id) || entity.id < 0) {
        add(diagnostics, file, 'META_ID_INVALID', 'error', `${path}.id`,
          'id 必须是非负整数。', '省略 id 或使用非负整数。', { entityName: entity.name });
      } else if (entity.id > 0) {
        if (entityIds.has(entity.id)) {
          add(diagnostics, file, 'META_DUPLICATE_ENTITY_ID', 'error', `${path}.id`,
            `重复实体 ID：${entity.id}`, '为非零实体 ID 使用唯一值，或省略 id。', { entityName: entity.name });
        }
        entityIds.add(entity.id);
      }
    }
    if (entity.data_source && entity.data_source.toLowerCase() !== 'clickhouse') {
      add(diagnostics, file, 'META_DATA_SOURCE_INVALID', 'error', `${path}.data_source`,
        '平台 Meta 数据源固定为 clickhouse。', '改为 clickhouse。', { entityName: entity.name });
    }
    validateEntityAutoCreate(file, entity, index, attributesByEntity.get(entity.name) ?? [], diagnostics);
  });
}

function validateEntityAutoCreate(
  file: ValidationFile,
  entity: MetaEntity,
  entityIndex: number,
  attributes: MetaAttribute[],
  diagnostics: Diagnostic[],
) {
  const path = `$.entity[${entityIndex}].auto_create`;
  const autoCreate = entity.auto_create;
  if (!autoCreate) {
    add(diagnostics, file, 'META_AUTO_CREATE_MISSING', 'warning', path,
      '缺少 auto_create，平台可自动补齐。', '添加 MergeTree 与 order_by。', { entityName: entity.name });
  } else {
    if (autoCreate.engine && !isSupportedEngineExpression(autoCreate.engine)) {
      add(diagnostics, file, 'META_ENGINE_UNSUPPORTED', 'error', `${path}.engine`,
        `ClickHouse 引擎表达式不合法：${autoCreate.engine}`,
        '使用安全、括号平衡的引擎表达式，例如 MergeTree() 或 ReplacingMergeTree(updated_at)。',
        { entityName: entity.name });
    }
    if (!autoCreate.order_by.length) {
      add(diagnostics, file, 'META_ORDER_BY_REQUIRED', 'error', `${path}.order_by`,
        'auto_create.order_by 至少需要一个字段。',
        '优先使用业务时间或低基数业务字段。', { entityName: entity.name });
    }
    for (const column of autoCreate.order_by) {
      if (!isPhysicalIdentifier(column)) {
        add(diagnostics, file, 'META_ORDER_BY_INVALID', 'error', `${path}.order_by`,
          `排序键不合法：${column}`, '使用字段物理列名。', { entityName: entity.name });
      }
      if (column === 'zenvis_id') {
        add(diagnostics, file, 'META_ORDER_BY_HIGH_CARDINALITY', 'error', `${path}.order_by`,
          '禁止使用高基数 zenvis_id 作为排序键。', '改用业务时间或低基数业务字段。', { entityName: entity.name });
      }
    }
    if (autoCreate.ttl) {
      const ttl = autoCreate.ttl;
      if (!hasText(ttl.column)) {
        add(diagnostics, file, 'META_TTL_COLUMN_REQUIRED', 'error', `${path}.ttl.column`,
          'TTL 列不能为空。', '引用当前实体中的非 Nullable 时间字段。', { entityName: entity.name });
      } else {
        const attribute = attributes.find((item) => item.column_name === ttl.column);
        if (!attribute) {
          add(diagnostics, file, 'META_TTL_COLUMN_MISSING', 'error', `${path}.ttl.column`,
            `TTL 列不存在：${ttl.column}`, '引用当前实体中的字段物理列名。', { entityName: entity.name });
        } else if (!isNonNullableTemporalType(attribute.column_type)) {
          add(diagnostics, file, 'META_TTL_COLUMN_TYPE_INVALID', 'error', `${path}.ttl.column`,
            `TTL 列必须是非 Nullable 的 Date/DateTime 类型：${ttl.column}`,
            '改用 DateTime64(3) 等非 Nullable 时间字段。', { entityName: entity.name });
        }
      }
      if (!Number.isInteger(ttl.expire_after) || ttl.expire_after <= 0) {
        add(diagnostics, file, 'META_TTL_EXPIRE_INVALID', 'error', `${path}.ttl.expire_after`,
          'TTL expire_after 必须是大于 0 的整数。', '填写正整数有效期。', { entityName: entity.name });
      }
      if (!['HOUR', 'DAY', 'WEEK', 'MONTH', 'YEAR'].includes(ttl.unit)) {
        add(diagnostics, file, 'META_TTL_UNIT_INVALID', 'error', `${path}.ttl.unit`,
          `TTL unit 不支持：${ttl.unit}`, '使用 HOUR、DAY、WEEK、MONTH 或 YEAR。', { entityName: entity.name });
      }
    }
  }

  const attributesByColumn = new Map(attributes.map((attribute) => [attribute.column_name, attribute]));
  if (entity.sort_column) {
    if (!isPhysicalIdentifier(entity.sort_column)) {
      add(diagnostics, file, 'META_SORT_COLUMN_INVALID', 'error', `$.entity[${entityIndex}].sort_column`,
        `默认排序字段不合法：${entity.sort_column}`, '使用当前实体的字段物理列名。', { entityName: entity.name });
    } else if (!attributesByColumn.has(entity.sort_column)) {
      add(diagnostics, file, 'META_SORT_COLUMN_MISSING', 'error', `$.entity[${entityIndex}].sort_column`,
        `默认排序字段不存在：${entity.sort_column}`, '选择当前实体中的字段物理列名。', { entityName: entity.name });
    }
  }
}

function validateAttributeSemantics(file: ValidationFile, diagnostics: Diagnostic[]) {
  const { doc } = file;
  const entities = new Set(doc.entity.map((entity) => entity.name));
  const operators = new Set(doc.operator.map((operator) => operator.name));
  const attributeKeys = new Set<string>();
  const attributeIds = new Set<number>();
  const attributeNamesByEntity = new Map<string, Set<string>>();
  const missingDefaultOperators = new Set<string>();

  for (const attribute of doc.attribute) {
    if (!attribute.entity || !attribute.name) {
      continue;
    }
    const names = attributeNamesByEntity.get(attribute.entity) ?? new Set<string>();
    names.add(attribute.name);
    attributeNamesByEntity.set(attribute.entity, names);
  }

  doc.attribute.forEach((attribute, index) => {
    const path = `$.attribute[${index}]`;
    const focus = { entityName: attribute.entity, attributeIndex: index };
    if (attribute.entity && !entities.has(attribute.entity)) {
      add(diagnostics, file, 'META_UNKNOWN_ENTITY', 'error', `${path}.entity`,
        `字段引用了不存在的实体：${attribute.entity}`, '先在同文件 entity 数组中定义该实体。', focus);
    }
    if (attribute.name) {
      if (!isIdentifier(attribute.name)) {
        add(diagnostics, file, 'META_ATTRIBUTE_NAME_INVALID', 'error', `${path}.name`,
          `字段逻辑名不合法：${attribute.name}`, '使用 snake_case。', { ...focus, column: 'name' });
      }
      const key = `${attribute.entity}.${attribute.name}`;
      if (attributeKeys.has(key)) {
        add(diagnostics, file, 'META_DUPLICATE_ATTRIBUTE', 'error', `${path}.name`,
          `实体 ${attribute.entity} 存在重复字段：${attribute.name}`, '同一实体内字段逻辑名必须唯一。',
          { ...focus, column: 'name' });
      }
      attributeKeys.add(key);
    }
    if (attribute.column_name && !isPhysicalIdentifier(attribute.column_name)) {
      add(diagnostics, file, 'META_COLUMN_NAME_INVALID', 'error', `${path}.column_name`,
        `字段物理列名不合法：${attribute.column_name}`, '使用 snake_case 物理列名。',
        { ...focus, column: 'column_name' });
    }
    if (RESERVED_ATTRIBUTES.has(attribute.name) || RESERVED_ATTRIBUTES.has(attribute.column_name)) {
      add(diagnostics, file, 'META_RESERVED_ATTRIBUTE', 'error', path,
        `不得重复定义平台保留字段：${RESERVED_ATTRIBUTES.has(attribute.name) ? attribute.name : attribute.column_name}`,
        '删除 zenvis_id 与 zenvis_insert_time，平台会自动注入。', focus);
    }
    if (attribute.id !== undefined) {
      if (!Number.isInteger(attribute.id) || attribute.id < 0) {
        add(diagnostics, file, 'META_ATTRIBUTE_ID_INVALID', 'error', `${path}.id`,
          '字段 id 必须是非负整数。', '省略 id 或使用非负整数。', { ...focus, column: 'name' });
      } else if (attribute.id > 0) {
        if (attributeIds.has(attribute.id)) {
          add(diagnostics, file, 'META_DUPLICATE_ATTRIBUTE_ID', 'error', `${path}.id`,
            `重复字段 ID：${attribute.id}`, '为非零字段 ID 使用唯一值，或省略 id。', focus);
        }
        attributeIds.add(attribute.id);
      }
    }
    if (attribute.column_type && !isSupportedColumnType(attribute.column_type)) {
      add(diagnostics, file, 'META_COLUMN_TYPE_INVALID', 'error', `${path}.column_type`,
        `不支持的 ClickHouse 字段类型：${attribute.column_type}`,
        '使用平台支持的类型，例如 String、UInt64、DateTime64(3)、Array(String)。',
        { ...focus, column: 'column_type' });
    }
    if (attribute.search_type && !SEARCH_TYPES.includes(attribute.search_type)) {
      add(diagnostics, file, 'META_SEARCH_TYPE_INVALID', 'error', `${path}.search_type`,
        `不支持的 search_type：${attribute.search_type}`, '使用 string、date、datetime 或 number。',
        { ...focus, column: 'search_type' });
    }
    if (attribute.link_condition && !hasText(attribute.link_template)) {
      add(diagnostics, file, 'META_LINK_TEMPLATE_REQUIRED', 'error', `${path}.link_condition`,
        'link_condition 必须与 link_template 配合使用。', '补齐 link_template 或删除 link_condition。', focus);
    }
    if (attribute.link_template) {
      validateLinkTemplate(file, attribute, index, attributeNamesByEntity, diagnostics);
    }
    if (attribute.link_condition) {
      validateLinkCondition(file, attribute, index, attributeNamesByEntity, diagnostics);
    }
    if (attribute.operators.length === 0) {
      add(diagnostics, file, 'META_OPERATORS_REQUIRED', 'error', `${path}.operators`,
        '字段 operators 至少需要一个操作符。', '从当前类型建议或文件操作符中选择。',
        { ...focus, column: 'operators' });
    }
    const seen = new Set<string>();
    attribute.operators.forEach((name) => {
      if (seen.has(name)) {
        add(diagnostics, file, 'META_DUPLICATE_ATTRIBUTE_OPERATOR', 'error', `${path}.operators`,
          `字段重复配置操作符：${name}`, '每个操作符只保留一次。', { ...focus, column: 'operators' });
      }
      seen.add(name);
      if (!operators.has(name) && !DEFAULT_OPERATORS.includes(name)) {
        add(diagnostics, file, 'META_UNKNOWN_OPERATOR', 'error', `${path}.operators`,
          `引用了未定义的操作符：${name}`, '在顶层 operator 数组中定义该操作符，或改用平台默认操作符。',
          { ...focus, column: 'operators' });
      } else if (!operators.has(name)) {
        missingDefaultOperators.add(name);
      }
    });
    if (attribute.display_selected === undefined) {
      add(diagnostics, file, 'META_DISPLAY_SELECTED_MISSING', 'warning', `${path}.display_selected`,
        '未声明 display_selected，平台会按默认展示处理。', '显式设置是否默认展示。',
        { ...focus, column: 'display_selected' });
    }
    const suggested = defaultOperatorsForType(attribute.column_type);
    if (attribute.operators.length === 0 && suggested.length) {
      add(diagnostics, file, 'META_OPERATORS_SUGGESTION', 'info', `${path}.operators`,
        `当前类型可考虑：${suggested.join('、')}`, '可点击“应用安全修复”补齐。',
        { ...focus, column: 'operators' });
    }
  });

  if (missingDefaultOperators.size) {
    add(diagnostics, file, 'META_DEFAULT_OPERATORS_UNDECLARED', 'warning', '$.operator',
      `以下平台默认操作符未在顶层 operator 中声明：${[...missingDefaultOperators].join('、')}`,
      '可点击“应用安全修复”补齐，不影响校验通过。');
  }
}

function validateLinkTemplate(
  file: ValidationFile,
  attribute: MetaAttribute,
  index: number,
  namesByEntity: Map<string, Set<string>>,
  diagnostics: Diagnostic[],
) {
  const path = `$.attribute[${index}].link_template`;
  const template = attribute.link_template ?? '';
  const focus = { entityName: attribute.entity, attributeIndex: index, column: 'description' as const };
  if (/[\u0000-\u001f\u007f]/.test(template)) {
    add(diagnostics, file, 'META_LINK_TEMPLATE_INVALID', 'error', path,
      'link_template 不能包含控制字符。', '使用单行相对地址或 http/https 地址。', focus);
    return;
  }
  if (/^[A-Za-z][A-Za-z0-9+.-]*:/.test(template) && !/^https?:\/\//i.test(template)) {
    add(diagnostics, file, 'META_LINK_TEMPLATE_SCHEME_INVALID', 'error', path,
      'link_template 只允许相对地址或 http/https 地址。', '移除不支持的 URI scheme。', focus);
  }
  const names = namesByEntity.get(attribute.entity) ?? new Set<string>();
  const matcher = /\{([A-Za-z_][A-Za-z0-9_]*)}/g;
  const seen = new Set<string>();
  for (const match of template.matchAll(matcher)) {
    const placeholder = match[1];
    if (seen.has(placeholder)) {
      continue;
    }
    seen.add(placeholder);
    if (placeholder !== 'zenvis_id' && !names.has(placeholder)) {
      add(diagnostics, file, 'META_LINK_TEMPLATE_REFERENCE_INVALID', 'error', path,
        `link_template 引用了当前实体不存在的字段：${placeholder}`,
        '改为当前实体的逻辑字段名，或使用 {zenvis_id}。', focus);
    }
  }
}

function validateLinkCondition(
  file: ValidationFile,
  attribute: MetaAttribute,
  index: number,
  namesByEntity: Map<string, Set<string>>,
  diagnostics: Diagnostic[],
) {
  const condition = attribute.link_condition;
  if (!condition) {
    return;
  }
  const path = `$.attribute[${index}].link_condition`;
  const focus = { entityName: attribute.entity, attributeIndex: index };
  const names = namesByEntity.get(attribute.entity) ?? new Set<string>();
  if (condition.field && condition.field !== 'zenvis_id' && !names.has(condition.field)) {
    add(diagnostics, file, 'META_LINK_CONDITION_FIELD_INVALID', 'error', `${path}.field`,
      `link_condition.field 引用了当前实体不存在的字段：${condition.field}`,
      '改为当前实体的逻辑字段名 name，不要使用物理列名。', focus);
  }
  if (condition.operator && !LINK_CONDITION_OPERATORS.has(condition.operator)) {
    add(diagnostics, file, 'META_LINK_OPERATOR_INVALID', 'error', `${path}.operator`,
      `link_condition.operator 不支持：${condition.operator}`,
      '使用 equal、notequal、greatthan、greatequalthan、lessthan、lessequalthan、isnull、isnotnull。',
      focus);
  }
  const valueless = LINK_CONDITION_VALUELESS.has(condition.operator);
  const hasValue = hasText(condition.value);
  if (valueless && hasValue) {
    add(diagnostics, file, 'META_LINK_VALUE_NOT_ALLOWED', 'error', `${path}.value`,
      `操作符 ${condition.operator} 不需要 value。`, '删除 value。', focus);
  } else if (!valueless && !hasValue) {
    add(diagnostics, file, 'META_LINK_VALUE_REQUIRED', 'error', `${path}.value`,
      `操作符 ${condition.operator} 必须设置 value。`, '填写比较值。', focus);
  }
}

function validateOperatorSemantics(file: ValidationFile, diagnostics: Diagnostic[]) {
  const names = new Set<string>();
  const ids = new Set<number>();
  file.doc.operator.forEach((operator, index) => {
    const path = `$.operator[${index}]`;
    if (operator.name && !isIdentifier(operator.name)) {
      add(diagnostics, file, 'META_OPERATOR_NAME_INVALID', 'error', `${path}.name`,
        `操作符名不合法：${operator.name}`, '使用平台操作符名。', { operatorIndex: index });
    }
    if (operator.name && names.has(operator.name)) {
      add(diagnostics, file, 'META_DUPLICATE_OPERATOR', 'error', `${path}.name`,
        `重复操作符：${operator.name}`, '每个操作符只定义一次。', { operatorIndex: index });
    }
    names.add(operator.name);
    if (operator.id !== undefined) {
      if (!Number.isInteger(operator.id) || operator.id < 0) {
        add(diagnostics, file, 'META_OPERATOR_ID_INVALID', 'error', `${path}.id`,
          '操作符 id 必须是非负整数。', '省略 id 或使用非负整数。', { operatorIndex: index });
      } else if (operator.id > 0) {
        if (ids.has(operator.id)) {
          add(diagnostics, file, 'META_DUPLICATE_OPERATOR_ID', 'error', `${path}.id`,
            `重复操作符 ID：${operator.id}`, '为非零操作符 ID 使用唯一值，或省略 id。', { operatorIndex: index });
        }
        ids.add(operator.id);
      }
    }
  });
}

function validateCrossFile(files: ValidationFile[], diagnostics: Diagnostic[]) {
  const entityOwners = new Map<string, Set<string>>();
  const tableOwners = new Map<string, Set<string>>();
  const entityIdOwners = new Map<number, Set<string>>();
  const attributeIdOwners = new Map<number, Set<string>>();

  for (const file of files) {
    for (const entity of file.doc.entity) {
      if (entity.name) {
        const owners = entityOwners.get(entity.name) ?? new Set<string>();
        owners.add(file.id);
        entityOwners.set(entity.name, owners);
      }
      if (entity.table_name) {
        const owners = tableOwners.get(tableIdentity(entity.table_name)) ?? new Set<string>();
        owners.add(file.id);
        tableOwners.set(tableIdentity(entity.table_name), owners);
      }
      if (entity.id && entity.id > 0) {
        const owners = entityIdOwners.get(entity.id) ?? new Set<string>();
        owners.add(file.id);
        entityIdOwners.set(entity.id, owners);
      }
    }
    for (const attribute of file.doc.attribute) {
      if (attribute.id && attribute.id > 0) {
        const owners = attributeIdOwners.get(attribute.id) ?? new Set<string>();
        owners.add(file.id);
        attributeIdOwners.set(attribute.id, owners);
      }
    }
  }

  for (const file of files) {
    for (const entity of file.doc.entity) {
      const owners = entityOwners.get(entity.name);
      if (owners && owners.size > 1) {
        const others = files.filter((item) => item.id !== file.id && owners.has(item.id)).map((item) => item.fileName);
        add(diagnostics, file, 'META_CROSS_FILE_ENTITY_CONFLICT', 'error', '$.entity',
          `实体 ${entity.name} 同时出现在：${others.join('、')}`,
          '工作区内实体名必须唯一；合并或改名后再导出。', { entityName: entity.name });
      }
      const tableOwnersForEntity = tableOwners.get(tableIdentity(entity.table_name));
      if (tableOwnersForEntity && tableOwnersForEntity.size > 1) {
        const others = files
          .filter((item) => item.id !== file.id && tableOwnersForEntity.has(item.id))
          .map((item) => item.fileName);
        add(diagnostics, file, 'META_CROSS_FILE_TABLE_CONFLICT', 'error', '$.entity',
          `目标表 ${entity.table_name} 同时出现在：${others.join('、')}`,
          '不同文件不能定义同一目标表。', { entityName: entity.name });
      }
      if (entity.id && entity.id > 0) {
        const idOwners = entityIdOwners.get(entity.id);
        if (idOwners && idOwners.size > 1) {
          const others = files.filter((item) => item.id !== file.id && idOwners.has(item.id)).map((item) => item.fileName);
          add(diagnostics, file, 'META_CROSS_FILE_ENTITY_ID_CONFLICT', 'error', `$.entity`,
            `实体 ID ${entity.id} 同时出现在：${others.join('、')}`,
            '工作区内非零实体 ID 必须唯一。', { entityName: entity.name });
        }
      }
    }
    file.doc.attribute.forEach((attribute, index) => {
      if (attribute.id && attribute.id > 0) {
        const owners = attributeIdOwners.get(attribute.id);
        if (owners && owners.size > 1) {
          const others = files.filter((item) => item.id !== file.id && owners.has(item.id)).map((item) => item.fileName);
          add(diagnostics, file, 'META_CROSS_FILE_ATTRIBUTE_ID_CONFLICT', 'error', `$.attribute[${index}].id`,
            `字段 ID ${attribute.id} 同时出现在：${others.join('、')}`,
            '工作区内非零字段 ID 必须唯一。',
            { entityName: attribute.entity, attributeIndex: index, column: 'name' });
        }
      }
    });
  }
}

function deduplicate(diagnostics: Diagnostic[]): Diagnostic[] {
  const deduplicatedSchemaCodes = new Set([
    'META_SCHEMA_PATTERN',
    'META_SCHEMA_TYPE',
    'META_SCHEMA_ENUM',
  ]);
  const semanticPaths = new Set(
    diagnostics
      .filter((diagnostic) => !diagnostic.code.startsWith('META_SCHEMA_'))
      .map((diagnostic) => `${diagnostic.fileId}|${diagnostic.path}`),
  );
  const seen = new Set<string>();
  return diagnostics.filter((diagnostic) => {
    const key = `${diagnostic.fileId}|${diagnostic.code}|${diagnostic.path}|${diagnostic.message}`;
    if (
      deduplicatedSchemaCodes.has(diagnostic.code) &&
      semanticPaths.has(`${diagnostic.fileId}|${diagnostic.path}`)
    ) {
      return false;
    }
    if (seen.has(key)) {
      return false;
    }
    seen.add(key);
    return true;
  });
}

export function validateMetaFiles(files: ValidationFile[]): Diagnostic[] {
  const diagnostics: Diagnostic[] = [];
  for (const file of files) {
    const valid = validateSchema({
      entity: file.doc.entity.map(schemaEntity),
      attribute: file.doc.attribute.map(schemaAttribute),
      operator: file.doc.operator.map(expandExtra),
      ...file.doc.extra,
    }) as boolean;
    if (!valid) {
      validateSchema.errors?.forEach((error, index) => {
        diagnostics.push(fromAjvError(file, error, index));
      });
    }
    validateEntitySemantics(file, diagnostics);
    validateOperatorSemantics(file, diagnostics);
    validateAttributeSemantics(file, diagnostics);
  }
  validateCrossFile(files, diagnostics);
  return deduplicate(diagnostics);
}

export function summarizeDiagnostics(diagnostics: Diagnostic[]) {
  return diagnostics.reduce(
    (summary, diagnostic) => {
      summary[diagnostic.severity] += 1;
      if (diagnostic.severity === 'error') {
        summary.totalErrors += 1;
      } else if (diagnostic.severity === 'warning') {
        summary.totalWarnings += 1;
      }
      return summary;
    },
    { error: 0, warning: 0, info: 0, totalErrors: 0, totalWarnings: 0 },
  );
}
