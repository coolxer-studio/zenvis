import { computed, reactive, ref, watch } from 'vue';
import { defineStore } from 'pinia';
import { DEFAULT_OPERATORS, STORAGE_KEYS } from '../domain/constants';
import { createAttribute, createDocument, createEntity, createOperator, uniqueAttributeName, uniqueEntityName } from '../domain/defaults';
import { copyText, downloadText, exportWorkspaceZip } from '../domain/export';
import { normalizeFileName, deriveFileName } from '../domain/identifiers';
import { cloneDocument, emptyDocument, parseMetaText, prettyPrint, serializeMeta } from '../domain/json';
import { moveItem } from '../domain/grid';
import { normalizeDocument } from '../domain/normalize';
import { validateMetaFiles } from '../domain/validation';
import type {
  Diagnostic,
  DiagnosticFocus,
  HistorySnapshot,
  ImportItem,
  MetaAttribute,
  MetaDocument,
  MetaEntity,
  MetaOperator,
  WorkspaceFile,
} from '../domain/types';
import { useNotify } from '../composables/use-notify';

interface SavedWorkspace {
  activeFileId: string;
  files: Array<{ id: string; fileName: string; text: string }>;
  columnWidths: Record<string, number>;
  hiddenColumns: string[];
}

const LEGACY_THEME_STORAGE_KEY = 'zenvis.meta-editor.theme.v1';

export const DEFAULT_COLUMN_WIDTHS: Record<string, number> = {
  entity: 150,
  name: 170,
  column_name: 170,
  label: 150,
  column_type: 150,
  display_selected: 86,
  required: 72,
  copyable: 80,
  search_type: 110,
  operators: 250,
  description: 320,
  status: 74,
};

const MAX_FILES = 50;
const MAX_FILE_BYTES = 20 * 1024 * 1024;
const HISTORY_LIMIT = 100;
const TEXT_SESSION_MS = 850;

function uid(prefix: string): string {
  const random =
    typeof crypto !== 'undefined' && 'randomUUID' in crypto
      ? crypto.randomUUID()
      : `${Date.now()}-${Math.random().toString(16).slice(2)}`;
  return `${prefix}-${random}`;
}

function snapshot(file: WorkspaceFile, label: string): HistorySnapshot {
  return {
    text: file.text,
    doc: cloneDocument(file.doc),
    label,
  };
}

function makeFile(fileName: string, text: string, id = uid('file'), mode?: 'visual' | 'config'): WorkspaceFile {
  let doc = emptyDocument();
  let parseError: WorkspaceFile['parseError'];
  try {
    doc = parseMetaText(text);
  } catch (error) {
    parseError =
      error instanceof Error && 'failure' in error
        ? (error as { failure: WorkspaceFile['parseError'] }).failure
        : { message: String(error), line: 1, column: 1 };
  }
  const file: WorkspaceFile = {
    id,
    fileName,
    text,
    doc,
    parseError,
    mode: mode ?? (parseError ? 'config' : 'visual'),
    activeEntity: doc.entity[0]?.name ?? '__all__',
    navSection: 'fields',
    history: [],
    historyIndex: 0,
  };
  file.history = [snapshot(file, '初始状态')];
  file.historyIndex = 0;
  return file;
}

