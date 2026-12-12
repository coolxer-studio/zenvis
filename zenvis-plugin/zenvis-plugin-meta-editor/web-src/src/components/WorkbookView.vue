<script setup lang="ts">
import { computed, nextTick, onMounted, ref, watch } from 'vue';
import AppIcon from './AppIcon.vue';
import { COLUMN_TYPE_SUGGESTIONS, SEARCH_TYPES } from '../domain/constants';
import { coerceCellValue, displayCellValue, parseTabularText } from '../domain/grid';
import type { DiagnosticColumn, MetaAttribute } from '../domain/types';
import { useWorkspaceStore } from '../stores/workspace';

const emit = defineEmits<{
  (event: 'edit-entity', index: number): void;
  (event: 'edit-attribute', index: number): void;
}>();

const store = useWorkspaceStore();
const file = computed(() => store.currentFile);
const selected = ref<number[]>([]);
const dragIndex = ref<number | null>(null);
const dropIndex = ref<number | null>(null);
const activeCell = ref<{ index: number; column: string } | null>(null);
const gridRef = ref<HTMLDivElement | null>(null);
const lastClicked = ref<number | null>(null);

const baseColumns = [
  { key: 'name', label: '字段名', width: 170, editable: true },
  { key: 'column_name', label: '物理列名', width: 170, editable: true },
  { key: 'label', label: '展示名', width: 150, editable: true },
  { key: 'column_type', label: '类型', width: 150, editable: true },
  { key: 'display_selected', label: '展示', width: 72, editable: true, align: 'center' },
  { key: 'required', label: '必填', width: 64, editable: true, align: 'center' },
  { key: 'copyable', label: '可复制', width: 76, editable: true, align: 'center' },
  { key: 'search_type', label: '检索类型', width: 112, editable: true },
  { key: 'operators', label: '操作符', width: 250, editable: false },
  { key: 'description', label: '说明', width: 320, editable: true },
] as const;

const allColumns = computed(() => {
  const columns: Array<{
    key: string;
    label: string;
    width: number;
    editable: boolean;
    align?: string;
  }> = [];
  if (file.value?.activeEntity === '__all__') {
    columns.push({ key: 'entity', label: '实体', width: 150, editable: true });
  }
  columns.push(...baseColumns.map((column) => ({ ...column })));
  return columns;
});

const visibleColumns = computed(() => allColumns.value.filter((column) => !store.hiddenColumns.includes(column.key)));
const tableWidth = computed(
  () => 42 + 34 + 64 + visibleColumns.value.reduce((sum, column) => sum + (store.columnWidths[column.key] ?? column.width), 0),
);

const activeEntity = computed(() =>
  file.value?.doc.entity.find((entity) => entity.name === file.value?.activeEntity) ?? null,
);

const rowDiagnostics = computed(() => {
  const map = new Map<number, { errors: number; warnings: number }>();
  for (const diagnostic of store.currentDiagnostics) {
    const index = diagnostic.focus?.attributeIndex;
    if (index === undefined) {
      continue;
    }
    const entry = map.get(index) ?? { errors: 0, warnings: 0 };
    if (diagnostic.severity === 'error') {
      entry.errors += 1;
    } else if (diagnostic.severity === 'warning') {
      entry.warnings += 1;
    }
    map.set(index, entry);
  }
  return map;
});

const rows = computed(() => {
  if (!file.value) {
    return [];
  }
  const keyword = store.search.trim().toLowerCase();
  let list = file.value.doc.attribute.map((attribute, index) => ({ attribute, index }));
  if (file.value.activeEntity !== '__all__') {
    list = list.filter((row) => row.attribute.entity === file.value?.activeEntity);
  }
  if (keyword) {
    list = list.filter((row) => {
      const text = [
        row.attribute.name,
        row.attribute.column_name,
        row.attribute.label,
        row.attribute.description,
        row.attribute.column_type,
        row.attribute.entity,
        row.attribute.operators.join(' '),
      ]
        .join(' ')
        .toLowerCase();
      return text.includes(keyword);
    });
  }
  if (store.onlyIssues) {
    list = list.filter((row) => (rowDiagnostics.value.get(row.index)?.errors ?? 0) > 0);
  }
  if (store.sortKey) {
    const direction = store.sortDirection === 'asc' ? 1 : -1;
    list = list.slice().sort((left, right) => {
      const a = displayCellValue(left.attribute, store.sortKey as keyof MetaAttribute).toLowerCase();
      const b = displayCellValue(right.attribute, store.sortKey as keyof MetaAttribute).toLowerCase();
      return a.localeCompare(b, 'zh-CN', { numeric: true }) * direction;
    });
  }
  return list;
});

