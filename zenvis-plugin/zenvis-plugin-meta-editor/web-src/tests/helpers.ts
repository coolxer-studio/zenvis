import type { MetaDocument, WorkspaceFile } from '../src/domain/types';

export function validDocument(): MetaDocument {
  return {
    entity: [
      {
        name: 'user_event',
        label: '用户事件',
        description: '用户行为事件元数据。',
        table_name: 'zenvis.user_event',
        data_source: 'clickhouse',
        sort_column: 'event_time',
        auto_create: {
          engine: 'MergeTree',
          order_by: ['event_time'],
          partition_by: 'toYYYYMM(event_time)',
        },
      },
    ],
    attribute: [
      {
        entity: 'user_event',
        name: 'event_time',
        label: '事件时间',
        description: '事件发生时间。',
        column_name: 'event_time',
        column_type: 'DateTime64(3)',
        operators: ['greatthan', 'lessthan'],
        display_selected: true,
        required: false,
        copyable: false,
        search_type: 'datetime',
      },
      {
        entity: 'user_event',
        name: 'event_type',
        label: '事件类型',
        description: '用户行为类型。',
        column_name: 'event_type',
        column_type: 'String',
        operators: ['equal', 'in', 'match'],
        display_selected: true,
        enums: ['login', 'click'],
      },
    ],
    operator: [
      { name: 'equal', label: '等于' },
      { name: 'greatthan', label: '大于' },
      { name: 'lessthan', label: '小于' },
      { name: 'in', label: '包含' },
      { name: 'match', label: '模糊匹配' },
    ],
  };
}

export function fileOf(doc: MetaDocument, fileName = 'user-event.json'): WorkspaceFile {
  return {
    id: `file-${fileName}`,
    fileName,
    text: `${JSON.stringify(doc, null, 2)}\n`,
    doc,
    mode: 'visual',
    activeEntity: doc.entity[0]?.name ?? '__all__',
    navSection: 'fields',
    history: [],
    historyIndex: 0,
  };
}
