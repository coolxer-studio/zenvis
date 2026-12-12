<script setup lang="ts">
import { computed, ref, watch } from 'vue';
import AppIcon from './AppIcon.vue';
import DrawerShell from './DrawerShell.vue';
import { useWorkspaceStore } from '../stores/workspace';
import { defaultOperatorsForType, inferDisplayType, inferSearchType } from '../domain/meta-types';
import type { MetaAttribute, MetaLinkCondition } from '../domain/types';

const props = defineProps<{ open: boolean; attributeIndex: number | null }>();
const emit = defineEmits<{ (event: 'close'): void }>();
const store = useWorkspaceStore();
const draft = ref<MetaAttribute>({
  entity: '',
  name: '',
  label: '',
  description: '',
  column_name: '',
  column_type: 'String',
  operators: [],
  display_selected: true,
});
const idText = ref('');
const mappingPairs = ref<Array<{ key: string; value: string }>>([]);
const enumsText = ref('');
const hasLinkCondition = ref(false);
const linkCondition = ref<MetaLinkCondition>({ field: '', operator: 'equal', value: '' });
const error = ref('');

const attribute = computed(() =>
  props.attributeIndex === null ? null : store.currentFile?.doc.attribute[props.attributeIndex] ?? null,
);

const entities = computed(() => store.currentFile?.doc.entity ?? []);
const operators = computed(() => store.currentFile?.doc.operator ?? []);
const fieldCandidates = computed(
  () =>
    store.currentFile?.doc.attribute
      .filter((item) => item.entity === draft.value.entity)
      .map((item) => item.name) ?? [],
);

watch(
  () => [props.open, props.attributeIndex, attribute.value],
  () => {
    if (!props.open || !attribute.value) {
      return;
    }
    draft.value = JSON.parse(JSON.stringify(attribute.value)) as MetaAttribute;
    idText.value = draft.value.id === undefined ? '' : String(draft.value.id);
    mappingPairs.value = Object.entries(draft.value.mapping ?? {}).map(([key, value]) => ({
      key,
      value: typeof value === 'string' ? value : JSON.stringify(value),
    }));
    enumsText.value = (draft.value.enums ?? []).join('\n');
    hasLinkCondition.value = Boolean(draft.value.link_condition);
    linkCondition.value = draft.value.link_condition
      ? JSON.parse(JSON.stringify(draft.value.link_condition))
      : { field: '', operator: 'equal', value: '' };
    error.value = '';
  },
  { immediate: true, deep: true },
);

function toggleOperator(name: string) {
  if (draft.value.operators.includes(name)) {
    draft.value.operators = draft.value.operators.filter((item) => item !== name);
  } else {
    draft.value.operators = [...draft.value.operators, name];
  }
}

function useSuggestedOperators() {
  draft.value.operators = defaultOperatorsForType(draft.value.column_type);
}

function applyTypeHints() {
  const displayType = inferDisplayType(draft.value.column_type);
  const searchType = inferSearchType(draft.value.column_type);
  if (displayType) {
    draft.value.display_type = displayType;
  }
  if (searchType) {
    draft.value.search_type = searchType;
  }
}

function addMapping() {
  mappingPairs.value.push({ key: '', value: '' });
}

function save() {
  if (props.attributeIndex === null) {
    return;
  }
  if (!draft.value.name.trim()) {
    error.value = '字段逻辑名不能为空';
    return;
  }
  const next = JSON.parse(JSON.stringify(draft.value)) as MetaAttribute;
  if (idText.value.trim()) {
    const id = Number(idText.value);
    if (!Number.isInteger(id) || id < 0) {
      error.value = '字段 ID 必须是非负整数';
      return;
    }
    next.id = id;
  } else {
    delete next.id;
  }
  if (!next.column_name.trim()) {
    next.column_name = next.name;
  }
  const mapping: Record<string, string> = {};
  for (const pair of mappingPairs.value) {
    if (pair.key.trim()) {
      mapping[pair.key.trim()] = pair.value;
    }
  }
  if (Object.keys(mapping).length) {
    next.mapping = mapping;
  } else {
    delete next.mapping;
  }
  const enums = enumsText.value
    .split(/\n+/)
    .map((item) => item.trim())
    .filter(Boolean);
  if (enums.length) {
    next.enums = enums;
  } else {
    delete next.enums;
  }
  if (hasLinkCondition.value) {
    next.link_condition = JSON.parse(JSON.stringify(linkCondition.value));
  } else {
    delete next.link_condition;
  }
  for (const key of ['display_type', 'display_name', 'search_type', 'retrieval_type', 'link_template'] as const) {
    if (!next[key]?.toString().trim()) {
      delete next[key];
    }
  }
  store.updateAttribute(props.attributeIndex, next);
  emit('close');
}