const allSelected = computed(
  () => rows.value.length > 0 && rows.value.every((row) => selected.value.includes(row.index)),
);
const entityLabel = computed(() => {
  if (!file.value) {
    return '';
  }
  if (file.value.activeEntity === '__all__') {
    return '全部字段';
  }
  return activeEntity.value?.label || activeEntity.value?.name || '未命名实体';
});

const entityErrorCount = computed(() => {
  if (!file.value || file.value.activeEntity === '__all__') {
    return 0;
  }
  return store.currentDiagnostics.filter(
    (diagnostic) =>
      diagnostic.severity === 'error' && diagnostic.focus?.entityName === file.value?.activeEntity,
  ).length;
});

function toggleAll() {
  if (allSelected.value) {
    selected.value = [];
  } else {
    selected.value = rows.value.map((row) => row.index);
  }
}

function toggleRow(index: number, event: Event) {
  const row = rows.value.find((item) => item.index === index);
  if (!row) {
    return;
  }
  const shiftKey = 'shiftKey' in event && Boolean((event as MouseEvent).shiftKey);
  if (shiftKey && lastClicked.value !== null) {
    const indexes = rows.value.map((item) => item.index);
    const from = indexes.indexOf(lastClicked.value);
    const to = indexes.indexOf(index);
    if (from >= 0 && to >= 0) {
      const range = indexes.slice(Math.min(from, to), Math.max(from, to) + 1);
      selected.value = [...new Set([...selected.value, ...range])];
    }
  } else {
    selected.value = selected.value.includes(index)
      ? selected.value.filter((item) => item !== index)
      : [...selected.value, index];
  }
  lastClicked.value = index;
}

function clearSelection() {
  selected.value = [];
}

function setSort(key: string) {
  if (store.sortKey === key) {
    if (store.sortDirection === 'asc') {
      store.sortDirection = 'desc';
    } else {
      store.sortKey = '';
      store.sortDirection = 'asc';
    }
    return;
  }
  store.sortKey = key;
  store.sortDirection = 'asc';
}

function resizeColumn(key: string, startEvent: PointerEvent) {
  startEvent.preventDefault();
  const startX = startEvent.clientX;
  const startWidth = store.columnWidths[key] ?? 150;
  const onMove = (event: PointerEvent) => {
    store.setColumnWidth(key, startWidth + event.clientX - startX);
  };
  const onUp = () => {
    document.removeEventListener('pointermove', onMove);
    document.removeEventListener('pointerup', onUp);
  };
  document.addEventListener('pointermove', onMove);
  document.addEventListener('pointerup', onUp);
}

function updateCell(index: number, column: keyof MetaAttribute, event: Event) {
  const raw = (event.target as HTMLInputElement | HTMLSelectElement).value;
  const attribute = file.value?.doc.attribute[index];
  if (!attribute || !column) {
    return;
  }
  const value = coerceCellValue(attribute, column, raw);
  if (value !== undefined) {
    store.updateAttributeCell(index, column, value);
  }
}

function updateBoolean(index: number, column: keyof MetaAttribute, checked: boolean) {
  store.updateAttributeCell(index, column, checked);
}

function activeCellClass(index: number, column: string) {
  return activeCell.value?.index === index && activeCell.value.column === column;
}

function focusCell(index: number, column: string) {
  activeCell.value = { index, column };
}

function moveVertical(index: number, column: string, delta: number) {
  const position = rows.value.findIndex((row) => row.index === index);
  const next = rows.value[position + delta];
  if (!next) {
    return;
  }
  const cell = gridRef.value?.querySelector<HTMLElement>(
    `tr[data-row-index="${next.index}"] [data-col="${column}"]`,
  );
  const target = cell?.querySelector<HTMLInputElement | HTMLSelectElement>('input, select') ?? cell;
  target?.focus();
  if (target instanceof HTMLInputElement) {
    target.select();
  }
}

