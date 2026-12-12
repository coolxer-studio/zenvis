<script setup lang="ts">
import AppIcon from './AppIcon.vue';

const props = withDefaults(
  defineProps<{ open: boolean; title: string; subtitle?: string; width?: string }>(),
  { subtitle: '', width: '460px' },
);

const emit = defineEmits<{ (event: 'close'): void }>();
</script>

<template>
  <Teleport to="body">
    <Transition name="drawer">
      <div v-if="props.open" class="drawer-backdrop" @mousedown.self="emit('close')">
        <aside class="drawer" :style="{ width: props.width }">
          <header class="drawer__header">
            <div>
              <h2>{{ props.title }}</h2>
              <p v-if="props.subtitle">{{ props.subtitle }}</p>
            </div>
            <button class="icon-button" type="button" aria-label="关闭" @click="emit('close')">
              <AppIcon name="close" :size="18" />
            </button>
          </header>
          <div class="drawer__body">
            <slot />
          </div>
          <footer class="drawer__footer">
            <slot name="footer" />
          </footer>
        </aside>
      </div>
    </Transition>
  </Teleport>
</template>
