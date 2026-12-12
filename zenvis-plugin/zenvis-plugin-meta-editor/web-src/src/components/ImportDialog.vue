<script setup lang="ts">
import { nextTick, ref, watch } from 'vue';
import AppIcon from './AppIcon.vue';
import ModalShell from './ModalShell.vue';
import { useWorkspaceStore } from '../stores/workspace';
import { useNotify } from '../composables/use-notify';
import type { ImportItem } from '../domain/types';

const props = defineProps<{ open: boolean }>();
const emit = defineEmits<{ (event: 'close'): void }>();
const store = useWorkspaceStore();
const notify = useNotify();
const tab = ref<'paste' | 'files'>('paste');
const text = ref('');
const fileName = ref('');
const replaceDuplicates = ref(false);
const fileItems = ref<ImportItem[]>([]);
const inputRef = ref<HTMLInputElement | null>(null);
const textRef = ref<HTMLTextAreaElement | null>(null);
const dragging = ref(false);

watch(
  () => props.open,
  async (open) => {
    if (!open) {
      return;
    }
    text.value = '';
    fileName.value = '';
    fileItems.value = [];
    replaceDuplicates.value = false;
    await nextTick();
    textRef.value?.focus();
  },
);

async function readFiles(fileList: FileList | File[]) {
  const next: ImportItem[] = [];
  for (const file of Array.from(fileList)) {
    if (!file.name.toLowerCase().endsWith('.json')) {
      notify.warning(`${file.name} 不是 JSON 文件，已忽略`);
      continue;
    }
    if (file.size > 20 * 1024 * 1024) {
      notify.error(`${file.name} 超过 20 MB`);
      continue;
    }
    next.push({ fileName: file.name, text: await file.text() });
  }
  fileItems.value = next;
  if (next.length) {
    tab.value = 'files';
  }
}

function onFileChange(event: Event) {
  const input = event.target as HTMLInputElement;
  if (input.files) {
    void readFiles(input.files);
  }
}

function onDrop(event: DragEvent) {
  dragging.value = false;
  if (event.dataTransfer?.files.length) {
    void readFiles(event.dataTransfer.files);
  }
}

function submit() {
  const items =
    tab.value === 'paste'
      ? text.value.trim()
        ? [{ fileName: fileName.value.trim() || undefined, text: text.value }]
        : []
      : fileItems.value;
  if (!items.length) {
    notify.warning('请粘贴 JSON 或选择文件');
    return;
  }
  store.importItems(items, replaceDuplicates.value);
  emit('close');
}
</script>

<template>
  <ModalShell
    :open="props.open"
    title="导入 Meta 配置"
    subtitle="支持多个 JSON 文件；所有内容只在当前浏览器中解析"
    width="760px"
    @close="emit('close')"
  >
    <div class="segmented import-tabs">
      <button :class="{ active: tab === 'paste' }" type="button" @click="tab = 'paste'">
        <AppIcon name="braces" :size="14" /> 粘贴 JSON
      </button>
      <button :class="{ active: tab === 'files' }" type="button" @click="tab = 'files'">
        <AppIcon name="upload" :size="14" /> 选择或拖放文件
      </button>
    </div>

    <div v-if="tab === 'paste'" class="import-pane">
      <label class="field">
        <span class="field__label">文件名（可选）</span>
        <input v-model="fileName" class="text-input" placeholder="例如 user_event.json；留空时按实体名生成" />
      </label>
      <label class="field import-paste">
        <span class="field__label">Meta JSON</span>
        <textarea
          ref="textRef"
          v-model="text"
          class="code-textarea"
          spellcheck="false"
          placeholder='粘贴 {"entity":[],"attribute":[],"operator":[]} 结构的内容'
        />
      </label>
    </div>

    <div v-else class="import-pane">
      <div
        class="drop-zone drop-zone--dialog"
        :class="{ 'drop-zone--active': dragging }"
        @dragenter.prevent="dragging = true"
        @dragover.prevent="dragging = true"
        @dragleave.prevent="dragging = false"
        @drop.prevent="onDrop"
      >
        <input ref="inputRef" class="visually-hidden" type="file" multiple accept=".json,application/json" @change="onFileChange" />
        <span class="drop-zone__icon"><AppIcon name="folder" :size="28" /></span>
        <strong>把 Meta JSON 拖到这里</strong>
        <p>单文件不超过 20 MB，一次最多导入 50 个文件</p>
        <button class="button button--secondary" type="button" @click="inputRef?.click()">选择文件</button>
      </div>
      <div v-if="fileItems.length" class="import-file-list">
        <div v-for="(item, index) in fileItems" :key="`${item.fileName}-${index}`" class="import-file">
          <span class="import-file__icon"><AppIcon name="braces" :size="15" /></span>
          <span>{{ item.fileName }}</span>
          <span class="import-file__size">{{ (item.text.length / 1024).toFixed(1) }} KB</span>
          <button class="icon-button icon-button--tiny" type="button" @click="fileItems.splice(index, 1)">
            <AppIcon name="close" :size="13" />
          </button>
        </div>
      </div>
    </div>

    <label class="check-line">
      <input v-model="replaceDuplicates" type="checkbox" />
      <span>同名文件直接替换当前工作区版本</span>
    </label>

    <template #footer>
      <span class="modal-footer-hint">JSON 语法错误也会导入配置视图，方便直接修正。</span>
      <button class="button button--ghost" type="button" @click="emit('close')">取消</button>
      <button class="button button--primary" type="button" @click="submit">
        <AppIcon name="upload" :size="15" />
        导入
      </button>
    </template>
  </ModalShell>
</template>
