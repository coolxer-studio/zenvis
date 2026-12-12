import { describe, expect, it } from 'vitest';
import { parseMetaText } from '../src/domain/json';
import { normalizeDocument } from '../src/domain/normalize';

describe('safe normalization', () => {
  it('applies deterministic repairs without silent import-time rewriting', () => {
    const doc = parseMetaText(
      JSON.stringify({
        entity: [
          {
            name: 'user_event',
            label: '用户事件',
            description: '描述',
            table_name: 'user_event',
            data_source: 'hive',
          },
        ],
        attribute: [
          {
            entity: 'user_event',
            name: 'event_count',
            label: '次数',
            description: '次数',
            column_type: 'UInt64',
            operators: [],
          },
          {
            entity: 'user_event',
            name: 'tags',
            label: '标签',
            description: '标签',
            column_name: 'tags',
            column_type: 'Array(String)',
            operators: [],
          },
        ],
        operator: [{ name: 'greatthan' }],
      }),
    );

    expect(doc.entity[0].data_source).toBe('hive');
    expect(doc.attribute[0].column_name).toBe('');

    const { doc: normalized, repairs } = normalizeDocument(doc);
    expect(repairs.length).toBeGreaterThan(0);
    expect(normalized.entity[0].data_source).toBe('clickhouse');
    expect(normalized.entity[0].table_name).toBe('user_event');
    expect(normalized.entity[0].auto_create?.engine).toBe('MergeTree()');
    expect(normalized.entity[0].auto_create?.order_by).toEqual(['zenvis_insert_time']);
    expect(normalized.attribute[0].column_name).toBe('event_count');
    expect(normalized.attribute[0].display_selected).toBe(true);
    expect(normalized.attribute[0].search_type).toBe('number');
    expect(normalized.attribute[1].display_type).toBe('array');
    expect(normalized.attribute[0].operators.length).toBeGreaterThan(0);
    expect(normalized.operator.every((operator) => operator.label)).toBe(true);

    const second = normalizeDocument(normalized);
    expect(second.repairs).toEqual([]);
  });

  it('keeps an explicit database qualifier during repair', () => {
    const doc = parseMetaText(
      JSON.stringify({
        entity: [
          {
            name: 'external_event',
            label: '外部事件',
            description: '描述',
            table_name: 'raw.external_event',
            data_source: 'clickhouse',
          },
        ],
        attribute: [],
        operator: [],
      }),
    );

    const { doc: normalized, repairs } = normalizeDocument(doc);
    expect(normalized.entity[0].table_name).toBe('raw.external_event');
    expect(repairs.some((repair) => repair.path.endsWith('.table_name'))).toBe(false);
  });
});
