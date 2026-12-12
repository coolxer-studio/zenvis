import { strFromU8, unzipSync } from 'fflate';
import { describe, expect, it } from 'vitest';
import { buildWorkspaceArchive } from '../src/domain/export';
import { fileOf, validDocument } from './helpers';

describe('workspace ZIP export', () => {
  it('archives each file once with its json content', () => {
    const first = fileOf(validDocument(), 'user-event.json');
    const second = fileOf(validDocument(), 'user-event-copy.json');
    second.text = first.text.replace('用户事件', '用户事件副本');
    const archive = buildWorkspaceArchive([first, second, { ...second, id: 'duplicate' }]);

    expect(archive.fileName).toMatch(/^zenvis-meta-\d{8}-\d{4}\.zip$/);
    const unpacked = unzipSync(archive.data);
    expect(Object.keys(unpacked).sort()).toEqual(['user-event-copy.json', 'user-event.json']);
    expect(strFromU8(unpacked['user-event.json'])).toBe(first.text);
    expect(strFromU8(unpacked['user-event-copy.json'])).toContain('用户事件副本');
  });
});
