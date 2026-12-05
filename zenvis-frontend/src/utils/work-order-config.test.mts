import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, resolve } from 'node:path';
import { describe, test } from 'node:test';

const here = dirname(fileURLToPath(import.meta.url));
const openConfigRoot = resolve(here, '../../../deploy/open_config');
const backendRoot = resolve(here, '../../../zenvis-backend');

const CONFIGS = [
  'work-order-workbench_config',
  'work-order-manage_config',
  'work-order-template_config',
  'work-order-detail_config',
];

function loadConfig(name: string): unknown {
  const file = resolve(openConfigRoot, name, 'index.json');
  return JSON.parse(readFileSync(file, 'utf8'));
}

function collectEndpointReferences(node: unknown, output: string[] = []): string[] {
  if (Array.isArray(node)) {
    node.forEach((item) => collectEndpointReferences(item, output));
    return output;
  }
  if (!node || typeof node !== 'object') {
    return output;
  }
  for (const [key, value] of Object.entries(node as Record<string, unknown>)) {
    if ((key === 'api' || key === 'schemaApi' || key === 'source') && typeof value === 'string') {
      output.push(value);
    } else {
      collectEndpointReferences(value, output);
    }
  }
  return output;
}

function stripMethod(reference: string): string {
  return reference.replace(/^(get|post|put|delete|patch):/i, '');
}

function collectMultipleSelects(node: unknown, output: Record<string, unknown>[] = []) {
  if (Array.isArray(node)) {
    node.forEach((item) => collectMultipleSelects(item, output));
    return output;
  }
  if (!node || typeof node !== 'object') {
    return output;
  }
  const record = node as Record<string, unknown>;
  if (record.type === 'select' && record.multiple === true) {
    output.push(record);
  }
  for (const value of Object.values(record)) {
    collectMultipleSelects(value, output);
  }
  return output;
}

function collectObjects(node: unknown, output: Record<string, unknown>[] = []) {
  if (Array.isArray(node)) {
    node.forEach((item) => collectObjects(item, output));
    return output;
  }
  if (!node || typeof node !== 'object') {
    return output;
  }
  const record = node as Record<string, unknown>;
  output.push(record);
  for (const value of Object.values(record)) {
    collectObjects(value, output);
  }
  return output;
}

