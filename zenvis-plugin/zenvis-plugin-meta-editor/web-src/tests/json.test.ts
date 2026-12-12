import { describe, expect, it } from 'vitest';
import {
  MetaJsonError,
  emptyDocument,
  parseMetaText,
  prettyPrint,
  serializeMeta,
} from '../src/domain/json';

describe('Meta JSON parsing and serialization', () => {
  it('keeps unknown fields at every level', () => {
    const text = JSON.stringify({
      entity: [
        {
          name: 'user_event',
          label: '用户事件',
          description: '描述',
          table_name: 'zenvis.user_event',
          data_source: 'clickhouse',
          custom_entity_flag: true,
        },
      ],
      attribute: [
        {
          entity: 'user_event',
          name: 'event_id',
          label: '事件 ID',
          description: '描述',
          column_name: 'event_id',
          column_type: 'String',
          operators: ['equal'],
          ui_hint: { width: 240 },
        },
      ],
      operator: [{ name: 'equal', label: '等于', internal_order: 3 }],
      custom_root: ['keep', { nested: 'value' }],
    });

    const doc = parseMetaText(text);
    expect(doc.extra?.custom_root).toEqual(['keep', { nested: 'value' }]);
    expect(doc.entity[0].extra?.custom_entity_flag).toBe(true);
    expect(doc.attribute[0].extra?.ui_hint).toEqual({ width: 240 });
    expect(doc.operator[0].extra?.internal_order).toBe(3);

    const serialized = JSON.parse(serializeMeta(doc));
    expect(serialized.custom_root).toEqual(['keep', { nested: 'value' }]);
    expect(serialized.entity[0].custom_entity_flag).toBe(true);
    expect(serialized.attribute[0].ui_hint).toEqual({ width: 240 });
    expect(serialized.operator[0].internal_order).toBe(3);
  });

  it('normalizes camelCase aliases while preserving the target keys', () => {
    const doc = parseMetaText(
      JSON.stringify({
        entity: [
          {
            name: 'orders',
            label: '订单',
            description: '订单实体',
            tableName: 'zenvis.orders',
            dataSource: 'clickhouse',
            sortColumn: 'created_at',
          },
        ],
        attribute: [
          {
            entity: 'orders',
            name: 'created_at',
            label: '创建时间',
            description: '创建时间',
            columnName: 'created_at',
            columnType: 'DateTime64(3)',
            operators: ['equal'],
            displaySelected: true,
          },
        ],
        operator: [{ name: 'equal', description: '等于' }],
      }),
    );

    expect(doc.entity[0].table_name).toBe('zenvis.orders');
    expect(doc.entity[0].sort_column).toBe('created_at');
    expect(doc.attribute[0].column_name).toBe('created_at');
    expect(doc.attribute[0].display_selected).toBe(true);
    expect(doc.operator[0].label).toBe('');
    expect(doc.operator[0].extra?.description).toBe('等于');
  });

  it('serializes with two-space indentation and a trailing newline', () => {
    const serialized = serializeMeta(emptyDocument());
    expect(serialized).toBe('{\n  "entity": [],\n  "attribute": [],\n  "operator": []\n}\n');
    expect(prettyPrint('{"a":1}')).toBe('{\n  "a": 1\n}\n');
  });

  it('reports the line and column of invalid JSON', () => {
    let failure: MetaJsonError | null = null;
    try {
      parseMetaText('{\n  "entity": [\n}');
    } catch (error) {
      failure = error as MetaJsonError;
    }
    expect(failure).toBeInstanceOf(MetaJsonError);
    expect(failure?.failure.line).toBeGreaterThan(1);
    expect(failure?.failure.column).toBeGreaterThanOrEqual(1);
    expect(failure?.message).toContain('第');
  });

  it('rejects non-object roots', () => {
    expect(() => parseMetaText('[]')).toThrow(MetaJsonError);
  });

  it('locates unexpected end of input at the end of the text', () => {
    try {
      parseMetaText('{"entity": [');
      expect.unreachable();
    } catch (error) {
      const failure = error as MetaJsonError;
      expect(failure.failure.line).toBe(1);
      expect(failure.failure.column).toBe(13);
    }
  });
});
