import assert from 'node:assert/strict';
import test from 'node:test';

import { resolveDihAccess } from './dih-access.ts';

test('已有 features 包含 dih 时允许访问', () => {
  assert.equal(resolveDihAccess(['dih']), 'allowed');
});

test('已有 features 不包含 dih 时拒绝访问', () => {
  assert.equal(resolveDihAccess([]), 'denied');
  assert.equal(resolveDihAccess(['other']), 'denied');
});

test('缺少历史 features 时保持未知，交由接口二次校验', () => {
  assert.equal(resolveDihAccess(undefined), 'unknown');
});
