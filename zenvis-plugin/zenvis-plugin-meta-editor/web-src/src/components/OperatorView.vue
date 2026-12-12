<script setup lang="ts">
import { computed, nextTick, ref, watch } from 'vue';
import AppIcon from './AppIcon.vue';
import { DEFAULT_OPERATOR_LABELS, DEFAULT_OPERATORS } from '../domain/constants';
import { useWorkspaceStore } from '../stores/workspace';
import { useNotify } from '../composables/use-notify';
import type { MetaOperator } from '../domain/types';

const store = useWorkspaceStore();
const notify = useNotify();
const file = computed(() => store.currentFile);
const listRef = ref<HTMLDivElement | null>(null);

const rows = computed(() =>
  (file.value?.doc.operator ?? []).map((operator, index) => ({
    operator,
    index,
    usage: file.value?.doc.attribute.filter((attribute) => attribute.operators.includes(operator.name)).length ?? 0,
    errors: store.currentDiagnostics.filter(
      (diagnostic) => diagnostic.severity === 'error' && diagnostic.focus?.operatorIndex === index,
    ).length,
  })),
);

const missingDefaults = computed(() => {
  const names = new Set((file.value?.doc.operator ?? []).map((operator) => operator.name));
  return DEFAULT_OPERATORS.filter((name) => !names.has(name));
});

function update(operator: MetaOperator, field: 'name' | 'label', value: string) {
  const next = JSON.parse(JSON.stringify(operator)) as MetaOperator;
  next[field] = value;
  const index = file.value?.doc.operator.findIndex((item) => item === operator) ?? -1;
  if (index >= 0) {
    store.updateOperator(index, next);
  }
}

function requestDelete(index: number, name: string, usage: number) {
  if (usage > 0 && file.value) {
    file.value.navSection = 'fields';
    file.value.activeEntity = '__all__';
    store.search = name;
    store.onlyIssues = false;
    store.diagnosticsOpen = true;
    notify.error(`操作符 ${name} 仍被 ${usage} 个字段引用，已在全部字段中定位`);
    return;
  }
  store.deleteOperator(index);
}

watch(
  () => store.focusTarget,
  async (target) => {
    if (!target || target.fileId !== file.value?.id || target.operatorIndex === undefined) {
      return;
    }
    await nextTick();
    const element = listRef.value?.querySelector<HTMLElement>(`[data-operator-index="${target.operatorIndex}"]`);
    element?.scrollIntoView({ block: 'center', behavior: 'smooth' });
    element?.classList.add('row-flash');
    window.setTimeout(() => element?.classList.remove('row-flash'), 1800);
  },
);
</script>

<template>
  <div v-if="file" class="operator-view">
    <div class="workbook-toolbar">
      <div class="workbook-toolbar__title">
        <h2>操作符定义</h2>
        <span>{{ rows.length }} 个操作符 · 被字段引用后才能在检索中使用</span>
      </div>
      <div class="workbook-toolbar__actions">
        <button
          v-if="missingDefaults.length"
          class="button button--secondary button--small"
          type="button"
          @click="store.fillDefaultOperators()"
        >
          <AppIcon name="wand" :size="14" />
          补齐默认操作符 ({{ missingDefaults.length }})
        </button>
        <button class="button button--primary button--small" type="button" @click="store.addOperator()">
          <AppIcon name="plus" :size="14" />
          新增操作符
        </button>
      </div>
    </div>

    <div ref="listRef" class="operator-table-wrap">
      <table class="operator-table">
        <thead>
          <tr>
            <th class="operator-table__index">#</th>
            <th>操作符名</th>
            <th>展示名称</th>
            <th>引用字段</th>
            <th>状态</th>
            <th class="operator-table__actions">操作</th>
          </tr>
        </thead>
        <tbody>
          <tr
            v-for="row in rows"
            :key="`${row.operator.name}-${row.index}`"
            :data-operator-index="row.index"
          >
            <td class="operator-table__index">{{ row.index + 1 }}</td>
            <td>
              <input
                class="cell-input font-mono"
                :value="row.operator.name"
                @change="update(row.operator, 'name', ($event.target as HTMLInputElement).value)"
              />
            </td>
            <td>
              <input
                class="cell-input"
                :value="row.operator.label"
                @change="update(row.operator, 'label', ($event.target as HTMLInputElement).value)"
              />
            </td>
            <td>
              <span class="usage-pill" :class="{ 'usage-pill--active': row.usage > 0 }">
                {{ row.usage }} 个字段
              </span>
            </td>
            <td>
              <span v-if="row.errors" class="status-pill status-pill--error">
                <AppIcon name="alert" :size="12" /> {{ row.errors }} 个错误
              </span>
              <span v-else class="status-pill status-pill--ok"><AppIcon name="check" :size="12" /> 通过</span>
            </td>
            <td class="operator-table__actions">
              <button
                class="icon-button icon-button--tiny icon-button--danger"
                type="button"
                title="删除操作符"
                @click="requestDelete(row.index, row.operator.name, row.usage)"
              >
                <AppIcon name="trash" :size="14" />
              </button>
            </td>
          </tr>
        </tbody>
      </table>
      <div v-if="rows.length === 0" class="table-empty">
        <AppIcon name="list" :size="24" />
        <strong>还没有操作符</strong>
        <p>新增自定义操作符，或一次补齐平台默认的 11 个检索操作符。</p>
        <button class="button button--secondary" type="button" @click="store.fillDefaultOperators()">
          补齐默认操作符
        </button>
      </div>
    </div>
    <div class="operator-hint">
      <AppIcon name="info" :size="14" />
      <span>重命名操作符会同步更新所有引用；删除仍有引用的操作符会被阻止。</span>
      <span v-if="missingDefaults.length" class="operator-hint__defaults">
        尚未定义：{{ missingDefaults.map((name) => DEFAULT_OPERATOR_LABELS[name] || name).join('、') }}
      </span>
    </div>
  </div>
</template>
