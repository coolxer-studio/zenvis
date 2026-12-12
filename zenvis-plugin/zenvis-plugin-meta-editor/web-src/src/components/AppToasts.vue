<script setup lang="ts">
import AppIcon from './AppIcon.vue';
import { useNotify } from '../composables/use-notify';

const { notices, dismiss } = useNotify();
</script>

<template>
  <Teleport to="body">
    <div class="toast-stack" aria-live="polite">
      <div
        v-for="notice in notices"
        :key="notice.id"
        class="toast"
        :class="`toast--${notice.type}`"
      >
        <AppIcon
          :name="notice.type === 'error' || notice.type === 'warning' ? 'alert' : notice.type === 'success' ? 'check' : 'info'"
          :size="17"
        />
        <span>{{ notice.message }}</span>
        <button class="icon-button toast__close" type="button" aria-label="关闭" @click="dismiss(notice.id)">
          <AppIcon name="close" :size="14" />
        </button>
      </div>
    </div>
  </Teleport>
</template>
