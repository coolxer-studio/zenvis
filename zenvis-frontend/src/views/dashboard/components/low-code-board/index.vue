<template>
  <iframe
    ref="iframeRef"
    :src="iframeUrl"
    frameborder="0"
    class="dashboard-iframe"
    :sandbox="PLUGIN_IFRAME_SANDBOX"
    referrerpolicy="no-referrer"
    @load="handleIframeLoad"
  ></iframe>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue';
import { PLUGIN_IFRAME_SANDBOX } from '@u/iframe';
import { appBaseUrl, sanitizeIframeUrl } from '@u/url';
import { usePluginUiBridge } from '@/composables/use-plugin-ui-bridge';

const props = defineProps({
  data: {
    type: Object,
    default: () => {
      return {};
    },
  },
});

const iframeUrl = computed(() =>
  sanitizeIframeUrl(
    `/amis/page.html?${new URLSearchParams({
      config: props.data?.configIndex || '',
      baseUrl: appBaseUrl,
    }).toString()}`,
  ),
);
const iframeRef = ref<HTMLIFrameElement | null>(null);
const { handleIframeLoad } = usePluginUiBridge(iframeRef, iframeUrl);
</script>

<style lang="scss" scoped>
.dashboard-iframe {
  width: 100%;
  height: 100%;
}
</style>