function removeAttribute() {
  if (props.attributeIndex === null) {
    return;
  }
  if (window.confirm(`删除字段“${draft.value.label || draft.value.name}”？此操作可撤销。`)) {
    store.deleteAttributes([props.attributeIndex]);
    emit('close');
  }
}
</script>

<template>
  <DrawerShell
    :open="props.open"
    title="字段设置"
    :subtitle="attribute ? `${attribute.entity}.${attribute.name}` : '编辑完整 Meta 字段契约'"
    @close="emit('close')"
  >
    <div class="drawer-form">
      <div class="form-section">
        <h3>基本信息</h3>
        <div class="inline-fields">
          <label class="field">
            <span class="field__label">字段逻辑名 <em>*</em></span>
            <input v-model="draft.name" class="text-input font-mono" @blur="!draft.column_name && (draft.column_name = draft.name)" />
          </label>
          <label class="field">
            <span class="field__label">展示名称 <em>*</em></span>
            <input v-model="draft.label" class="text-input" />
          </label>
        </div>
        <div class="inline-fields">
          <label class="field">
            <span class="field__label">所属实体 <em>*</em></span>
            <select v-model="draft.entity" class="select-input">
              <option v-for="entity in entities" :key="entity.name" :value="entity.name">{{ entity.label || entity.name }}</option>
            </select>
          </label>
          <label class="field">
            <span class="field__label">字段 ID</span>
            <input v-model="idText" class="text-input font-mono" inputmode="numeric" placeholder="可留空" />
          </label>
        </div>
        <label class="field">
          <span class="field__label">描述 <em>*</em></span>
          <textarea v-model="draft.description" class="text-area" rows="3" />
        </label>
      </div>

      <div class="form-section">
        <h3>类型与检索</h3>
        <div class="inline-fields">
          <label class="field">
            <span class="field__label">物理列名 <em>*</em></span>
            <input v-model="draft.column_name" class="text-input font-mono" />
          </label>
          <label class="field">
            <span class="field__label">ClickHouse 类型 <em>*</em></span>
            <input v-model="draft.column_type" class="text-input font-mono" list="column-type-list" @change="applyTypeHints" />
            <datalist id="column-type-list">
              <option v-for="type in ['String','UInt8','UInt16','UInt32','UInt64','Int8','Int16','Int32','Int64','Float32','Float64','Bool','Date','Date32','DateTime','DateTime64(3)','UUID','JSON','Array(String)','Nullable(String)','LowCardinality(String)','Decimal(18, 4)']" :key="type" :value="type" />
            </datalist>
          </label>
        </div>
        <div class="inline-fields">
          <label class="field">
            <span class="field__label">检索输入类型</span>
            <select v-model="draft.search_type" class="select-input">
              <option value="">默认</option>
              <option value="string">string</option>
              <option value="date">date</option>
              <option value="datetime">datetime</option>
              <option value="number">number</option>
            </select>
          </label>
          <label class="field">
            <span class="field__label">展示类型</span>
            <input v-model="draft.display_type" class="text-input" placeholder="array / json" />
          </label>
        </div>
        <label class="field">
          <span class="field__label">检索值类型</span>
          <input v-model="draft.retrieval_type" class="text-input" placeholder="可选，例如 date" />
        </label>
      </div>

      <div class="form-section">
        <div class="form-section__heading">
          <h3>操作符</h3>
          <button class="text-button" type="button" @click="useSuggestedOperators">应用类型建议</button>
        </div>
        <div class="chip-grid">
          <button
            v-for="operator in operators"
            :key="operator.name"
            class="chip chip--selectable"
            :class="{ 'chip--selected': draft.operators.includes(operator.name) }"
            type="button"
            @click="toggleOperator(operator.name)"
          >
            {{ operator.label || operator.name }}
            <code>{{ operator.name }}</code>
          </button>
        </div>
      </div>

      <div class="form-section">
        <h3>展示与交互</h3>
        <div class="switch-grid">
          <label class="switch-line"><input v-model="draft.display_selected" type="checkbox" /><span>默认展示</span></label>
          <label class="switch-line"><input v-model="draft.required" type="checkbox" /><span>必填</span></label>
          <label class="switch-line"><input v-model="draft.copyable" type="checkbox" /><span>可复制</span></label>
          <label class="switch-line"><input v-model="draft.must_candidate" type="checkbox" /><span>必须命中候选</span></label>
          <label class="switch-line"><input v-model="draft.auto_complete" type="checkbox" /><span>自动补全</span></label>
        </div>
        <label class="field">
          <span class="field__label">备用展示字段名</span>
          <input v-model="draft.display_name" class="text-input font-mono" />
        </label>
      </div>

      <div class="form-section">
        <div class="form-section__heading">
          <h3>枚举与数据字典</h3>
          <button class="text-button" type="button" @click="addMapping">新增映射</button>
        </div>
        <label class="field">
          <span class="field__label">候选枚举</span>
          <textarea v-model="enumsText" class="text-area font-mono" rows="3" placeholder="每行一个值" />
        </label>
        <div v-for="(pair, index) in mappingPairs" :key="index" class="mapping-row">
          <input v-model="pair.key" class="text-input" placeholder="展示值" />
          <span class="mapping-row__arrow">→</span>
          <input v-model="pair.value" class="text-input font-mono" placeholder="存储值" />
          <button class="icon-button icon-button--tiny" type="button" @click="mappingPairs.splice(index, 1)">
            <AppIcon name="close" :size="13" />
          </button>
        </div>
      </div>

      <div class="form-section">
        <h3>跳转链接</h3>
        <label class="field">
          <span class="field__label">链接模板</span>
          <input
            v-model="draft.link_template"
            class="text-input font-mono"
            placeholder="/#/service/low-code-page/...?record_id={zenvis_id}"
          />
          <span class="field__hint">仅允许相对地址或 http/https；占位符使用当前实体字段名。</span>
        </label>
        <div class="form-section__heading form-section__heading--sub">
          <span class="field__label">启用链接条件</span>
          <label class="switch">
            <input v-model="hasLinkCondition" type="checkbox" />
            <span />
          </label>
        </div>
        <div v-if="hasLinkCondition" class="link-condition">
          <label class="field">
            <span class="field__label">字段</span>
            <select v-model="linkCondition.field" class="select-input">
              <option value="">请选择</option>
              <option v-for="name in fieldCandidates" :key="name" :value="name">{{ name }}</option>
            </select>
          </label>
          <label class="field">
            <span class="field__label">操作符</span>
            <select v-model="linkCondition.operator" class="select-input">
              <option v-for="name in ['equal','notequal','greatthan','greatequalthan','lessthan','lessequalthan','isnull','isnotnull']" :key="name" :value="name">{{ name }}</option>
            </select>
          </label>
          <label v-if="!['isnull','isnotnull'].includes(linkCondition.operator)" class="field">
            <span class="field__label">比较值</span>
            <input v-model="linkCondition.value" class="text-input" />
          </label>
        </div>
      </div>

      <details v-if="draft.extra && Object.keys(draft.extra).length" class="extra-fields">
        <summary>未识别字段（导出时保留）</summary>
        <pre>{{ JSON.stringify(draft.extra, null, 2) }}</pre>
      </details>
      <p v-if="error" class="form-error">{{ error }}</p>
    </div>

    <template #footer>
      <button class="button button--danger-ghost" type="button" @click="removeAttribute">
        <AppIcon name="trash" :size="15" /> 删除字段
      </button>
      <span class="drawer-footer-spacer" />
      <button class="button button--ghost" type="button" @click="emit('close')">取消</button>
      <button class="button button--primary" type="button" @click="save">保存字段</button>
    </template>
  </DrawerShell>
</template>
