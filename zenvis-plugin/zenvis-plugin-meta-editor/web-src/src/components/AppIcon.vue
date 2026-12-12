<script setup lang="ts">
type IconName =
  | 'table'
  | 'code'
  | 'plus'
  | 'upload'
  | 'copy'
  | 'download'
  | 'trash'
  | 'undo'
  | 'redo'
  | 'search'
  | 'check'
  | 'alert'
  | 'info'
  | 'settings'
  | 'chevron-down'
  | 'chevron-right'
  | 'close'
  | 'more'
  | 'file'
  | 'wand'
  | 'database'
  | 'braces'
  | 'eye'
  | 'eye-off'
  | 'arrow-up'
  | 'arrow-down'
  | 'list'
  | 'grid'
  | 'folder'
  | 'external';

const props = withDefaults(defineProps<{ name: IconName; size?: number }>(), { size: 16 });

const paths: Record<IconName, string[]> = {
  table: [
    'M4 5.5A1.5 1.5 0 0 1 5.5 4h13A1.5 1.5 0 0 1 20 5.5v13a1.5 1.5 0 0 1-1.5 1.5h-13A1.5 1.5 0 0 1 4 18.5z',
    'M4 9h16M9 9v11M15 9v11M4 15h16',
  ],
  code: ['m8 8-4 4 4 4M16 8l4 4-4 4M13.5 5l-3 14'],
  plus: ['M12 5v14M5 12h14'],
  upload: ['M12 16V4m0 0L7.5 8.5M12 4l4.5 4.5', 'M5 15.5V19a1 1 0 0 0 1 1h12a1 1 0 0 0 1-1v-3.5'],
  copy: ['M8 8V5.5A1.5 1.5 0 0 1 9.5 4h9A1.5 1.5 0 0 1 20 5.5v9a1.5 1.5 0 0 1-1.5 1.5H16', 'M4 9.5A1.5 1.5 0 0 1 5.5 8h9A1.5 1.5 0 0 1 16 9.5v9a1.5 1.5 0 0 1-1.5 1.5h-9A1.5 1.5 0 0 1 4 18.5z'],
  download: ['M12 4v12m0 0 4.5-4.5M12 16l-4.5-4.5', 'M5 19h14'],
  trash: ['M4.5 7h15M9 7V4.5h6V7M7 7l.8 13h8.4L17 7', 'M10 11v5M14 11v5'],
  undo: ['M9 7 4 12l5 5', 'M5 12h8.5a5.5 5.5 0 0 1 0 11H10'],
  redo: ['m15 7 5 5-5 5', 'M19 12h-8.5a5.5 5.5 0 0 0 0 11H14'],
  search: ['M11 18a7 7 0 1 0 0-14 7 7 0 0 0 0 14z', 'm16 16 4.5 4.5'],
  check: ['m5 12.5 4.2 4.2L19 7'],
  alert: ['M12 4 3.8 19h16.4z', 'M12 9v4.5M12 16.5v.1'],
  info: ['M12 21a9 9 0 1 0 0-18 9 9 0 0 0 0 18z', 'M12 10.5V16M12 7.5v.1'],
  settings: ['M12 15.2a3.2 3.2 0 1 0 0-6.4 3.2 3.2 0 0 0 0 6.4z', 'M19.4 15a1.7 1.7 0 0 0 .3 1.9l.1.1-2.8 2.8-.1-.1a1.7 1.7 0 0 0-1.9-.3 1.7 1.7 0 0 0-1 1.6v.2h-4v-.2a1.7 1.7 0 0 0-1-1.6 1.7 1.7 0 0 0-1.9.3l-.1.1L4.2 17l.1-.1a1.7 1.7 0 0 0 .3-1.9 1.7 1.7 0 0 0-1.6-1H2.8v-4H3a1.7 1.7 0 0 0 1.6-1 1.7 1.7 0 0 0-.3-1.9L4.2 7 7 4.2l.1.1a1.7 1.7 0 0 0 1.9.3 1.7 1.7 0 0 0 1-1.6v-.2h4V3a1.7 1.7 0 0 0 1 1.6 1.7 1.7 0 0 0 1.9-.3l.1-.1L19.8 7l-.1.1a1.7 1.7 0 0 0-.3 1.9 1.7 1.7 0 0 0 1.6 1h.2v4H21a1.7 1.7 0 0 0-1.6 1z'],
  'chevron-down': ['m6 9 6 6 6-6'],
  'chevron-right': ['m9 6 6 6-6 6'],
  close: ['M6 6l12 12M18 6 6 18'],
  more: ['M6 12h.1M12 12h.1M18 12h.1'],
  file: ['M6 3.5h7l5 5V20a.5.5 0 0 1-.5.5h-11A.5.5 0 0 1 6 20z', 'M13 3.5V9h5'],
  wand: ['m4 20 11-11M14 4l.8 2.2L17 7l-2.2.8L14 10l-.8-2.2L11 7l2.2-.8z', 'm18 12 .6 1.4L20 14l-1.4.6L18 16l-.6-1.4L16 14l1.4-.6z'],
  database: ['M12 3c4.4 0 8 1.3 8 3s-3.6 3-8 3-8-1.3-8-3 3.6-3 8-3z', 'M4 6v6c0 1.7 3.6 3 8 3s8-1.3 8-3V6', 'M4 12v6c0 1.7 3.6 3 8 3s8-1.3 8-3v-6'],
  braces: ['M8 4H6.8A1.8 1.8 0 0 0 5 5.8v4.4A1.8 1.8 0 0 1 3.2 12 1.8 1.8 0 0 1 5 13.8v4.4A1.8 1.8 0 0 0 6.8 20H8', 'M16 4h1.2A1.8 1.8 0 0 1 19 5.8v4.4a1.8 1.8 0 0 0 1.8 1.8A1.8 1.8 0 0 0 19 13.8v4.4a1.8 1.8 0 0 1-1.8 1.8H16'],
  eye: ['M2.8 12s3.2-5.2 9.2-5.2 9.2 5.2 9.2 5.2-3.2 5.2-9.2 5.2S2.8 12 2.8 12z', 'M12 14.5a2.5 2.5 0 1 0 0-5 2.5 2.5 0 0 0 0 5z'],
  'eye-off': ['M4 4l16 16', 'M9.5 6.9A9.8 9.8 0 0 1 12 6.8c6 0 9.2 5.2 9.2 5.2a15.6 15.6 0 0 1-2.4 3', 'M6.1 8.4A16 16 0 0 0 2.8 12s3.2 5.2 9.2 5.2c1.2 0 2.3-.2 3.3-.6', 'M10 10a2.8 2.8 0 0 0 4 4'],
  'arrow-up': ['M12 19V5m0 0-5 5m5-5 5 5'],
  'arrow-down': ['M12 5v14m0 0 5-5m-5 5-5-5'],
  list: ['M8 6h12M8 12h12M8 18h12', 'M4 6h.1M4 12h.1M4 18h.1'],
  grid: ['M4 4h7v7H4zM13 4h7v7h-7zM4 13h7v7H4zM13 13h7v7h-7z'],
  folder: ['M3.5 6.5A1.5 1.5 0 0 1 5 5h4l2 2h8A1.5 1.5 0 0 1 20.5 8.5v9A1.5 1.5 0 0 1 19 19H5a1.5 1.5 0 0 1-1.5-1.5z'],
  external: ['M14 4h6v6M20 4l-9 9', 'M18 14.5V19a1 1 0 0 1-1 1H5a1 1 0 0 1-1-1V7a1 1 0 0 1 1-1h4.5'],
};
</script>

<template>
  <svg
    :width="props.size"
    :height="props.size"
    viewBox="0 0 24 24"
    fill="none"
    stroke="currentColor"
    stroke-width="1.7"
    stroke-linecap="round"
    stroke-linejoin="round"
    aria-hidden="true"
  >
    <path v-for="(path, index) in paths[props.name]" :key="index" :d="path" />
  </svg>
</template>