function onPaste(event: ClipboardEvent) {
  if (!activeCell.value || !file.value) {
    return;
  }
  const text = event.clipboardData?.getData('text/plain') ?? '';
  if (!text.includes('\t') && !text.includes('\n')) {
    return;
  }
  event.preventDefault();
  const matrix = parseTabularText(text);
  if (!matrix.length) {
    return;
  }
  const editableColumns = visibleColumns.value.filter((column) => column.editable);
  const startColumn = editableColumns.findIndex((column) => column.key === activeCell.value?.column);
  const startRow = rows.value.findIndex((row) => row.index === activeCell.value?.index);
  if (startColumn < 0 || startRow < 0) {
    return;
  }
  const updates: Array<{
    index: number;
    column: keyof MetaAttribute;
    value: MetaAttribute[keyof MetaAttribute];
  }> = [];
  matrix.forEach((row, rowOffset) => {
    const target = rows.value[startRow + rowOffset];
    if (!target) {
      return;
    }
    row.forEach((cell, columnOffset) => {
      const column = editableColumns[startColumn + columnOffset];
      if (!column) {
        return;
      }
      const value = coerceCellValue(target.attribute, column.key as keyof MetaAttribute, cell);
      if (value !== undefined) {
        updates.push({ index: target.index, column: column.key as keyof MetaAttribute, value });
      }
    });
  });
  if (updates.length) {
    store.updateAttributesBatch(updates);
  }
}

function dragStart(index: number, event: DragEvent) {
  dragIndex.value = index;
  event.dataTransfer?.setData('text/plain', String(index));
  if (event.dataTransfer) {
    event.dataTransfer.effectAllowed = 'move';
  }
}

function dropRow(index: number) {
  if (dragIndex.value === null || dragIndex.value === index) {
    dragIndex.value = null;
    dropIndex.value = null;
    return;
  }
  store.moveAttribute(dragIndex.value, index);
  selected.value = [];
  dragIndex.value = null;
  dropIndex.value = null;
}

function insertAt(offset: number) {
  if (!file.value) {
    return;
  }
  const target = selected.value.length ? Math.min(...selected.value) : file.value.doc.attribute.length - 1;
  const entityName =
    file.value.activeEntity === '__all__'
      ? file.value.doc.attribute[target]?.entity ?? file.value.doc.entity[0]?.name
      : file.value.activeEntity;
  store.addAttribute({ insertAt: Math.max(0, target + offset), entityName });
}

function deleteSelected() {
  if (!selected.value.length) {
    return;
  }
  if (
    selected.value.length > 1 &&
    !window.confirm(`删除选中的 ${selected.value.length} 个字段？此操作可撤销。`)
  ) {
    return;
  }
  store.deleteAttributes(selected.value);
  selected.value = [];
}

function duplicateSelected() {
  if (selected.value.length !== 1) {
    return;
  }
  store.duplicateAttribute(selected.value[0]);
}

function moveSelected(direction: -1 | 1) {
  if (selected.value.length !== 1) {
    return;
  }
  const index = selected.value[0];
  const target = index + direction;
  if (target < 0 || !file.value || target >= file.value.doc.attribute.length) {
    return;
  }
  store.moveAttribute(index, target);
  selected.value = [target];
}

function openRow(index: number) {
  emit('edit-attribute', index);
}

function statusTitle(index: number): string {
  const entry = rowDiagnostics.value.get(index);
  if (!entry) {
    return '本地校验通过';
  }
  return `${entry.errors} 个错误，${entry.warnings} 个警告`;
}

function openEntity() {
  if (!file.value || file.value.activeEntity === '__all__') {
    return;
  }
  const index = file.value.doc.entity.findIndex((entity) => entity.name === file.value?.activeEntity);
  if (index >= 0) {
    emit('edit-entity', index);
  }
}

function focusDiagnosticColumn(column?: DiagnosticColumn) {
  if (!column) {
    return;
  }
  if (store.hiddenColumns.includes(column)) {
    store.toggleColumn(column);
  }
}