describe('work-order AMIS configs', () => {
  test('all four page configs are valid JSON', () => {
    for (const name of CONFIGS) {
      const config = loadConfig(name) as { type?: string; body?: unknown };
      assert.equal(config.type, 'page', `${name} should be an AMIS page`);
      assert.ok(Array.isArray(config.body), `${name} should declare a body array`);
    }
  });

  test('work-order endpoints use the work-order API prefix', () => {
    for (const name of CONFIGS) {
      const references = collectEndpointReferences(loadConfig(name))
        .map(stripMethod)
        .filter((reference) => reference.startsWith('/zenvis/api/v1/'));
      assert.ok(references.length > 0, `${name} should reference an API endpoint`);
      for (const reference of references) {
        assert.ok(
          reference.startsWith('/zenvis/api/v1/work-order'),
          `${name} has an unexpected endpoint: ${reference}`,
        );
      }
    }
  });

  test('template page only calls template endpoints', () => {
    const references = collectEndpointReferences(loadConfig('work-order-template_config'))
      .map(stripMethod)
      .filter((reference) => reference.startsWith('/zenvis/api/v1/'));
    assert.ok(references.length > 0);
    for (const reference of references) {
      assert.ok(
        reference.startsWith('/zenvis/api/v1/work-order/template') ||
          reference.startsWith('/zenvis/api/v1/work-order/options/users'),
        `template page has an unexpected endpoint: ${reference}`,
      );
    }
  });

  test('template page reads snake_case response fields', () => {
    const text = JSON.stringify(loadConfig('work-order-template_config'));
    assert.doesNotMatch(
      text,
      /publishedVersion|draftVersion|formSchema|workflowNodesText|notificationEventsText|visibleUserIds|defaultObserverUserIds|compatSource|priorityOptions|defaultPriority|slaHours/,
      'template page must not reference camelCase response fields',
    );
    for (const field of [
      'published_version',
      'draft_version',
      'priority_options',
      'default_priority',
      'sla_hours',
      'form_schema',
      'workflow_nodes_text',
      'notification_events_text',
      'visible_user_ids',
      'default_observer_user_ids',
      'compat_source',
    ]) {
      assert.match(text, new RegExp(field), `template page should read ${field}`);
    }
  });

  test('multiple selects submit arrays instead of joined strings', () => {
    for (const name of CONFIGS) {
      const selects = collectMultipleSelects(loadConfig(name));
      for (const select of selects) {
        assert.equal(
          select.joinValues,
          false,
          `${name} select ${String(select.name)} must set joinValues=false`,
        );
        assert.equal(
          select.extractValue,
          true,
          `${name} select ${String(select.name)} must set extractValue=true`,
        );
      }
    }
  });

  test('template editor parses workflow JSON inside api.requestAdaptor', () => {
    const nodes = collectObjects(loadConfig('work-order-template_config'));
    const editorForm = nodes.find((node) => {
      const api = node.api;
      return (
        api !== null &&
        typeof api === 'object' &&
        (api as Record<string, unknown>).url ===
          '/zenvis/api/v1/work-order/template/${id}/update-draft'
      );
    });
    assert.ok(editorForm, 'template editor form should declare an api object');
    const api = editorForm.api as Record<string, unknown>;
    assert.equal(typeof api.requestAdaptor, 'string');
    assert.match(
      String(api.requestAdaptor),
      /JSON\.parse\(d\.workflow_nodes/,
      'api.requestAdaptor should parse workflow_nodes',
    );
    assert.equal(
      editorForm.requestAdaptor,
      undefined,
      'requestAdaptor must live inside api, not on the form',
    );
  });

  test('detail navigation uses the detail page and ticket id query', () => {
    for (const name of ['work-order-workbench_config', 'work-order-manage_config']) {
      const text = JSON.stringify(loadConfig(name));
      assert.match(
        text,
        /\/service\/low-code-page\/work-order-detail\?ticket_id=/,
        `${name} should navigate to the work-order detail page`,
      );
    }
  });

  test('manage operation column keeps actions on one line and detail is clickable', () => {
    const operation = collectObjects(loadConfig('work-order-manage_config')).find(
      (node) => node.type === 'operation' && node.label === '操作',
    );
    assert.ok(operation, 'manage page should declare the operation column');
    assert.ok(
      Number(operation.width) >= 300,
      'operation column should be wide enough for three buttons',
    );
    assert.equal(
      (operation.style as Record<string, unknown> | undefined)?.whiteSpace,
      'nowrap',
      'operation buttons should not wrap',
    );

    const detailButton = (operation.buttons as Record<string, unknown>[]).find(
      (button) => button.label === '详情',
    );
    assert.ok(detailButton, 'operation column should declare the detail button');
    assert.equal(detailButton.script, undefined, 'detail button script must live in onEvent');
    const actions =
      ((detailButton.onEvent as Record<string, unknown> | undefined)?.click as {
        actions?: Record<string, unknown>[];
      } | undefined)?.actions ?? [];
    assert.equal(actions[0]?.actionType, 'custom');
    assert.match(
      String((actions[0]?.args as Record<string, unknown> | undefined)?.script),
      /work-order-detail\?ticket_id=/,
    );
  });

  test('manage page explains super admin and related visibility', () => {
    const config = loadConfig('work-order-manage_config') as { remark?: string };
    assert.match(String(config.remark), /超级管理员/);
    assert.match(String(config.remark), /与自己相关/);

    const crud = collectObjects(loadConfig('work-order-manage_config')).find(
      (node) => node.name === 'work_order_manage_list',
    );
    assert.deepEqual(crud?.defaultParams, {
      scope: 'ALL',
      page: 1,
      per_page: 20,
    });
  });

  test('manage action buttons are permission gated', () => {
    const operation = collectObjects(loadConfig('work-order-manage_config')).find(
      (node) => node.type === 'operation' && node.label === '操作',
    );
    const buttons = (operation?.buttons ?? []) as Record<string, unknown>[];
    const transfer = buttons.find((button) => button.label === '转派');
    const cancel = buttons.find((button) => button.label === '取消');

    assert.equal(transfer?.visibleOn, '${can_transfer}');
    assert.equal(cancel?.visibleOn, '${can_cancel}');
  });

  test('workbench create dialog loads a single create schema', () => {
    const nodes = collectObjects(loadConfig('work-order-workbench_config'));
    const createButton = nodes.find(
      (node) => node.type === 'button' && node.label === '新建工单',
    );
    const dialog = createButton?.dialog as Record<string, unknown> | undefined;
    const dialogActions = (dialog?.actions ?? []) as Record<string, unknown>[];
    const submitAction = dialogActions.find((action) => action.actionType === 'confirm');
    assert.equal(submitAction?.label, '提交', 'dialog footer confirm should be labelled 提交');
    assert.equal(submitAction?.target, undefined);
    assert.equal(nodes.some((node) => node.name === 'work_order_template_picker'), false);

    const createForm = nodes.find((node) => node.name === 'work_order_create_form');
    assert.ok(createForm, 'workbench should declare the create form service');
    const schemaApi = createForm.schemaApi as Record<string, unknown>;
    assert.equal(schemaApi.method, 'get');
    assert.equal(
      schemaApi.url,
      '/zenvis/api/v1/work-order/template/create-schema?template_id=${template_id}',
    );
  });

  test('workbench draft submit dialog uploads optional attachments', () => {
    const nodes = collectObjects(loadConfig('work-order-workbench_config'));
    const submit = nodes.find(
      (node) =>
        node.type === 'button' &&
        node.label === '提交' &&
        node.visibleOn === "${status === 'DRAFT'}",
    );
    assert.ok(submit, 'workbench should declare the draft submit button');
    assert.equal(submit.actionType, 'dialog', 'draft submit should open a dialog');
    const dialog = submit.dialog as Record<string, unknown>;
    const form = dialog.body as Record<string, unknown>;
    assert.equal(
      form.api,
      'post:/zenvis/api/v1/work-order/${id}/submit',
      'submit dialog should post to the submit endpoint',
    );
    const upload = nodes.find(
      (node) => node.type === 'input-file' && node.name === 'attachment_ids',
    );
    assert.ok(upload, 'workbench submit dialog should upload attachment_ids');
    assert.equal(upload.multiple, true);
    assert.equal(upload.joinValues, false);
    assert.equal(upload.extractValue, true);
    assert.equal(upload.valueField, 'attachment_id');
    const receiver = upload.receiver as Record<string, unknown>;
    assert.equal(
      receiver.url,
      '/zenvis/api/v1/work-order/${id}/attachment/upload',
    );
    assert.equal(receiver.dataType, 'form-data');
    assert.equal(
      form.reload,
      'work_order_stats,workbench_todo,workbench_applied,workbench_involved,workbench_observed',
      'draft submit should refresh every workbench list and the statistics card',
    );
  });

  test('mutating forms refresh their data source after submit', () => {
    for (const name of CONFIGS) {
      const forms = collectObjects(loadConfig(name)).filter(
        (node) => node.type === 'form' && node.static !== true && node.api,
      );
      for (const form of forms) {
        assert.equal(
          typeof form.reload,
          'string',
          `${name} form ${String(form.name ?? form.api)} should declare a form-level reload target`,
        );
        assert.ok(
          String(form.reload).length > 0,
          `${name} form ${String(form.name ?? form.api)} reload target must not be empty`,
        );
        assert.equal(
          form.onEvent,
          undefined,
          `${name} form ${String(form.name ?? form.api)} must not rely on submitSucc events for refresh`,
        );
      }
    }
  });

  test('detail page uses a left form and right approval flow without tabs', () => {
    const config = loadConfig('work-order-detail_config');
    const nodes = collectObjects(config);
    assert.equal(
      nodes.some((node) => node.type === 'tabs'),
      false,
      'detail page should not render tabs',
    );
    assert.doesNotMatch(
      JSON.stringify(config),
      /attachment\/upload/,
      'detail page should not expose a standalone attachment upload',
    );

    const grid = nodes.find((node) => node.type === 'grid');
    assert.ok(grid, 'detail page should use a grid layout');
    const columns = grid.columns as Record<string, unknown>[];
    assert.equal(columns[0]?.md, 7, 'left column should be seven twelfths');
    assert.equal(columns[1]?.md, 5, 'right column should be five twelfths');
    assert.ok(
      nodes.some(
        (node) => node.type === 'panel' && node.title === '提交信息' && node.visibleOn === '${submission}',
      ),
      'left column should show submission information',
    );
    assert.ok(
      nodes.some((node) => node.type === 'panel' && node.title === '工单内容'),
      'left column should show the submitted business content',
    );

    const flow = nodes.find(
      (node) => node.type === 'each' && node.source === '${flow}',
    );
    assert.ok(flow, 'right column should iterate the approval flow');
    assert.match(
      JSON.stringify(flow),
      /attempts/,
      'approval flow should render task attempts',
    );
    assert.match(
      JSON.stringify(flow),
      /events/,
      'approval flow should render comments and transfers',
    );
    assert.doesNotMatch(
      JSON.stringify(flow),
      /历史附件|ATTACHMENTS/,
      'approval flow should not render the orphan attachment node',
    );
    const nestedCollections = collectObjects(flow).filter(
      (node) => node.type === 'each' && node.source !== '${flow}',
    );
    assert.ok(nestedCollections.length >= 4, 'flow should render attempts, events and attachments');
    for (const collection of nestedCollections) {
      assert.match(
        String(collection.visibleOn),
        /\.length > 0/,
        'empty flow collections must not render the AMIS no-data placeholder',
      );
    }
  });

  test('workbench tabs keep independent scopes', () => {
    const nodes = collectObjects(loadConfig('work-order-workbench_config'));
    const cruds = nodes.filter((node) => node.type === 'crud' && node.name !== undefined);
    assert.equal(cruds.length, 4, 'workbench should declare four scoped lists');
    for (const crud of cruds) {
      assert.equal(
        crud.syncLocation,
        false,
        `${String(crud.name)} must not sync scope into the iframe URL`,
      );
    }
  });

  test('schema services use GET and AMIS hidden fields', () => {
    for (const name of CONFIGS) {
      const nodes = collectObjects(loadConfig(name));
      for (const node of nodes) {
        if (typeof node.schemaApi === 'string') {
          assert.fail(`${name} schemaApi must be an API object: ${node.schemaApi}`);
        }
        if (node.schemaApi && typeof node.schemaApi === 'object') {
          assert.equal(
            (node.schemaApi as Record<string, unknown>).method,
            'get',
            `${name} schemaApi should use GET`,
          );
        }
        assert.notEqual(
          node.type,
          'input-hidden',
          `${name} must use AMIS hidden fields instead of input-hidden`,
        );
      }
    }
  });

  test('work-order dialogs keep only the dialog footer actions', () => {
    for (const name of CONFIGS) {
      const nodes = collectObjects(loadConfig(name));
      const forms = nodes.filter((node) => node.type === 'form');
      for (const form of forms) {
        assert.deepEqual(
          form.actions,
          [],
          `${name} should not render a form submit button next to the dialog footer`,
        );
      }
      const submittingDialogs = nodes
        .filter((node) => node.dialog && typeof node.dialog === 'object')
        .map((node) => node.dialog as Record<string, unknown>)
        .filter((dialog) => {
          const body = dialog.body;
          const bodies = Array.isArray(body) ? body : [body];
          return bodies.some(
            (item) =>
              item &&
              typeof item === 'object' &&
              ['form', 'service'].includes(String((item as Record<string, unknown>).type)),
          );
        });
      for (const dialog of submittingDialogs) {
        const actions = (dialog.actions ?? []) as Record<string, unknown>[];
        if (actions.length) {
          const confirm = actions.find((action) => action.actionType === 'confirm');
          assert.ok(confirm, `${name} dialog actions must declare a confirm button`);
          assert.ok(
            ['提交', '确认取消'].includes(String(confirm.label)),
            `${name} dialog confirm should be labelled 提交 or 确认取消`,
          );
        } else {
          assert.fail(
            `${name} dialog must declare explicit actions because confirmText does not rename the AMIS 6.7 footer button`,
          );
        }
      }
    }
  });

  test('menu parameters declared by the backend match the built-in pages', () => {
    const constants = readFileSync(
      resolve(
        backendRoot,
        'src/main/java/com/coolxer/commons/constant/WorkOrderConstants.java',
      ),
      'utf8',
    );
    assert.match(constants, /MENU_WORKBENCH_PARAMS = "work-order-workbench"/);
    assert.match(constants, /MENU_MANAGE_PARAMS = "work-order-manage"/);
    assert.match(constants, /MENU_TEMPLATE_PARAMS = "work-order-template"/);
    assert.match(constants, /DETAIL_PAGE_PARAMS = "work-order-detail"/);
  });
});
