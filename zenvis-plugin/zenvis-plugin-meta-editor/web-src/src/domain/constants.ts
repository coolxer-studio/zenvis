export const DEFAULT_OPERATOR_LABELS: Record<string, string> = {
  equal: '等于',
  notequal: '不等于',
  isnull: '为空',
  isnotnull: '不为空',
  match: '模糊匹配',
  greatthan: '大于',
  greatequalthan: '大于等于',
  lessthan: '小于',
  lessequalthan: '小于等于',
  between: '之间',
  in: '包含',
};

export const DEFAULT_OPERATORS = Object.keys(DEFAULT_OPERATOR_LABELS);

export const RESERVED_ATTRIBUTES = new Set(['zenvis_id', 'zenvis_insert_time']);

export const LINK_CONDITION_OPERATORS = new Set([
  'equal',
  'notequal',
  'isnull',
  'isnotnull',
  'greatthan',
  'greatequalthan',
  'lessthan',
  'lessequalthan',
]);

export const LINK_CONDITION_VALUELESS = new Set(['isnull', 'isnotnull']);

export const SEARCH_TYPES = ['string', 'date', 'datetime', 'number'];

export const COLUMN_TYPE_SUGGESTIONS = [
  'String',
  'UInt8',
  'UInt16',
  'UInt32',
  'UInt64',
  'Int8',
  'Int16',
  'Int32',
  'Int64',
  'Float32',
  'Float64',
  'Bool',
  'Date',
  'Date32',
  'DateTime',
  'DateTime64(3)',
  'UUID',
  'JSON',
  'Array(String)',
  'Nullable(String)',
  'LowCardinality(String)',
  'Decimal(18, 4)',
];

export const COLUMN_BASE_TYPES = new Set([
  'int8',
  'int16',
  'int32',
  'int64',
  'int128',
  'int256',
  'uint8',
  'uint16',
  'uint32',
  'uint64',
  'uint128',
  'uint256',
  'float32',
  'float64',
  'string',
  'fixedstring',
  'bool',
  'boolean',
  'date',
  'date32',
  'datetime',
  'datetime64',
  'uuid',
  'json',
  'object',
  'ipv4',
  'ipv6',
  'nothing',
  'point',
  'ring',
  'polygon',
  'linestring',
  'multipolygon',
  'multilinestring',
  'interval',
]);

export const STORAGE_KEYS = {
  workspace: 'zenvis.meta-editor.workspace.v1',
} as const;
