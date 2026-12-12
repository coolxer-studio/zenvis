import { describe, expect, it } from 'vitest';
import {
  booleanCell,
  coerceCellValue,
  displayCellValue,
  moveItem,
  operatorCell,
  parseTabularText,
} from '../src/domain/grid';
import type { MetaAttribute } from '../src/domain/types';

const attribute: MetaAttribute = {
  entity: 'user_event',
  name: 'event_type',
  label: '事件类型',
  description: '描述',
  column_name: 'event_type',
  column_type: 'String',
  operators: ['equal'],
  display_selected: true,
  required: false,
  copyable: false,
};

describe('workbook grid helpers', () => {
  it('parses TSV with quoted cells, tabs and newlines', () => {
    expect(parseTabularText('a\tb\nc\td')).toEqual([
      ['a', 'b'],
      ['c', 'd'],
    ]);
    expect(parseTabularText('a\t"b\tc"\n"line\nbreak"\td')).toEqual([
      ['a', 'b\tc'],
      ['line\nbreak', 'd'],
    ]);
    expect(parseTabularText('"say ""hi"""\tb')).toEqual([['say "hi"', 'b']]);
  });

  it('coerces boolean and operator cells for Chinese and English input', () => {
    expect(booleanCell('是', false)).toBe(true);
    expect(booleanCell('否', true)).toBe(false);
    expect(booleanCell('true', false)).toBe(true);
    expect(booleanCell('unknown', true)).toBe(true);
    expect(operatorCell('equal, in；match\nbetween')).toEqual(['equal', 'in', 'match', 'between']);
  });

  it('coerces editable attribute columns', () => {
    expect(coerceCellValue(attribute, 'display_selected', '否')).toBe(false);
    expect(coerceCellValue(attribute, 'operators', 'equal,match')).toEqual(['equal', 'match']);
    expect(coerceCellValue(attribute, 'id', '12')).toBe(12);
    expect(coerceCellValue(attribute, 'id', '-1')).toBeUndefined();
    expect(coerceCellValue(attribute, 'label', '新标签')).toBe('新标签');
  });

  it('renders arrays and booleans for sorting and display', () => {
    expect(displayCellValue(attribute, 'operators')).toBe('equal');
    expect(displayCellValue(attribute, 'display_selected')).toBe('是');
    expect(displayCellValue(attribute, 'required')).toBe('否');
  });

  it('moves items without mutating the source array', () => {
    const source = ['a', 'b', 'c'];
    expect(moveItem(source, 0, 2)).toEqual(['b', 'c', 'a']);
    expect(source).toEqual(['a', 'b', 'c']);
    expect(moveItem(source, 2, 9)).toBe(source);
  });
});