watch(
  () => store.focusTarget,
  async (target) => {
    if (!target || target.fileId !== file.value?.id || target.attributeIndex === undefined) {
      return;
    }
    focusDiagnosticColumn(target.column);
    await nextTick();
    const index = target.attributeIndex;
    const row = gridRef.value?.querySelector<HTMLElement>(`[data-row-index="${index}"]`);
    row?.scrollIntoView({ block: 'center', behavior: 'smooth' });
    row?.classList.add('row-flash');
    window.setTimeout(() => row?.classList.remove('row-flash'), 1800);
    if (target.column) {
      const cell = gridRef.value?.querySelector<HTMLElement>(
        `tr[data-row-index="${index}"] [data-col="${target.column}"]`,
      );
      const focusTarget = cell?.querySelector<HTMLInputElement | HTMLSelectElement>('input, select') ?? cell;
      focusTarget?.focus();
      if (focusTarget instanceof HTMLInputElement) {
        focusTarget.select();
      }
    }
  },
);

watch(
  () => [file.value?.id, file.value?.activeEntity],
  () => {
    selected.value = [];
    activeCell.value = null;
  },
);

onMounted(() => {
  if (file.value && file.value.mode !== 'visual') {
    store.setMode(file.value.id, 'visual');
  }
});
</script>

