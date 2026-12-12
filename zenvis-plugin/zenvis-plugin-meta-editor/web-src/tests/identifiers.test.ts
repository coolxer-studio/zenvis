import { describe, expect, it } from 'vitest';
import {
  defaultTableName,
  deriveFileName,
  isIdentifier,
  isSafeFileName,
  normalizeFileName,
  snakeCase,
  tableIdentity,
} from '../src/domain/identifiers';

describe('identifiers and file names', () => {
  it('validates identifiers and physical names', () => {
    expect(isIdentifier('user_event')).toBe(true);
    expect(isIdentifier('2event')).toBe(false);
    expect(isIdentifier('user-event')).toBe(false);
  });

  it('builds safe json file names', () => {
    expect(normalizeFileName('User Event.JSON')).toBe('user_event.json');
    expect(normalizeFileName('../../etc/passwd.json')).toBe('etc_passwd.json');
    expect(normalizeFileName('...json')).toBe('meta.json');
    expect(isSafeFileName('user_event.json')).toBe(true);
    expect(isSafeFileName('../user_event.json')).toBe(false);
    expect(isSafeFileName('.hidden.json')).toBe(false);
  });

  it('derives non-conflicting names case-insensitively', () => {
    expect(deriveFileName('user_event', [])).toBe('user_event.json');
    expect(deriveFileName('user_event', ['USER_EVENT.json'])).toBe('user_event-2.json');
    expect(deriveFileName('user_event', ['user_event.json', 'user_event-2.json'])).toBe(
      'user_event-3.json',
    );
  });

  it('preserves explicit table names and resolves the default database', () => {
    expect(defaultTableName('UserEvent')).toBe('user_event');
    expect(tableIdentity('user_event')).toBe('zenvis.user_event');
    expect(tableIdentity('zenvis.user_event')).toBe('zenvis.user_event');
    expect(tableIdentity('other.user_event')).toBe('other.user_event');
    expect(tableIdentity('')).toBe('');
    expect(snakeCase('UserEventTable')).toBe('user_event_table');
  });
});
