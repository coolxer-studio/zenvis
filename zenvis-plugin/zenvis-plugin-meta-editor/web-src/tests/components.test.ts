import { mount } from '@vue/test-utils';
import { createPinia, setActivePinia } from 'pinia';
import { beforeEach, describe, expect, it } from 'vitest';
import { nextTick } from 'vue';
import App from '../src/App.vue';
import EntityDrawer from '../src/components/EntityDrawer.vue';
import WorkbookView from '../src/components/WorkbookView.vue';
import { serializeMeta } from '../src/domain/json';
import { useWorkspaceStore } from '../src/stores/workspace';
import { validDocument } from './helpers';

describe('Meta editor components', () => {
  beforeEach(() => {
    setActivePinia(createPinia());
    window.localStorage.clear();
  });

  it('loads the demo from the empty state and renders the workbook', async () => {
    const wrapper = mount(App, { global: { plugins: [createPinia()] } });
    expect(wrapper.find('.app-header').exists()).toBe(false);
    expect(wrapper.find('.app-shell').element.firstElementChild?.className).toContain('empty-state');
    expect(wrapper.text()).toContain('把 Meta JSON 变成一个可编辑的工作簿');
    const demo = wrapper.findAll('.empty-action').find((button) => button.text().includes('加载示例'));
    expect(demo).toBeTruthy();
    await demo!.trigger('click');
    await nextTick();
    expect(wrapper.find('.file-tab').exists()).toBe(true);
    expect(wrapper.find('.workbook-view').exists()).toBe(true);
    expect(wrapper.find('.workspace-sidebar').exists()).toBe(true);
    wrapper.unmount();
  });

  it('starts with file tabs, omits header controls and shows workspace counts in the status bar', async () => {
    const pinia = createPinia();
    setActivePinia(pinia);
    const store = useWorkspaceStore();
    const text = serializeMeta(validDocument());
    store.importItems([
      { fileName: 'first.json', text },
      { fileName: 'second.json', text },
    ]);

    const wrapper = mount(App, { global: { plugins: [pinia] } });
    await nextTick();

    expect(wrapper.find('.app-header').exists()).toBe(false);
    expect(wrapper.find('.app-shell').element.firstElementChild?.className).toContain('file-tabs');
    expect(wrapper.find('[title*="主题"]').exists()).toBe(false);
    expect(wrapper.text()).not.toContain('清空工作区');
    expect(wrapper.find('.status-bar').text()).toContain('2 个文件 · 4 个字段');
    wrapper.unmount();
  });

  it('edits cells, filters by entity and reports errors in the workbook', async () => {
    const store = useWorkspaceStore();
    const doc = validDocument();
    doc.entity.push({
      ...doc.entity[0],
      name: 'user_session',
      label: '用户会话',
      table_name: 'zenvis.user_session',
    });
    doc.attribute.push({
      ...doc.attribute[0],
      entity: 'user_session',
      name: 'session_time',
      column_name: 'session_time',
      label: '会话时间',
    });
    store.importItems([{ fileName: 'meta.json', text: serializeMeta(doc) }]);
    const file = store.currentFile!;
    file.activeEntity = 'user_event';

    const wrapper = mount(WorkbookView);
    expect(wrapper.findAll('.attribute-grid tbody tr')).toHaveLength(2);

    const labelInput = wrapper.find('[data-col="label"] input');
    await labelInput.setValue('事件时间新标签');
    expect(useWorkspaceStore().currentFile?.doc.attribute[0].label).toBe('事件时间新标签');
    expect(wrapper.text()).toContain('2 行');

    const storeAfter = useWorkspaceStore();
    storeAfter.currentFile!.activeEntity = 'user_session';
    await nextTick();
    expect(wrapper.findAll('.attribute-grid tbody tr')).toHaveLength(1);
    wrapper.unmount();
  });

  it('sorts workbook rows from column headers', async () => {
    const store = useWorkspaceStore();
    store.importItems([{ fileName: 'meta.json', text: serializeMeta(validDocument()) }]);
    const wrapper = mount(WorkbookView);
    const headers = wrapper.findAll('.grid-sort');
    const nameHeader = headers[0];
    await nameHeader.trigger('click');
    await nextTick();
    expect((wrapper.findAll('[data-col="name"] input')[0].element as HTMLInputElement).value).toBe(
      'event_time',
    );
    await nameHeader.trigger('click');
    await nextTick();
    expect((wrapper.findAll('[data-col="name"] input')[0].element as HTMLInputElement).value).toBe(
      'event_type',
    );
    await nameHeader.trigger('click');
    await nextTick();
    expect(useWorkspaceStore().sortKey).toBe('');
    wrapper.unmount();
  });

  it('creates auto-create and TTL drafts when toggled on', async () => {
    const store = useWorkspaceStore();
    const doc = validDocument();
    delete doc.entity[0].auto_create;
    store.importItems([{ fileName: 'meta.json', text: serializeMeta(doc) }]);
    const wrapper = mount(EntityDrawer, {
      props: { open: true, entityIndex: 0 },
      attachTo: document.body,
    });
    await nextTick();
    const switches = document.body.querySelectorAll<HTMLInputElement>('.switch input');
    expect(switches.length).toBe(1);
    switches[0].click();
    await nextTick();
    const refreshed = document.body.querySelectorAll<HTMLInputElement>('.switch input');
    expect(refreshed.length).toBe(2);
    refreshed[1].click();
    await nextTick();
    expect(document.body.querySelector('.inline-fields--ttl')).toBeTruthy();
    wrapper.unmount();
  });
});