<template>
  <div v-if="file" class="workbook-view">
    <div class="workbook-toolbar">
      <div class="workbook-toolbar__title">
        <div class="workbook-title-line">
          <h2>{{ entityLabel }}</h2>
          <span v-if="entityErrorCount" class="count-badge count-badge--danger">{{ entityErrorCount }} 错误</span>
        </div>
        <p v-if="file.activeEntity === '__all__'">
          {{ file.doc.entity.length }} 个实体 · {{ file.doc.attribute.length }} 个字段 · 跨实体汇总
        </p>
        <p v-else>
          <code>{{ activeEntity?.name }}</code>
          <span class="toolbar-separator">·</span>
          <code>{{ activeEntity?.table_name }}</code>
          <button class="text-button text-button--inline" type="button" @click="openEntity">编辑实体</button>
        </p>
      </div>
      <div class="workbook-toolbar__actions">
        <label class="search-field">
          <AppIcon name="search" :size="15" />
          <input v-model="store.search" placeholder="搜索字段名、说明或操作符" />
          <button
            v-if="store.search"
            class="icon-button icon-button--tiny"
            type="button"
            aria-label="清空搜索"
            @click="store.search = ''"
          >
            <AppIcon name="close" :size="12" />
          </button>
        </label>
        <label class="filter-toggle">
          <input v-model="store.onlyIssues" type="checkbox" />
          <span>仅看异常</span>
        </label>
        <details class="column-settings">
          <summary class="button button--secondary button--small">
            <AppIcon name="settings" :size="14" />
            字段设置
          </summary>
          <div class="column-settings__panel">
            <strong>显示列</strong>
            <label v-for="column in allColumns" :key="column.key" class="check-line">
              <input
                type="checkbox"
                :checked="!store.hiddenColumns.includes(column.key)"
                @change="store.toggleColumn(column.key)"
              />
              <span>{{ column.label }}</span>
            </label>
          </div>
        </details>
        <button class="button button--primary button--small" type="button" @click="insertAt(1)">
          <AppIcon name="plus" :size="14" />
          新增字段
        </button>
      </div>
    </div>

    <div v-if="selected.length" class="bulk-bar">
      <span>已选择 <strong>{{ selected.length }}</strong> 个字段</span>
      <button class="text-button text-button--inline" type="button" @click="insertAt(0)">上方插入</button>
      <button class="text-button text-button--inline" type="button" @click="insertAt(1)">下方插入</button>
      <button class="text-button text-button--inline" type="button" :disabled="selected.length !== 1" @click="duplicateSelected">
        复制字段
      </button>
      <button class="text-button text-button--inline" type="button" :disabled="selected.length !== 1" @click="moveSelected(-1)">
        上移
      </button>
      <button class="text-button text-button--inline" type="button" :disabled="selected.length !== 1" @click="moveSelected(1)">
        下移
      </button>
      <button class="text-button text-button--danger" type="button" @click="deleteSelected">删除</button>
      <button class="text-button text-button--inline" type="button" @click="clearSelection">取消选择</button>
    </div>

    <div ref="gridRef" class="attribute-grid-scroll" @paste="onPaste">
      <table class="attribute-grid" :style="{ width: `${tableWidth}px` }">
        <colgroup>
          <col style="width: 42px" />
          <col style="width: 34px" />
          <col style="width: 64px" />
          <col
            v-for="column in visibleColumns"
            :key="column.key"
            :style="{ width: `${store.columnWidths[column.key] ?? column.width}px` }"
          />
          <col style="width: 74px" />
        </colgroup>
        <thead>
          <tr>
            <th class="grid-check">
              <input type="checkbox" :checked="allSelected" @change="toggleAll" />
            </th>
            <th class="grid-index">#</th>
            <th class="grid-status">状态</th>
            <th
              v-for="column in visibleColumns"
              :key="column.key"
              :class="['grid-head', { 'grid-head--center': column.align === 'center' }]"
            >
              <button class="grid-sort" type="button" @click="setSort(column.key)">
                {{ column.label }}
                <AppIcon
                  v-if="store.sortKey === column.key"
                  :name="store.sortDirection === 'asc' ? 'arrow-up' : 'arrow-down'"
                  :size="12"
                />
              </button>
              <span class="column-resizer" @pointerdown="resizeColumn(column.key, $event)" />
            </th>
            <th class="grid-actions">操作</th>
          </tr>
        </thead>
        <tbody>
          <tr
            v-for="(row, position) in rows"
            :key="`${row.index}-${row.attribute.name}`"
            :data-row-index="row.index"
            :class="{
              'row--selected': selected.includes(row.index),
              'row--drop': dropIndex === row.index,
              'row--dragging': dragIndex === row.index,
            }"
            @dragover.prevent="dropIndex = row.index"
            @drop="dropRow(row.index)"
          >
            <td class="grid-check">
              <div class="row-check-wrap">
                <span
                  class="drag-handle"
                  draggable="true"
                  title="拖动调整字段顺序"
                  @dragstart="dragStart(row.index, $event)"
                  @dragend="dragIndex = null; dropIndex = null"
                >
                  <AppIcon name="more" :size="13" />
                </span>
                <input
                  type="checkbox"
                  :checked="selected.includes(row.index)"
                  @change="toggleRow(row.index, $event)"
                  @click.stop
                />
              </div>
            </td>
            <td class="grid-index">{{ position + 1 }}</td>
            <td class="grid-status">
              <button
                class="status-button"
                :class="{
                  'status-button--error': (rowDiagnostics.get(row.index)?.errors ?? 0) > 0,
                  'status-button--warning':
                    !(rowDiagnostics.get(row.index)?.errors ?? 0) &&
                    (rowDiagnostics.get(row.index)?.warnings ?? 0) > 0,
                }"
                type="button"
                :title="statusTitle(row.index)"
                @click="store.diagnosticsOpen = true"
              >
                <AppIcon
                  :name="
                    (rowDiagnostics.get(row.index)?.errors ?? 0) > 0
                      ? 'alert'
                      : (rowDiagnostics.get(row.index)?.warnings ?? 0) > 0
                        ? 'info'
                        : 'check'
                  "
                  :size="14"
                />
              </button>
            </td>
            <template v-for="column in visibleColumns" :key="column.key">
              <td
                v-if="column.key === 'entity'"
                :data-col="column.key"
                :class="{ 'cell--active': activeCellClass(row.index, column.key) }"
              >
                <select
                  class="cell-select font-mono"
                  :value="row.attribute.entity"
                  @focus="focusCell(row.index, column.key)"
                  @change="updateCell(row.index, 'entity', $event)"
                >
                  <option v-for="entity in file.doc.entity" :key="entity.name" :value="entity.name">
                    {{ entity.name }}
                  </option>
                </select>
              </td>
              <td
                v-else-if="['display_selected', 'required', 'copyable'].includes(column.key as string)"
                :data-col="column.key"
                :class="['cell--center', { 'cell--active': activeCellClass(row.index, column.key) }]"
              >
                <input
                  type="checkbox"
                  :checked="Boolean(row.attribute[column.key as 'display_selected' | 'required' | 'copyable'])"
                  @focus="focusCell(row.index, column.key)"
                  @change="updateBoolean(row.index, column.key as keyof MetaAttribute, ($event.target as HTMLInputElement).checked)"
                />
              </td>
              <td
                v-else-if="column.key === 'search_type'"
                :data-col="column.key"
                :class="{ 'cell--active': activeCellClass(row.index, column.key) }"
              >
                <select
                  class="cell-select"
                  :value="row.attribute.search_type ?? ''"
                  @focus="focusCell(row.index, column.key)"
                  @change="updateCell(row.index, 'search_type', $event)"
                >
                  <option value="">默认</option>
                  <option v-for="type in SEARCH_TYPES" :key="type" :value="type">{{ type }}</option>
                </select>
              </td>
              <td
                v-else-if="column.key === 'operators'"
                :data-col="column.key"
                :class="['cell--operators', { 'cell--active': activeCellClass(row.index, column.key) }]"
                @click="openRow(row.index)"
              >
                <div class="operator-chips">
                  <span
                    v-for="operator in row.attribute.operators.slice(0, 3)"
                    :key="operator"
                    class="mini-chip"
                  >
                    {{ operator }}
                  </span>
                  <span v-if="row.attribute.operators.length > 3" class="mini-chip mini-chip--more">
                    +{{ row.attribute.operators.length - 3 }}
                  </span>
                  <span v-if="row.attribute.operators.length === 0" class="cell-placeholder">未配置</span>
                </div>
              </td>
              <td
                v-else
                :data-col="column.key"
                :class="{ 'cell--active': activeCellClass(row.index, column.key) }"
              >
                <input
                  v-if="column.key === 'column_type'"
                  class="cell-input font-mono"
                  list="grid-type-list"
                  :value="row.attribute.column_type"
                  @focus="focusCell(row.index, column.key)"
                  @change="updateCell(row.index, 'column_type', $event)"
                  @keydown.enter.prevent="moveVertical(row.index, column.key, 1)"
                  @keydown.down.prevent="moveVertical(row.index, column.key, 1)"
                  @keydown.up.prevent="moveVertical(row.index, column.key, -1)"
                />
                <input
                  v-else
                  class="cell-input"
                  :class="{ 'font-mono': ['name', 'column_name'].includes(column.key as string) }"
                  :value="String(row.attribute[column.key as keyof MetaAttribute] ?? '')"
                  @focus="focusCell(row.index, column.key)"
                  @change="updateCell(row.index, column.key as keyof MetaAttribute, $event)"
                  @keydown.enter.prevent="moveVertical(row.index, column.key, 1)"
                  @keydown.down.prevent="moveVertical(row.index, column.key, 1)"
                  @keydown.up.prevent="moveVertical(row.index, column.key, -1)"
                />
              </td>
            </template>
            <td class="grid-actions">
              <button class="icon-button icon-button--tiny" type="button" title="编辑字段" @click="openRow(row.index)">
                <AppIcon name="chevron-right" :size="15" />
              </button>
            </td>
          </tr>
        </tbody>
      </table>

      <div v-if="rows.length === 0" class="grid-empty">
        <span class="grid-empty__icon"><AppIcon name="table" :size="30" /></span>
        <strong>{{ store.search || store.onlyIssues ? '没有匹配的字段' : '这个实体还没有字段' }}</strong>
        <p>
          {{
            store.search || store.onlyIssues
              ? '调整搜索词或关闭“仅看异常”。'
              : '新增字段后即可在表格内直接编辑，也可以粘贴 Excel 单元格区域。'
          }}
        </p>
        <button
          v-if="!store.search && !store.onlyIssues"
          class="button button--primary"
          type="button"
          @click="insertAt(1)"
        >
          <AppIcon name="plus" :size="15" /> 新增字段
        </button>
      </div>
    </div>
    <datalist id="grid-type-list">
      <option v-for="type in COLUMN_TYPE_SUGGESTIONS" :key="type" :value="type" />
    </datalist>
    <div class="grid-footer">
      <span>{{ rows.length }} 行</span>
      <span>提示：支持从 Excel / 飞书表格粘贴多行多列；Enter/↑/↓ 移动行</span>
      <span v-if="file.activeEntity === '__all__'">跨实体视图可直接修改字段所属实体</span>
    </div>
  </div>
</template>
