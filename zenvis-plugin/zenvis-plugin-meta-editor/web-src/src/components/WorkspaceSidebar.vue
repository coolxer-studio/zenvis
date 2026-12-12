<script setup lang="ts">
import { computed } from 'vue';
import AppIcon from './AppIcon.vue';
import { useWorkspaceStore } from '../stores/workspace';

const emit = defineEmits<{ (event: 'edit-entity', index: number): void }>();

const store = useWorkspaceStore();
const file = computed(() => store.currentFile);

const entityStats = computed(() => {
  const result = new Map<string, { fields: number; errors: number }>();
  if (!file.value) {
    return result;
  }
  for (const entity of file.value.doc.entity) {
    result.set(entity.name, {
      fields: file.value.doc.attribute.filter((attribute) => attribute.entity === entity.name).length,
      errors: store.currentDiagnostics.filter(
        (diagnostic) => diagnostic.severity === 'error' && diagnostic.focus?.entityName === entity.name,
      ).length,
    });
  }
  return result;
});

const allFieldsErrorCount = computed(() =>
  store.currentDiagnostics.filter(
    (diagnostic) => diagnostic.severity === 'error' && diagnostic.focus?.attributeIndex !== undefined,
  ).length,
);

const operatorErrorCount = computed(() =>
  store.currentDiagnostics.filter(
    (diagnostic) => diagnostic.severity === 'error' && diagnostic.focus?.operatorIndex !== undefined,
  ).length,
);

function selectEntity(name: string) {
  if (!file.value) {
    return;
  }
  file.value.activeEntity = name;
  file.value.navSection = 'fields';
  store.search = '';
}

function selectOperators() {
  if (!file.value) {
    return;
  }
  file.value.navSection = 'operators';
}
</script>

<template>
  <aside v-if="file" class="workspace-sidebar">
    <div class="sidebar-section">
      <div class="sidebar-section__title">
        <span>数据实体</span>
        <button class="icon-button icon-button--tiny" type="button" title="新增实体" @click="store.addEntity()">
          <AppIcon name="plus" :size="15" />
        </button>
      </div>
      <button
        class="nav-item"
        :class="{ 'nav-item--active': file.navSection === 'fields' && file.activeEntity === '__all__' }"
        type="button"
        @click="selectEntity('__all__')"
      >
        <span class="nav-item__icon nav-item__icon--all"><AppIcon name="table" :size="15" /></span>
        <span class="nav-item__body">
          <span class="nav-item__label">全部字段</span>
          <span class="nav-item__meta">{{ file.doc.attribute.length }} 个字段</span>
        </span>
        <span v-if="allFieldsErrorCount" class="count-badge count-badge--danger">{{ allFieldsErrorCount }}</span>
      </button>
      <button
        v-for="(entity, index) in file.doc.entity"
        :key="`${entity.name}-${index}`"
        class="nav-item"
        :class="{ 'nav-item--active': file.navSection === 'fields' && file.activeEntity === entity.name }"
        type="button"
        @click="selectEntity(entity.name)"
      >
        <span class="nav-item__icon"><AppIcon name="database" :size="15" /></span>
        <span class="nav-item__body">
          <span class="nav-item__label">{{ entity.label || entity.name || '未命名实体' }}</span>
          <span class="nav-item__meta">{{ entity.name || '缺少实体名' }} · {{ entityStats.get(entity.name)?.fields ?? 0 }} 字段</span>
        </span>
        <span
          v-if="(entityStats.get(entity.name)?.errors ?? 0) > 0"
          class="count-badge count-badge--danger"
        >
          {{ entityStats.get(entity.name)?.errors }}
        </span>
        <span
          class="nav-item__action"
          role="button"
          tabindex="0"
          title="编辑实体"
          @click.stop="emit('edit-entity', index)"
          @keydown.enter.stop="emit('edit-entity', index)"
        >
          <AppIcon name="settings" :size="13" />
        </span>
      </button>
      <div v-if="file.doc.entity.length === 0" class="sidebar-empty">
        <button class="text-button" type="button" @click="store.addEntity()">创建第一个实体</button>
      </div>
    </div>

    <div class="sidebar-section sidebar-section--bottom">
      <div class="sidebar-section__title"><span>检索操作符</span></div>
      <button
        class="nav-item"
        :class="{ 'nav-item--active': file.navSection === 'operators' }"
        type="button"
        @click="selectOperators"
      >
        <span class="nav-item__icon nav-item__icon--operator"><AppIcon name="list" :size="15" /></span>
        <span class="nav-item__body">
          <span class="nav-item__label">操作符定义</span>
          <span class="nav-item__meta">{{ file.doc.operator.length }} 个操作符</span>
        </span>
        <span v-if="operatorErrorCount" class="count-badge count-badge--danger">{{ operatorErrorCount }}</span>
      </button>
    </div>

    <div class="sidebar-footer">
      <span class="local-dot" />
      <span>仅本地处理，不上传服务器</span>
    </div>
  </aside>
</template>
