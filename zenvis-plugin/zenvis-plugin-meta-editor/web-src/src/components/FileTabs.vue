<script setup lang="ts">
import { nextTick, ref } from 'vue';
import AppIcon from './AppIcon.vue';
import { useWorkspaceStore } from '../stores/workspace';

const store = useWorkspaceStore();
const editingId = ref('');
const editingName = ref('');
const inputRef = ref<HTMLInputElement | null>(null);

async function startRename(fileId: string, fileName: string) {
  editingId.value = fileId;
  editingName.value = fileName;
  await nextTick();
  inputRef.value?.focus();
  inputRef.value?.select();
}

function commitRename() {
  if (!editingId.value) {
    return;
  }
  const id = editingId.value;
  editingId.value = '';
  store.renameFile(id, editingName.value);
}

function cancelRename() {
  editingId.value = '';
}
</script>

<template>
  <div class="file-tabs">
    <div class="file-tabs__scroll">
      <button
        v-for="file in store.files"
        :key="file.id"
        class="file-tab"
        :class="{ 'file-tab--active': store.activeFileId === file.id }"
        type="button"
        @click="store.setActive(file.id)"
        @dblclick="startRename(file.id, file.fileName)"
      >
        <span class="file-tab__icon">
          <AppIcon name="braces" :size="14" />
        </span>
        <input
          v-if="editingId === file.id"
          ref="inputRef"
          v-model="editingName"
          class="file-tab__input"
          @mousedown.stop
          @click.stop
          @keydown.enter.prevent="commitRename"
          @keydown.esc.prevent="cancelRename"
          @blur="commitRename"
        />
        <span v-else class="file-tab__name">{{ file.fileName }}</span>
        <span
          v-if="(store.errorCountByFile.get(file.id) ?? 0) > 0"
          class="file-tab__error"
          :title="`${store.errorCountByFile.get(file.id)} 个错误`"
        >
          {{ store.errorCountByFile.get(file.id) }}
        </span>
        <span
          v-else
          class="file-tab__ok"
          title="本地检查无错误"
        >
          <AppIcon name="check" :size="12" />
        </span>
        <span
          class="file-tab__close"
          role="button"
          tabindex="0"
          aria-label="关闭文件"
          @mousedown.stop
          @click.stop="store.deleteFile(file.id)"
          @keydown.enter.stop="store.deleteFile(file.id)"
        >
          <AppIcon name="close" :size="12" />
        </span>
      </button>
    </div>
    <button class="file-tabs__add" type="button" title="新建文件" @click="store.createNewFile()">
      <AppIcon name="plus" :size="16" />
    </button>
  </div>
</template>
