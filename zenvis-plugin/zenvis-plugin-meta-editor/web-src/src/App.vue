<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue';
import AppIcon from './components/AppIcon.vue';
import AppToasts from './components/AppToasts.vue';
import AttributeDrawer from './components/AttributeDrawer.vue';
import ConfigEditor from './components/ConfigEditor.vue';
import DiagnosticsPanel from './components/DiagnosticsPanel.vue';
import EntityDrawer from './components/EntityDrawer.vue';
import FileTabs from './components/FileTabs.vue';
import ImportDialog from './components/ImportDialog.vue';
import OperatorView from './components/OperatorView.vue';
import WorkbookView from './components/WorkbookView.vue';
import WorkspaceSidebar from './components/WorkspaceSidebar.vue';
import { DEMO_META } from './domain/demo';
import { useNotify } from './composables/use-notify';
import { useWorkspaceStore } from './stores/workspace';

const store = useWorkspaceStore();
const notify = useNotify();
const importOpen = ref(false);
const entityDrawerIndex = ref<number | null>(null);
const attributeDrawerIndex = ref<number | null>(null);
const emptyDragging = ref(false);
const fileInput = ref<HTMLInputElement | null>(null);
const emptyHost = ref<HTMLElement | null>(null);

const file = computed(() => store.currentFile);
const totalFields = computed(() =>
  store.files.reduce((sum, item) => sum + item.doc.attribute.length, 0),
);
const hasFiles = computed(() => store.files.length > 0);
const canUndo = computed(() => (file.value ? store.canUndo(file.value) : false));
const canRedo = computed(() => (file.value ? store.canRedo(file.value) : false));

function switchMode(mode: 'visual' | 'config') {
  if (!file.value || file.value.mode === mode) {
    return;
  }
  const previous = file.value.mode;
  store.setMode(file.value.id, mode);
  if (previous === 'visual' && file.value.mode === 'config') {
    notify.info('可视化视图保存时已按 2 空格缩进规范化 JSON，手工排版会被替换');
  }
}

function asyncSelectFiles() {
  fileInput.value?.click();
}

async function onFilePicked(event: Event) {
  const input = event.target as HTMLInputElement;
  const selected = input.files ? Array.from(input.files) : [];
  input.value = '';
  if (!selected.length) {
    return;
  }
  const items = [];
  for (const item of selected) {
    if (!item.name.toLowerCase().endsWith('.json')) {
      notify.warning(`${item.name} 不是 JSON 文件，已忽略`);
      continue;
    }
    if (item.size > 20 * 1024 * 1024) {
      notify.error(`${item.name} 超过 20 MB`);
      continue;
    }
    items.push({ fileName: item.name, text: await item.text() });
  }
  if (items.length) {
    store.importItems(items);
  }
}

function onEmptyDrop(event: DragEvent) {
  emptyDragging.value = false;
  const dropped = event.dataTransfer?.files;
  if (dropped?.length) {
    void readDroppedFiles(dropped);
  }
}

async function readDroppedFiles(list: FileList) {
  const items = [];
  for (const item of Array.from(list)) {
    if (!item.name.toLowerCase().endsWith('.json')) {
      notify.warning(`${item.name} 不是 JSON 文件，已忽略`);
      continue;
    }
    if (item.size > 20 * 1024 * 1024) {
      notify.error(`${item.name} 超过 20 MB`);
      continue;
    }
    items.push({ fileName: item.name, text: await item.text() });
  }
  if (items.length) {
    store.importItems(items);
  }
}

function loadDemo() {
  store.importItems([{ fileName: 'user-event-meta.json', text: DEMO_META }]);
}

function onPaste(event: ClipboardEvent) {
  if (hasFiles.value || importOpen.value) {
    return;
  }
  const target = event.target as HTMLElement | null;
  if (
    target?.closest('input, textarea, select, [contenteditable="true"]') ||
    target?.closest('.modal, .drawer')
  ) {
    return;
  }
  const text = event.clipboardData?.getData('text/plain')?.trim() ?? '';
  if (!text || !text.startsWith('{')) {
    return;
  }
  event.preventDefault();
  store.importItems([{ text }]);
}

