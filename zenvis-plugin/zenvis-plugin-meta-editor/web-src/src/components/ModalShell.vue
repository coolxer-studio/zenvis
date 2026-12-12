<script setup lang="ts">
import AppIcon from './AppIcon.vue';

const props = withDefaults(
  defineProps<{
    open: boolean;
    title: string;
    subtitle?: string;
    width?: string;
    closeOnBackdrop?: boolean;
  }>(),
  { subtitle: '', width: '720px', closeOnBackdrop: true },
);

const emit = defineEmits<{ (event: 'close'): void }>();

function onBackdrop(event: MouseEvent) {
  if (props.closeOnBackdrop && event.target === event.currentTarget) {
    emit('close');
  }
}
</script>

<template>
  <Teleport to="body">
    <Transition name="fade">
      <div v-if="props.open" class="modal-backdrop" @mousedown="onBackdrop">
        <section class="modal" :style="{ width: props.width }" role="dialog" aria-modal="true">
          <header class="modal__header">
            <div>
              <h2>{{ props.title }}</h2>
              <p v-if="props.subtitle">{{ props.subtitle }}</p>
            </div>
            <button class="icon-button" type="button" aria-label="关闭" @click="emit('close')">
              <AppIcon name="close" :size="18" />
            </button>
          </header>
          <div class="modal__body">
            <slot />
          </div>
          <footer v-if="$slots.footer" class="modal__footer">
            <slot name="footer" />
          </footer>
        </section>
      </div>
    </Transition>
  </Teleport>
</template>
