<script setup lang="ts">
import { computed, ref } from 'vue';
import AppIcon from './AppIcon.vue';
import { useWorkspaceStore } from '../stores/workspace';

const store = useWorkspaceStore();
const filter = ref<'all' | 'error' | 'warning'>('all');

const diagnostics = computed(() => {
  const list = store.currentDiagnostics;
  if (filter.value === 'all') {
    return list;
  }
  return list.filter((diagnostic) => diagnostic.severity === filter.value);
});

const errorCount = computed(() => store.currentDiagnostics.filter((item) => item.severity === 'error').length);
const warningCount = computed(() => store.currentDiagnostics.filter((item) => item.severity === 'warning').length);
</script>

<template>
  <section v-if="store.diagnosticsOpen" class="diagnostics-panel">
    <header class="diagnostics-panel__header">
      <div class="diagnostics-panel__title">
        <AppIcon name="alert" :size="16" />
        <strong>本地校验</strong>
        <span class="diagnostics-panel__count">{{ store.currentDiagnostics.length }} 项</span>
      </div>
      <div class="segmented segmented--small">
        <button :class="{ active: filter === 'all' }" type="button" @click="filter = 'all'">全部</button>
        <button :class="{ active: filter === 'error' }" type="button" @click="filter = 'error'">
          错误 {{ errorCount }}
        </button>
        <button :class="{ active: filter === 'warning' }" type="button" @click="filter = 'warning'">
          警告 {{ warningCount }}
        </button>
      </div>
      <button class="icon-button" type="button" title="收起" @click="store.diagnosticsOpen = false">
        <AppIcon name="chevron-down" :size="16" />
      </button>
    </header>
    <div class="diagnostics-panel__notice">
      <AppIcon name="info" :size="14" />
      <span>本地校验覆盖当前工作区的 Meta 契约；线上服务端还会校验未导入的现有 Meta 文件。</span>
    </div>
    <div class="diagnostics-panel__list">
      <button
        v-for="diagnostic in diagnostics"
        :key="diagnostic.id"
        class="diagnostic-row"
        type="button"
        @click="store.focusDiagnostic(diagnostic)"
      >
        <span class="diagnostic-row__icon" :class="`diagnostic-row__icon--${diagnostic.severity}`">
          <AppIcon :name="diagnostic.severity === 'error' ? 'alert' : diagnostic.severity === 'warning' ? 'info' : 'check'" :size="14" />
        </span>
        <span class="diagnostic-row__content">
          <span class="diagnostic-row__message">{{ diagnostic.message }}</span>
          <span v-if="diagnostic.hint" class="diagnostic-row__hint">{{ diagnostic.hint }}</span>
        </span>
        <code class="diagnostic-row__path">{{ diagnostic.path }}</code>
      </button>
      <div v-if="diagnostics.length === 0" class="diagnostics-panel__empty">
        <AppIcon name="check" :size="16" />
        <span>当前筛选下没有诊断项</span>
      </div>
    </div>
  </section>
</template>
