export type DihAccessState = 'allowed' | 'denied' | 'unknown';

export function resolveDihAccess(features: string[] | undefined): DihAccessState {
  if (!features) return 'unknown';
  return features.includes('dih') ? 'allowed' : 'denied';
}