function toggleDiagnostics() {
  store.diagnosticsOpen = !store.diagnosticsOpen;
}

onMounted(() => {
  store.hydrate();
  window.addEventListener('paste', onPaste);
});

onBeforeUnmount(() => {
  window.removeEventListener('paste', onPaste);
});
</script>

<template>
  <div class="app-shell">
    <template v-if="hasFiles">
      <FileTabs />
      <div class="app-toolbar">
        <div class="toolbar-group">
          <button class="button button--secondary button--small" type="button" @click="importOpen = true">
            <AppIcon name="upload" :size="15" />
            导入
          </button>
          <button class="button button--ghost button--small" type="button" @click="store.createNewFile()">
            <AppIcon name="plus" :size="15" />
            新建
          </button>
        </div>

        <div class="segmented view-switch">
          <button
            :class="{ active: file?.mode === 'visual' }"
            type="button"
            :title="'飞书式表格编辑'"
            @click="switchMode('visual')"
          >
            <AppIcon name="table" :size="14" /> 可视化视图
          </button>
          <button
            :class="{ active: file?.mode === 'config' }"
            type="button"
            :title="'直接编辑 Meta JSON'"
            @click="switchMode('config')"
          >
            <AppIcon name="code" :size="14" /> 配置视图
          </button>
        </div>

        <div class="toolbar-group toolbar-group--actions">
          <button
            class="icon-button"
            type="button"
            title="撤销 (Ctrl/Cmd+Z)"
            :disabled="!canUndo"
            @click="file && store.undo(file.id)"
          >
            <AppIcon name="undo" :size="16" />
          </button>
          <button
            class="icon-button"
            type="button"
            title="重做 (Ctrl/Cmd+Shift+Z)"
            :disabled="!canRedo"
            @click="file && store.redo(file.id)"
          >
            <AppIcon name="redo" :size="16" />
          </button>
          <span class="toolbar-divider" />
          <button
            class="icon-button"
            type="button"
            title="格式化 JSON"
            :disabled="file?.mode !== 'config'"
            @click="store.formatCurrent()"
          >
            <AppIcon name="code" :size="16" />
          </button>
          <button
            class="button button--secondary button--small"
            type="button"
            title="应用后端已有的确定性规范化"
            @click="store.applyRepair()"
          >
            <AppIcon name="wand" :size="15" />
            安全修复
          </button>
          <button
            class="button button--secondary button--small"
            type="button"
            @click="toggleDiagnostics"
          >
            <AppIcon name="alert" :size="15" />
            校验
            <span
              v-if="store.totalErrors || store.totalWarnings"
              class="toolbar-count"
              :class="{ 'toolbar-count--error': store.totalErrors }"
            >
              {{ store.totalErrors || store.totalWarnings }}
            </span>
          </button>
          <span class="toolbar-divider" />
          <button class="icon-button" type="button" title="复制当前 JSON" @click="store.copyCurrent()">
            <AppIcon name="copy" :size="16" />
          </button>
          <button class="icon-button" type="button" title="下载当前文件" @click="store.downloadCurrent()">
            <AppIcon name="download" :size="16" />
          </button>
          <button class="button button--primary button--small" type="button" @click="store.exportAll()">
            <AppIcon name="folder" :size="15" />
            导出全部
          </button>
        </div>
      </div>

      <main class="app-workspace">
        <WorkspaceSidebar @edit-entity="entityDrawerIndex = $event" />
        <section class="workspace-main">
          <div v-if="store.storageWarning" class="storage-warning">
            <AppIcon name="alert" :size="14" />
            <span>{{ store.storageWarning }}</span>
          </div>
          <template v-if="file">
            <ConfigEditor
              v-if="file.mode === 'config'"
              :key="`${file.id}-config`"
              :file-id="file.id"
              :model-value="file.text"
            />
            <OperatorView v-else-if="file.navSection === 'operators'" :key="`${file.id}-operators`" />
            <WorkbookView
              v-else
              :key="`${file.id}-workbook`"
              @edit-entity="entityDrawerIndex = $event"
              @edit-attribute="attributeDrawerIndex = $event"
            />
          </template>
          <DiagnosticsPanel />
        </section>
      </main>

      <footer class="status-bar">
        <span class="status-bar__item">
          {{ store.files.length }} 个文件 · {{ totalFields }} 个字段
        </span>
        <span class="status-bar__item">
          <span class="status-dot" />
          仅本地处理，内容不会上传服务器
        </span>
        <span class="status-bar__item">{{ file?.fileName }}</span>
        <span class="status-bar__item">{{ store.totalErrors }} 个错误 · {{ store.totalWarnings }} 个警告</span>
        <span class="status-bar__item status-bar__item--hint">
          本地校验不能替代服务端对线上 Meta 工作区的最终校验
        </span>
      </footer>
    </template>

    <section
      v-else
      ref="emptyHost"
      class="empty-state"
      :class="{ 'empty-state--dragging': emptyDragging }"
      @dragenter.prevent="emptyDragging = true"
      @dragover.prevent="emptyDragging = true"
      @dragleave.prevent.self="emptyDragging = false"
      @drop.prevent="onEmptyDrop"
    >
      <div class="empty-state__hero">
        <span class="empty-state__icon"><AppIcon name="braces" :size="34" /></span>
        <h1>把 Meta JSON 变成一个可编辑的工作簿</h1>
        <p>
          粘贴、拖放或导入一个或多个 Meta 配置文件，在配置视图与飞书式可视化视图之间切换编辑。
          所有解析、校验与导出都只在当前浏览器完成。
        </p>
      </div>

      <div class="empty-actions">
        <button class="empty-action" type="button" @click="importOpen = true">
          <span class="empty-action__icon empty-action__icon--primary"><AppIcon name="braces" :size="20" /></span>
          <strong>粘贴 JSON</strong>
          <p>直接粘贴 Meta 配置，按第一个实体名生成文件名</p>
        </button>
        <button class="empty-action" type="button" @click="asyncSelectFiles">
          <span class="empty-action__icon"><AppIcon name="folder" :size="20" /></span>
          <strong>选择多个文件</strong>
          <p>一次导入多个 .json 文件，组成多文件工作区</p>
        </button>
        <button class="empty-action" type="button" @click="store.createNewFile()">
          <span class="empty-action__icon"><AppIcon name="plus" :size="20" /></span>
          <strong>新建文件</strong>
          <p>从包含一个实体和默认操作符的模板开始</p>
        </button>
        <button class="empty-action" type="button" @click="loadDemo">
          <span class="empty-action__icon"><AppIcon name="wand" :size="20" /></span>
          <strong>加载示例</strong>
          <p>打开包含两个实体、字段与操作符的示例配置</p>
        </button>
      </div>

      <div class="empty-drop">
        <AppIcon name="upload" :size="18" />
        <span>也可以把 Meta JSON 文件拖到这个区域</span>
      </div>
      <p class="empty-limits">单文件软限制 20 MB，最多同时打开 50 个文件；支持 UTF-8 JSON。</p>
      <div v-if="emptyDragging" class="empty-drop-overlay">
        <span class="empty-drop-overlay__icon"><AppIcon name="upload" :size="30" /></span>
        <strong>松开鼠标导入 Meta JSON</strong>
      </div>
    </section>

    <input
      ref="fileInput"
      class="visually-hidden"
      type="file"
      multiple
      accept=".json,application/json"
      @change="onFilePicked"
    />

    <ImportDialog :open="importOpen" @close="importOpen = false" />
    <EntityDrawer
      :open="entityDrawerIndex !== null"
      :entity-index="entityDrawerIndex"
      @close="entityDrawerIndex = null"
    />
    <AttributeDrawer
      :open="attributeDrawerIndex !== null"
      :attribute-index="attributeDrawerIndex"
      @close="attributeDrawerIndex = null"
    />
    <AppToasts />
  </div>
</template>