export const useWorkspaceStore = defineStore('meta-workspace', () => {
  const notify = useNotify();
  const files = ref<WorkspaceFile[]>([]);
  const activeFileId = ref('');
  const columnWidths = reactive<Record<string, number>>({ ...DEFAULT_COLUMN_WIDTHS });
  const hiddenColumns = ref<string[]>([]);
  const search = ref('');
  const onlyIssues = ref(false);
  const sortKey = ref<string>('');
  const sortDirection = ref<'asc' | 'desc'>('asc');
  const diagnosticsOpen = ref(false);
  const focusTarget = ref<(DiagnosticFocus & { fileId: string; nonce: number }) | null>(null);
  const storageWarning = ref('');
  const hydrated = ref(false);

  const textSessions = new Map<string, { timer: number; baseIndex: number }>();
  let saveTimer = 0;

  const currentFile = computed(() => files.value.find((file) => file.id === activeFileId.value) ?? null);

  const metaDiagnostics = computed(() => {
    const validFiles = files.value
      .filter((file) => !file.parseError)
      .map((file) => ({ id: file.id, fileName: file.fileName, doc: file.doc }));
    return validateMetaFiles(validFiles);
  });

  const diagnostics = computed<Diagnostic[]>(() => {
    const list = [...metaDiagnostics.value];
    for (const file of files.value) {
      if (!file.parseError) {
        continue;
      }
      list.push({
        id: `${file.id}:parse`,
        code: 'META_JSON_SYNTAX',
        severity: 'error',
        path: '$',
        message: `JSON 解析失败：${file.parseError.message}`,
        hint: `定位到第 ${file.parseError.line} 行第 ${file.parseError.column} 列；修正后才能切换可视化视图。`,
        fileId: file.id,
        fileName: file.fileName,
      });
    }
    return list;
  });

  const diagnosticsByFile = computed(() => {
    const map = new Map<string, Diagnostic[]>();
    for (const diagnostic of diagnostics.value) {
      if (!diagnostic.fileId) {
        continue;
      }
      const list = map.get(diagnostic.fileId) ?? [];
      list.push(diagnostic);
      map.set(diagnostic.fileId, list);
    }
    return map;
  });

  const currentDiagnostics = computed(() =>
    activeFileId.value ? diagnosticsByFile.value.get(activeFileId.value) ?? [] : [],
  );

  const errorCountByFile = computed(() => {
    const map = new Map<string, number>();
    for (const [fileId, list] of diagnosticsByFile.value) {
      map.set(fileId, list.filter((item) => item.severity === 'error').length);
    }
    return map;
  });

  const totalErrors = computed(() => diagnostics.value.filter((item) => item.severity === 'error').length);
  const totalWarnings = computed(() => diagnostics.value.filter((item) => item.severity === 'warning').length);

  function fileById(fileId: string): WorkspaceFile | undefined {
    return files.value.find((file) => file.id === fileId);
  }

  function scheduleSave() {
    if (!hydrated.value) {
      return;
    }
    window.clearTimeout(saveTimer);
    saveTimer = window.setTimeout(() => {
      const payload: SavedWorkspace = {
        activeFileId: activeFileId.value,
        files: files.value.map((file) => ({ id: file.id, fileName: file.fileName, text: file.text })),
        columnWidths: { ...columnWidths },
        hiddenColumns: hiddenColumns.value,
      };
      try {
        localStorage.setItem(STORAGE_KEYS.workspace, JSON.stringify(payload));
        storageWarning.value = '';
      } catch {
        storageWarning.value = '浏览器本地存储空间不足，当前修改仍保留在内存中，请及时导出。';
      }
    }, 450);
  }

  function hydrate() {
    try {
      localStorage.removeItem(LEGACY_THEME_STORAGE_KEY);
      document.documentElement.removeAttribute('data-theme');
      const raw = localStorage.getItem(STORAGE_KEYS.workspace);
      if (raw) {
        const saved = JSON.parse(raw) as Partial<SavedWorkspace>;
        files.value = (saved.files ?? []).map((file) =>
          makeFile(file.fileName, file.text, file.id),
        );
        activeFileId.value =
          saved.activeFileId && files.value.some((file) => file.id === saved.activeFileId)
            ? saved.activeFileId
            : files.value[0]?.id ?? '';
        if (saved.columnWidths) {
          Object.assign(columnWidths, DEFAULT_COLUMN_WIDTHS, saved.columnWidths);
        }
        hiddenColumns.value = Array.isArray(saved.hiddenColumns) ? saved.hiddenColumns : [];
      }
    } catch {
      storageWarning.value = '无法读取本地工作区，已从空工作区开始。';
    }
    hydrated.value = true;
  }

  function pushSnapshot(file: WorkspaceFile, label: string) {
    const current = file.history[file.historyIndex];
    const next = snapshot(file, label);
    if (current && current.text === next.text) {
      return;
    }
    file.history = file.history.slice(0, file.historyIndex + 1);
    file.history.push(next);
    if (file.history.length > HISTORY_LIMIT) {
      file.history.shift();
    }
    file.historyIndex = file.history.length - 1;
  }

  function finalizeTextSession(file: WorkspaceFile) {
    const session = textSessions.get(file.id);
    if (!session) {
      return;
    }
    window.clearTimeout(session.timer);
    textSessions.delete(file.id);
    pushSnapshot(file, '编辑配置文本');
  }

  function restoreSnapshot(file: WorkspaceFile) {
    const entry = file.history[file.historyIndex];
    if (!entry) {
      return;
    }
    file.text = entry.text;
    file.doc = cloneDocument(entry.doc);
    try {
      file.doc = parseMetaText(entry.text);
      file.parseError = undefined;
    } catch (error) {
      file.parseError =
        error instanceof Error && 'failure' in error
          ? (error as { failure: WorkspaceFile['parseError'] }).failure
          : { message: String(error), line: 1, column: 1 };
      file.mode = 'config';
    }
  }

  function canUndo(file: WorkspaceFile) {
    return file.historyIndex > 0;
  }

  function canRedo(file: WorkspaceFile) {
    return file.historyIndex < file.history.length - 1;
  }

  function undo(fileId = activeFileId.value) {
    const file = fileById(fileId);
    if (!file) {
      return;
    }
    finalizeTextSession(file);
    if (!canUndo(file)) {
      return;
    }
    file.historyIndex -= 1;
    restoreSnapshot(file);
  }

  function redo(fileId = activeFileId.value) {
    const file = fileById(fileId);
    if (!file) {
      return;
    }
    finalizeTextSession(file);
    if (!canRedo(file)) {
      return;
    }
    file.historyIndex += 1;
    restoreSnapshot(file);
  }

  function setActive(fileId: string) {
    if (files.value.some((file) => file.id === fileId)) {
      activeFileId.value = fileId;
    }
  }

  function setMode(fileId: string, mode: 'visual' | 'config') {
    const file = fileById(fileId);
    if (!file) {
      return;
    }
    if (mode === 'visual') {
      try {
        file.doc = parseMetaText(file.text);
        file.parseError = undefined;
      } catch (error) {
        file.parseError =
          error instanceof Error && 'failure' in error
            ? (error as { failure: WorkspaceFile['parseError'] }).failure
            : { message: String(error), line: 1, column: 1 };
        notify.error('JSON 尚未通过语法校验，不能切换到可视化视图');
        return;
      }
    }
    file.mode = mode;
  }

  function updateText(fileId: string, text: string) {
    const file = fileById(fileId);
    if (!file) {
      return;
    }
    if (!textSessions.has(file.id)) {
      file.history = file.history.slice(0, file.historyIndex + 1);
      const timer = window.setTimeout(() => {
        const current = fileById(fileId);
        if (current) {
          finalizeTextSession(current);
        }
      }, TEXT_SESSION_MS);
      textSessions.set(file.id, { timer, baseIndex: file.historyIndex });
    } else {
      const session = textSessions.get(file.id)!;
      window.clearTimeout(session.timer);
      session.timer = window.setTimeout(() => {
        const current = fileById(fileId);
        if (current) {
          finalizeTextSession(current);
        }
      }, TEXT_SESSION_MS);
    }
    file.text = text;
    try {
      file.doc = parseMetaText(text);
      file.parseError = undefined;
    } catch (error) {
      file.parseError =
        error instanceof Error && 'failure' in error
          ? (error as { failure: WorkspaceFile['parseError'] }).failure
          : { message: String(error), line: 1, column: 1 };
    }
  }

  function formatCurrent() {
    const file = currentFile.value;
    if (!file) {
      return;
    }
    finalizeTextSession(file);
    try {
      file.text = prettyPrint(file.text);
      file.doc = parseMetaText(file.text);
      file.parseError = undefined;
      pushSnapshot(file, '格式化 JSON');
      notify.success('已按 2 空格缩进格式化当前文件');
    } catch {
      notify.error('JSON 语法有误，无法格式化');
    }
  }

  function updateDocument(fileId: string, label: string, mutate: (doc: MetaDocument) => void) {
    const file = fileById(fileId);
    if (!file) {
      return;
    }
    finalizeTextSession(file);
    const next = cloneDocument(file.doc);
    mutate(next);
    file.doc = next;
    file.text = serializeMeta(next);
    file.parseError = undefined;
    file.mode = 'visual';
    pushSnapshot(file, label);
  }

  function importItems(items: ImportItem[], replaceDuplicates = false) {
    const errors: string[] = [];
    let added = 0;
    let renamed = 0;
    for (const item of items) {
      if (files.value.length >= MAX_FILES) {
        errors.push(`最多同时编辑 ${MAX_FILES} 个文件`);
        break;
      }
      if (new Blob([item.text]).size > MAX_FILE_BYTES) {
        errors.push(`${item.fileName || '粘贴内容'} 超过 20 MB`);
        continue;
      }
      let parsedDoc: MetaDocument | null = null;
      try {
        parsedDoc = parseMetaText(item.text);
      } catch {
        parsedDoc = null;
      }
      const desired = normalizeFileName(
        item.fileName || (parsedDoc?.entity[0]?.name ? `${parsedDoc.entity[0].name}.json` : 'meta.json'),
      );
      const existing = files.value.find((file) => file.fileName.toLowerCase() === desired.toLowerCase());
      if (existing && replaceDuplicates) {
        const index = files.value.indexOf(existing);
        files.value.splice(index, 1, makeFile(desired, item.text, existing.id));
        activeFileId.value = existing.id;
        added += 1;
        continue;
      }
      const fileName = existing
        ? deriveFileName(desired.replace(/\.json$/i, ''), files.value.map((file) => file.fileName))
        : desired;
      if (existing) {
        renamed += 1;
      }
      const file = makeFile(fileName, item.text);
      files.value.push(file);
      activeFileId.value = file.id;
      added += 1;
      if (file.parseError) {
        notify.warning(`${fileName} 已导入配置视图，但 JSON 语法有误`);
      }
    }
    if (added) {
      notify.success(
        `已导入 ${added} 个 Meta 文件${renamed ? `，${renamed} 个同名文件已自动改名` : ''}`,
      );
    }
    for (const error of errors) {
      notify.error(error);
    }
    return { added, errors };
  }

  function createNewFile() {
    if (files.value.length >= MAX_FILES) {
      notify.error(`最多同时编辑 ${MAX_FILES} 个文件`);
      return;
    }
    const doc = createDocument();
    const fileName = deriveFileName(doc.entity[0].name, files.value.map((file) => file.fileName));
    const file = makeFile(fileName, serializeMeta(doc));
    files.value.push(file);
    activeFileId.value = file.id;
    notify.success('已新建 Meta 文件');
  }

  function renameFile(fileId: string, name: string) {
    const file = fileById(fileId);
    if (!file) {
      return false;
    }
    const normalized = normalizeFileName(name);
    if (
      normalized !== name.trim() ||
      files.value.some((item) => item.id !== fileId && item.fileName.toLowerCase() === normalized.toLowerCase())
    ) {
      notify.error('文件名必须使用安全的 .json 名称，且在工作区内唯一');
      return false;
    }
    file.fileName = normalized;
    return true;
  }

  function deleteFile(fileId: string) {
    const index = files.value.findIndex((file) => file.id === fileId);
    if (index < 0) {
      return;
    }
    files.value.splice(index, 1);
    if (activeFileId.value === fileId) {
      activeFileId.value = files.value[Math.min(index, files.value.length - 1)]?.id ?? '';
    }
  }

  function addEntity() {
    const file = currentFile.value;
    if (!file) {
      return;
    }
    const name = uniqueEntityName(file.doc);
    const entity = createEntity(name, '新实体');
    updateDocument(file.id, '新增实体', (doc) => {
      doc.entity.push(entity);
    });
    file.activeEntity = name;
    file.navSection = 'fields';
  }

  function updateEntity(entityIndex: number, entity: MetaEntity) {
    const file = currentFile.value;
    if (!file) {
      return;
    }
    const previous = file.doc.entity[entityIndex];
    updateDocument(file.id, '修改实体', (doc) => {
      doc.entity[entityIndex] = cloneDocument(entity);
      if (previous && previous.name !== entity.name) {
        doc.attribute.forEach((attribute) => {
          if (attribute.entity === previous.name) {
            attribute.entity = entity.name;
          }
        });
      }
    });
    if (previous && previous.name !== entity.name && file.activeEntity === previous.name) {
      file.activeEntity = entity.name;
    }
  }

  function deleteEntity(entityIndex: number) {
    const file = currentFile.value;
    if (!file) {
      return;
    }
    const entity = file.doc.entity[entityIndex];
    updateDocument(file.id, '删除实体及其字段', (doc) => {
      doc.entity.splice(entityIndex, 1);
      doc.attribute = doc.attribute.filter((attribute) => attribute.entity !== entity?.name);
    });
    if (file.activeEntity === entity?.name) {
      file.activeEntity = file.doc.entity[0]?.name ?? '__all__';
    }
  }

  function activeEntityForNewAttribute(file: WorkspaceFile): string {
    if (file.activeEntity !== '__all__') {
      return file.activeEntity;
    }
    return file.doc.entity[0]?.name ?? '';
  }

  function addAttribute(options: { insertAt?: number; entityName?: string } = {}) {
    const file = currentFile.value;
    if (!file) {
      return;
    }
    const entityName = options.entityName || activeEntityForNewAttribute(file);
    if (!entityName) {
      notify.error('请先创建实体');
      return;
    }
    const name = uniqueAttributeName(file.doc, entityName);
    const attribute = createAttribute(entityName, name, 'String', '新字段');
    updateDocument(file.id, '新增字段', (doc) => {
      const at = options.insertAt ?? doc.attribute.length;
      doc.attribute.splice(at, 0, attribute);
    });
    requestAnimationFrame(() => {
      const index = file.doc.attribute.findIndex((item) => item.name === name && item.entity === entityName);
      focusCell(file.id, index, 'name');
    });
  }

  function duplicateAttribute(attributeIndex: number) {
    const file = currentFile.value;
    if (!file) {
      return;
    }
    const source = file.doc.attribute[attributeIndex];
    if (!source) {
      return;
    }
    const name = uniqueAttributeName(file.doc, source.entity, `${source.name}_copy`);
    const copy = cloneDocument(source);
    copy.id = undefined;
    copy.name = name;
    copy.label = `${source.label} 副本`;
    copy.column_name = name;
    updateDocument(file.id, '复制字段', (doc) => {
      doc.attribute.splice(attributeIndex + 1, 0, copy);
    });
  }

  function deleteAttributes(indices: number[]) {
    const file = currentFile.value;
    if (!file || !indices.length) {
      return;
    }
    const unique = [...new Set(indices)].sort((a, b) => b - a);
    updateDocument(file.id, '删除字段', (doc) => {
      for (const index of unique) {
        doc.attribute.splice(index, 1);
      }
    });
  }

  function updateAttribute(attributeIndex: number, attribute: MetaAttribute) {
    const file = currentFile.value;
    if (!file) {
      return;
    }
    updateDocument(file.id, '修改字段', (doc) => {
      doc.attribute[attributeIndex] = cloneDocument(attribute);
    });
  }

  function updateAttributeCell(
    attributeIndex: number,
    column: keyof MetaAttribute,
    value: MetaAttribute[keyof MetaAttribute],
  ) {
    const file = currentFile.value;
    if (!file) {
      return;
    }
    updateDocument(file.id, '编辑表格单元格', (doc) => {
      const attribute = doc.attribute[attributeIndex];
      if (attribute) {
        (attribute as unknown as Record<string, unknown>)[column] = value;
      }
    });
  }

  function updateAttributesBatch(
    updates: Array<{ index: number; column: keyof MetaAttribute; value: MetaAttribute[keyof MetaAttribute] }>,
  ) {
    const file = currentFile.value;
    if (!file || !updates.length) {
      return;
    }
    updateDocument(file.id, '批量粘贴单元格', (doc) => {
      for (const update of updates) {
        const attribute = doc.attribute[update.index];
        if (attribute) {
          (attribute as unknown as Record<string, unknown>)[update.column] = update.value;
        }
      }
    });
  }

  function moveAttribute(from: number, to: number) {
    const file = currentFile.value;
    if (!file) {
      return;
    }
    updateDocument(file.id, '调整字段顺序', (doc) => {
      doc.attribute = moveItem(doc.attribute, from, to);
    });
  }

  function operatorUsage(name: string): number {
    return currentFile.value?.doc.attribute.filter((attribute) => attribute.operators.includes(name)).length ?? 0;
  }

  function addOperator(name = '', label = '') {
    const file = currentFile.value;
    if (!file) {
      return;
    }
    updateDocument(file.id, '新增操作符', (doc) => {
      doc.operator.push(createOperator(name || `operator_${doc.operator.length + 1}`, label));
    });
  }

  function updateOperator(index: number, operator: MetaOperator) {
    const file = currentFile.value;
    if (!file) {
      return;
    }
    const previous = file.doc.operator[index];
    updateDocument(file.id, '修改操作符', (doc) => {
      doc.operator[index] = cloneDocument(operator);
      if (previous && previous.name !== operator.name && operator.name) {
        doc.attribute.forEach((attribute) => {
          attribute.operators = attribute.operators.map((name) =>
            name === previous.name ? operator.name : name,
          );
        });
      }
    });
  }

  function deleteOperator(index: number): boolean {
    const file = currentFile.value;
    if (!file) {
      return false;
    }
    const operator = file.doc.operator[index];
    if (!operator) {
      return false;
    }
    const refs = file.doc.attribute.filter((attribute) => attribute.operators.includes(operator.name)).length;
    if (refs > 0) {
      notify.error(`操作符 ${operator.name} 仍被 ${refs} 个字段引用，请先移除引用`);
      return false;
    }
    updateDocument(file.id, '删除操作符', (doc) => {
      doc.operator.splice(index, 1);
    });
    return true;
  }

  function fillDefaultOperators() {
    const file = currentFile.value;
    if (!file) {
      return;
    }
    updateDocument(file.id, '补齐默认操作符', (doc) => {
      for (const name of DEFAULT_OPERATORS) {
        if (!doc.operator.some((operator) => operator.name === name)) {
          doc.operator.push(createOperator(name));
        }
      }
      doc.attribute.forEach((attribute) => {
        for (const name of attribute.operators) {
          if (!doc.operator.some((operator) => operator.name === name)) {
            doc.operator.push(createOperator(name));
          }
        }
      });
    });
  }

  function applyRepair() {
    const file = currentFile.value;
    if (!file) {
      return;
    }
    if (file.parseError) {
      notify.error('请先修正 JSON 语法错误，再应用安全修复');
      return;
    }
    const normalized = normalizeDocument(file.doc);
    if (normalized.repairs.length === 0) {
      notify.info('没有可安全修复的项目');
      return;
    }
    updateDocument(file.id, '应用安全修复', (doc) => {
      Object.assign(doc, normalized.doc);
    });
    notify.success(`已应用 ${normalized.repairs.length} 项安全修复`);
  }

  function setColumnWidth(key: string, width: number) {
    columnWidths[key] = Math.max(64, Math.round(width));
  }

  function toggleColumn(key: string) {
    hiddenColumns.value = hiddenColumns.value.includes(key)
      ? hiddenColumns.value.filter((item) => item !== key)
      : [...hiddenColumns.value, key];
  }

  function focusCell(fileId: string, attributeIndex: number, column?: DiagnosticFocus['column']) {
    const file = fileById(fileId);
    if (!file) {
      return;
    }
    activeFileId.value = fileId;
    if (file.parseError) {
      file.mode = 'config';
      return;
    }
    file.mode = 'visual';
    file.navSection = 'fields';
    const attribute = file.doc.attribute[attributeIndex];
    if (attribute) {
      file.activeEntity = attribute.entity;
    }
    focusTarget.value = { fileId, attributeIndex, column, nonce: Date.now() };
  }

  function focusDiagnostic(diagnostic: Diagnostic) {
    if (diagnostic.fileId) {
      const file = fileById(diagnostic.fileId);
      if (!file) {
        return;
      }
      activeFileId.value = diagnostic.fileId;
      if (file.parseError) {
        file.mode = 'config';
        focusTarget.value = {
          fileId: file.id,
          line: file.parseError.line,
          columnNumber: file.parseError.column,
          nonce: Date.now(),
        };
        return;
      }
      if (diagnostic.focus?.operatorIndex !== undefined) {
        file.mode = 'visual';
        file.navSection = 'operators';
        focusTarget.value = {
          ...diagnostic.focus,
          fileId: diagnostic.fileId,
          nonce: Date.now(),
        };
        return;
      }
      if (diagnostic.focus?.attributeIndex !== undefined) {
        focusCell(diagnostic.fileId, diagnostic.focus.attributeIndex, diagnostic.focus.column);
        return;
      }
      if (diagnostic.focus?.entityName) {
        file.mode = 'visual';
        file.navSection = 'fields';
        file.activeEntity = diagnostic.focus.entityName;
        return;
      }
      file.mode = 'config';
    }
  }

  async function copyCurrent() {
    const file = currentFile.value;
    if (!file) {
      return;
    }
    await copyText(file.text);
    notify.success('当前 Meta JSON 已复制');
  }

  function downloadCurrent() {
    const file = currentFile.value;
    if (!file) {
      return;
    }
    downloadText(file.text, file.fileName);
  }

  function exportAll() {
    if (!files.value.length) {
      return;
    }
    for (const file of files.value) {
      finalizeTextSession(file);
    }
    exportWorkspaceZip(files.value);
  }

  watch(
    [files, activeFileId, columnWidths, hiddenColumns],
    () => scheduleSave(),
    { deep: true },
  );

  return {
    files,
    activeFileId,
    currentFile,
    columnWidths,
    hiddenColumns,
    search,
    onlyIssues,
    sortKey,
    sortDirection,
    diagnosticsOpen,
    diagnostics,
    currentDiagnostics,
    diagnosticsByFile,
    errorCountByFile,
    totalErrors,
    totalWarnings,
    focusTarget,
    storageWarning,
    hydrated,
    hydrate,
    setActive,
    setMode,
    updateText,
    formatCurrent,
    updateDocument,
    importItems,
    createNewFile,
    renameFile,
    deleteFile,
    undo,
    redo,
    canUndo,
    canRedo,
    addEntity,
    updateEntity,
    deleteEntity,
    addAttribute,
    duplicateAttribute,
    deleteAttributes,
    updateAttribute,
    updateAttributeCell,
    updateAttributesBatch,
    moveAttribute,
    operatorUsage,
    addOperator,
    updateOperator,
    deleteOperator,
    fillDefaultOperators,
    applyRepair,
    setColumnWidth,
    toggleColumn,
    focusCell,
    focusDiagnostic,
    copyCurrent,
    downloadCurrent,
    exportAll,
  };
});
