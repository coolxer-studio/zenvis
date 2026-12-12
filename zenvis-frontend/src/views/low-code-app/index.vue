<template>
  <iframe
    ref="iframeRef"
    :src="iframeUrl"
    class="iframe-container"
    :sandbox="PLUGIN_IFRAME_SANDBOX"
    referrerpolicy="no-referrer"
    @load="handleIframeLoad"
  />
</template>

<script setup lang="ts">
import { watch, ref } from 'vue';
import { useRoute } from 'vue-router';
import { PLUGIN_IFRAME_SANDBOX } from '@u/iframe';
import { appBaseUrl, sanitizeIframeUrl } from '@u/url';
import { usePluginUiBridge } from '@/composables/use-plugin-ui-bridge';
const route = useRoute();
const baseUrl = ref<string>('/amis/app.html');
// 提取路径参数并转换为字符串
function getConfigType(): string {
  // 如果 route.params['menuParams'] 不存在，返回默认值 'default'
  return route.params['menuParams']?.toString() || 'default';
}

function getPageHash(): string {
  const pageParam = Array.isArray(route.query.page) ? route.query.page[0] : route.query.page;
  const page = String(pageParam || '')
    .trim()
    .replace(/^#/, '');
  if (!page || page.startsWith('//') || /^[a-z][a-z0-9+.-]*:/i.test(page)) {
    return '';
  }
  return page.startsWith('/') ? `#${page}` : `#/${page}`;
}

const buildIframeUrl = () => {
  const params = new URLSearchParams({
    config: getConfigType(),
    baseUrl: appBaseUrl,
  });
  return sanitizeIframeUrl(`${baseUrl.value}?${params.toString()}${getPageHash()}`);
};

// 初始化 iframeUrl
const iframeUrl = ref<string>(buildIframeUrl());
const iframeRef = ref<HTMLIFrameElement | null>(null);
const { handleIframeLoad } = usePluginUiBridge(iframeRef, iframeUrl);

// 监听路由变化
watch(
  () => [route.params['menuParams'], route.query.page],
  () => {
    iframeUrl.value = buildIframeUrl();
  },
  { deep: true }
);
</script>

<style lang="scss" scoped>
.iframe-container {
  width: 100%;
  height: 100%;
  border: none;
}
</style>
