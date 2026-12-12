import { reactive } from 'vue';

export interface Notice {
  id: number;
  type: 'success' | 'error' | 'warning' | 'info';
  message: string;
}

const notices = reactive<Notice[]>([]);
let sequence = 0;

function push(type: Notice['type'], message: string) {
  const id = ++sequence;
  notices.push({ id, type, message });
  window.setTimeout(() => {
    const index = notices.findIndex((notice) => notice.id === id);
    if (index >= 0) {
      notices.splice(index, 1);
    }
  }, type === 'error' ? 5200 : 3200);
}

export function useNotify() {
  return {
    notices,
    success: (message: string) => push('success', message),
    error: (message: string) => push('error', message),
    warning: (message: string) => push('warning', message),
    info: (message: string) => push('info', message),
    dismiss: (id: number) => {
      const index = notices.findIndex((notice) => notice.id === id);
      if (index >= 0) {
        notices.splice(index, 1);
      }
    },
  };
}
