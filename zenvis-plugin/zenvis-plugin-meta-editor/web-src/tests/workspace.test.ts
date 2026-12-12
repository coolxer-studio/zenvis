import { createPinia, setActivePinia } from 'pinia';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { serializeMeta } from '../src/domain/json';
import { useWorkspaceStore } from '../src/stores/workspace';
import { validDocument } from './helpers';

describe('workspace store', () => {
  beforeEach(() => {
    setActivePinia(createPinia());
    window.localStorage.clear();
    vi.useFakeTimers();
  });

  afterEach(() => {
    vi.useRealTimers();
    window.localStorage.clear();
  });

  it('imports multiple files and derives a unique file name', () => {
    const store = useWorkspaceStore();
    const text = serializeMeta(validDocument());
    store.importItems([
      { fileName: 'same.json', text },
      { fileName: 'same.json', text },
    ]);
    expect(store.files).toHaveLength(2);
    expect(store.files[0].fileName).toBe('same.json');
    expect(store.files[1].fileName).toBe('same-2.json');
    expect(store.activeFileId).toBe(store.files[1].id);
  });

  it('replaces a same-named file when explicitly requested', () => {
    const store = useWorkspaceStore();
    const text = serializeMeta(validDocument());
    store.importItems([{ fileName: 'same.json', text }]);
    const originalId = store.files[0].id;
    store.importItems([{ fileName: 'same.json', text: `${text}\n` }], true);
    expect(store.files).toHaveLength(1);
    expect(store.files[0].id).toBe(originalId);
  });

  it('keeps invalid JSON in config mode and blocks the visual view', () => {
    const store = useWorkspaceStore();
    store.importItems([{ fileName: 'broken.json', text: '{\n  "entity": [\n}' }]);
    const file = store.currentFile;
    expect(file?.parseError).toBeDefined();
    expect(file?.mode).toBe('config');
    store.setMode(file!.id, 'visual');
    expect(store.currentFile?.mode).toBe('config');
  });

  it('preserves unknown fields through visual edits', () => {
    const store = useWorkspaceStore();
    const doc = validDocument();
    const raw = JSON.parse(serializeMeta(doc));
    raw.custom_root = { keep: true };
    raw.entity[0].custom_entity = 'keep-me';
    raw.attribute[0].custom_attribute = [1, 2];
    store.importItems([{ fileName: 'meta.json', text: JSON.stringify(raw) }]);
    const file = store.currentFile!;

    store.updateAttributeCell(0, 'label', '新的展示名');
    const serialized = JSON.parse(file.text);
    expect(serialized.custom_root).toEqual({ keep: true });
    expect(serialized.entity[0].custom_entity).toBe('keep-me');
    expect(serialized.attribute[0].custom_attribute).toEqual([1, 2]);
    expect(serialized.attribute[0].label).toBe('新的展示名');
    expect(file.text).toContain('\n  "entity"');
  });

  it('clears legacy theme state and restores the workspace in light mode', () => {
    const text = serializeMeta(validDocument());
    window.localStorage.setItem('zenvis.meta-editor.theme.v1', 'dark');
    window.localStorage.setItem(
      'zenvis.meta-editor.workspace.v1',
      JSON.stringify({
        activeFileId: 'legacy-file',
        files: [{ id: 'legacy-file', fileName: 'legacy.json', text }],
        columnWidths: {},
        hiddenColumns: [],
        theme: 'dark',
      }),
    );
    document.documentElement.dataset.theme = 'dark';

    const store = useWorkspaceStore();
    store.hydrate();

    expect(window.localStorage.getItem('zenvis.meta-editor.theme.v1')).toBeNull();
    expect(store.files).toHaveLength(1);
    expect(store.currentFile?.fileName).toBe('legacy.json');
    expect(document.documentElement.dataset.theme).toBeUndefined();
  });

  it('undoes and redoes visual edits with history snapshots', () => {
    const store = useWorkspaceStore();
    store.importItems([{ fileName: 'meta.json', text: serializeMeta(validDocument()) }]);
    const file = store.currentFile!;
    const before = file.text;

    store.updateAttributeCell(0, 'label', '修改后');
    const after = file.text;
    expect(after).not.toBe(before);
    expect(store.canUndo(file)).toBe(true);

    store.undo(file.id);
    expect(file.text).toBe(before);
    expect(store.canRedo(file)).toBe(true);

    store.redo(file.id);
    expect(file.text).toBe(after);
  });

  it('merges batch cell updates into a single undo step', () => {
    const store = useWorkspaceStore();
    store.importItems([{ fileName: 'meta.json', text: serializeMeta(validDocument()) }]);
    const file = store.currentFile!;
    const before = file.text;

    store.updateAttributesBatch([
      { index: 0, column: 'label', value: '批量展示名' },
      { index: 0, column: 'description', value: '批量说明' },
    ]);
    expect(file.doc.attribute[0].label).toBe('批量展示名');
    expect(file.doc.attribute[0].description).toBe('批量说明');
    store.undo(file.id);
    expect(file.text).toBe(before);
  });

  it('routes diagnostics to the affected entity and field', () => {
    const store = useWorkspaceStore();
    const doc = validDocument();
    doc.entity.push({ ...doc.entity[0] });
    store.importItems([{ fileName: 'meta.json', text: serializeMeta(doc) }]);
    const diagnostic = store.diagnostics.find((item) => item.code === 'META_DUPLICATE_ENTITY');
    expect(diagnostic?.focus?.entityName).toBe('user_event');
    store.focusDiagnostic(diagnostic!);
    expect(store.currentFile?.mode).toBe('visual');
    expect(store.currentFile?.activeEntity).toBe('user_event');
  });

  it('blocks deleting an operator that is still referenced', () => {
    const store = useWorkspaceStore();
    store.importItems([{ fileName: 'meta.json', text: serializeMeta(validDocument()) }]);
    const file = store.currentFile!;
    const index = file.doc.operator.findIndex((operator) => operator.name === 'equal');
    expect(store.deleteOperator(index)).toBe(false);
    expect(file.doc.operator.some((operator) => operator.name === 'equal')).toBe(true);
  });
});
