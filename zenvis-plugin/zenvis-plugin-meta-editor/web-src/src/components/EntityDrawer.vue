<script setup lang="ts">
import { computed, ref, watch } from 'vue';
import AppIcon from './AppIcon.vue';
import DrawerShell from './DrawerShell.vue';
import { useWorkspaceStore } from '../stores/workspace';
import { defaultTableName } from '../domain/identifiers';
import type { MetaEntity } from '../domain/types';

const props = defineProps<{ open: boolean; entityIndex: number | null }>();
const emit = defineEmits<{ (event: 'close'): void }>();
const store = useWorkspaceStore();
const draft = ref<MetaEntity>({
  name: '',
  label: '',
  description: '',
  table_name: '',
  data_source: 'clickhouse',
});
const orderByText = ref('');
const hasAutoCreate = ref(true);
const hasTtl = ref(false);
const idText = ref('');
const error = ref('');

const entity = computed(() =>
  props.entityIndex === null ? null : store.currentFile?.doc.entity[props.entityIndex] ?? null,
);

watch(
  () => [props.open, props.entityIndex, entity.value],
  () => {
    if (!props.open || !entity.value) {
      return;
    }
    draft.value = JSON.parse(JSON.stringify(entity.value)) as MetaEntity;
    idText.value = draft.value.id === undefined ? '' : String(draft.value.id);
    hasAutoCreate.value = Boolean(draft.value.auto_create);
    hasTtl.value = Boolean(draft.value.auto_create?.ttl);
    orderByText.value = (draft.value.auto_create?.order_by ?? []).join(', ');
    error.value = '';
  },
  { immediate: true, deep: true },
);

function generateTable() {
  if (draft.value.name) {
    draft.value.table_name = defaultTableName(draft.value.name);
  }
}

function toggleAutoCreate(enabled: boolean) {
  hasAutoCreate.value = enabled;
  if (enabled) {
    draft.value.auto_create = draft.value.auto_create ?? {
      engine: 'MergeTree()',
      order_by: ['zenvis_insert_time'],
    };
    if (orderByText.value.trim() === '') {
      orderByText.value = draft.value.auto_create.order_by.join(', ');
    }
    if (hasTtl.value && !draft.value.auto_create.ttl) {
      draft.value.auto_create.ttl = { column: '', expire_after: 30, unit: 'DAY' };
    }
  } else {
    hasTtl.value = false;
  }
}

function toggleTtl(enabled: boolean) {
  hasTtl.value = enabled;
  if (enabled) {
    hasAutoCreate.value = true;
    draft.value.auto_create = draft.value.auto_create ?? {
      engine: 'MergeTree()',
      order_by: ['zenvis_insert_time'],
    };
    draft.value.auto_create.ttl = draft.value.auto_create.ttl ?? {
      column: '',
      expire_after: 30,
      unit: 'DAY',
    };
  }
}

function save() {
  if (props.entityIndex === null) {
    return;
  }
  if (!draft.value.name.trim()) {
    error.value = '实体名不能为空';
    return;
  }
  const next = JSON.parse(JSON.stringify(draft.value)) as MetaEntity;
  if (!next.table_name.trim()) {
    next.table_name = defaultTableName(next.name);
  }
  if (idText.value.trim()) {
    const id = Number(idText.value);
    if (!Number.isInteger(id) || id < 0) {
      error.value = '实体 ID 必须是非负整数';
      return;
    }
    next.id = id;
  } else {
    delete next.id;
  }
  if (hasAutoCreate.value) {
    next.auto_create = next.auto_create ?? {
      engine: 'MergeTree()',
      order_by: ['zenvis_insert_time'],
    };
    next.auto_create.order_by = orderByText.value
      .split(/[,，\n]+/)
      .map((item) => item.trim())
      .filter(Boolean);
    if (!next.auto_create.engine) {
      next.auto_create.engine = 'MergeTree()';
    }
    if (!hasTtl.value) {
      delete next.auto_create.ttl;
    } else {
      next.auto_create.ttl = next.auto_create.ttl ?? {
        column: '',
        expire_after: 30,
        unit: 'DAY',
      };
    }
  } else {
    delete next.auto_create;
  }
  store.updateEntity(props.entityIndex, next);
  emit('close');
}

function removeEntity() {
  if (props.entityIndex === null) {
    return;
  }
  const label = entity.value?.label || entity.value?.name || '该实体';
  const fields = store.currentFile?.doc.attribute.filter(
    (attribute) => attribute.entity === entity.value?.name,
  ).length ?? 0;
  if (window.confirm(`删除“${label}”及其 ${fields} 个字段？此操作可在撤销历史中恢复。`)) {
    store.deleteEntity(props.entityIndex);
    emit('close');
  }
}
</script>

