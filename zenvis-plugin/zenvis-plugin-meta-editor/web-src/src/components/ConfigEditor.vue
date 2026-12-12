<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref, watch } from 'vue';
import { EditorState } from '@codemirror/state';
import { EditorView, keymap, lineNumbers, highlightActiveLine, highlightActiveLineGutter, drawSelection, dropCursor, rectangularSelection, crosshairCursor } from '@codemirror/view';
import { defaultKeymap, indentWithTab } from '@codemirror/commands';
import { bracketMatching, foldGutter, indentOnInput, syntaxHighlighting, defaultHighlightStyle } from '@codemirror/language';
import { closeBrackets, closeBracketsKeymap } from '@codemirror/autocomplete';
import { searchKeymap, highlightSelectionMatches } from '@codemirror/search';
import { json, jsonParseLinter } from '@codemirror/lang-json';
import { linter, lintGutter } from '@codemirror/lint';
import { useWorkspaceStore } from '../stores/workspace';

const props = defineProps<{ fileId: string; modelValue: string }>();
const store = useWorkspaceStore();
const host = ref<HTMLDivElement | null>(null);
let view: EditorView | null = null;
let applyingExternal = false;

const lightTheme = EditorView.theme({
  '&': {
    height: '100%',
    backgroundColor: 'var(--color-surface)',
    color: 'var(--color-text)',
    fontSize: '13px',
  },
  '.cm-scroller': {
    fontFamily: 'var(--font-mono)',
    lineHeight: '1.65',
    overflow: 'auto',
  },
  '.cm-content': { padding: '14px 0', caretColor: 'var(--color-primary)' },
  '.cm-line': { padding: '0 18px 0 10px' },
  '.cm-gutters': {
    backgroundColor: 'var(--color-surface-subtle)',
    color: 'var(--color-text-tertiary)',
    borderRight: '1px solid var(--color-border)',
  },
  '.cm-activeLine': { backgroundColor: 'var(--color-primary-soft)' },
  '.cm-activeLineGutter': { backgroundColor: 'var(--color-primary-soft)', color: 'var(--color-primary)' },
  '.cm-foldPlaceholder': { backgroundColor: 'var(--color-surface-muted)', border: 'none', color: 'var(--color-text-secondary)' },
  '.cm-selectionBackground, ::selection': { backgroundColor: 'var(--color-selection) !important' },
  '.cm-searchMatch': { backgroundColor: 'var(--color-warning-soft)' },
  '.cm-searchMatch.cm-searchMatch-selected': { backgroundColor: 'var(--color-warning-selection)' },
  '.cm-tooltip': {
    backgroundColor: 'var(--color-surface-overlay)',
    border: '1px solid var(--color-border)',
    boxShadow: 'var(--shadow-md)',
  },
  '.cm-panels': { backgroundColor: 'var(--color-surface-subtle)', color: 'var(--color-text)' },
  '.cm-panel input': {
    backgroundColor: 'var(--color-surface)',
    border: '1px solid var(--color-border)',
    borderRadius: '6px',
    padding: '4px 8px',
  },
  '.cm-diagnostic-error': { borderLeftColor: 'var(--color-danger)' },
  '.cm-lintRange-error': { textDecorationColor: 'var(--color-danger)' },
});

function customUndo() {
  store.undo(props.fileId);
  return true;
}

function customRedo() {
  store.redo(props.fileId);
  return true;
}

function applyFocus(target: (typeof store.focusTarget)) {
  if (!view || !target || target.fileId !== props.fileId || !target.line) {
    return;
  }
  const lines = view.state.doc.toString().split('\n');
  let position = 0;
  for (let index = 0; index < Math.min(target.line - 1, lines.length); index += 1) {
    position += lines[index].length + 1;
  }
  position += Math.max(0, (target.columnNumber ?? 1) - 1);
  const safe = Math.min(position, view.state.doc.length);
  view.dispatch({
    selection: { anchor: safe },
    scrollIntoView: true,
  });
  view.focus();
}

onMounted(() => {
  if (!host.value) {
    return;
  }
  const state = EditorState.create({
    doc: props.modelValue,
    extensions: [
      lineNumbers(),
      highlightActiveLineGutter(),
      highlightActiveLine(),
      drawSelection(),
      dropCursor(),
      rectangularSelection(),
      crosshairCursor(),
      foldGutter(),
      bracketMatching(),
      closeBrackets(),
      indentOnInput(),
      highlightSelectionMatches(),
      json(),
      linter(jsonParseLinter()),
      lintGutter(),
      syntaxHighlighting(defaultHighlightStyle, { fallback: true }),
      keymap.of([
        { key: 'Mod-z', run: customUndo, preventDefault: true },
        { key: 'Mod-y', run: customRedo, preventDefault: true },
        { key: 'Mod-Shift-z', run: customRedo, preventDefault: true },
        ...closeBracketsKeymap,
        ...searchKeymap,
        ...defaultKeymap,
        indentWithTab,
      ]),
      lightTheme,
      EditorView.updateListener.of((update) => {
        if (!update.docChanged || applyingExternal) {
          return;
        }
        store.updateText(props.fileId, update.state.doc.toString());
      }),
    ],
  });
  view = new EditorView({ state, parent: host.value });
  applyFocus(store.focusTarget);
});

watch(
  () => props.modelValue,
  (value) => {
    if (!view || view.state.doc.toString() === value) {
      return;
    }
    applyingExternal = true;
    view.dispatch({
      changes: { from: 0, to: view.state.doc.length, insert: value },
    });
    applyingExternal = false;
  },
);

watch(
  () => store.focusTarget,
  (target) => {
    applyFocus(target);
  },
);

onBeforeUnmount(() => {
  view?.destroy();
  view = null;
});
</script>

<template>
  <div ref="host" class="config-editor" />
</template>
