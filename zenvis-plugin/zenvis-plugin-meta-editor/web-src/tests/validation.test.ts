import { createHash } from 'node:crypto';
import { existsSync, readFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { describe, expect, it } from 'vitest';
import { parseMetaText } from '../src/domain/json';
import { validateMetaFiles } from '../src/domain/validation';
import { validDocument } from './helpers';
import type { MetaDocument } from '../src/domain/types';

function errorsOf(doc: MetaDocument, fileName = 'meta.json') {
  return validateMetaFiles([{ id: fileName, fileName, doc }]).filter(
    (diagnostic) => diagnostic.severity === 'error',
  );
}

describe('Meta schema contract and semantic validation', () => {
  it('keeps the published schema fingerprint stable', () => {
    const schema = readFileSync(resolve(process.cwd(), 'src/domain/meta-schema.json'));
    const digest = createHash('sha256').update(schema).digest('hex');
    expect(digest).toBe('97f8e367218f09fe10ef9574f1ad0e0a046fd963075a1ebe7070c7c70a642159');
  });

  it('accepts a complete valid document', () => {
    expect(errorsOf(validDocument())).toEqual([]);
  });

  it('accepts bare and explicitly qualified table names while preserving their identity', () => {
    const bare = validDocument();
    bare.entity[0].table_name = 'user_event';
    expect(errorsOf(bare)).toEqual([]);

    const external = validDocument();
    external.entity[0].table_name = 'raw.user_event';
    expect(errorsOf(external)).toEqual([]);

    const duplicate = validDocument();
    duplicate.entity[0].table_name = 'user_event';
    duplicate.entity.push({
      ...duplicate.entity[0],
      name: 'user_event_shadow',
      label: '重复表实体',
      table_name: 'zenvis.user_event',
    });
    expect(errorsOf(duplicate).some((item) => item.code === 'META_DUPLICATE_TABLE')).toBe(true);
  });

  it('reports missing required schema fields', () => {
    const doc = validDocument();
    doc.entity[0].label = '';
    doc.attribute[0].description = '';
    const errors = errorsOf(doc);
    expect(errors.some((item) => item.code === 'META_SCHEMA_MINLENGTH')).toBe(true);
  });

  it('reports unrecognized fields instead of silently ignoring them', () => {
    const doc = validDocument();
    doc.entity[0].extra = { custom_entity_flag: true };
    doc.attribute[0].extra = { ui_hint: 'keep' };
    const errors = errorsOf(doc);
    const additional = errors.filter((item) => item.code === 'META_SCHEMA_ADDITIONALPROPERTIES');
    expect(additional.length).toBeGreaterThan(0);
    expect(additional[0].message).toContain('未识别字段');
  });

  it('does not accept a missing data source as clickhouse', () => {
    const doc = validDocument();
    doc.entity[0].data_source = '';
    const errors = errorsOf(doc);
    expect(errors.some((item) => item.code === 'META_SCHEMA_ENUM')).toBe(true);
  });

  it('reports duplicate entities, tables, attributes and IDs', () => {
    const doc = validDocument();
    doc.entity[0].id = 7;
    doc.entity.push({ ...doc.entity[0], id: 7 });
    doc.entity[1].label = '重复实体';
    doc.attribute[0].id = 9;
    doc.attribute.push({ ...doc.attribute[0], id: 9 });
    const errors = errorsOf(doc);
    const codes = new Set(errors.map((item) => item.code));
    expect(codes.has('META_DUPLICATE_ENTITY')).toBe(true);
    expect(codes.has('META_DUPLICATE_TABLE')).toBe(true);
    expect(codes.has('META_DUPLICATE_ATTRIBUTE')).toBe(true);
    expect(codes.has('META_DUPLICATE_ATTRIBUTE_ID')).toBe(true);
  });

  it('reports unknown operators and empty operator lists', () => {
    const doc = validDocument();
    doc.attribute[0].operators = ['unknown_operator'];
    doc.attribute[1].operators = [];
    const errors = errorsOf(doc);
    expect(errors.some((item) => item.code === 'META_UNKNOWN_OPERATOR')).toBe(true);
    expect(errors.some((item) => item.code === 'META_OPERATORS_REQUIRED')).toBe(true);
  });

  it('accepts referenced platform default operators without requiring declarations', () => {
    const doc = validDocument();
    doc.operator = [];
    const diagnostics = validateMetaFiles([{ id: 'defaults', fileName: 'defaults.json', doc }]);
    expect(diagnostics.filter((item) => item.severity === 'error')).toEqual([]);
    expect(diagnostics.some((item) => item.code === 'META_DEFAULT_OPERATORS_UNDECLARED')).toBe(true);
  });

  it('accepts safe ClickHouse engine expressions and rejects unsafe fragments', () => {
    const valid = validDocument();
    valid.entity[0].auto_create!.engine = 'MergeTree()';
    expect(errorsOf(valid)).toEqual([]);

    valid.entity[0].auto_create!.engine = 'ReplacingMergeTree(updated_at)';
    expect(errorsOf(valid)).toEqual([]);

    valid.entity[0].auto_create!.engine = 'SummingMergeTree((event_type, event_count))';
    expect(errorsOf(valid)).toEqual([]);

    valid.entity[0].auto_create!.engine = 'MergeTree(); DROP TABLE user_event';
    expect(errorsOf(valid).some((item) => item.code === 'META_ENGINE_UNSUPPORTED')).toBe(true);

    valid.entity[0].auto_create!.engine = 'MergeTree() SETTINGS index_granularity=8192';
    expect(errorsOf(valid).some((item) => item.code === 'META_ENGINE_UNSUPPORTED')).toBe(true);
  });

  it('accepts reasonable DateTime variants', () => {
    const doc = validDocument();
    doc.attribute[0].column_type = 'DateTime';
    doc.attribute[0].search_type = 'datetime';
    doc.attribute[1].column_type = 'Nullable(DateTime)';
    expect(errorsOf(doc)).toEqual([]);

    doc.attribute[0].column_type = "DateTime('Asia/Shanghai')";
    doc.attribute[1].column_type = "DateTime64(3, 'Asia/Shanghai')";
    expect(errorsOf(doc)).toEqual([]);
  });

  it('still rejects arrays for TTL columns', () => {
    const doc = validDocument();
    doc.attribute[0].column_type = 'Array(DateTime)';
    doc.entity[0].auto_create!.ttl = {
      column: 'event_time',
      expire_after: 30,
      unit: 'DAY',
    };
    const errors = errorsOf(doc);
    expect(errors.some((item) => item.code === 'META_TTL_COLUMN_TYPE_INVALID')).toBe(true);
  });

  it('reports TTL and sort column problems', () => {
    const doc = validDocument();
    doc.entity[0].sort_column = 'missing_column';
    doc.entity[0].auto_create = {
      engine: 'MergeTree',
      order_by: ['zenvis_id'],
      ttl: { column: 'missing_column', expire_after: 0, unit: 'FORTNIGHT' },
    };
    const errors = errorsOf(doc);
    const codes = new Set(errors.map((item) => item.code));
    expect(codes.has('META_ORDER_BY_HIGH_CARDINALITY')).toBe(true);
    expect(codes.has('META_TTL_COLUMN_MISSING')).toBe(true);
    expect(codes.has('META_TTL_EXPIRE_INVALID')).toBe(true);
    expect(codes.has('META_TTL_UNIT_INVALID')).toBe(true);
    expect(codes.has('META_SORT_COLUMN_MISSING')).toBe(true);
  });

  it('validates link templates and conditions', () => {
    const doc = validDocument();
    doc.attribute[1].link_template = 'javascript:alert(1)';
    doc.attribute[1].link_condition = { field: 'missing_field', operator: 'equal', value: '' };
    const errors = errorsOf(doc);
    const codes = new Set(errors.map((item) => item.code));
    expect(codes.has('META_LINK_TEMPLATE_SCHEME_INVALID')).toBe(true);
    expect(codes.has('META_LINK_CONDITION_FIELD_INVALID')).toBe(true);
    expect(codes.has('META_LINK_VALUE_REQUIRED')).toBe(true);
  });

  it('allows forward link references but rejects genuinely missing fields', () => {
    const doc = validDocument();
    doc.attribute[0].link_template = '/detail?type={event_type}&id={zenvis_id}';
    doc.attribute[0].link_condition = {
      field: 'event_type',
      operator: 'equal',
      value: 'login',
    };
    expect(errorsOf(doc)).toEqual([]);

    doc.attribute[0].link_template = '/detail?type={missing_field}';
    const errors = errorsOf(doc);
    expect(errors.some((item) => item.code === 'META_LINK_TEMPLATE_REFERENCE_INVALID')).toBe(true);
  });

  it('prefers a specific semantic diagnostic over a duplicate schema diagnostic', () => {
    const doc = validDocument();
    doc.entity[0].table_name = 'bad-name';
    const errors = errorsOf(doc);
    const tableErrors = errors.filter((item) => item.path === '$.entity[0].table_name');
    expect(tableErrors.some((item) => item.code === 'META_TABLE_NAME_INVALID')).toBe(true);
    expect(tableErrors.some((item) => item.code === 'META_SCHEMA_PATTERN')).toBe(false);
  });

  it('accepts the denoise-style bare table, MergeTree(), DateTime and link combination', () => {
    const doc = validDocument();
    doc.entity[0].table_name = 'denoise_btw_0001_controlled_event';
    doc.entity[0].auto_create!.engine = 'MergeTree()';
    doc.attribute[0].column_type = 'DateTime';
    doc.attribute[0].operators = ['equal', 'between'];
    doc.attribute[1].link_template = '/detail?type={event_type}&id={zenvis_id}';
    doc.operator = [];
    expect(errorsOf(doc)).toEqual([]);
  });

  it('accepts the published denoise raw Meta sample when available', () => {
    const samplePath = resolve(
      process.cwd(),
      '../../../zenvis-plugin/zenvis-plugin-denoise/plugin-denoise/01_meta/meta-denoise-btw-raw.json',
    );
    if (!existsSync(samplePath)) {
      return;
    }
    const doc = parseMetaText(readFileSync(samplePath, 'utf8'));
    expect(errorsOf(doc, 'meta-denoise-btw-raw.json')).toEqual([]);
  });

  it('detects duplicate entities, tables and IDs across files', () => {
    const first = validDocument();
    const second = validDocument();
    second.entity[0].id = 4;
    first.entity[0].id = 4;
    second.attribute[0].id = 11;
    first.attribute[0].id = 11;
    const diagnostics = validateMetaFiles([
      { id: 'a', fileName: 'a.json', doc: first },
      { id: 'b', fileName: 'b.json', doc: second },
    ]);
    const codes = new Set(diagnostics.map((item) => item.code));
    expect(codes.has('META_CROSS_FILE_ENTITY_CONFLICT')).toBe(true);
    expect(codes.has('META_CROSS_FILE_TABLE_CONFLICT')).toBe(true);
    expect(codes.has('META_CROSS_FILE_ENTITY_ID_CONFLICT')).toBe(true);
    expect(codes.has('META_CROSS_FILE_ATTRIBUTE_ID_CONFLICT')).toBe(true);
  });
});