<template>
  <DrawerShell
    :open="props.open"
    title="实体设置"
    :subtitle="entity?.name || '配置实体逻辑名、存储表与自动建表参数'"
    @close="emit('close')"
  >
    <div class="drawer-form">
      <div class="form-section">
        <h3>基本信息</h3>
        <label class="field">
          <span class="field__label">展示名称 <em>*</em></span>
          <input v-model="draft.label" class="text-input" placeholder="例如 用户行为事件" />
        </label>
        <label class="field">
          <span class="field__label">实体逻辑名 <em>*</em></span>
          <input v-model="draft.name" class="text-input font-mono" placeholder="user_event" />
          <span class="field__hint">字母或下划线开头，仅使用字母、数字和下划线。</span>
        </label>
        <label class="field">
          <span class="field__label">描述 <em>*</em></span>
          <textarea v-model="draft.description" class="text-area" rows="3" />
        </label>
        <label class="field">
          <span class="field__label">实体 ID</span>
          <input v-model="idText" class="text-input font-mono" inputmode="numeric" placeholder="可留空；非零 ID 在工作区内唯一" />
        </label>
      </div>

      <div class="form-section">
        <h3>存储定义</h3>
        <label class="field">
          <span class="field__label">目标表 <em>*</em></span>
          <div class="input-with-action">
            <input v-model="draft.table_name" class="text-input font-mono" placeholder="user_event（默认使用 zenvis 库）" />
            <button class="button button--ghost button--small" type="button" @click="generateTable">自动生成</button>
          </div>
        </label>
        <label class="field">
          <span class="field__label">默认排序字段</span>
          <input v-model="draft.sort_column" class="text-input font-mono" placeholder="业务时间或低基数业务字段" />
        </label>
        <label class="field">
          <span class="field__label">数据源</span>
          <input class="text-input" :value="draft.data_source" disabled />
          <span class="field__hint">平台 Meta 数据源固定为 clickhouse。</span>
        </label>
      </div>

      <div class="form-section">
        <div class="form-section__heading">
          <h3>自动建表</h3>
          <label class="switch">
            <input
              :checked="hasAutoCreate"
              type="checkbox"
              @change="toggleAutoCreate(($event.target as HTMLInputElement).checked)"
            />
            <span />
          </label>
        </div>
        <template v-if="hasAutoCreate">
          <label class="field">
            <span class="field__label">引擎</span>
            <input v-model="draft.auto_create!.engine" class="text-input font-mono" />
          </label>
          <label class="field">
            <span class="field__label">排序键 <em>*</em></span>
            <input v-model="orderByText" class="text-input font-mono" placeholder="event_time, event_id" />
            <span class="field__hint">用逗号分隔；禁止使用 zenvis_id。</span>
          </label>
          <label class="field">
            <span class="field__label">分区表达式</span>
            <input
              v-model="draft.auto_create!.partition_by"
              class="text-input font-mono"
              placeholder="toYYYYMM(zenvis_insert_time)"
            />
          </label>
          <div class="form-section__heading form-section__heading--sub">
            <span class="field__label">行级 TTL</span>
            <label class="switch">
              <input
                :checked="hasTtl"
                type="checkbox"
                @change="toggleTtl(($event.target as HTMLInputElement).checked)"
              />
              <span />
            </label>
          </div>
          <div v-if="hasTtl" class="inline-fields inline-fields--ttl">
            <label class="field">
              <span class="field__label">时间列</span>
              <input
                v-model="draft.auto_create!.ttl!.column"
                class="text-input font-mono"
                placeholder="zenvis_insert_time"
              />
            </label>
            <label class="field field--narrow">
              <span class="field__label">保留</span>
              <input v-model.number="draft.auto_create!.ttl!.expire_after" class="text-input" type="number" min="1" />
            </label>
            <label class="field field--narrow">
              <span class="field__label">单位</span>
              <select v-model="draft.auto_create!.ttl!.unit" class="select-input">
                <option v-for="unit in ['HOUR', 'DAY', 'WEEK', 'MONTH', 'YEAR']" :key="unit">{{ unit }}</option>
              </select>
            </label>
          </div>
        </template>
      </div>
      <p v-if="error" class="form-error">{{ error }}</p>
    </div>

    <template #footer>
      <button class="button button--danger-ghost" type="button" @click="removeEntity">
        <AppIcon name="trash" :size="15" /> 删除实体
      </button>
      <span class="drawer-footer-spacer" />
      <button class="button button--ghost" type="button" @click="emit('close')">取消</button>
      <button class="button button--primary" type="button" @click="save">保存实体</button>
    </template>
  </DrawerShell>
</template>
